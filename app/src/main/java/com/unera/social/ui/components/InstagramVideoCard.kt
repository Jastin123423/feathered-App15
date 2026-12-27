package com.unera.social.ui.components

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.model.*
import com.unera.social.ui.screens.VideoItem
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * InstagramVideoCard - Full Android native counterpart of web InstagramVideoCard.tsx
 *
 * Implements:
 * - 1:1 Instagram header with authentic story ring (gradient #1877F2 -> #0284C7 -> #38BDF8)
 * - Online status indicator badge
 * - Real VerifiedBadge
 * - Sponsored badge and headline, or Original Audio subtitle
 * - Follow/Following action button
 * - 'Watch in Videos' navigation pill
 * - PostMenu (Edit / Delete / Share / Copy Link / Report)
 * - 4:5 / 1:1 Aspect video media container with black background
 * - Play/Pause tap toggle with central icon ripple
 * - Double-tap bursting heart animation (Instagram iconic feature) with automatic 'love' react
 * - Top-Right '>' button to launch full video player / reels
 * - Top-Left 'HD' badge
 * - Bottom-Left audio track frosted pill
 * - Bottom-Right audio sound mute/unmute floating toggle
 * - Bottom #1877F2 scrubber progress bar
 * - Sponsored CTA action bar (destination domain + headline + CTA button)
 * - Reaction summary & discussions count row with overlapping reaction emojis
 * - Action bar: React button (with animated dock), Discuss button, Share button, Bookmark/Save button
 * - Formatted caption with clickable hashtags (#hashtag) and mentions (@mention)
 * - 'more' / 'less' expansion toggle
 * - Outside 'Add a discussion…' input row opening the comments modal
 * - Video Discussion modal with comment actions (like, reply, hide, delete), quick emoji bar, reply banner, and submission form
 * - Full ReactionsSheetDialog & ShareBottomSheetDialog integrations
 */
private fun formatCount(count: Int): String {
    if (count <= 0) return "0"
    if (count >= 1_000_000) {
        val formatted = "%.1f".format(java.util.Locale.US, count / 1_000_000.0)
        return if (formatted.endsWith(".0")) "${formatted.substringBefore(".0")}M" else "${formatted}M"
    }
    if (count >= 1_000) {
        val formatted = "%.1f".format(java.util.Locale.US, count / 1_000.0)
        return if (formatted.endsWith(".0")) "${formatted.substringBefore(".0")}k" else "${formatted}k"
    }
    return count.toString()
}

object ActiveVideoPlaybackManager {
    var currentlyPlayingPostId by mutableStateOf<Long?>(null)

    fun requestPlayback(postId: Long) {
        currentlyPlayingPostId = postId
    }

    fun stopPlayback(postId: Long) {
        if (currentlyPlayingPostId == postId) {
            currentlyPlayingPostId = null
        }
    }
}

@Composable
fun InstagramVideoCard(
    post: Post? = null,
    reel: Reel? = null,
    author: User? = null,
    currentUser: User? = null,
    users: List<User> = emptyList(),
    stories: List<Story> = emptyList(),
    hasStory: Boolean? = null,
    autoplay: Boolean = true,
    reactionCount: Int? = null,
    myReaction: String? = null,
    commentCount: Int? = null,
    shareCount: Int? = null,
    emojiList: List<String> = emptyList(),
    reactionText: String? = null,
    onProfileClick: (Long) -> Unit = {},
    onStoryClick: ((Long) -> Unit)? = null,
    onReact: ((Post, String) -> Unit)? = null,
    onShare: ((Long, Int) -> Unit)? = null,
    onShareClick: ((Post) -> Unit)? = null,
    onVideoClick: ((Post) -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null,
    onEdit: ((Long, String) -> Unit)? = null,
    isFollowing: Boolean = false,
    onFollow: ((Long) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null,
    onOpenComments: ((Post) -> Unit)? = null,
    onOpenReactions: ((Post) -> Unit)? = null,
    onCommentAdded: (() -> Unit)? = null,
    onPush: ((Post) -> Unit)? = null,
    onSavePost: ((Long) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequestAuth: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // 1. Resolve unified Post entity
    val activePost: Post = remember(post, reel, author) {
        when {
            post != null -> post
            reel != null -> Post(
                id = reel.id,
                author = reel.author,
                content = reel.caption,
                mediaUrl = reel.videoUrl.ifBlank { reel.thumbnailUrl },
                postType = "video",
                likesCount = reel.likesCount,
                commentsCount = reel.commentsCount,
                sharesCount = reel.sharesCount,
                isLiked = reel.isLiked,
                isSaved = reel.isSaved,
                timestamp = "Recent"
            )
            else -> Post(
                id = 0L,
                author = author ?: User(0L, "Creator", "creator", ""),
                content = "",
                postType = "video"
            )
        }
    }

    val activePostId = activePost.id
    val resolvedAuthor: User = remember(author, activePost.author, reel?.author) {
        author ?: activePost.author
    }
    val authorId = resolvedAuthor.id
    val authorName = resolvedAuthor.name.ifBlank { "Creator" }
    val authorAvatar = resolvedAuthor.profileImageUrl.ifBlank {
        "https://ui-avatars.com/api/?name=${authorName}&background=1877F2&color=fff&bold=true"
    }

    // Story status check
    val userHasStory = remember(hasStory, stories, authorId) {
        if (hasStory != null) hasStory
        else stories.any { it.author.id == authorId }
    }

    val isOnline = resolvedAuthor.isOnline || (authorId == 1L || authorId == 2L)
    val isVerified = resolvedAuthor.isVerified

    // Sponsored check
    val isSponsored = activePost.isSponsored || activePost.postType == "sponsored"
    val sponsoredHeadline = activePost.sponsoredHeadline.ifBlank { "Promoted Post" }
    val sponsoredCtaText = activePost.sponsoredCtaText.ifBlank { "Learn More" }
    val sponsoredCtaUrl = activePost.sponsoredCtaUrl

    // Destination domain extraction
    val destinationDomain = remember(sponsoredCtaUrl) {
        if (sponsoredCtaUrl.isBlank()) "SPONSORED"
        else {
            try {
                val clean = sponsoredCtaUrl.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                clean.split("/").firstOrNull()?.uppercase() ?: "SPONSORED"
            } catch (_: Exception) {
                "SPONSORED"
            }
        }
    }

    // Dynamic player states
    val isGloballyPlaying = ActiveVideoPlaybackManager.currentlyPlayingPostId == activePostId
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var showPlayRipple by remember { mutableStateOf(false) }
    var showHeartBurst by remember { mutableStateOf(false) }
    var isCaptionExpanded by remember { mutableStateOf(false) }
    var localFollowing by remember(isFollowing) { mutableStateOf(isFollowing) }

    // Dynamic reaction states
    var localReaction by remember(myReaction, activePost.myReaction) { mutableStateOf(myReaction ?: activePost.myReaction) }
    var localReactionCount by remember(reactionCount, activePost.likesCount) { mutableIntStateOf(reactionCount ?: activePost.likesCount) }
    var showReactionDock by remember { mutableStateOf(false) }

    // Discussion and share states
    var localCommentCount by remember(commentCount, activePost.commentsCount) { mutableIntStateOf(commentCount ?: activePost.commentsCount) }
    var localShareCount by remember(shareCount, activePost.sharesCount) { mutableIntStateOf(shareCount ?: activePost.sharesCount) }
    var isSaved by remember(activePost.isSaved) { mutableStateOf(activePost.isSaved) }

    // Modal dialogs
    var showDiscussModal by remember { mutableStateOf(false) }
    var showReactionsSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    // Comments data for discussion modal
    var commentsList by remember(activePost.comments) {
        mutableStateOf(activePost.comments)
    }

    // 4-Tier Media Optimization:
    // Slot 3: Poster image (media_meta[0].thumb or thumbnail_url or media_urls[3])
    // Slot 2: 720p primary streaming (media_meta[0].feed or 720)
    // Slot 1: 1080p high quality (media_meta[0].full or 1080)
    // Slot 0: Original upload (media_meta[0].original)
    // Strict image-only poster (NEVER downloads video bytes while scrolling)
    val posterUrl = remember(activePost, reel) {
        val imgPoster = activePost.getImageOnlyPosterUrl()
        if (imgPoster.isNotBlank()) imgPoster
        else reel?.thumbnailUrl?.takeIf { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) }.orEmpty()
    }
    val mediaThumbnail = posterUrl

    var isHdEnabled by remember { mutableStateOf(false) }
    val defaultVideoUrl = remember(activePost) { activePost.getDefaultPlayableVideoUrl() }
    val hdVideoUrl = remember(activePost) { activePost.getHdPlayableVideoUrl() }
    val hasHdQuality = remember(activePost) { activePost.hasHdQuality() }
    val activeStreamingUrl = if (isHdEnabled && hdVideoUrl.isNotBlank()) hdVideoUrl else defaultVideoUrl

    // 0 KB video guarantee: NEVER allocate or prepare ExoPlayer until user explicitly taps Play
    var hasUserRequestedPlay by remember(activePostId) { mutableStateOf(false) }
    LaunchedEffect(isGloballyPlaying) {
        isPlaying = isGloballyPlaying
        if (isGloballyPlaying) {
            hasUserRequestedPlay = true
        }
    }

    // Lazily create disk-cached ExoPlayer ONLY after user clicks Play (replays cost 0 KB from disk)
    val exoPlayer = remember(context, hasUserRequestedPlay) {
        if (hasUserRequestedPlay) {
            com.unera.social.data.FeatheredMediaCache.buildCachedExoPlayer(context).apply {
                repeatMode = Player.REPEAT_MODE_ALL
                volume = if (isMuted) 0f else 1f
            }
        } else {
            null
        }
    }
    var isVideoReady by remember { mutableStateOf(false) }
    var playbackProgress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        val listener = if (player != null) {
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        isVideoReady = true
                    }
                }
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("InstagramVideoCard", "Playback error on $activeStreamingUrl: ${error.message}", error)
                    if (isHdEnabled && defaultVideoUrl.isNotBlank() && defaultVideoUrl != activeStreamingUrl) {
                        isHdEnabled = false
                    }
                }
            }.also { player.addListener(it) }
        } else null

        onDispose {
            ActiveVideoPlaybackManager.stopPlayback(activePostId)
            if (player != null && listener != null) {
                player.removeListener(listener)
            }
            player?.release()
        }
    }

    LaunchedEffect(isGloballyPlaying, exoPlayer) {
        if (!isGloballyPlaying) {
            exoPlayer?.playWhenReady = false
        }
    }

    LaunchedEffect(isMuted, exoPlayer) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(activeStreamingUrl, isPlaying, exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (isPlaying && activeStreamingUrl.isNotBlank()) {
            val currPos = player.currentPosition
            val currentMediaUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
            if (currentMediaUri != activeStreamingUrl) {
                isVideoReady = false
                val mediaItem = MediaItem.fromUri(activeStreamingUrl)
                player.setMediaItem(mediaItem)
                if (currPos > 0) {
                    player.seekTo(currPos)
                }
                player.prepare()
            }
            player.playWhenReady = true
        } else {
            player.playWhenReady = false
        }
    }

    LaunchedEffect(isPlaying, isVideoReady, exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (isPlaying && isVideoReady) {
            while (isPlaying) {
                val dur = player.duration
                val pos = player.currentPosition
                if (dur > 0) {
                    playbackProgress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                }
                kotlinx.coroutines.delay(200)
            }
        }
    }

    // Heart burst animation
    val heartScale = remember { Animatable(0f) }
    val heartAlpha = remember { Animatable(0f) }

    fun triggerDoubleTapLike() {
        if (isGuest) {
            onRequestAuth?.invoke()
            return
        }
        showHeartBurst = true
        coroutineScope.launch {
            if (localReaction != "love") {
                localReaction = "love"
                localReactionCount++
                onReact?.invoke(activePost, "love")
            }
            heartScale.snapTo(0.3f)
            heartAlpha.snapTo(1f)
            heartScale.animateTo(
                targetValue = 1.4f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
            heartAlpha.animateTo(0f, animationSpec = tween(300))
            showHeartBurst = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .border(BorderStroke(0.5.dp, AppColors.border))
            .testTag("instagram_video_card_$activePostId")
    ) {
        // ==========================================
        // 1. INSTAGRAM HEADER
        // ==========================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                // Avatar with authentic Story Ring
                Box(
                    modifier = Modifier.scrollSafeClickable(showIndication = false) {
                        if (userHasStory && onStoryClick != null) {
                            onStoryClick(authorId)
                        } else {
                            onProfileClick(authorId)
                        }
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .then(
                                if (userHasStory) {
                                    Modifier
                                        .clip(CircleShape)
                                        .background(
                                            Brush.sweepGradient(
                                                listOf(
                                                    Color(0xFF1877F2),
                                                    Color(0xFF0284C7),
                                                    Color(0xFF38BDF8),
                                                    Color(0xFF1877F2)
                                                )
                                            )
                                        )
                                        .padding(2.5.dp)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        AsyncImage(
                            model = authorAvatar,
                            contentDescription = authorName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(AppColors.bgInput)
                        )
                    }

                    // Online green badge
                    if (isOnline) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E))
                                .border(2.dp, AppColors.bgCard, CircleShape)
                                .align(Alignment.BottomEnd)
                        )
                    }
                }

                // Author Info
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = authorName,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.scrollSafeClickable(showIndication = false) { onProfileClick(authorId) }
                        )

                        if (isVerified) {
                            VerifiedBadge(size = 18.dp)
                        }

                        Text(
                            text = "•",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textMuted,
                            fontSize = 14.sp
                        )

                        if (isSponsored) {
                            Surface(
                                color = AppColors.bgBlueTint,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AppColors.primaryBlue.copy(alpha = 0.40f))
                            ) {
                                Text(
                                    text = "Sponsored",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        } else {
                            Text(
                                text = activePost.timestamp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Audio track subtitle or sponsored headline
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isSponsored) {
                            Text(
                                text = sponsoredHeadline,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "Original Audio • $authorName",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Top Right Header Buttons
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Follow Button (if not me) - Only button kept on top
                if (currentUser != null && currentUser.id != authorId) {
                    Button(
                        onClick = {
                            if (isGuest) {
                                onRequestAuth?.invoke()
                                return@Button
                            }
                            localFollowing = !localFollowing
                            onFollow?.invoke(authorId)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (localFollowing) AppColors.bgChip else AppColors.primaryBlue,
                            contentColor = if (localFollowing) AppColors.textPrimary else Color.White
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = if (localFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                            contentDescription = null,
                            tint = if (localFollowing) AppColors.textPrimary else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (localFollowing) "Following" else "Follow",
                            color = if (localFollowing) AppColors.textPrimary else Color.White,
                            fontFamily = InterFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // PostMenu (3-dots options)
                PostMenu(
                    item = activePost,
                    currentUser = currentUser,
                    onShare = {
                        if (isGuest) {
                            onRequestAuth?.invoke()
                            return@PostMenu
                        }
                        onShareClick?.invoke(activePost) ?: run { showShareSheet = true }
                    },
                    onDeleteSuccess = { onDelete?.invoke(it) },
                    onEditSuccess = { onEdit?.invoke(it.id, it.content) }
                )
            }
        }

        // ==========================================
        // 2. VIDEO MEDIA CONTAINER (4:5 Aspect Ratio)
        // ==========================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(400.dp)
                .background(Color.Black)
                .scrollSafeTapGestures(
                    activePostId,
                    isGloballyPlaying,
                    enabled = isGloballyPlaying,
                    onTap = {
                        ActiveVideoPlaybackManager.stopPlayback(activePostId)
                        showPlayRipple = true
                        coroutineScope.launch {
                            delay(700)
                            showPlayRipple = false
                        }
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            // 1. Video Poster Image (image-only; 0 KB video downloaded until tapped)
            if (posterUrl.isNotBlank()) {
                val posterReq = remember(posterUrl) {
                    com.unera.social.data.FeatheredMediaCache.buildFeedRequest(context, posterUrl, posterUrl)
                }
                AsyncImage(
                    model = posterReq,
                    contentDescription = "Video preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 2. High-performance Media3 PlayerView (created ONLY after user taps Play)
            if (activeStreamingUrl.isNotBlank() && exoPlayer != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            this.player = exoPlayer
                        }
                    },
                    update = { playerView ->
                        playerView.player = exoPlayer
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (isPlaying && isVideoReady) 1f else 0f)
                )
            }

            // 3. Central Buffering Spinner while preparing stream
            if (isPlaying && !isVideoReady) {
                CircularProgressIndicator(
                    color = Color(0xFF38BDF8),
                    modifier = Modifier.size(36.dp)
                )
            }

            // HD Badge in top-left (interactive toggle between 720p default and 1080p full)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isHdEnabled) Color(0xFF1877F2) else Color.Black.copy(alpha = 0.65f))
                    .border(
                        1.dp,
                        if (isHdEnabled) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.25f),
                        RoundedCornerShape(6.dp)
                    )
                    .scrollSafeClickable(showIndication = false) {
                        isHdEnabled = !isHdEnabled
                        Toast.makeText(
                            context,
                            if (isHdEnabled) "1080p HD Quality Active" else "720p Standard Streaming (Data Saver)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("hd_quality_toggle")
            ) {
                Text(
                    text = if (isHdEnabled) "1080p HD" else "720p",
                    fontFamily = InterFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isHdEnabled) Color.White else Color(0xFF38BDF8)
                )
            }

            // Central Play/Pause Control (only an intentional tap on the Play control starts playback)
            if (showPlayRipple || !isPlaying) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .scrollSafeClickable(
                            onClickLabel = if (isPlaying) "Pause video" else "Play video",
                            showIndication = false
                        ) {
                            if (isGloballyPlaying) {
                                ActiveVideoPlaybackManager.stopPlayback(activePostId)
                            } else {
                                ActiveVideoPlaybackManager.requestPlayback(activePostId)
                            }
                            showPlayRipple = true
                            coroutineScope.launch {
                                delay(700)
                                showPlayRipple = false
                            }
                        }
                        .testTag("reel_play_control_$activePostId"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            // Double-Tap Bursting Heart Animation
            if (showHeartBurst) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = Color(0xFFEF4444),
                    modifier = Modifier
                        .size(80.dp)
                        .scale(heartScale.value)
                        .alpha(heartAlpha.value)
                )
            }

            // Bottom-Left Audio Frosted Pill
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "Original Audio - $authorName",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom-Right Sound Mute/Unmute Toggle
            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }

            // Instagram Scrubber Progress Bar along bottom
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.20f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(if (isPlaying) playbackProgress.coerceAtLeast(0.05f) else 0.15f)
                        .background(Color(0xFF1877F2))
                )
            }
        }

        // ==========================================
        // 3. SPONSORED CTA ACTION BAR (Instagram Ads Style)
        // ==========================================
        if (isSponsored) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1877F2))
                    .clickable {
                        try {
                            if (sponsoredCtaUrl.isNotBlank()) {
                                val url = if (sponsoredCtaUrl.startsWith("http")) sponsoredCtaUrl else "https://$sponsoredCtaUrl"
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        } catch (_: Exception) {}
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = destinationDomain,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.85f),
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        text = sponsoredHeadline,
                        fontFamily = InterFontFamily,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    color = Color.White.copy(alpha = 0.20f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = sponsoredCtaText,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }

        // ==========================================
        // 4. REACTION SUMMARY & DISCUSSION COUNTS ROW
        // ==========================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 3D Non-moving Overlapping Reactions & Count
            FacebookReactionSummaryRow(
                likesCount = localReactionCount,
                reactions = activePost.reactions,
                onOpenReactions = {
                    if (onOpenReactions != null) {
                        onOpenReactions(activePost)
                    } else {
                        showReactionsSheet = true
                    }
                },
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = InterFontFamily,
                abbreviateLabel = true,
                modifier = Modifier.weight(1f, fill = false)
            )

            Spacer(modifier = Modifier.width(6.dp))

            // Right side: Discussions and Shares counts
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "${formatCount(localCommentCount)} Discuss..",
                    fontFamily = InterFontFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable {
                        if (onOpenComments != null) onOpenComments(activePost)
                        else showDiscussModal = true
                    }
                )
                if (localShareCount > 0) {
                    Text(
                        text = "•",
                        fontFamily = InterFontFamily,
                        fontSize = 19.sp,
                        color = AppColors.textSecondary
                    )
                    Text(
                        text = "${formatCount(localShareCount)} Shares",
                        fontFamily = InterFontFamily,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable {
                            if (isGuest) {
                                onRequestAuth?.invoke()
                            } else if (onShareClick != null) onShareClick(activePost)
                            else showShareSheet = true
                        }
                    )
                }
            }
        }

        HorizontalDivider(color = AppColors.border, thickness = 0.5.dp)

        // Animated Reaction Dock
        AnimatedVisibility(visible = showReactionDock) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.bgCardElevated)
                    .border(1.dp, AppColors.borderStrong, RoundedCornerShape(24.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                REACTION_EMOJIS.forEach { (type, emoji) ->
                    Text(
                        text = emoji,
                        fontFamily = InterFontFamily,
                        fontSize = 24.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                if (isGuest) {
                                    onRequestAuth?.invoke()
                                    return@clickable
                                }
                                val nextReaction = if (localReaction == type) null else type
                                val nextCount = if (localReaction == type) maxOf(0, localReactionCount - 1)
                                else if (localReaction == null) localReactionCount + 1
                                else localReactionCount

                                localReaction = nextReaction
                                localReactionCount = nextCount
                                onReact?.invoke(activePost, type)
                                showReactionDock = false
                            }
                            .padding(4.dp)
                    )
                }
            }
        }

        // ==========================================
        // 5. ACTION BUTTONS ROW (React, Discuss, Share, Save)
        // ==========================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. React Button: Tap = like / unlike; Hold = reaction dock
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .scrollSafeTapGestures(
                            activePostId,
                            showReactionDock,
                            isGuest,
                            onLongPress = {
                                if (!isGuest) showReactionDock = true
                            },
                            onTap = {
                                if (isGuest) {
                                    onRequestAuth?.invoke()
                                    return@scrollSafeTapGestures
                                }
                                if (showReactionDock) {
                                    showReactionDock = false
                                } else {
                                    val isCurrentlyLiked = localReaction != null
                                    if (isCurrentlyLiked) {
                                        localReaction = null
                                        localReactionCount = maxOf(0, localReactionCount - 1)
                                        onReact?.invoke(activePost, "unlike")
                                    } else {
                                        localReaction = "like"
                                        localReactionCount++
                                        onReact?.invoke(activePost, "like")
                                    }
                                }
                            }
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag("like_reel_btn_$activePostId")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val emoji = localReaction?.let { getReactionEmoji(it) }
                        if (emoji != null) {
                            Text(text = emoji, fontFamily = InterFontFamily, fontSize = 20.sp)
                        } else {
                            Icon(
                                imageVector = if (localReaction != null) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Like",
                                tint = if (localReaction != null) Color(0xFFF43F5E) else AppColors.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (localReactionCount > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = formatCount(localReactionCount),
                                fontFamily = InterFontFamily,
                                color = if (localReaction != null) Color(0xFFF43F5E) else AppColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // 2. Discuss Button
                DiscussButton(
                    commentCount = localCommentCount,
                    onClick = {
                        if (onOpenComments != null) onOpenComments(activePost)
                        else showDiscussModal = true
                    },
                    testTag = "discuss_reel_btn_$activePostId"
                )

                // 3. Share Button (Facing Northeast: ↗, Send icon rotated -35deg)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .scrollSafeClickable {
                            if (isGuest) {
                                onRequestAuth?.invoke()
                                return@scrollSafeClickable
                            }
                            if (onShareClick != null) onShareClick(activePost)
                            else showShareSheet = true
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag("share_reel_btn_$activePostId"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "Share",
                        tint = AppColors.textPrimary,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer(rotationZ = -35f)
                    )
                    if (localShareCount > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = formatCount(localShareCount),
                            fontFamily = InterFontFamily,
                            color = AppColors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 4. Save / Bookmark Button & Push Button matching web Feeds.tsx:
            // <div className="flex items-center gap-1.5">
            //   <SavePostButton post={p} />
            //   {pushButton && <div className="ml-1">{pushButton}</div>}
            // </div>
            val videoAuthorId = activePost.userId.takeIf { it != 0L } ?: activePost.author.id
            val isVideoOwner = currentUser != null && currentUser.id != 0L && (currentUser.id == videoAuthorId || currentUser.id == activePost.author.id)
            val isVideoAdmin = currentUser != null && currentUser.role.equals("admin", ignoreCase = true)
            val showVideoPushButton = (isVideoOwner || isVideoAdmin) && onPush != null && !activePost.isPushed

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SavePostButton(
                    isSaved = isSaved,
                    onToggle = {
                        if (isGuest) {
                            onRequestAuth?.invoke()
                            return@SavePostButton
                        }
                        isSaved = !isSaved
                        if (onSavePost != null) {
                            onSavePost(activePostId)
                        } else {
                            Toast.makeText(
                                context,
                                if (isSaved) "Saved to Saved Posts" else "Removed from Saved Posts",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    isVideo = true,
                    size = 22.dp,
                    testTag = "save_reel_btn_$activePostId"
                )

                if (showVideoPushButton) {
                    PushButton(
                        onClick = { onPush?.invoke(activePost) },
                        testTag = "push_video_btn_$activePostId"
                    )
                }
            }
        }

        // ==========================================
        // 6. CAPTION, HASHTAGS & OUTSIDE ADD DISCUSSION
        // ==========================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Formatted Caption with clickable hashtags
            if (activePost.content.isNotBlank()) {
                val fullText = activePost.content
                val displayedText = if (isCaptionExpanded || fullText.length <= 110) fullText else "${fullText.take(110)}..."

                val isLightMode = AppColors.isLight
                val primaryTextColor = AppColors.textPrimary
                val bodyTextColor = AppColors.textBody
                val tagColor = if (isLightMode) AppColors.primaryBlue else Color(0xFF38BDF8)
                val mentionColor = if (isLightMode) AppColors.primaryBlue else Color(0xFF60A5FA)

                val annotatedString = remember(displayedText, authorName, isLightMode) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = primaryTextColor)) {
                            append("$authorName ")
                        }
                        val words = displayedText.split(" ")
                        words.forEachIndexed { idx, word ->
                            when {
                                word.startsWith("#") && word.length > 1 -> {
                                    pushStringAnnotation(tag = "TAG", annotation = word)
                                    withStyle(SpanStyle(fontFamily = InterFontFamily, color = tagColor, fontWeight = FontWeight.SemiBold)) {
                                        append(word)
                                    }
                                    pop()
                                }
                                word.startsWith("@") && word.length > 1 -> {
                                    pushStringAnnotation(tag = "MENTION", annotation = word)
                                    withStyle(SpanStyle(fontFamily = InterFontFamily, color = mentionColor, fontWeight = FontWeight.Medium)) {
                                        append(word)
                                    }
                                    pop()
                                }
                                else -> {
                                    withStyle(SpanStyle(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = bodyTextColor)) {
                                        append(word)
                                    }
                                }
                            }
                            if (idx < words.size - 1) append(" ")
                        }
                    }
                }

                var captionLayoutResult by remember(annotatedString) {
                    mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)
                }
                Text(
                    text = annotatedString,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    ),
                    onTextLayout = { captionLayoutResult = it },
                    modifier = Modifier.scrollSafeTapGestures(
                        annotatedString,
                        onTap = { pos ->
                            val offset = captionLayoutResult?.getOffsetForPosition(pos) ?: return@scrollSafeTapGestures
                            annotatedString.getStringAnnotations(tag = "TAG", start = offset, end = offset)
                                .firstOrNull()?.let { annotation ->
                                    onHashtagClick?.invoke(annotation.item)
                                }
                        }
                    )
                )

                if (fullText.length > 110) {
                    Text(
                        text = if (isCaptionExpanded) "less" else "more",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textSecondary,
                        modifier = Modifier.scrollSafeClickable(showIndication = false) { isCaptionExpanded = !isCaptionExpanded }
                    )
                }
            }

            // "View all X discussions" clickable link
            if (localCommentCount > 0) {
                Text(
                    text = "View all $localCommentCount ${if (localCommentCount == 1) "discussion" else "discussions"}",
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    color = AppColors.textSecondary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.scrollSafeClickable(showIndication = false) {
                        if (onOpenComments != null) onOpenComments(activePost)
                        else showDiscussModal = true
                    }
                )
            }

            // Outside "Add a discussion…" input field with current user avatar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.bgInput)
                    .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))
                    .scrollSafeClickable {
                        if (isGuest) {
                            onRequestAuth?.invoke()
                        } else if (onOpenComments != null) onOpenComments(activePost)
                        else showDiscussModal = true
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val myAvatar = currentUser?.profileImageUrl?.ifBlank { null }
                    ?: "https://ui-avatars.com/api/?name=${encodeName(currentUser?.name ?: "You")}&background=1877F2&color=fff&bold=true"

                AsyncImage(
                    model = myAvatar,
                    contentDescription = "My avatar",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                )

                Text(
                    text = "Add a discussion…",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = AppColors.textMuted,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f)
                )

                Icon(
                    imageVector = Icons.Default.ChatBubbleOutline,
                    contentDescription = null,
                    tint = AppColors.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }

    // ==========================================
    // 7. VIDEO DISCUSSION MODAL
    // ==========================================
    if (showDiscussModal) {
        VideoDiscussionModal(
            post = activePost,
            comments = commentsList,
            currentUser = currentUser,
            isGuest = isGuest,
            onRequestAuth = onRequestAuth,
            onClose = { showDiscussModal = false },
            onAddComment = { text ->
                if (isGuest || currentUser == null || currentUser.id <= 0L) {
                    showDiscussModal = false
                    onRequestAuth?.invoke()
                } else {
                    val newComment = Comment(
                        id = System.currentTimeMillis(),
                        author = currentUser,
                        text = text,
                        timestamp = "Just now",
                        likesCount = 0
                    )
                    commentsList = listOf(newComment) + commentsList
                    localCommentCount++
                    onCommentAdded?.invoke()
                }
            },
            onDeleteComment = { commentId ->
                if (!isGuest && currentUser != null && currentUser.id > 0L) {
                    commentsList = commentsList.filter { it.id != commentId }
                    localCommentCount = maxOf(0, localCommentCount - 1)
                }
            }
        )
    }

    // ==========================================
    // 8. REACTIONS SHEET DIALOG
    // ==========================================
    if (showReactionsSheet) {
        ReactionsSheetDialog(
            post = activePost,
            allUsers = users,
            onDismiss = { showReactionsSheet = false },
            onUserClick = { user -> onProfileClick(user.id) }
        )
    }

    // ==========================================
    // 9. SHARE BOTTOM SHEET DIALOG
    // ==========================================
    if (showShareSheet) {
        ShareBottomSheetDialog(
            post = activePost,
            onDismiss = { showShareSheet = false },
            onShareToFeed = {
                localShareCount++
                onShare?.invoke(activePostId, localShareCount)
                Toast.makeText(context, "Shared to Feed", Toast.LENGTH_SHORT).show()
                showShareSheet = false
            },
            onShareToGroup = {
                localShareCount++
                onShare?.invoke(activePostId, localShareCount)
                Toast.makeText(context, "Shared to Group", Toast.LENGTH_SHORT).show()
                showShareSheet = false
            },
            onSendMessage = {
                Toast.makeText(context, "Opening Direct Messages", Toast.LENGTH_SHORT).show()
                showShareSheet = false
            },
            onCopyLink = {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("Post Link", "https://featheredsocial.site/post/$activePostId")
                clipboard.setPrimaryClip(clip)
                Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                showShareSheet = false
            }
        )
    }
}

/**
 * Backward compatibility overload for VideoItem in ReelsScreen
 */
@Composable
fun InstagramVideoCard(
    videoItem: VideoItem,
    currentUser: User?,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onSave: () -> Unit,
    onUserClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val post = remember(videoItem) {
        Post(
            id = videoItem.id.removePrefix("post_").toLongOrNull() ?: System.currentTimeMillis(),
            author = videoItem.author,
            content = videoItem.caption,
            mediaUrl = videoItem.videoUrl,
            postType = "video",
            likesCount = videoItem.likesCount,
            commentsCount = videoItem.commentsCount,
            sharesCount = videoItem.sharesCount,
            isLiked = videoItem.isLiked,
            isSaved = videoItem.isSaved,
            timestamp = videoItem.timestamp
        )
    }

    InstagramVideoCard(
        post = post,
        currentUser = currentUser,
        onProfileClick = { onUserClick() },
        onOpenComments = { onComment() },
        onReact = { _, _ -> onLike() },
        onSavePost = { onSave() },
        modifier = modifier
    )
}

/**
 * Full Video Discussion Modal Dialog matching web
 */
@Composable
fun VideoDiscussionModal(
    post: Post,
    comments: List<Comment>,
    currentUser: User?,
    isGuest: Boolean = false,
    onRequestAuth: (() -> Unit)? = null,
    onClose: () -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (Long) -> Unit
) {
    val effectiveIsGuest = isGuest || currentUser == null || currentUser.id <= 0L || currentUser.role.equals("guest", ignoreCase = true)
    val coroutineScope = rememberCoroutineScope()
    var commentText by remember { mutableStateOf("") }
    var replyingToUser by remember { mutableStateOf<String?>(null) }
    var selectedCommentForActions by remember { mutableStateOf<Comment?>(null) }
    var hiddenCommentIds by remember { mutableStateOf(setOf<Long>()) }
    var isActionLoading by remember { mutableStateOf(false) }
    var actionLoaderJob by remember { mutableStateOf<Job?>(null) }
    val commentInputFocusRequester = remember { FocusRequester() }
    DisposableEffect(Unit) {
        onDispose { actionLoaderJob?.cancel() }
    }
    fun runWithCommentActionLoader(action: () -> Unit) {
        actionLoaderJob?.cancel()
        actionLoaderJob = coroutineScope.launch {
            isActionLoading = true
            try {
                delay(200)
                action()
            } finally {
                isActionLoading = false
            }
        }
    }
    val quickEmojis = listOf("❤️", "🙌", "🔥", "👏", "😍", "😂", "😮", "💯")

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.70f))
                .clickable { onClose() },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .widthIn(max = 560.dp)
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = AppColors.bgCard,
                border = BorderStroke(1.dp, AppColors.border)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(AppColors.headerBg)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = null,
                                tint = if (AppColors.isLight) Color.White else Color(0xFF38BDF8),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Video Discussion",
                                fontFamily = InterFontFamily,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.headerText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                color = AppColors.headerIconBg,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "${comments.size}",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.headerText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = AppColors.headerDivider)

                    // Comments List
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (comments.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChatBubbleOutline,
                                            contentDescription = null,
                                            tint = AppColors.textMuted,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "No comments yet",
                                            fontFamily = InterFontFamily,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AppColors.textPrimary
                                        )
                                        Text(
                                            text = "Be the first to start the discussion on this video!",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 12.sp,
                                            color = AppColors.textMuted
                                        )
                                    }
                                }
                            }
                        } else {
                            items(comments, key = { it.id }) { comment ->
                                var commentLiked by remember { mutableStateOf(comment.isLiked) }
                                var commentLikesCount by remember { mutableIntStateOf(comment.likesCount) }
                                val isHidden = comment.isHidden || hiddenCommentIds.contains(comment.id)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (isHidden) Modifier.alpha(0.6f) else Modifier),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AsyncImage(
                                        model = comment.author.profileImageUrl.ifBlank {
                                            "https://ui-avatars.com/api/?name=${comment.author.name}&background=1877F2&color=fff"
                                        },
                                        contentDescription = comment.author.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, AppColors.border, CircleShape)
                                    )

                                    Column(modifier = Modifier.weight(1f)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(commentBubbleBackgroundColor())
                                                .clickable {
                                                    runWithCommentActionLoader {
                                                        selectedCommentForActions = comment.copy(isHidden = isHidden)
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Column {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    ) {
                                                        Text(
                                                            text = comment.author.name,
                                                            fontFamily = InterFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 13.5.sp,
                                                            color = AppColors.textPrimary
                                                        )
                                                        Text(
                                                            text = comment.timestamp,
                                                            fontFamily = InterFontFamily,
                                                            fontWeight = FontWeight.Normal,
                                                            fontSize = 11.5.sp,
                                                            color = AppColors.textMuted
                                                        )
                                                        if (isHidden) {
                                                            Surface(
                                                                color = Color(0xFFF59E0B).copy(alpha = 0.2f),
                                                                shape = RoundedCornerShape(4.dp)
                                                            ) {
                                                                Text(
                                                                    text = "Hidden",
                                                                    fontFamily = InterFontFamily,
                                                                    fontSize = 10.sp,
                                                                    color = if (AppColors.isLight) Color(0xFFB45309) else Color(0xFFFBBF24),
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                                )
                                                            }
                                                        }
                                                    }

                                                    IconButton(
                                                        onClick = {
                                                            runWithCommentActionLoader {
                                                                selectedCommentForActions = comment.copy(isHidden = isHidden)
                                                            }
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.MoreHoriz,
                                                            contentDescription = "Options",
                                                            tint = AppColors.textSecondary,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }

                                                Spacer(modifier = Modifier.height(2.dp))

                                                SocialRichText(
                                                    text = comment.text,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal,
                                                    fontSize = 13.5.sp,
                                                    color = AppColors.textBody,
                                                    accentColor = AppColors.primaryBlue,
                                                    lineHeight = 18.sp
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(4.dp))

                                        // Sub-action buttons (only Like and Reply)
                                        Row(
                                            modifier = Modifier.padding(start = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.clickable {
                                                    if (effectiveIsGuest) {
                                                        onClose()
                                                        onRequestAuth?.invoke()
                                                    } else {
                                                        commentLiked = !commentLiked
                                                        if (commentLiked) commentLikesCount++ else commentLikesCount = maxOf(0, commentLikesCount - 1)
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (commentLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                                    contentDescription = "Like comment",
                                                    tint = if (commentLiked) Color(0xFFEF4444) else AppColors.textSecondary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = if (commentLikesCount > 0) "$commentLikesCount" else "Like",
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 14.sp,
                                                    color = if (commentLiked) Color(0xFFEF4444) else AppColors.textSecondary
                                                )
                                            }

                                            Text(
                                                text = "Reply",
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 14.sp,
                                                color = AppColors.textSecondary,
                                                modifier = Modifier.clickable {
                                                    if (effectiveIsGuest) {
                                                        onClose()
                                                        onRequestAuth?.invoke()
                                                    } else {
                                                        runWithCommentActionLoader {
                                                            replyingToUser = comment.author.name
                                                            commentText = "@${comment.author.name} "
                                                            runCatching { commentInputFocusRequester.requestFocus() }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = AppColors.border)

                    if (effectiveIsGuest) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCard)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Log in to join the discussion",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Button(
                                onClick = {
                                    onClose()
                                    onRequestAuth?.invoke()
                                },
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.primaryBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                modifier = Modifier.height(38.dp)
                            ) {
                                Text(
                                    text = "Log in",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                    // Quick Emoji Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgCardElevated)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        quickEmojis.forEach { emoji ->
                            Text(
                                text = emoji,
                                fontFamily = InterFontFamily,
                                fontSize = 20.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { commentText += emoji }
                                    .padding(4.dp)
                            )
                        }
                    }

                    // Replying Banner
                    if (replyingToUser != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCard)
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Replying to @$replyingToUser",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 12.sp,
                                color = AppColors.textSecondary
                            )
                            IconButton(
                                onClick = {
                                    replyingToUser = null
                                    commentText = ""
                                },
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cancel reply",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = AppColors.border)

                    // Comment Submission Form
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgCard)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val myAvatar = currentUser?.profileImageUrl?.ifBlank { null }
                            ?: "https://ui-avatars.com/api/?name=${encodeName(currentUser?.name ?: "You")}&background=1877F2&color=fff&bold=true"

                        AsyncImage(
                            model = myAvatar,
                            contentDescription = "My avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                        )

                        OutlinedTextField(
                            value = commentText,
                            onValueChange = { commentText = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 13.5.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "Share your thoughts on this video…",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textMuted,
                                    fontSize = 13.5.sp
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(commentInputFocusRequester),
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgInput,
                                unfocusedContainerColor = AppColors.bgInput,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            singleLine = true
                        )

                        Button(
                            onClick = {
                                val text = commentText.trim()
                                if (text.isNotBlank()) {
                                    onAddComment(text)
                                    commentText = ""
                                    replyingToUser = null
                                }
                            },
                            enabled = commentText.isNotBlank(),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.primaryBlue,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text(
                                text = "Post",
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    }
                }
            }

            CommentActionLoaderOverlay(visible = isActionLoading)
        }

        selectedCommentForActions?.let { c ->
            CommentActionModal(
                isOpen = true,
                onClose = { selectedCommentForActions = null },
                comment = c,
                currentUserId = currentUser?.id ?: 0L,
                isAdmin = !effectiveIsGuest && (currentUser?.role in listOf("admin", "moderator") || currentUser?.id == 1L),
                onToggleHide = if (effectiveIsGuest) null else { commentId ->
                    hiddenCommentIds = if (hiddenCommentIds.contains(commentId)) {
                        hiddenCommentIds - commentId
                    } else {
                        hiddenCommentIds + commentId
                    }
                    selectedCommentForActions = null
                },
                onDelete = if (effectiveIsGuest) null else { commentId ->
                    onDeleteComment(commentId)
                    selectedCommentForActions = null
                },
                onReply = if (effectiveIsGuest) null else { comment ->
                    replyingToUser = comment.author.name
                    commentText = "@${comment.author.name} "
                    runCatching { commentInputFocusRequester.requestFocus() }
                }
            )
        }
    }
}

private fun encodeName(name: String): String {
    return name.replace(" ", "+")
}
