package com.unera.social.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.MusicPlaybackUtils
import com.unera.social.model.AudioTrack
import com.unera.social.model.User
import com.unera.social.ui.theme.*
import kotlinx.coroutines.delay

private const val DEFAULT_MUSIC_COVER = "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp"

@Composable
fun GlobalAudioPlayer(
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    positionSeconds: Int,
    durationSeconds: Int,
    isExpanded: Boolean,
    isLiked: Boolean,
    isShuffle: Boolean,
    isRepeat: Boolean,
    volume: Float,
    isDownloading: Boolean,
    downloadProgress: Int,
    downloadToast: String?,
    uploaderProfile: User? = null,
    totalPlays: Long = 0,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Int) -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDownload: () -> Unit,
    onTrackStarted: (AudioTrack) -> Unit = {},
    onPlaybackProgress: (positionSeconds: Int, durationSeconds: Int) -> Unit = { _, _ -> },
    onOpenDiscussions: () -> Unit = {},
    onOpenShare: () -> Unit = {},
    onArtistClick: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (currentTrack == null) return

    val context = LocalContext.current
    val effectiveVolume = remember(volume) { if (volume <= 0f) 1.0f else volume.coerceIn(0f, 1f) }
    val playDeduplicator = remember { MusicPlaybackUtils.PlaySessionDeduplicator() }

    val latestTrack by rememberUpdatedState(currentTrack)
    val latestOnTrackStarted by rememberUpdatedState(onTrackStarted)
    val latestOnPlaybackProgress by rememberUpdatedState(onPlaybackProgress)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestIsRepeat by rememberUpdatedState(isRepeat)

    val exoPlayer = remember(context) {
        FeatheredMediaCache.buildCachedExoPlayer(context).apply {
            repeatMode = if (isRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            this.volume = effectiveVolume
        }
    }

    // Listen to real ExoPlayer playback transitions (fires onTrackStarted once per loaded track)
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isNowPlaying: Boolean) {
                if (isNowPlaying) {
                    val active = latestTrack
                    val key = MusicPlaybackUtils.trackPlayKey(active.id, active.type)
                    if (playDeduplicator.shouldRecordPlay(key)) {
                        latestOnTrackStarted(active)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        val durSec = if (exoPlayer.duration > 0L) (exoPlayer.duration / 1000L).toInt() else 0
                        val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
                        if (durSec > 0) {
                            latestOnPlaybackProgress(posSec, durSec)
                        }
                    }
                    Player.STATE_ENDED -> {
                        if (!latestIsRepeat) {
                            latestOnNext()
                        }
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            try {
                exoPlayer.removeListener(listener)
                exoPlayer.stop()
                exoPlayer.release()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // Media source loading (resets deduplicator when track id/type changes)
    LaunchedEffect(currentTrack.id, currentTrack.type, currentTrack.url) {
        playDeduplicator.onTrackLoaded(MusicPlaybackUtils.trackPlayKey(currentTrack.id, currentTrack.type))
        val trackUrl = currentTrack.url.trim()
        if (trackUrl.isNotBlank() && trackUrl != "null") {
            try {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                val mediaItem = MediaItem.fromUri(trackUrl)
                exoPlayer.setMediaItem(mediaItem)
                exoPlayer.prepare()
                exoPlayer.volume = effectiveVolume
                if (isPlaying) {
                    exoPlayer.play()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            if (!exoPlayer.isPlaying && exoPlayer.playbackState != Player.STATE_ENDED) {
                exoPlayer.volume = effectiveVolume
                exoPlayer.play()
            }
        } else {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
        }
    }

    // Smooth real-time position & duration sync from ExoPlayer
    LaunchedEffect(exoPlayer, isPlaying, currentTrack.id) {
        while (isPlaying) {
            val durMs = exoPlayer.duration
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (durMs > 0L) {
                latestOnPlaybackProgress((posMs / 1000L).toInt(), (durMs / 1000L).toInt())
            }
            delay(500L)
        }
    }

    LaunchedEffect(effectiveVolume) {
        exoPlayer.volume = effectiveVolume
    }

    LaunchedEffect(isRepeat) {
        exoPlayer.repeatMode = if (isRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    LaunchedEffect(positionSeconds) {
        val currentMs = exoPlayer.currentPosition
        val targetMs = positionSeconds * 1000L
        if (Math.abs(currentMs - targetMs) > 2500L && exoPlayer.duration > 0) {
            exoPlayer.seekTo(targetMs)
        }
    }

    // Mini Player bar at bottom (clean — no download icon on minimized player)
    MiniAudioPlayerBar(
        track = currentTrack,
        isPlaying = isPlaying,
        isLiked = isLiked,
        onTogglePlay = onTogglePlay,
        onNext = onNext,
        onToggleLike = onToggleLike,
        onClose = onClose,
        onClick = onExpand,
        onArtistClick = { onArtistClick(currentTrack.uploaderId) },
        modifier = modifier
    )

    // Full screen modal player when expanded
    if (isExpanded) {
        ExpandedAudioPlayerDialog(
            track = currentTrack,
            isPlaying = isPlaying,
            positionSeconds = positionSeconds,
            durationSeconds = durationSeconds,
            isLiked = isLiked,
            isShuffle = isShuffle,
            isRepeat = isRepeat,
            volume = volume,
            isDownloading = isDownloading,
            downloadProgress = downloadProgress,
            uploaderProfile = uploaderProfile,
            totalPlays = totalPlays,
            onTogglePlay = onTogglePlay,
            onNext = onNext,
            onPrevious = onPrevious,
            onSeek = onSeek,
            onStop = onStop,
            onCollapse = onCollapse,
            onToggleLike = onToggleLike,
            onToggleShuffle = onToggleShuffle,
            onToggleRepeat = onToggleRepeat,
            onVolumeChange = onVolumeChange,
            onDownload = onDownload,
            onOpenDiscussions = onOpenDiscussions,
            onOpenShare = onOpenShare,
            onArtistClick = onArtistClick
        )
    }

    // Download feedback toast notification
    if (downloadToast != null) {
        val toastAccent = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 48.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AppColors.bgCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, toastAccent.copy(alpha = 0.5f)),
                shadowElevation = 8.dp,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = toastAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = downloadToast,
                        color = AppColors.textPrimary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun MiniAudioPlayerBar(
    track: AudioTrack,
    isPlaying: Boolean,
    isLiked: Boolean,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onToggleLike: () -> Unit,
    onClose: () -> Unit,
    onClick: () -> Unit,
    onArtistClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val trackCover = if (track.cover.isNotBlank()) track.cover else DEFAULT_MUSIC_COVER
    val coverRequest = remember(trackCover) { FeatheredMediaCache.buildThumbRequest(context, trackCover) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .clickable(onClick = onClick)
            .testTag("mini_audio_player"),
        color = AppColors.bgCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Track Info & Cover (Tap opens expanded view)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))
                ) {
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (isPlaying) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(AppColors.primaryBlue)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = track.title,
                        color = AppColors.textPrimary,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clickable(enabled = track.uploaderId > 0L) { onArtistClick() }
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            text = track.artist,
                            color = AppColors.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (track.isVerified) {
                            VerifiedBadge(size = 12.dp)
                        }
                    }
                }
            }

            // Streamlined Controls (accessible 48.dp touch targets, no download button on mini bar)
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.testTag("mini_player_like_button")
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (isLiked) Color(0xFFF43F5E) else AppColors.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("mini_player_play_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AppColors.primaryBlue),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("mini_player_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next",
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("mini_player_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = AppColors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ExpandedAudioPlayerDialog(
    track: AudioTrack,
    isPlaying: Boolean,
    positionSeconds: Int,
    durationSeconds: Int,
    isLiked: Boolean,
    isShuffle: Boolean,
    isRepeat: Boolean,
    volume: Float,
    isDownloading: Boolean,
    downloadProgress: Int,
    uploaderProfile: User?,
    totalPlays: Long,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Int) -> Unit,
    onStop: () -> Unit,
    onCollapse: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDownload: () -> Unit,
    onOpenDiscussions: () -> Unit,
    onOpenShare: () -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val trackCover = if (track.cover.isNotBlank()) track.cover else DEFAULT_MUSIC_COVER

    // Vinyl spinning rotation animation
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    val spinRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(20000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin_angle"
    )

    Dialog(
        onDismissRequest = onCollapse,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bgScreen)
        ) {
            // Atmospheric ambient background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (AppColors.isLight) {
                                listOf(Color(0xFFE7F0FD), AppColors.bgScreen)
                            } else {
                                listOf(Color(0xFF0B1528), Color(0xFF050B18))
                            }
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // Top Header (Blue in Light Mode)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.headerBg)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onCollapse,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AppColors.headerIconBg)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            tint = AppColors.headerIconTint
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "NOW PLAYING",
                            color = AppColors.headerSubtext,
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = track.title,
                            color = AppColors.headerText,
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp)
                        )
                    }

                    IconButton(
                        onClick = onToggleLike,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AppColors.headerIconBg)
                    ) {
                        Icon(
                            imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (isLiked) Color(0xFFF43F5E) else AppColors.headerIconTint
                        )
                    }
                }

                // Middle: Vinyl Album Art with spinning animation
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Spinning Vinyl Disc
                        Box(
                            modifier = Modifier
                                .size(240.dp)
                                .shadow(24.dp, CircleShape)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) Color.White else Color(0xFF0A0F1D))
                                .border(8.dp, if (AppColors.isLight) Color.White else Color(0xFF0F172A), CircleShape)
                                .rotate(if (isPlaying) spinRotation else 0f),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = trackCover,
                                contentDescription = track.title,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )

                            // Vinyl center spindle hole
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.bgScreen)
                                    .border(3.dp, AppColors.borderStrong, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.borderStrong)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        // Title & Artist Info
                        Text(
                            text = track.title,
                            color = AppColors.textPrimary,
                            fontSize = 22.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Artist clickable pill
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppColors.bgCard)
                                .border(1.dp, AppColors.border, RoundedCornerShape(20.dp))
                                .clickable(enabled = track.uploaderId > 0L) { onArtistClick(track.uploaderId) }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = track.artist,
                                color = AppColors.textPrimary,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            if (track.isVerified) {
                                VerifiedBadge(size = 14.dp)
                            }
                            Text(
                                text = "• Artist",
                                color = AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        }

                        // Live plays count pill (strictly real backend count, zero fake fallback)
                        val displayPlays = totalPlays.coerceAtLeast(0L)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.bgCard.copy(alpha = 0.8f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = null,
                                tint = AppColors.primaryBlue,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${formatPlayCount(displayPlays)} plays",
                                color = AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }
                }

                // Bottom Controls Card
                Surface(
                    color = AppColors.bgCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                    ) {
                        // Progress bar with real timestamps
                        val safeDuration = durationSeconds.coerceAtLeast(0)
                        val currentPosition = if (safeDuration > 0) positionSeconds.coerceIn(0, safeDuration) else positionSeconds.coerceAtLeast(0)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatSeconds(currentPosition),
                                color = AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (safeDuration > 0) formatSeconds(safeDuration) else "--:--",
                                color = AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Slider(
                            value = currentPosition.toFloat(),
                            onValueChange = { if (safeDuration > 0) onSeek(it.toInt()) },
                            valueRange = 0f..maxOf(1f, safeDuration.toFloat()),
                            colors = SliderDefaults.colors(
                                thumbColor = AppColors.primaryBlue,
                                activeTrackColor = AppColors.primaryBlue,
                                inactiveTrackColor = AppColors.bgChip
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        // Primary Playback Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Shuffle toggle
                            IconButton(onClick = onToggleShuffle) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = if (isShuffle) AppColors.primaryBlue else AppColors.textMuted
                                )
                            }

                            // Previous
                            IconButton(onClick = onPrevious) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = "Previous",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            // Big Play / Pause button
                            IconButton(
                                onClick = onTogglePlay,
                                modifier = Modifier
                                    .size(64.dp)
                                    .shadow(8.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(AppColors.primaryBlue)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp)
                                )
                            }

                            // Next
                            IconButton(onClick = onNext) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "Next",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            // Repeat toggle
                            IconButton(onClick = onToggleRepeat) {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = "Repeat",
                                    tint = if (isRepeat) AppColors.primaryBlue else AppColors.textMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Secondary Row: Stop, Volume, and Download
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Stop button
                            OutlinedButton(
                                onClick = onStop,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = AppColors.textSecondary
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.borderStrong),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop",
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                            }

                            // Volume slider
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.width(140.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VolumeDown,
                                    contentDescription = "Volume Down",
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                                Slider(
                                    value = volume,
                                    onValueChange = onVolumeChange,
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = AppColors.primaryBlue,
                                        activeTrackColor = AppColors.primaryBlue,
                                        inactiveTrackColor = AppColors.bgChip
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.VolumeUp,
                                    contentDescription = "Volume Up",
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            // Download action
                            val dlAccent = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8)
                            Button(
                                onClick = onDownload,
                                enabled = !isDownloading,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDownloading) AppColors.bgBlueTint else AppColors.bgChip,
                                    contentColor = if (isDownloading) dlAccent else AppColors.textPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                if (isDownloading) {
                                    CircularProgressIndicator(
                                        progress = { downloadProgress / 100f },
                                        modifier = Modifier.size(14.dp),
                                        color = dlAccent,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("$downloadProgress%", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Download",
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Quick Sheet Actions: Discussions & Share
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenDiscussions,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.bgCardElevated,
                                    contentColor = AppColors.textPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ChatBubbleOutline,
                                    contentDescription = "Discussions",
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Discussions", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                            }

                            Button(
                                onClick = onOpenShare,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.bgCardElevated,
                                    contentColor = AppColors.textPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Share",
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Share Track", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSeconds(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format("%d:%02d", m, s)
}

private fun formatPlayCount(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fm", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fk", count / 1_000.0)
        else -> count.toString()
    }
}
