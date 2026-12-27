package com.unera.social.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.unera.social.model.Story
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * High-performance, zero-delay story music playback & prefetch engine.
 *
 * Key optimizations modeled after major social networks (Instagram/Facebook Stories):
 * 1. Always starts attached story songs at 20 seconds ([DEFAULT_STORY_MUSIC_START_MS]) via
 *    direct seek-on-prepare (`setMediaItem(item, startPositionMs)`), avoiding double HTTP Range
 *    requests and preventing any audible blip from 0:00.
 * 2. Safely falls back to 0:00 if an uploaded/attached audio clip is shorter than 20 seconds,
 *    and loops back cleanly to the 20s mark when a story track finishes.
 * 3. Dedicated 128 MB Media3 [SimpleCache] (`feathered_story_audio_cache`) isolated from heavy
 *    video cache eviction, plus background [CacheWriter] pre-warming of the first ~1 MB (covering
 *    headers, seek tables, and the 20s playback window even for 320 kbps MP3s).
 * 4. Warm dual-player pool (Active + Standby Next-Story ExoPlayer) with ultra-low-latency
 *    [DefaultLoadControl] (250 ms startup threshold) and [SeekParameters.CLOSEST_SYNC] so opening
 *    a story or advancing to the next story starts audio instantaneously.
 * 5. Proper [AudioAttributes] with audio focus, noisy-output handling (headphone unplug), and
 *    click-free 120 ms micro fade-in.
 */
object StoryMusicEngine {
    private const val TAG = "StoryMusicEngine"
    private const val BASE_MEDIA_HOST = "https://featheredsocial.site"
    private const val AUDIO_CACHE_DIR = "feathered_story_audio_cache"
    private const val MAX_AUDIO_DISK_CACHE_BYTES = 128L * 1024L * 1024L // 128 MB dedicated story audio cache

    /** Primary prefetch covers headers + seek table + 20s window (even at 320 kbps). */
    private const val PRIMARY_PREFETCH_BYTES = 1_024L * 1_024L // 1 MB
    /** Secondary prefetch for deeper stories in the tray. */
    private const val SECONDARY_PREFETCH_BYTES = 512L * 1_024L // 512 KB

    const val DEFAULT_STORY_MUSIC_START_SEC = 20
    const val DEFAULT_STORY_MUSIC_START_MS = 20_000L

    private const val FADE_IN_DURATION_MS = 120L
    private const val FADE_IN_STEPS = 6

    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefetchSemaphore = Semaphore(2)
    private val prefetchedUrls = ConcurrentHashMap<String, Long>()
    private val inFlightPrefetches = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    @OptIn(UnstableApi::class)
    private var audioSimpleCache: SimpleCache? = null

    private val _isActiveBuffering = MutableStateFlow(false)
    val isActiveBuffering: StateFlow<Boolean> = _isActiveBuffering.asStateFlow()

    private class PlayerSlot(val player: ExoPlayer) {
        var preparedUrl: String = ""
        var targetStartMs: Long = DEFAULT_STORY_MUSIC_START_MS
        var effectiveStartMs: Long = DEFAULT_STORY_MUSIC_START_MS
        var isReady: Boolean = false
        var listener: Player.Listener? = null
    }

    private var activeSlot: PlayerSlot? = null
    private var standbySlot: PlayerSlot? = null
    private var currentActiveStoryId: Long = -1L
    private var currentActiveUrl: String = ""
    private var isViewerSessionOpen: Boolean = false
    private var isMutedState: Boolean = false
    private var isPausedState: Boolean = false
    private var fadeJob: Job? = null

    // -------------------------------------------------------------------------
    // Pure URL & 20-Second Start Position Helpers (Unit-Testable)
    // -------------------------------------------------------------------------

    /**
     * Resolves a story's raw `musicUrl` into a playable absolute URI string.
     */
    fun resolveStoryMusicUrl(rawUrl: String?): String {
        val raw = rawUrl?.trim().orEmpty()
        return when {
            raw.isBlank() -> ""
            raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("content://", ignoreCase = true) ||
                raw.startsWith("file://", ignoreCase = true) -> raw
            raw.startsWith("/") -> "$BASE_MEDIA_HOST$raw"
            else -> "$BASE_MEDIA_HOST/$raw"
        }
    }

    /**
     * Resolves the playback start offset in milliseconds for a story's attached music.
     *
     * Always defaults to 20 seconds ([DEFAULT_STORY_MUSIC_START_MS]) even if `musicStartSec`
     * is `0` or negative (covers both newly created and previously saved full-track stories).
     * If `trackDurationMs` is known and shorter than or equal to the target start offset,
     * safely falls back to `0L` so short audio clips play from the beginning instead of silence.
     */
    fun resolveStoryMusicStartMs(
        musicStartSec: Int = DEFAULT_STORY_MUSIC_START_SEC,
        trackDurationMs: Long = C.TIME_UNSET
    ): Long {
        val targetMs = if (musicStartSec > 0) {
            musicStartSec.toLong() * 1_000L
        } else {
            DEFAULT_STORY_MUSIC_START_MS
        }
        return clampStartPositionForDuration(targetMs, trackDurationMs)
    }

    /**
     * Clamps a target start position safely against a known audio track duration.
     * If the track is shorter than or equal to the target offset (or within 1s of EOF),
     * falls back cleanly to `0L`.
     */
    fun clampStartPositionForDuration(
        targetStartMs: Long,
        trackDurationMs: Long
    ): Long {
        val safeTarget = targetStartMs.coerceAtLeast(0L)
        if (trackDurationMs == C.TIME_UNSET || trackDurationMs <= 0L) {
            return safeTarget
        }
        // Require at least 1 second of playable audio after the start offset
        return if (trackDurationMs <= safeTarget + 1_000L) 0L else safeTarget
    }

    /**
     * Returns the next story with music in the viewer's playback order so it can be
     * pre-prepared on the standby player for 0 ms transitions.
     */
    fun findNextStoryForPreload(currentStory: Story, allStories: List<Story>): Story? {
        if (allStories.isEmpty()) return null
        val sameAuthor = allStories.filter { candidate ->
            if (currentStory.author.id > 0L) {
                candidate.author.id == currentStory.author.id
            } else {
                candidate.author.username.equals(currentStory.author.username, ignoreCase = true)
            }
        }
        val authorIdx = sameAuthor.indexOfFirst { it.id == currentStory.id }
        if (authorIdx >= 0 && authorIdx + 1 < sameAuthor.size) {
            return sameAuthor[authorIdx + 1]
        }
        // Otherwise look ahead to the next story in the full tray
        val allIdx = allStories.indexOfFirst { it.id == currentStory.id }
        if (allIdx >= 0 && allIdx + 1 < allStories.size) {
            return allStories[allIdx + 1]
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Dedicated Disk Cache & Low-Latency Player Builder
    // -------------------------------------------------------------------------

    @OptIn(UnstableApi::class)
    fun getAudioSimpleCache(context: Context): SimpleCache {
        audioSimpleCache?.let { return it }
        return synchronized(this) {
            audioSimpleCache ?: run {
                val appCtx = context.applicationContext
                val cacheDir = File(appCtx.filesDir, AUDIO_CACHE_DIR).apply {
                    if (!exists()) mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_AUDIO_DISK_CACHE_BYTES)
                val databaseProvider = StandaloneDatabaseProvider(appCtx)
                SimpleCache(cacheDir, evictor, databaseProvider).also {
                    audioSimpleCache = it
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory? {
        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setUserAgent("FeatheredSocialAndroid/1.0")
        val upstreamFactory = DefaultDataSource.Factory(appCtx, httpFactory)
        return try {
            CacheDataSource.Factory()
                .setCache(getAudioSimpleCache(appCtx))
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to direct DataSource for story audio: ${e.message}")
            null
        }
    }

    @OptIn(UnstableApi::class)
    fun getAudioDataSourceFactory(context: Context): DataSource.Factory {
        buildCacheDataSourceFactory(context)?.let { return it }
        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setUserAgent("FeatheredSocialAndroid/1.0")
        return DefaultDataSource.Factory(appCtx, httpFactory)
    }

    /**
     * Builds an ultra-low-latency, disk-cached [ExoPlayer] optimized specifically for story music
     * and Create Story music previews.
     */
    @OptIn(UnstableApi::class)
    fun buildStoryAudioPlayer(context: Context): ExoPlayer {
        val appCtx = context.applicationContext
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 15_000,
                /* bufferForPlaybackMs = */ 250,
                /* bufferForPlaybackAfterRebufferMs = */ 500
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(getAudioDataSourceFactory(appCtx))

        return ExoPlayer.Builder(appCtx)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    // -------------------------------------------------------------------------
    // Proactive Background Disk Pre-Warming
    // -------------------------------------------------------------------------

    /**
     * Pre-warms disk cache for the top stories in the story tray that have music attached,
     * and silently pre-prepares the very first unviewed story with music on the standby player.
     */
    fun prefetchStories(context: Context, stories: List<Story>) {
        if (stories.isEmpty()) return
        val appCtx = context.applicationContext

        // Prioritize unviewed stories first, then remaining stories with music
        val orderedWithMusic = stories
            .filter { resolveStoryMusicUrl(it.musicUrl).isNotBlank() }
            .sortedBy { it.isViewed }
            .distinctBy { resolveStoryMusicUrl(it.musicUrl) }
            .take(6)

        if (orderedWithMusic.isEmpty()) return

        orderedWithMusic.forEachIndexed { index, story ->
            val url = resolveStoryMusicUrl(story.musicUrl)
            val bytesToWarm = if (index < 3) PRIMARY_PREFETCH_BYTES else SECONDARY_PREFETCH_BYTES
            prefetchAudioUrl(appCtx, url, bytesToWarm)
        }

        // If the viewer isn't currently open, pre-prepare the #1 story's track on standbySlot
        // so tapping the first story ring plays with true 0 ms latency.
        val topStory = orderedWithMusic.firstOrNull() ?: return
        val topUrl = resolveStoryMusicUrl(topStory.musicUrl)
        val topStartMs = resolveStoryMusicStartMs(topStory.musicStart)
        runOnMain {
            if (!isViewerSessionOpen && topUrl.isNotBlank()) {
                warmStandbySlotOnMain(appCtx, topUrl, topStartMs)
            }
        }
    }

    /**
     * Pre-warms a single story's music (e.g. right after posting a story or selecting a track).
     */
    fun prefetchStory(context: Context, story: Story) {
        val url = resolveStoryMusicUrl(story.musicUrl)
        if (url.isBlank()) return
        prefetchAudioUrl(context.applicationContext, url, PRIMARY_PREFETCH_BYTES)
    }

    /**
     * Downloads and caches the initial window of an audio URL into [audioSimpleCache] using
     * Media3 [CacheWriter] so seeking directly to 20 seconds hits local disk cache immediately.
     */
    @OptIn(UnstableApi::class)
    fun prefetchAudioUrl(
        context: Context,
        rawUrl: String?,
        bytesToCache: Long = PRIMARY_PREFETCH_BYTES
    ) {
        val url = resolveStoryMusicUrl(rawUrl)
        if (url.isBlank()) return
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return // Local content:// or file:// URIs do not need network prefetching
        }
        val existingBytes = prefetchedUrls[url] ?: 0L
        if (existingBytes >= bytesToCache) return
        if (!inFlightPrefetches.add(url)) return

        val appCtx = context.applicationContext
        engineScope.launch {
            try {
                if (!AppForegroundState.isForeground.value) return@launch
                prefetchSemaphore.withPermit {
                    val factory = buildCacheDataSourceFactory(appCtx) ?: return@withPermit
                    val cacheDataSource = factory.createDataSource()
                    val dataSpec = DataSpec.Builder()
                        .setUri(Uri.parse(url))
                        .setPosition(0L)
                        .setLength(bytesToCache)
                        .build()
                    val writer = CacheWriter(
                        cacheDataSource,
                        dataSpec,
                        /* temporaryBuffer = */ null,
                        /* progressListener = */ null
                    )
                    writer.cache()
                    prefetchedUrls[url] = maxOf(prefetchedUrls[url] ?: 0L, bytesToCache)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Story audio prefetch skipped for $url: ${e.message}")
            } finally {
                inFlightPrefetches.remove(url)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Instant Playback Session API (Called on Story Tap & Inside StoryViewerDialog)
    // -------------------------------------------------------------------------

    /**
     * Called immediately when the user taps a story (even BEFORE `StoryViewerDialog` renders its
     * first frame) so preparation or instant standby-slot swap begins with zero delay.
     */
    fun openStory(
        context: Context,
        story: Story,
        nextStory: Story? = null,
        startPaused: Boolean = false,
        startMuted: Boolean = false
    ) {
        val appCtx = context.applicationContext
        val url = resolveStoryMusicUrl(story.musicUrl)
        val targetStartMs = resolveStoryMusicStartMs(story.musicStart)
        val nextUrl = nextStory?.let { resolveStoryMusicUrl(it.musicUrl) }.orEmpty()
        val nextStartMs = nextStory?.let { resolveStoryMusicStartMs(it.musicStart) } ?: DEFAULT_STORY_MUSIC_START_MS

        if (nextUrl.isNotBlank()) {
            prefetchAudioUrl(appCtx, nextUrl, PRIMARY_PREFETCH_BYTES)
        }

        runOnMain {
            isViewerSessionOpen = true
            isPausedState = startPaused
            isMutedState = startMuted

            if (url.isBlank()) {
                cancelFade()
                activeSlot?.let { slot ->
                    slot.player.playWhenReady = false
                    slot.player.pause()
                    slot.player.volume = 0f
                }
                currentActiveStoryId = story.id
                currentActiveUrl = ""
                _isActiveBuffering.value = false
                if (nextUrl.isNotBlank()) {
                    warmStandbySlotOnMain(appCtx, nextUrl, nextStartMs)
                }
                return@runOnMain
            }

            // If we already opened this exact story & URL from setSelectedStory right before
            // StoryViewerDialog's LaunchedEffect ran, don't restart or stutter playback!
            val alreadyPlayingSameStory = currentActiveStoryId == story.id &&
                currentActiveUrl == url &&
                activeSlot?.preparedUrl == url

            if (alreadyPlayingSameStory) {
                val active = activeSlot!!
                applyPlaybackStateOnMain(active, shouldPlay = !startPaused, muted = startMuted, fadeIn = false)
                if (nextUrl.isNotBlank() && nextUrl != url) {
                    warmStandbySlotOnMain(appCtx, nextUrl, nextStartMs)
                }
                return@runOnMain
            }

            currentActiveStoryId = story.id
            currentActiveUrl = url

            val active = ensureActiveSlotOnMain(appCtx)
            val standby = standbySlot

            // Zero-latency hot swap: if standby already pre-prepared this exact URL at this start offset!
            if (standby != null && standby.preparedUrl == url && standby.targetStartMs == targetStartMs &&
                standby.player.playbackState != Player.STATE_IDLE
            ) {
                cancelFade()
                active.player.playWhenReady = false
                active.player.pause()
                active.player.volume = 0f

                // Swap standby -> active
                activeSlot = standby
                standbySlot = active
                val newActive = standby

                // Ensure standby is positioned cleanly at effectiveStartMs before playing
                val clamped = clampStartPositionForDuration(newActive.targetStartMs, newActive.player.duration)
                newActive.effectiveStartMs = clamped
                val curPos = newActive.player.currentPosition
                if (kotlin.math.abs(curPos - newActive.effectiveStartMs) > 750L) {
                    newActive.player.seekTo(newActive.effectiveStartMs)
                }
                _isActiveBuffering.value = newActive.player.playbackState == Player.STATE_BUFFERING
                applyPlaybackStateOnMain(newActive, shouldPlay = !startPaused, muted = startMuted, fadeIn = !startPaused && !startMuted)
            } else if (active.preparedUrl == url && active.targetStartMs == targetStartMs &&
                active.player.playbackState != Player.STATE_IDLE
            ) {
                // Zero-latency replay: active player already has this song decoded & buffered!
                cancelFade()
                val clamped = clampStartPositionForDuration(active.targetStartMs, active.player.duration)
                active.effectiveStartMs = clamped
                active.player.seekTo(active.effectiveStartMs)
                _isActiveBuffering.value = active.player.playbackState == Player.STATE_BUFFERING
                applyPlaybackStateOnMain(active, shouldPlay = !startPaused, muted = startMuted, fadeIn = !startPaused && !startMuted)
            } else {
                // Prepare directly at targetStartMs (20_000L) in a single seek-on-prepare call!
                prepareSlotOnMain(
                    slot = active,
                    url = url,
                    targetStartMs = targetStartMs,
                    playWhenReady = !startPaused,
                    muted = startMuted
                )
            }

            // Pre-prepare next story on standby player for instant next-story swipe
            if (nextUrl.isNotBlank() && nextUrl != url) {
                warmStandbySlotOnMain(appCtx, nextUrl, nextStartMs)
            }
        }
    }

    /**
     * Updates pause/resume and mute/unmute state for the active story without re-buffering.
     */
    fun setPlaybackControls(paused: Boolean, muted: Boolean) {
        runOnMain {
            val wasMuted = isMutedState
            val wasPaused = isPausedState
            isPausedState = paused
            isMutedState = muted
            val active = activeSlot ?: return@runOnMain
            if (currentActiveUrl.isBlank()) return@runOnMain
            val shouldFade = !paused && !muted && (wasPaused || wasMuted)
            applyPlaybackStateOnMain(active, shouldPlay = !paused, muted = muted, fadeIn = shouldFade)
        }
    }

    /**
     * Pauses active story audio cleanly when the host activity goes to the background.
     */
    fun onHostPaused() {
        runOnMain {
            if (!isViewerSessionOpen) return@runOnMain
            cancelFade()
            activeSlot?.let { slot ->
                slot.player.playWhenReady = false
                slot.player.pause()
            }
        }
    }

    /**
     * Resumes active story audio smoothly when the host activity returns to the foreground.
     */
    fun onHostResumed() {
        runOnMain {
            if (!isViewerSessionOpen || isPausedState || currentActiveUrl.isBlank()) return@runOnMain
            val active = activeSlot ?: return@runOnMain
            applyPlaybackStateOnMain(active, shouldPlay = true, muted = isMutedState, fadeIn = !isMutedState)
        }
    }

    /**
     * Stops active story playback cleanly when the StoryViewerDialog closes, while keeping the
     * warm ExoPlayer instances ready so the next story open has zero cold-start instantiation cost.
     */
    fun closeViewerSession() {
        runOnMain {
            isViewerSessionOpen = false
            currentActiveStoryId = -1L
            currentActiveUrl = ""
            isPausedState = false
            _isActiveBuffering.value = false
            cancelFade()
            activeSlot?.let { slot ->
                slot.player.playWhenReady = false
                slot.player.pause()
                slot.player.volume = 0f
            }
            standbySlot?.let { slot ->
                slot.player.playWhenReady = false
                slot.player.pause()
                slot.player.volume = 0f
            }
        }
    }

    /**
     * Releases all player resources (optional memory trim / teardown).
     */
    fun releasePlayers() {
        runOnMain {
            closeViewerSession()
            activeSlot?.let { slot ->
                slot.listener?.let { slot.player.removeListener(it) }
                slot.player.release()
            }
            standbySlot?.let { slot ->
                slot.listener?.let { slot.player.removeListener(it) }
                slot.player.release()
            }
            activeSlot = null
            standbySlot = null
        }
    }

    // -------------------------------------------------------------------------
    // Internal Main-Thread Pool Management
    // -------------------------------------------------------------------------

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun ensureActiveSlotOnMain(appCtx: Context): PlayerSlot {
        activeSlot?.let { return it }
        return createSlotOnMain(appCtx).also { activeSlot = it }
    }

    private fun ensureStandbySlotOnMain(appCtx: Context): PlayerSlot {
        standbySlot?.let { return it }
        return createSlotOnMain(appCtx).also { standbySlot = it }
    }

    private fun createSlotOnMain(appCtx: Context): PlayerSlot {
        val player = buildStoryAudioPlayer(appCtx)
        val slot = PlayerSlot(player)
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val isActive = (activeSlot === slot)
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (isActive && currentActiveUrl.isNotBlank()) {
                            _isActiveBuffering.value = true
                        }
                    }
                    Player.STATE_READY -> {
                        slot.isReady = true
                        val dur = player.duration
                        val clamped = clampStartPositionForDuration(slot.targetStartMs, dur)
                        if (clamped != slot.effectiveStartMs) {
                            slot.effectiveStartMs = clamped
                            // Short track (<20s): jump cleanly to 0:00 and play without glitch
                            player.seekTo(clamped)
                        }
                        if (isActive) {
                            _isActiveBuffering.value = false
                            if (!isPausedState && !isMutedState && player.playWhenReady && player.volume < 0.95f) {
                                startFadeInOnMain(slot)
                            }
                        }
                    }
                    Player.STATE_ENDED -> {
                        // Always re-check duration on STATE_ENDED: if a short track (<20s) jumped
                        // straight to EOF on initial seek, fall back cleanly to 0:00.
                        val clamped = clampStartPositionForDuration(slot.targetStartMs, player.duration)
                        slot.effectiveStartMs = if (clamped != slot.effectiveStartMs) {
                            clamped
                        } else if (slot.effectiveStartMs > 0L && player.duration == C.TIME_UNSET && player.currentPosition < 500L) {
                            0L
                        } else {
                            clamped
                        }
                        if (isActive && isViewerSessionOpen && currentActiveUrl.isNotBlank()) {
                            player.seekTo(slot.effectiveStartMs)
                            player.playWhenReady = !isPausedState
                        } else if (!isActive && slot.effectiveStartMs == 0L) {
                            // Standby player loaded a short clip (<20s): reset to 0:00 so hot-swap is instant
                            player.seekTo(0L)
                        }
                    }
                    Player.STATE_IDLE -> {
                        slot.isReady = false
                        if (isActive) {
                            _isActiveBuffering.value = false
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Story audio playback error (${slot.preparedUrl}): ${error.message}")
                slot.isReady = false
                slot.preparedUrl = ""
                if (activeSlot === slot) {
                    _isActiveBuffering.value = false
                }
            }
        }
        slot.listener = listener
        player.addListener(listener)
        return slot
    }

    private fun prepareSlotOnMain(
        slot: PlayerSlot,
        url: String,
        targetStartMs: Long,
        playWhenReady: Boolean,
        muted: Boolean
    ) {
        cancelFade()
        slot.preparedUrl = url
        slot.targetStartMs = targetStartMs
        slot.effectiveStartMs = targetStartMs
        slot.isReady = false
        try {
            val player = slot.player
            player.stop()
            player.volume = if (muted || !playWhenReady) 0f else 0.15f
            // Single-step seek-on-prepare: Media3 jumps directly to 20s on initial prepare!
            player.setMediaItem(MediaItem.fromUri(url), targetStartMs)
            player.playWhenReady = playWhenReady
            player.prepare()
            if (activeSlot === slot) {
                _isActiveBuffering.value = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to prepare story audio ($url): ${e.message}")
            slot.preparedUrl = ""
            if (activeSlot === slot) {
                _isActiveBuffering.value = false
            }
        }
    }

    private fun warmStandbySlotOnMain(
        appCtx: Context,
        url: String,
        targetStartMs: Long
    ) {
        if (url.isBlank()) return
        val standby = ensureStandbySlotOnMain(appCtx)
        if (standby.preparedUrl == url && standby.targetStartMs == targetStartMs && standby.player.playbackState != Player.STATE_IDLE) {
            return // Already warm and ready at 20s
        }
        standby.preparedUrl = url
        standby.targetStartMs = targetStartMs
        standby.effectiveStartMs = targetStartMs
        standby.isReady = false
        try {
            standby.player.stop()
            standby.player.volume = 0f
            standby.player.playWhenReady = false
            standby.player.setMediaItem(MediaItem.fromUri(url), targetStartMs)
            standby.player.prepare()
        } catch (e: Exception) {
            Log.d(TAG, "Standby pre-prepare skipped for $url: ${e.message}")
            standby.preparedUrl = ""
        }
    }

    private fun applyPlaybackStateOnMain(
        slot: PlayerSlot,
        shouldPlay: Boolean,
        muted: Boolean,
        fadeIn: Boolean
    ) {
        val player = slot.player
        if (!shouldPlay) {
            cancelFade()
            player.playWhenReady = false
            player.pause()
            if (muted) player.volume = 0f
            return
        }

        if (muted) {
            cancelFade()
            player.volume = 0f
            player.playWhenReady = true
            return
        }

        player.playWhenReady = true
        if (fadeIn) {
            startFadeInOnMain(slot)
        } else {
            cancelFade()
            player.volume = 1f
        }
    }

    private fun startFadeInOnMain(slot: PlayerSlot) {
        cancelFade()
        fadeJob = mainScope.launch {
            val stepDelay = FADE_IN_DURATION_MS / FADE_IN_STEPS
            for (step in 1..FADE_IN_STEPS) {
                if (activeSlot !== slot || isMutedState || isPausedState || !isViewerSessionOpen) {
                    return@launch
                }
                val fraction = step.toFloat() / FADE_IN_STEPS.toFloat()
                slot.player.volume = fraction
                if (step < FADE_IN_STEPS) {
                    delay(stepDelay)
                }
            }
            if (activeSlot === slot && !isMutedState && !isPausedState && isViewerSessionOpen) {
                slot.player.volume = 1f
            }
        }
    }

    private fun cancelFade() {
        fadeJob?.cancel()
        fadeJob = null
    }
}
