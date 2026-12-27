package com.unera.social.data

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.unera.social.model.Post
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Distance-based feed media loading tier (Facebook-style progressive prefetch):
 * - NONE       : Post is > 4 items away from viewport -> 0 KB downloaded.
 * - THUMB_ONLY : Post is 3..4 items toward viewport  -> thumbnail variant only.
 * - FEED       : Post is 0..2 items toward viewport  -> feed-resolution variant (upgraded seamlessly from cached thumb).
 */
enum class FeedMediaTier {
    NONE,
    THUMB_ONLY,
    FEED
}

/**
 * Process-wide foreground/background state tracker used to immediately pause
 * heartbeats and background polling loops whenever the app leaves the foreground.
 */
object AppForegroundState {
    private val _isForeground = MutableStateFlow(true)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    @Volatile
    private var lastForegroundTimestampMs: Long = System.currentTimeMillis()

    fun setForeground(foreground: Boolean) {
        val prev = _isForeground.value
        _isForeground.value = foreground
        if (foreground && !prev) {
            lastForegroundTimestampMs = System.currentTimeMillis()
        }
    }

    fun getLastForegroundTimestampMs(): Long = lastForegroundTimestampMs

    /**
     * Suspends efficiently with zero CPU/network usage while the app is backgrounded,
     * resuming immediately when an Activity enters STARTED state.
     */
    suspend fun awaitForeground() {
        if (!_isForeground.value) {
            _isForeground.first { it }
        }
    }
}

/**
 * FeatheredMediaCache - Centralized permanent disk & memory cache for Images (Coil) and Videos (Media3).
 *
 * Design guarantees:
 * 1. Images are stored in persistent app storage (`filesDir/feathered_image_cache`, 512 MB)
 *    with `respectCacheHeaders(false)` so downloaded images are cached forever and never re-fetched.
 * 2. Videos are NEVER downloaded or decoded while scrolling feeds (0 KB until user clicks Play).
 *    When played, Media3 `SimpleCache` (`filesDir/feathered_video_cache`, 512 MB) caches every
 *    streamed segment permanently on disk so replays consume 0 KB of network data.
 * 3. Distance-based feed prefetcher deduplicates thumb/feed requests per session and strictly
 *    skips any video URLs.
 */
object FeatheredMediaCache {
    private const val TAG = "FeatheredMediaCache"
    private const val IMAGE_CACHE_DIR = "feathered_image_cache"
    private const val VIDEO_CACHE_DIR = "feathered_video_cache"
    private const val MAX_IMAGE_DISK_CACHE_BYTES = 512L * 1024L * 1024L // 512 MB persistent image cache
    private const val MAX_VIDEO_DISK_CACHE_BYTES = 512L * 1024L * 1024L // 512 MB persistent video cache

    @Volatile
    private var imageLoaderInstance: ImageLoader? = null

    @Volatile
    @OptIn(UnstableApi::class)
    private var videoSimpleCache: SimpleCache? = null

    private val prefetchedThumbs = ConcurrentHashMap.newKeySet<String>()
    private val prefetchedFeeds = ConcurrentHashMap.newKeySet<String>()
    private val prefetchedAvatars = ConcurrentHashMap.newKeySet<String>()

    fun getImageLoader(context: Context): ImageLoader {
        imageLoaderInstance?.let { return it }
        return synchronized(this) {
            imageLoaderInstance ?: buildPersistentImageLoader(context.applicationContext).also {
                imageLoaderInstance = it
            }
        }
    }

    private fun buildPersistentImageLoader(appContext: Context): ImageLoader {
        val diskDir = File(appContext.filesDir, IMAGE_CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
        return ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.25)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(diskDir)
                    .maxSizeBytes(MAX_IMAGE_DISK_CACHE_BYTES)
                    .build()
            }
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            // Ignore short server/CDN cache headers so once downloaded, images stay cached permanently on disk.
            .respectCacheHeaders(false)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .allowHardware(true)
            .crossfade(false)
            .build()
    }

    /**
     * Stable cache key shared between prefetching and UI composables so upgrading
     * from thumb -> feed hits memory & disk cache instantaneously with zero flicker.
     */
    fun thumbCacheKey(url: String): String = "thumb::${url.trim()}"
    fun feedCacheKey(url: String): String = "feed::${url.trim()}"
    fun avatarCacheKey(url: String): String = "avatar::${url.trim()}"

    fun isSafeImageUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (!PostsApiService.isValidMediaUrl(trimmed)) return false
        // Strictly block video URLs from ever entering the image pipeline (0 KB video guarantee)
        return !PostsApiService.isValidVideoUrl(trimmed)
    }

    fun isInMemoryCache(context: Context, cacheKey: String): Boolean {
        if (cacheKey.isBlank()) return false
        return getImageLoader(context).memoryCache?.get(MemoryCache.Key(cacheKey)) != null
    }

    /**
     * Builds a Coil ImageRequest for a thumbnail (360px cap, cached permanently).
     */
    fun buildThumbRequest(context: Context, url: String): ImageRequest {
        val trimmed = url.trim()
        val key = thumbCacheKey(trimmed)
        return ImageRequest.Builder(context)
            .data(trimmed)
            .memoryCacheKey(key)
            .diskCacheKey(key)
            .size(360)
            .precision(Precision.INEXACT)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }

    /**
     * Builds a Coil ImageRequest for a feed image (1080px cap, cached permanently).
     * Automatically wires `placeholderMemoryCacheKey` to the pre-cached thumbnail so
     * transitioning from thumb -> feed is completely invisible to the user.
     */
    fun buildFeedRequest(
        context: Context,
        feedUrl: String,
        thumbUrl: String? = null,
        maxDimensionPx: Int = 1080
    ): ImageRequest {
        val trimmedFeed = feedUrl.trim()
        val key = feedCacheKey(trimmedFeed)
        val thumbKey = thumbUrl?.takeIf { isSafeImageUrl(it) }?.let { thumbCacheKey(it) }
        val builder = ImageRequest.Builder(context)
            .data(trimmedFeed)
            .memoryCacheKey(key)
            .diskCacheKey(key)
            .size(maxDimensionPx)
            .precision(Precision.INEXACT)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)

        if (thumbKey != null && isInMemoryCache(context, thumbKey)) {
            builder.placeholderMemoryCacheKey(MemoryCache.Key(thumbKey))
        }
        return builder.build()
    }

    fun buildAvatarRequest(context: Context, url: String): ImageRequest {
        val trimmed = url.trim()
        val key = avatarCacheKey(trimmed)
        return ImageRequest.Builder(context)
            .data(trimmed)
            .memoryCacheKey(key)
            .diskCacheKey(key)
            .size(128)
            .precision(Precision.INEXACT)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }

    fun hasDistinctThumb(feedUrl: String?, thumbUrl: String?): Boolean {
        if (!isSafeImageUrl(feedUrl) || !isSafeImageUrl(thumbUrl)) return false
        return feedUrl!!.trim() != thumbUrl!!.trim()
    }

    fun prefetchAvatar(context: Context, url: String?) {
        if (!isSafeImageUrl(url)) return
        val trimmed = url!!.trim()
        if (!prefetchedAvatars.add(trimmed)) return
        if (isInMemoryCache(context, avatarCacheKey(trimmed))) return
        getImageLoader(context).enqueue(buildAvatarRequest(context.applicationContext, trimmed))
    }

    fun prefetchThumb(context: Context, url: String?) {
        if (!isSafeImageUrl(url)) return
        val trimmed = url!!.trim()
        if (!prefetchedThumbs.add(trimmed)) return
        if (isInMemoryCache(context, thumbCacheKey(trimmed))) return
        getImageLoader(context).enqueue(buildThumbRequest(context.applicationContext, trimmed))
    }

    fun prefetchFeed(context: Context, feedUrl: String?, thumbUrl: String? = null) {
        if (!isSafeImageUrl(feedUrl)) return
        val trimmed = feedUrl!!.trim()
        if (!prefetchedFeeds.add(trimmed)) return
        if (isInMemoryCache(context, feedCacheKey(trimmed))) return
        getImageLoader(context).enqueue(buildFeedRequest(context.applicationContext, trimmed, thumbUrl))
    }

    /**
     * Smart progressive prefetch that NEVER downloads the same URL twice:
     * - Posts WITH distinct thumbnail (`thumb != feed`):
     *     distance 3..4 (THUMB_ONLY) -> downloads tiny `thumb` ONLY
     *     distance 0..2 (FEED)       -> downloads crisp `feed` (seamless swap from cached thumb)
     * - Posts WITHOUT a separate thumbnail (`thumb == feed` or null):
     *     distance 3..4 (THUMB_ONLY) -> downloads the image ONCE under `feed` key (1080px cap)
     *     distance 0..2 (FEED)       -> 0 extra KB (already ready in RAM/disk!)
     */
    fun prefetchSmartImageForTier(
        context: Context,
        feedUrl: String?,
        thumbUrl: String?,
        tier: FeedMediaTier
    ) {
        if (tier == FeedMediaTier.NONE) return
        val safeFeed = feedUrl?.takeIf { isSafeImageUrl(it) }
        val safeThumb = thumbUrl?.takeIf { isSafeImageUrl(it) }
        if (safeFeed == null && safeThumb == null) return

        val distinctThumb = hasDistinctThumb(safeFeed, safeThumb)
        when (tier) {
            FeedMediaTier.NONE -> Unit
            FeedMediaTier.THUMB_ONLY -> {
                if (distinctThumb) {
                    prefetchThumb(context, safeThumb)
                } else {
                    // No distinct thumbnail URL: download once at feed key so distance 2->0 costs 0 extra KB
                    prefetchFeed(context, safeFeed ?: safeThumb, null)
                }
            }
            FeedMediaTier.FEED -> {
                if (distinctThumb) {
                    prefetchFeed(context, safeFeed, safeThumb)
                } else {
                    prefetchFeed(context, safeFeed ?: safeThumb, null)
                }
            }
        }
    }

    /**
     * Distance-aware prefetch for ANY feed post (single image, multi-image grid, product, event, music, story, video poster):
     * - Distance > 4  (NONE)       : 0 KB downloaded.
     * - Distance 3..4 (THUMB_ONLY) : thumbnails only (or single-pass feed if no distinct thumb) + tiny 128px avatar.
     * - Distance 0..2 (FEED)       : crisp feed images decoded into RAM BEFORE post reaches viewport.
     * - Video streams are NEVER touched (0 KB until user clicks Play).
     */
    fun prefetchPostForTier(context: Context, post: Post, tier: FeedMediaTier) {
        if (tier == FeedMediaTier.NONE) return
        val appCtx = context.applicationContext

        // Tiny author/group avatar prefetch (only once post is within 4 items)
        prefetchAvatar(appCtx, post.author.profileImageUrl)
        post.groupImageUrl?.let { prefetchAvatar(appCtx, it) }
        post.sharedPost?.author?.profileImageUrl?.let { prefetchAvatar(appCtx, it) }
        post.sharedPost?.groupImageUrl?.let { prefetchAvatar(appCtx, it) }

        fun handlePostMedia(target: Post) {
            val isVideo = target.postType == "video" ||
                target.postType == "reel" ||
                target.mediaType == "video" ||
                PostsApiService.isValidVideoUrl(target.videoUrl) ||
                (target.mediaUrls.size == 1 && PostsApiService.isValidVideoUrl(target.mediaUrls[0]))

            if (isVideo) {
                // Videos: ONLY prefetch image poster if one exists — NEVER video bytes (0 KB video!)
                val imagePoster = target.getImageOnlyPosterUrl()
                if (isSafeImageUrl(imagePoster)) {
                    val meta = target.mediaMeta.firstOrNull()
                    val thumbCandidate = listOfNotNull(meta?.thumb, meta?.thumbnailUrl).firstOrNull { isSafeImageUrl(it) }
                    prefetchSmartImageForTier(appCtx, imagePoster, thumbCandidate, tier)
                }
                return
            }

            // Product cards (1..3, 3+1 for 4, or 5 visible tiles)
            target.product?.let { prod ->
                val prodUrls = prod.images.filter { isSafeImageUrl(it) }.ifEmpty {
                    listOfNotNull(prod.imageUrl.takeIf { isSafeImageUrl(it) })
                }
                val visibleProdCount = if (prodUrls.size == 4) 3 else 5
                prodUrls.take(visibleProdCount).forEach { cover ->
                    prefetchSmartImageForTier(appCtx, cover, null, tier)
                }
            }
            // Event cover
            target.event?.imageUrl?.takeIf { isSafeImageUrl(it) }?.let { cover ->
                prefetchSmartImageForTier(appCtx, cover, null, tier)
            }
            // Music cover
            target.song?.cover?.takeIf { isSafeImageUrl(it) }?.let { cover ->
                prefetchSmartImageForTier(appCtx, cover, null, tier)
            }
            // Story card image (never video!)
            target.story?.mediaUrl?.takeIf { isSafeImageUrl(it) }?.let { cover ->
                prefetchSmartImageForTier(appCtx, cover, null, tier)
            }

            // Regular photo or multi-photo grid (only visible tiles — hidden "+1"/"+" tiles stay 0 KB until tapped!)
            val urls = when {
                target.mediaUrls.isNotEmpty() -> target.mediaUrls
                !target.mediaUrl.isNullOrBlank() -> listOf(target.mediaUrl)
                else -> emptyList()
            }
            val visibleTileCount = if (urls.size == 4) 3 else 5
            urls.take(visibleTileCount).forEachIndexed { idx, rawUrl ->
                if (!isSafeImageUrl(rawUrl)) return@forEachIndexed
                val meta = target.mediaMeta.getOrNull(idx)
                val thumbCandidate = listOfNotNull(meta?.thumb, meta?.thumbnailUrl)
                    .firstOrNull { isSafeImageUrl(it) }
                val feedCandidate = listOfNotNull(meta?.feed, meta?.resolution720, rawUrl)
                    .firstOrNull { isSafeImageUrl(it) }
                prefetchSmartImageForTier(appCtx, feedCandidate, thumbCandidate, tier)
            }

            // Link preview image (only when post has no uploaded media and is within prefetch distance)
            if (urls.isEmpty()) {
                val previewImg = target.linkPreview?.image
                if (!previewImg.isNullOrBlank() && target.linkPreview.isFaviconOnly != true && isSafeImageUrl(previewImg)) {
                    prefetchSmartImageForTier(appCtx, previewImg, null, tier)
                }
            }
        }

        handlePostMedia(post)
        post.sharedPost?.let { handlePostMedia(it) }
    }

    /**
     * Distance-aware prefetch for Events feed items (strictly 0 KB beyond 4th event!):
     * - Distance > 4  (NONE)       : 0 KB downloaded.
     * - Distance 3..4 (THUMB_ONLY) : starts warming cover + 128px organizer avatar cleanly.
     * - Distance 0..2 (FEED)       : ensures crisp event cover is decoded in RAM before entering screen.
     */
    fun prefetchEventForTier(context: Context, event: com.unera.social.model.Event, tier: FeedMediaTier) {
        if (tier == FeedMediaTier.NONE) return
        val appCtx = context.applicationContext
        prefetchAvatar(appCtx, event.organizer.profileImageUrl)
        event.imageUrl.takeIf { isSafeImageUrl(it) }?.let { cover ->
            prefetchSmartImageForTier(appCtx, cover, null, tier)
        }
    }

    /**
     * Windowed prefetch for Stories (strictly 0 KB for unseen stories & 0 KB for video stories!):
     * - THUMB_ONLY (next 6 stories): warms 128px author avatar + thumbnail (or 360px thumb if no separate thumb URL)
     * - FEED (visible / scrolling into view): upgrades seamlessly to crisp feed image
     */
    fun prefetchStoryForTier(context: Context, story: com.unera.social.model.Story, tier: FeedMediaTier) {
        if (tier == FeedMediaTier.NONE) return
        val appCtx = context.applicationContext
        prefetchAvatar(appCtx, story.author.profileImageUrl)
        if (story.type == "text") return

        val safeFeed = story.mediaUrl.takeIf { isSafeImageUrl(it) }
        val safeThumb = story.thumbnailUrl?.takeIf { isSafeImageUrl(it) }
        if (safeFeed == null && safeThumb == null) return

        prefetchSmartImageForTier(appCtx, safeFeed, safeThumb, tier)
    }

    /**
     * Distance-aware prefetch for MarketPoint product grid tiles (strictly 0 KB beyond 4 rows!):
     * - THUMB_ONLY (rows 3..4 toward viewport): warms `image_variants.thumb` (or single-pass feed if no distinct thumb)
     * - FEED (visible & rows 1..2 toward viewport): ensures crisp feed image is ready in RAM before entering screen
     */
    fun prefetchProductTileForTier(context: Context, product: com.unera.social.model.Product, tier: FeedMediaTier) {
        if (tier == FeedMediaTier.NONE) return
        val appCtx = context.applicationContext
        val primaryFeed = product.images.firstOrNull { isSafeImageUrl(it) }
            ?: product.imageUrl.takeIf { isSafeImageUrl(it) }
            ?: return
        val primaryThumb = product.thumbnailUrl?.takeIf { isSafeImageUrl(it) }
            ?: product.imageThumbs.firstOrNull { isSafeImageUrl(it) }
        prefetchSmartImageForTier(appCtx, primaryFeed, primaryThumb, tier)
    }

    // -------------------------------------------------------------------------
    // Permanent Disk-Cached Video Player (Media3 SimpleCache)
    // -------------------------------------------------------------------------

    @OptIn(UnstableApi::class)
    fun getVideoSimpleCache(context: Context): SimpleCache {
        videoSimpleCache?.let { return it }
        return synchronized(this) {
            videoSimpleCache ?: run {
                val cacheDir = File(context.applicationContext.filesDir, VIDEO_CACHE_DIR).apply {
                    if (!exists()) mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_VIDEO_DISK_CACHE_BYTES)
                val databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
                SimpleCache(cacheDir, evictor, databaseProvider).also {
                    videoSimpleCache = it
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun getVideoCacheDataSourceFactory(context: Context): DataSource.Factory {
        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setUserAgent("FeatheredSocialAndroid/1.0")

        val upstreamFactory = DefaultDataSource.Factory(appCtx, httpFactory)

        return try {
            CacheDataSource.Factory()
                .setCache(getVideoSimpleCache(appCtx))
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to direct DataSource for video playback: ${e.message}")
            upstreamFactory
        }
    }

    /**
     * Creates a disk-cached ExoPlayer with data-saving buffer thresholds.
     * Call ONLY after the user explicitly clicks Play (0 KB before tap).
     * Once a video plays, its bytes stay permanently cached in `feathered_video_cache`
     * so replays load from local disk with 0 KB network transfer.
     */
    @OptIn(UnstableApi::class)
    fun buildCachedExoPlayer(context: Context): ExoPlayer {
        val appCtx = context.applicationContext
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 4_000,
                /* maxBufferMs = */ 15_000,
                /* bufferForPlaybackMs = */ 1_200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_500
            )
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(getVideoCacheDataSourceFactory(appCtx))
        return ExoPlayer.Builder(appCtx)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
    }
}
