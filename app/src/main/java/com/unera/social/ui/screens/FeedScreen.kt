package com.unera.social.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.unera.social.data.MockData
import com.unera.social.data.MarketplaceApiService
import com.unera.social.data.PostsApiService
import com.unera.social.data.CommentsCache
import com.unera.social.data.EventsApiService
import com.unera.social.data.SmartNavigationCache
import com.unera.social.model.*
import com.unera.social.ui.components.*
import com.unera.social.ui.navigation.DestinationType
import com.unera.social.ui.navigation.LocalSmartNavigationController
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import com.unera.social.ui.theme.InterTypography
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Centered circular play button using the exact styling from the Song Card:
 * Same 58dp circular shape, #1877F2 background at 92% opacity, centered white PlayArrow triangle (34dp).
 */
@Composable
fun SongCardPlayButton(
    modifier: Modifier = Modifier,
    contentDescription: String = "Play"
) {
    Box(
        modifier = modifier
            .size(58.dp)
            .clip(CircleShape)
            .background(Color(0xFF1877F2).copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(34.dp)
        )
    }
}

/**
 * Professional Video Thumbnail Card for FeedScreen:
 * Displays video poster thumbnail directly below caption, occupies available width,
 * preserves aspect ratio (portrait & landscape), and overlays the exact centered Song Card play button.
 * Tapping opens VideoReel.
 */
@Composable
fun FeedVideoPostThumbnail(
    post: Post,
    onClick: () -> Unit,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Strict 0 KB video guarantee: ONLY load an actual image poster, NEVER decode or fetch video bytes in feed!
    val imagePosterUrl = remember(post.id, post.mediaUrl, post.mediaMeta, post.mediaUrls) {
        post.getImageOnlyPosterUrl()
    }

    val meta = post.mediaMeta.firstOrNull()
    val metaRatio: Float? = remember(meta?.width, meta?.height) {
        if (meta?.width != null && meta?.height != null && meta.width > 0 && meta.height > 0) {
            (meta.width.toFloat() / meta.height.toFloat()).coerceIn(0.56f, 2.2f)
        } else null
    }

    var dynamicRatio by remember(post.id) { mutableStateOf(metaRatio) }
    val effectiveRatio = dynamicRatio ?: metaRatio

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (effectiveRatio != null) {
                    Modifier.aspectRatio(effectiveRatio, matchHeightConstraintsFirst = false)
                } else {
                    Modifier.heightIn(min = 220.dp, max = 520.dp)
                }
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E172A), Color(0xFF060B14))
                )
            )
            .clipToBounds()
            .testTag("video_post_thumbnail_${post.id}"),
        contentAlignment = Alignment.Center
    ) {
        if (mediaTier != com.unera.social.data.FeedMediaTier.NONE && imagePosterUrl.isNotBlank()) {
            val thumbPosterUrl = remember(post.id, post.mediaMeta) {
                val m = post.mediaMeta.firstOrNull()
                listOfNotNull(m?.thumb, m?.thumbnailUrl)
                    .firstOrNull { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) }
            }
            val hasDistinct = remember(imagePosterUrl, thumbPosterUrl) {
                com.unera.social.data.FeatheredMediaCache.hasDistinctThumb(imagePosterUrl, thumbPosterUrl)
            }
            val imageRequest = remember(imagePosterUrl, thumbPosterUrl, mediaTier, hasDistinct) {
                if (mediaTier == com.unera.social.data.FeedMediaTier.THUMB_ONLY && hasDistinct && !thumbPosterUrl.isNullOrBlank()) {
                    com.unera.social.data.FeatheredMediaCache.buildThumbRequest(context, thumbPosterUrl)
                } else {
                    com.unera.social.data.FeatheredMediaCache.buildFeedRequest(
                        context = context,
                        feedUrl = imagePosterUrl,
                        thumbUrl = if (hasDistinct) thumbPosterUrl else null
                    )
                }
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = post.content.ifBlank { "Video thumbnail" },
                contentScale = ContentScale.Crop,
                onSuccess = { successState ->
                    val drawable = successState.result.drawable
                    val dw = drawable.intrinsicWidth
                    val dh = drawable.intrinsicHeight
                    if (dw > 0 && dh > 0 && dynamicRatio == null) {
                        dynamicRatio = (dw.toFloat() / dh.toFloat()).coerceIn(0.56f, 2.2f)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Only an intentional tap on the Play control opens the full-screen video player
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(76.dp)
                .clip(CircleShape)
                .scrollSafeClickable(
                    onClickLabel = "Play video",
                    showIndication = false,
                    onClick = onClick
                )
                .testTag("video_post_play_btn_${post.id}"),
            contentAlignment = Alignment.Center
        ) {
            SongCardPlayButton(
                contentDescription = "Play Video"
            )
        }
    }
}

internal fun formatCount(count: Int): String {
    if (count <= 0) return "0"
    if (count >= 1_000_000) {
        val formatted = "%.1f".format(Locale.US, count / 1_000_000.0)
        return if (formatted.endsWith(".0")) "${formatted.substringBefore(".0")}M" else "${formatted}M"
    }
    if (count >= 1_000) {
        val formatted = "%.1f".format(Locale.US, count / 1_000.0)
        return if (formatted.endsWith(".0")) "${formatted.substringBefore(".0")}k" else "${formatted}k"
    }
    return count.toString()
}

@Composable
fun InlinePostVideoPlayer(
    videoUrl: String,
    posterUrl: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var hasUserClickedPlay by remember(videoUrl) { mutableStateOf(false) }

    // 0 KB video guarantee: NEVER allocate or prepare ExoPlayer until user clicks Play.
    // Once played, FeatheredMediaCache caches bytes permanently on disk for 0 KB replays.
    val exoPlayer = remember(videoUrl, hasUserClickedPlay) {
        try {
            if (hasUserClickedPlay && videoUrl.isNotBlank()) {
                com.unera.social.data.FeatheredMediaCache.buildCachedExoPlayer(context).apply {
                    repeatMode = Player.REPEAT_MODE_ALL
                    val mediaItem = MediaItem.fromUri(videoUrl)
                    setMediaItem(mediaItem)
                    prepare()
                    playWhenReady = true
                }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            try {
                exoPlayer?.release()
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(isPlaying, exoPlayer) {
        exoPlayer?.playWhenReady = isPlaying
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp, max = 460.dp)
            .background(Color.Black)
            .scrollSafeClickable(
                enabled = isPlaying,
                onClickLabel = "Pause video",
                showIndication = false
            ) {
                isPlaying = false
            },
        contentAlignment = Alignment.Center
    ) {
        val safePoster = posterUrl?.takeIf { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) }
        if (!safePoster.isNullOrBlank()) {
            val posterRequest = remember(safePoster) {
                com.unera.social.data.FeatheredMediaCache.buildFeedRequest(context, safePoster, safePoster)
            }
            AsyncImage(
                model = posterRequest,
                contentDescription = "Video Poster",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isPlaying && exoPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        this.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!isPlaying) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .scrollSafeClickable(
                        onClickLabel = "Play video",
                        showIndication = false
                    ) {
                        if (!hasUserClickedPlay) {
                            hasUserClickedPlay = true
                        }
                        isPlaying = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play Video",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }
    }
}


@Composable
fun FeedScreen(
    currentUser: User,
    stories: List<Story>,
    posts: List<Post>,
    ads: List<SponsoredFeedAd> = emptyList(),
    products: List<Product> = emptyList(),
    adCampaigns: List<AdCampaign> = emptyList(),
    onViewProduct: ((Long) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequestAuth: () -> Unit = {},
    onOpenCreatePost: () -> Unit,
    onPhotoClick: () -> Unit = onOpenCreatePost,
    onVideoClick: () -> Unit = onOpenCreatePost,
    onCreateEventClick: () -> Unit = onOpenCreatePost,
    onStoryClick: (Story) -> Unit,
    onLikePost: (Long) -> Unit,
    onCommentPost: (Post) -> Unit,
    onAddComment: ((Long, String) -> Unit)? = null,
    onAddReply: ((Long, Long, String) -> Unit)? = null,
    onLikeComment: ((Long, Long) -> Unit)? = null,
    onDeleteComment: ((Long, Long) -> Unit)? = null,
    onToggleHideComment: ((Long, Long, Boolean) -> Unit)? = null,
    onSavePost: (Long) -> Unit,
    onUserClick: (User) -> Unit,
    onAddStoryClick: () -> Unit = onOpenCreatePost,
    allUsers: List<User> = emptyList(),
    peopleYouMayKnow: List<User> = emptyList(),
    onFollowFromPymk: ((Long) -> Unit)? = null,
    onFollowUser: ((Long) -> Unit)? = null,
    onDismissPymk: ((Long) -> Unit)? = null,
    pymkLoading: Boolean = false,
    groups: List<Group> = emptyList(),
    groupSuggestions: List<Group> = emptyList(),
    isFeedLoading: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    onReactPost: ((Long, String) -> Unit)? = null,
    onSharePost: ((Long) -> Unit)? = null,
    onOpenProduct: ((Product) -> Unit)? = null,
    onOpenMarketplace: (() -> Unit)? = null,
    onOpenEvent: ((Event) -> Unit)? = null,
    onOpenGroup: ((Long) -> Unit)? = null,
    onJoinGroup: ((Long) -> Unit)? = null,
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    onPlayMusic: ((Song) -> Unit)? = null,
    onOpenVideos: ((Post?) -> Unit)? = null,
    onDeletePost: ((Long) -> Unit)? = null,
    onEditPost: ((Long, String) -> Unit)? = null,
    onHidePost: ((Long) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    pushedPosts: Map<Long, Boolean> = emptyMap(),
    uploadState: PostUploadState? = null,
    onDismissUpload: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var galleryState by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var activePostForGallery by remember { mutableStateOf<Post?>(null) }
    var reactionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var shareSheetPost by remember { mutableStateOf<Post?>(null) }
    var discussionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var followStates by remember { mutableStateOf(mapOf<Long, Boolean>()) }
    var groupJoinedStates by remember { mutableStateOf(mapOf<Long, Boolean>()) }

    // Professionally filter out groups user has already joined (or owns) so they never appear in Groups You May Join
    val unjoinedGroups = remember(groups, groupSuggestions, groupJoinedStates, currentUser.id) {
        val joinedIds = buildSet {
            groups.forEach { g ->
                val isJoinedLocal = groupJoinedStates[g.id] == true
                val isJoinedByModel = g.isMember ||
                    (currentUser.id > 0L && (g.adminId == currentUser.id || g.members.contains(currentUser.id)))
                if (isJoinedLocal || isJoinedByModel) {
                    add(g.id)
                }
            }
            groupJoinedStates.forEach { (gid, joined) ->
                if (joined) add(gid)
            }
        }
        val candidateGroups = if (groupSuggestions.isNotEmpty()) groupSuggestions else groups
        candidateGroups.filter { group ->
            group.id !in joinedIds &&
                !group.isMember &&
                (currentUser.id <= 0L || (group.adminId != currentUser.id && !group.members.contains(currentUser.id)))
        }.distinctBy { it.id }
    }

    val listState = rememberRestoredLazyListState(key = "FEED")
    val feedContext = LocalContext.current
    val navController = LocalSmartNavigationController.current

    // Rank MarketPoint products for you once so both logged-in and guest users meet relevant items while scrolling
    val rankedMarketProducts = remember(products, currentUser.id, currentUser.location) {
        if (products.isEmpty()) emptyList()
        else {
            val viewerCountry = MarketplaceApiService.detectCountryFromText(currentUser.location)
            val ranked = MarketplaceApiService.rankForYou(products, viewerCountry)
            val others = ranked.filter { it.seller.id != currentUser.id }
            if (others.isNotEmpty()) {
                (others + ranked.filter { it.seller.id == currentUser.id }).distinctBy { it.id }
            } else {
                ranked
            }
        }
    }

    // Zero-Jolt Smart Feed Buffer:
    // Keeps user's scroll position 100% locked when new mixed posts arrive while scrolled down,
    // while still applying in-place updates (likes, edits, comments, deletions, follow changes) immediately!
    val feedScope = rememberCoroutineScope()
    var stablePosts by remember { mutableStateOf(posts) }
    var pendingFreshPosts by remember { mutableStateOf<List<Post>?>(null) }

    LaunchedEffect(posts) {
        val incoming = posts.distinctBy { "${it.postType}:${it.id}" }
        val current = stablePosts
        if (current.isEmpty() || listState.firstVisibleItemIndex < 3) {
            stablePosts = incoming
            pendingFreshPosts = null
        } else {
            val currentKeys = current.map { "${it.postType}:${it.id}" }.toSet()
            val incomingByKey = incoming.associateBy { "${it.postType}:${it.id}" }
            val currentTopKey = current.firstOrNull()?.let { "${it.postType}:${it.id}" }
            val incomingTopKey = incoming.firstOrNull()?.let { "${it.postType}:${it.id}" }
            val brandNewTopPosts = incoming.takeWhile { "${it.postType}:${it.id}" != currentTopKey }
                .filter { !currentKeys.contains("${it.postType}:${it.id}") }

            val brandNewTopKeys = brandNewTopPosts.map { "${it.postType}:${it.id}" }.toSet()

            // Always sync in-place mutations (likes, comments, edits, deletions) onto currently displayed posts!
            val updatedCurrent = current.mapNotNull { old ->
                val k = "${old.postType}:${old.id}"
                incomingByKey[k] // removes deleted posts & applies latest edits/counts cleanly without scroll jump
            }
            // Append newly paginated older posts at the bottom immediately without disturbing scroll position
            val appendedTail = incoming.filter { post ->
                val k = "${post.postType}:${post.id}"
                !currentKeys.contains(k) && !brandNewTopKeys.contains(k)
            }
            val mergedStable = updatedCurrent + appendedTail
            stablePosts = if (mergedStable.isNotEmpty()) mergedStable else incoming

            // If brand new top posts arrived while scrolled deep, surface the "New posts" pill instead of jerking scroll!
            if (brandNewTopPosts.isNotEmpty() && incomingTopKey != currentTopKey) {
                pendingFreshPosts = incoming
            } else if (pendingFreshPosts != null && incomingTopKey == currentTopKey) {
                pendingFreshPosts = null
            }
        }
    }

    // Deterministically mix live ads from /api/ads/feeds using AdMixer [4, 6, 5, 7, 5, 6, 4, 7] (initialOffset = 2).
    // Never place two ads adjacent and never duplicate a post already returned inline as sponsored by /api/feeds.
    val feedPosts = remember(stablePosts, ads) {
        val inlineSponsoredPostIds = stablePosts
            .filter { it.isSponsored || it.postType == "ad" || it.postType == "sponsored" }
            .map { it.id }
            .toSet()
        val eligibleAds = ads.filter { ad ->
            ad.id > 0L && (ad.postId == null || ad.postId !in inlineSponsoredPostIds)
        }
        val merged = if (eligibleAds.isEmpty()) {
            stablePosts
        } else {
            com.unera.social.ui.components.AdMixer.mixOrganicAndSponsored(
                organic = stablePosts,
                ads = eligibleAds,
                minSpacing = 4,
                maxSpacing = 7,
                initialOffset = 2,
                adKeySelector = { it.id }
            ).map { mixed ->
                when (mixed) {
                    is com.unera.social.ui.components.AdMixer.MixedItem.Organic -> mixed.item
                    is com.unera.social.ui.components.AdMixer.MixedItem.Sponsored -> {
                        val ad = mixed.ad
                        val adPostId = ad.postId ?: (-100000L - ad.id)
                        val resolvedMediaUrls = when {
                            ad.mediaUrls.isNotEmpty() -> ad.mediaUrls
                            !ad.imageUrl.isNullOrBlank() -> listOf(ad.imageUrl)
                            !ad.videoUrl.isNullOrBlank() -> listOf(ad.videoUrl)
                            else -> emptyList()
                        }
                        val cleanDescription = ad.description.trim().let {
                            if (it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)) "" else it
                        }
                        val resolvedHeadline = ad.headline.ifBlank { ad.title.ifBlank { ad.campaignName } }
                        val resolvedCta = ad.ctaText.ifBlank { "Learn More" }
                        Post(
                            id = adPostId,
                            userId = ad.advertiserId ?: ad.brandId ?: 0L,
                            author = User(
                                id = ad.advertiserId ?: ad.brandId ?: 0L,
                                name = ad.sponsorName.ifBlank { ad.campaignName.ifBlank { "Sponsored" } },
                                username = ad.sponsorName.lowercase().replace(" ", ""),
                                profileImageUrl = ad.sponsorAvatar,
                                isVerified = true
                            ),
                            content = cleanDescription,
                            timestamp = "Ad",
                            mediaUrl = ad.imageUrl ?: ad.videoUrl ?: resolvedMediaUrls.firstOrNull(),
                            mediaUrls = resolvedMediaUrls,
                            mediaTypes = ad.mediaTypes,
                            videoUrl = ad.videoUrl,
                            mediaType = if (ad.isVideo) "video" else "image",
                            isSponsored = true,
                            postType = "ad",
                            sponsoredHeadline = resolvedHeadline,
                            sponsoredCtaText = resolvedCta,
                            sponsoredCtaUrl = ad.ctaUrl,
                            sponsoredMeta = SponsoredMeta(
                                adId = ad.id,
                                advertiserId = ad.advertiserId ?: ad.brandId ?: 0L,
                                campaignName = ad.campaignName.ifBlank { ad.sponsorName.ifBlank { "Sponsored" } },
                                headline = resolvedHeadline,
                                ctaText = resolvedCta,
                                ctaUrl = ad.ctaUrl,
                                contactType = ad.contactType,
                                phoneNumber = ad.phoneNumber.orEmpty(),
                                emailAddress = ad.emailAddress.orEmpty()
                            ),
                            location = ad.location.takeIf { it.isNotBlank() && !it.equals("Global", ignoreCase = true) },
                            likesCount = 0,
                            commentsCount = 0,
                            sharesCount = 0
                        )
                    }
                }
            }
        }
        merged.distinctBy { "${it.postType}:${it.id}" }
    }

    // Stable item-key -> index map (zero layout shift on mutations)
    val postIndexByKey = remember(feedPosts) {
        buildMap(feedPosts.size) {
            feedPosts.forEachIndexed { idx, p ->
                put("post_${p.postType}_${p.id}", idx)
            }
        }
    }

    // Compute currently visible post index range inside feedPosts (handles header items cleanly)
    val headerCount = if (uploadState != null) 3 else 2
    val visiblePostRange by remember(listState, feedPosts.size, headerCount, postIndexByKey) {
        derivedStateOf {
            if (feedPosts.isEmpty()) return@derivedStateOf 0 to -1
            val visiblePostIndices = listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val keyStr = info.key as? String ?: return@mapNotNull null
                postIndexByKey[keyStr]
            }
            if (visiblePostIndices.isNotEmpty()) {
                visiblePostIndices.min() to visiblePostIndices.max()
            } else {
                val approxFirst = (listState.firstVisibleItemIndex - headerCount).coerceIn(0, feedPosts.lastIndex)
                approxFirst to (approxFirst + 1).coerceAtMost(feedPosts.lastIndex)
            }
        }
    }

    // Smart Velocity-Aware Distance Prefetcher (strictly 0 KB beyond 4th post!):
    // - Distance 0..2 toward viewport -> immediately prefetch FEED image (ready in RAM before entering screen!)
    // - Distance 3..4 toward viewport -> after 45ms fling settle, prefetch THUMBNAIL only (or single-pass image)
    // - Distance > 4                  -> strictly 0 KB downloaded (not even 1 KB!)
    LaunchedEffect(listState, feedPosts) {
        snapshotFlow { visiblePostRange }
            .collectLatest { (firstVisible, lastVisible) ->
                if (feedPosts.isEmpty() || lastVisible < firstVisible) return@collectLatest
                val windowStart = (firstVisible - 4).coerceAtLeast(0)
                val windowEnd = (lastVisible + 4).coerceAtMost(feedPosts.lastIndex)

                // Priority 1: Visible & 1..2 items toward viewport -> ensure FEED images are ready in RAM now
                for (i in windowStart..windowEnd) {
                    val distance = when {
                        i in firstVisible..lastVisible -> 0
                        i < firstVisible -> firstVisible - i
                        else -> i - lastVisible
                    }
                    if (distance <= 2) {
                        com.unera.social.data.FeatheredMediaCache.prefetchPostForTier(
                            context = feedContext,
                            post = feedPosts[i],
                            tier = com.unera.social.data.FeedMediaTier.FEED
                        )
                    }
                }

                // Brief velocity debounce so fast flings past 15+ posts don't waste data on skipped posts
                kotlinx.coroutines.delay(45L)

                // Priority 2: 3..4 items toward viewport -> warm THUMBNAIL only (starts strictly at 4th post!)
                for (i in windowStart..windowEnd) {
                    val distance = when {
                        i in firstVisible..lastVisible -> 0
                        i < firstVisible -> firstVisible - i
                        else -> i - lastVisible
                    }
                    if (distance in 3..4) {
                        com.unera.social.data.FeatheredMediaCache.prefetchPostForTier(
                            context = feedContext,
                            post = feedPosts[i],
                            tier = com.unera.social.data.FeedMediaTier.THUMB_ONLY
                        )
                    }
                }
            }
    }

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = InterTypography
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides LocalTextStyle.current.copy(
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal
            )
        ) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(AppColors.bgScreen)
                    .testTag("feed_screen_list")
            ) {
            ProvideScrollGestureGuard(listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // 1. Stories Section
            item(key = "stories_section") {
                StoriesSection(
                    currentUser = currentUser,
                    stories = stories,
                    onStoryClick = onStoryClick,
                    onAddStoryClick = {
                        if (isGuest) onRequestAuth() else onAddStoryClick()
                    }
                )
            }

            // 2. Create Post Bar (Web Style)
            item(key = "create_post_card") {
                val feedContext = LocalContext.current
                CreatePostSection(
                    currentUser = currentUser,
                    onClick = {
                        if (isGuest) onRequestAuth() else onOpenCreatePost()
                    },
                    onLiveClick = {
                        android.widget.Toast.makeText(
                            feedContext,
                            "Live video is coming soon!",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                    onPhotoClick = {
                        if (isGuest) onRequestAuth() else onPhotoClick()
                    },
                    onVideoClick = {
                        if (isGuest) onRequestAuth() else onVideoClick()
                    },
                    onEventClick = {
                        if (isGuest) onRequestAuth() else onCreateEventClick()
                    }
                )
                // 8dp gap
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(AppColors.bgScreen)
                )
            }

            // 2b. Post Upload Progress Banner (matching Facebook mobile upload interface)
            if (uploadState != null) {
                item(key = "post_upload_progress_banner") {
                    PostUploadProgressBanner(
                        uploadState = uploadState,
                        onDismiss = onDismissUpload
                    )
                }
            }

            // 3. Posts with Interleaved Widgets (stable type+id keys for zero-jitter scrolling)
            itemsIndexed(
                items = feedPosts,
                key = { _, post -> "post_${post.postType}_${post.id}" },
                contentType = { _, post -> post.postType }
            ) { index, rawPost ->
                val post = remember(rawPost, allUsers) {
                    val uId = if (rawPost.userId > 0L) rawPost.userId else rawPost.author.id
                    val matchedUser = allUsers.find { it.id == uId }
                    val enrichedPost = if (matchedUser != null) {
                        val realName = matchedUser.name.ifBlank { matchedUser.username.removePrefix("@") }
                        val author = rawPost.author.copy(
                            id = matchedUser.id,
                            name = if (realName.isNotBlank() && !realName.startsWith("User")) realName else rawPost.author.name,
                            username = if (matchedUser.username.isNotBlank()) matchedUser.username else rawPost.author.username,
                            profileImageUrl = matchedUser.profileImageUrl.ifBlank { rawPost.author.profileImageUrl },
                            isVerified = matchedUser.isVerified || rawPost.author.isVerified,
                            role = matchedUser.role.ifBlank { rawPost.author.role }
                        )
                        rawPost.copy(author = author, userId = matchedUser.id)
                    } else {
                        rawPost
                    }
                    if (enrichedPost.sharedPost != null) {
                        val sp = enrichedPost.sharedPost
                        val spUid = if (sp.userId > 0L) sp.userId else sp.author.id
                        val matchedSpUser = allUsers.find { it.id == spUid }
                        if (matchedSpUser != null) {
                            val spRealName = matchedSpUser.name.ifBlank { matchedSpUser.username.removePrefix("@") }
                            val spAuthor = sp.author.copy(
                                id = matchedSpUser.id,
                                name = if (spRealName.isNotBlank() && !spRealName.startsWith("User")) spRealName else sp.author.name,
                                username = if (matchedSpUser.username.isNotBlank()) matchedSpUser.username else sp.author.username,
                                profileImageUrl = matchedSpUser.profileImageUrl.ifBlank { sp.author.profileImageUrl },
                                isVerified = matchedSpUser.isVerified || sp.author.isVerified,
                                role = matchedSpUser.role.ifBlank { sp.author.role }
                            )
                            enrichedPost.copy(sharedPost = sp.copy(author = spAuthor, userId = matchedSpUser.id))
                        } else enrichedPost
                    } else enrichedPost
                }
                val isGroupPost = post.groupId != null || post.postType == "group_post"
                val isMarketplace = post.product != null || post.postType == "product" || post.postType == "marketplace"
                val isSharedPost = post.sharedPost != null || post.postType == "shared_post" ||
                        post.postType == "product_share" || post.postType == "event_share" ||
                        post.postType == "song_share" || post.postType == "story_share"

                val itemKey = "post_${post.postType}_${post.id}"
                val isItemVisible by remember(listState, itemKey) {
                    derivedStateOf {
                        listState.layoutInfo.visibleItemsInfo.any { it.key == itemKey }
                    }
                }
                val itemMediaTier by remember(index, visiblePostRange) {
                    derivedStateOf {
                        val (firstVis, lastVis) = visiblePostRange
                        if (lastVis < firstVis) {
                            if (index <= 2) com.unera.social.data.FeedMediaTier.FEED
                            else if (index <= 4) com.unera.social.data.FeedMediaTier.THUMB_ONLY
                            else com.unera.social.data.FeedMediaTier.NONE
                        } else {
                            val distance = when {
                                index in firstVis..lastVis -> 0
                                index < firstVis -> firstVis - index
                                else -> index - lastVis
                            }
                            when {
                                distance <= 2 -> com.unera.social.data.FeedMediaTier.FEED
                                distance <= 4 -> com.unera.social.data.FeedMediaTier.THUMB_ONLY
                                else -> com.unera.social.data.FeedMediaTier.NONE
                            }
                        }
                    }
                }

                // Exact rule matching web Feeds.tsx line 2235:
                // Unified normal post card matching Facebook feed design
                WebPostCard(
                    post = post,
                    currentUser = currentUser,
                    isFollowing = post.author.isFollowing,
                    isVisible = isItemVisible,
                    mediaTier = itemMediaTier,
                    onFollowToggle = {
                        if (isGuest) {
                            onRequestAuth()
                        } else {
                            onFollowUser?.invoke(post.author.id)
                        }
                    },
                    onLike = {
                        if (isGuest) onRequestAuth() else onLikePost(post.id)
                    },
                    onReact = { reaction ->
                        if (isGuest) onRequestAuth()
                        else onReactPost?.invoke(post.id, reaction) ?: onLikePost(post.id)
                    },
                    onComment = {
                        onCommentPost(post)
                    },
                    onShare = {
                        if (isGuest) {
                            onRequestAuth()
                        } else {
                            navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                shareSheetPost = post
                            } ?: run { shareSheetPost = post }
                        }
                    },
                    onSave = {
                        if (isGuest) onRequestAuth() else onSavePost(post.id)
                    },
                    onUserClick = { onUserClick(post.author) },
                    onAuthorClick = { user -> onUserClick(user) },
                    onOpenGallery = { imgs, idx ->
                        imgs.getOrNull(idx)?.let { previewUrl ->
                            SmartNavigationCache.prefetchThumbnail(feedContext, previewUrl, 1080)
                        }
                        navController?.launchInteractiveTransition(DestinationType.POST) {
                            activePostForGallery = post
                            galleryState = Pair(imgs, idx)
                        } ?: run {
                            activePostForGallery = post
                            galleryState = Pair(imgs, idx)
                        }
                    },
                    onOpenReactions = {
                        reactionsSheetPost = post
                    },
                    onOpenProduct = { onOpenProduct?.invoke(it) },
                    onOpenEvent = { onOpenEvent?.invoke(it) },
                    onOpenGroup = { onOpenGroup?.invoke(it) },
                    onPlayMusic = { onPlayMusic?.invoke(it) },
                    onOpenVideo = { postToOpen ->
                        onOpenVideos?.invoke(postToOpen)
                    },
                    onStoryClick = { onStoryClick(it) },
                    onDeletePost = { onDeletePost?.invoke(it) },
                    onEditPost = { id, text -> onEditPost?.invoke(id, text) },
                    onHidePost = { onHidePost?.invoke(it) },
                    onReportPost = { id, reason -> onReportPost?.invoke(id, reason) },
                    onPushMore = onPushMore,
                    pushedPosts = pushedPosts,
                    allUsers = allUsers,
                    onLikeComment = onLikeComment,
                    onRequestAuth = onRequestAuth,
                    onRsvpEvent = onRsvpEvent
                )

                // 8dp gap between posts
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(AppColors.bgScreen)
                )

                // Interleaved Widget 0: MarketPoint for you (Suggested Products) - shown for both guest and logged-in users while scrolling posts
                val marketInsertFirstIndex = if (feedPosts.size <= 1) 0 else 1
                val shouldShowMarketWidget = rankedMarketProducts.isNotEmpty() &&
                    (index == marketInsertFirstIndex || (index >= 12 && index % 12 == 0))
                if (shouldShowMarketWidget) {
                    val marketOffset = if (index <= 1) 0 else (index / 12) * 4
                    val marketplaceContext = LocalMarketplaceContext.current
                    SuggestedProductsWidget(
                        products = rankedMarketProducts,
                        currentUser = currentUser,
                        offset = marketOffset,
                        mediaTier = itemMediaTier,
                        onViewProduct = { prod ->
                            onOpenProduct?.invoke(prod) ?: marketplaceContext.onViewProduct(prod.id)
                        },
                        onSeeAll = {
                            onOpenMarketplace?.invoke() ?: marketplaceContext.onViewProduct(rankedMarketProducts.firstOrNull()?.id ?: 0L)
                        }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(AppColors.bgScreen)
                    )
                }

                // Interleaved Widget 1: People You May Know
                val effectivePymk = if (peopleYouMayKnow.isNotEmpty()) peopleYouMayKnow else allUsers.filter { it.id != currentUser.id }
                val pymkInsertIndex1 = when {
                    stablePosts.size < 6 -> if (stablePosts.isNotEmpty()) (stablePosts.size - 1).coerceAtMost(1) else -1
                    stablePosts.size <= 10 -> stablePosts.size - 1
                    else -> 7
                }
                val pymkInsertIndex2 = if (stablePosts.size >= 22) 21 else -1

                if ((index == pymkInsertIndex1 || index == pymkInsertIndex2) && effectivePymk.isNotEmpty()) {
                    PeopleYouMayKnowSection(
                        currentUser = currentUser,
                        allUsers = effectivePymk,
                        followStates = emptyMap(),
                        mediaTier = itemMediaTier,
                        onFollowToggle = { uid ->
                            if (isGuest) {
                                onRequestAuth()
                            } else {
                                onFollowFromPymk?.invoke(uid)
                            }
                        },
                        onDismiss = { uid ->
                            onDismissPymk?.invoke(uid)
                        },
                        onUserClick = onUserClick
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(AppColors.bgScreen)
                    )
                }

                // Interleaved Widget 2: Groups You May Join after 4th post (only if unjoined)
                if (index == 3 && unjoinedGroups.isNotEmpty()) {
                    GroupsYouMayJoinSection(
                        groups = unjoinedGroups,
                        joinedStates = groupJoinedStates,
                        mediaTier = itemMediaTier,
                        onJoinToggle = { gid ->
                            if (isGuest) {
                                onRequestAuth()
                            } else {
                                groupJoinedStates = groupJoinedStates + (gid to true)
                                onJoinGroup?.invoke(gid)
                            }
                        },
                        onGroupClick = { gid ->
                            onOpenGroup?.invoke(gid)
                        }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(AppColors.bgScreen)
                    )
                }
            }

            // Empty or loading state for feed
            if (posts.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isFeedLoading) {
                            CircularProgressIndicator(
                                color = Color(0xFF1877F2),
                                modifier = Modifier.size(36.dp)
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "No posts available",
                                    color = AppColors.textSecondary,
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium
                                )
                                onRefresh?.let { doRefresh ->
                                    Button(
                                        onClick = doRefresh,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "Refresh Feed",
                                            color = Color.White,
                                            fontSize = 15.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
            }

        // Zero-Jolt Floating "New posts" Pill (appears only when new mixed posts arrive while scrolled down)
        AnimatedVisibility(
            visible = pendingFreshPosts != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Surface(
                onClick = {
                    val freshList = pendingFreshPosts
                    if (freshList != null) {
                        stablePosts = freshList
                        pendingFreshPosts = null
                        feedScope.launch {
                            listState.animateScrollToItem(0)
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF1877F2),
                shadowElevation = 6.dp,
                modifier = Modifier.testTag("feed_new_posts_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Scroll to new posts",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "New posts",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Gallery Viewer Modal
        galleryState?.let { (imgs, idx) ->
            activePostForGallery?.let { currentPost ->
                GalleryViewerDialog(
                    images = imgs,
                    initialIndex = idx,
                    post = currentPost,
                    onDismiss = {
                        galleryState = null
                        activePostForGallery = null
                    },
                    onLike = { onLikePost(currentPost.id) },
                    onReact = { reaction -> onReactPost?.invoke(currentPost.id, reaction) ?: onLikePost(currentPost.id) },
                    onComment = {
                        galleryState = null
                        onCommentPost(currentPost)
                    },
                    onShare = {
                        galleryState = null
                        navController?.launchInteractiveTransition(DestinationType.OTHER) {
                            shareSheetPost = currentPost
                        } ?: run { shareSheetPost = currentPost }
                    },
                    onSave = { onSavePost(currentPost.id) },
                    onReportPost = { postId, reason -> onReportPost?.invoke(postId, reason) }
                )
            }
        }

        // Reactions Sheet Modal
        reactionsSheetPost?.let { currentPost ->
            ReactionsSheetDialog(
                post = currentPost,
                allUsers = allUsers,
                onDismiss = { reactionsSheetPost = null },
                onUserClick = {
                    reactionsSheetPost = null
                    onUserClick(it)
                }
            )
        }

        // Share Sheet Modal
        shareSheetPost?.let { currentPost ->
            ShareBottomSheetDialog(
                post = currentPost,
                onDismiss = { shareSheetPost = null },
                onShareToFeed = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(currentPost.id)
                },
                onShareToGroup = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(currentPost.id)
                },
                onSendMessage = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(currentPost.id)
                },
                onCopyLink = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(currentPost.id)
                }
            )
        }

        // Discussions & Comments Sheet Modal
        discussionsSheetPost?.let { curPost ->
            val livePost = posts.find { it.id == curPost.id } ?: curPost
            DiscussionsSheetDialog(
                post = livePost,
                currentUser = currentUser,
                isFollowing = livePost.author.isFollowing,
                allUsers = allUsers,
                onFollowToggle = {
                    if (isGuest) {
                        discussionsSheetPost = null
                        onRequestAuth()
                    } else {
                        onFollowUser?.invoke(livePost.author.id)
                    }
                },
                onDismiss = { discussionsSheetPost = null },
                onAddComment = { commentText ->
                    if (isGuest) {
                        discussionsSheetPost = null
                        onRequestAuth()
                    } else {
                        onAddComment?.invoke(livePost.id, commentText)
                    }
                },
                onAddReply = { parentId, replyText ->
                    if (isGuest) {
                        discussionsSheetPost = null
                        onRequestAuth()
                    } else {
                        onAddReply?.invoke(livePost.id, parentId, replyText)
                    }
                },
                onLikeComment = { commentId ->
                    if (isGuest) {
                        discussionsSheetPost = null
                        onRequestAuth()
                    } else {
                        onLikeComment?.invoke(livePost.id, commentId)
                    }
                },
                onDeleteComment = { commentId ->
                    onDeleteComment?.invoke(livePost.id, commentId)
                },
                onToggleHideComment = { commentId, isHidden ->
                    onToggleHideComment?.invoke(livePost.id, commentId, isHidden)
                },
                onProfileClick = { author ->
                    discussionsSheetPost = null
                    onUserClick(author)
                },
                onLikePost = {
                    if (isGuest) onRequestAuth() else onLikePost?.invoke(livePost.id)
                },
                onReactPost = { type ->
                    if (isGuest) onRequestAuth() else onReactPost?.invoke(livePost.id, type)
                },
                onSharePost = {
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(livePost.id)
                },
                onSavePost = {
                    if (isGuest) onRequestAuth() else onSavePost?.invoke(livePost.id)
                },
                onOpenGallery = { _, _ ->
                    activePostForGallery = livePost
                },
                onOpenProduct = { onOpenProduct?.invoke(it) },
                onOpenEvent = { onOpenEvent?.invoke(it) },
                onOpenGroup = { onOpenGroup?.invoke(it) },
                onPlayMusic = { onPlayMusic?.invoke(it) },
                isGuest = isGuest,
                onRequestAuth = onRequestAuth
            )
        }

        // Floating bottom progress pill shown when scrolling through timeline
        if (uploadState != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 16.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                PostUploadBottomPill(
                    uploadState = uploadState,
                    onDismiss = onDismissUpload
                )
            }
        }
    }
    }
    }
}

/**
 * Top Create Post Section matching web CreatePost
 */
@Composable
fun CreatePostSection(
    currentUser: User,
    onClick: () -> Unit,
    onLiveClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onVideoClick: () -> Unit,
    onEventClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("create_post_section")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FeatheredAvatar(
                name = currentUser.name,
                username = currentUser.username,
                imageUrl = currentUser.profileImageUrl,
                size = 40.dp,
                borderColor = AppColors.border,
                borderWidth = 1.dp,
                fontSize = 15.sp
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppColors.bgInput)
                    .scrollSafeClickable(onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "What's on your mind?",
                    fontSize = 16.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Green Photo quick icon button (icon only, pushed to right corner)
            IconButton(
                onClick = onPhotoClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("create_post_photo_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = "Photo",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = AppColors.border.copy(alpha = 0.7f), thickness = 1.dp)
        Spacer(modifier = Modifier.height(8.dp))

        // Bottom Action Bar: Live, Photo, Video, Event
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Live Video
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgCardElevated)
                    .scrollSafeClickable(onClick = onLiveClick)
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag("create_post_live_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Default.Videocam, contentDescription = "Live", tint = Color(0xFF1877F2), modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Live", color = AppColors.textBody, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }

            // Photo
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgCardElevated)
                    .scrollSafeClickable(onClick = onPhotoClick)
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag("create_post_photo_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = "Photo", tint = Color(0xFF10B981), modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Photo", color = AppColors.textBody, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }

            // Video
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgCardElevated)
                    .scrollSafeClickable(onClick = onVideoClick)
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag("create_post_video_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Default.CameraAlt, contentDescription = "Video", tint = Color(0xFFF43F5E), modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Video", color = AppColors.textBody, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }

            // Event
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgCardElevated)
                    .scrollSafeClickable(onClick = onEventClick)
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag("create_post_event_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Default.Event, contentDescription = "Event", tint = Color(0xFFF59E0B), modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Event", color = AppColors.textBody, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Stories Row matching web Stories
 */
@Composable
fun StoriesSection(
    currentUser: User,
    stories: List<Story>,
    onStoryClick: (Story) -> Unit,
    onAddStoryClick: () -> Unit
) {
    val storyContext = LocalContext.current
    val storyRowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val groupedStories = remember(stories, currentUser.id) {
        groupStoriesByAuthor(stories, currentUser.id)
    }

    // 6-by-6 Infinite Scroll Pagination:
    // Start with the first 6 grouped story cards, automatically appending +6 as the user scrolls near the end.
    var visibleBatchCount by remember { mutableStateOf(6) }
    val displayedGroups = remember(groupedStories, visibleBatchCount) {
        groupedStories.take(visibleBatchCount.coerceAtLeast(6))
    }

    val storyIndexByKey = remember(displayedGroups) {
        buildMap(displayedGroups.size) {
            displayedGroups.forEachIndexed { idx, grp ->
                put("story_${grp.authorKey}", idx)
            }
        }
    }

    // Track currently visible story group indices in the horizontal tray
    val visibleStoryRange by remember(storyRowState, displayedGroups.size, storyIndexByKey) {
        derivedStateOf {
            if (displayedGroups.isEmpty()) return@derivedStateOf 0 to -1
            val indices = storyRowState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val k = info.key as? String ?: return@mapNotNull null
                storyIndexByKey[k]
            }
            if (indices.isNotEmpty()) {
                indices.min() to indices.max()
            } else {
                val approx = (storyRowState.firstVisibleItemIndex - 1).coerceIn(0, displayedGroups.lastIndex)
                approx to (approx + 3).coerceAtMost(displayedGroups.lastIndex)
            }
        }
    }

    // Infinite scroll trigger: append +6 story groups whenever user nears the end of the current batch
    LaunchedEffect(visibleStoryRange, groupedStories.size, visibleBatchCount) {
        val (_, lastVisible) = visibleStoryRange
        if (lastVisible >= 0 && lastVisible >= displayedGroups.lastIndex - 2 && visibleBatchCount < groupedStories.size) {
            visibleBatchCount = (visibleBatchCount + 6).coerceAtMost(groupedStories.size)
        }
    }

    // Smart 6-by-6 Windowed Prefetcher (strictly 0 KB for unseen stories beyond next 6!):
    // - Visible + scrolling-into-view (firstVis .. lastVis + 2): upgrade seamlessly to crisp FEED image
    // - Next 6 stories ahead (while on first 6, warm thumbs of stories 6..11; next batch warm 12..17, etc.): THUMB_ONLY
    // - Everything beyond next 6: strictly 0 KB downloaded!
    LaunchedEffect(storyRowState, groupedStories, visibleBatchCount) {
        snapshotFlow { visibleStoryRange }
            .collectLatest { (firstVisible, lastVisible) ->
                if (groupedStories.isEmpty() || lastVisible < firstVisible) return@collectLatest

                // Priority 1: Visible & immediately incoming stories -> crisp FEED image ready in RAM
                val feedStart = (firstVisible - 1).coerceAtLeast(0)
                val feedEnd = (lastVisible + 2).coerceAtMost(groupedStories.lastIndex)
                for (i in feedStart..feedEnd) {
                    com.unera.social.data.FeatheredMediaCache.prefetchStoryForTier(
                        context = storyContext,
                        story = groupedStories[i].coverStory,
                        tier = com.unera.social.data.FeedMediaTier.FEED
                    )
                }

                // Velocity debounce so fast flings don't waste data on skipped batches
                kotlinx.coroutines.delay(45L)

                // Priority 2: Next 6 stories ahead -> THUMB_ONLY (while user is on first 6, next 6 thumbs are pre-warmed!)
                val currentBatchIndex = firstVisible / 6
                val nextBatchEnd = ((currentBatchIndex + 2) * 6 - 1).coerceAtMost(groupedStories.lastIndex)
                val thumbStart = (feedEnd + 1).coerceAtLeast(0)
                val thumbEnd = maxOf(lastVisible + 6, nextBatchEnd)
                    .coerceAtMost(lastVisible + 6)
                    .coerceAtMost(groupedStories.lastIndex)
                if (thumbStart <= thumbEnd) {
                    for (i in thumbStart..thumbEnd) {
                        com.unera.social.data.FeatheredMediaCache.prefetchStoryForTier(
                            context = storyContext,
                            story = groupedStories[i].coverStory,
                            tier = com.unera.social.data.FeedMediaTier.THUMB_ONLY
                        )
                    }
                }
            }
    }

    ProvideScrollGestureGuard(storyRowState) {
    LazyRow(
        state = storyRowState,
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(vertical = 12.dp)
            .testTag("stories_section"),
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Create Story Card (112x190dp)
        item(key = "create_story_card", contentType = "create_story") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                border = BorderStroke(1.dp, AppColors.border),
                modifier = Modifier
                    .width(112.dp)
                    .height(190.dp)
                    .scrollSafeClickable(onClick = onAddStoryClick)
                    .testTag("add_story_btn")
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val hasValidUserAvatar = com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(currentUser.profileImageUrl)
                    if (hasValidUserAvatar) {
                        SeamlessImage(
                            url = currentUser.profileImageUrl,
                            contentDescription = "Create Story",
                            contentScale = ContentScale.Crop,
                            loadTier = com.unera.social.data.FeedMediaTier.FEED,
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.72f)
                        )
                    } else {
                        val initials = remember(currentUser.name, currentUser.username) {
                            getUserInitials(currentUser.name, currentUser.username)
                        }
                        val gradientColors = remember(currentUser.name, currentUser.username) {
                            getAvatarGradientColors(currentUser.name, currentUser.username)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.72f)
                                .background(Brush.linearGradient(gradientColors)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initials,
                                color = Color.White,
                                fontSize = 30.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.28f)
                            .align(Alignment.BottomCenter)
                            .background(AppColors.bgCard),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Text(
                            text = "Create Story",
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.dp).padding(bottom = 9.dp)
                        )
                    }

                    // Floating blue plus icon
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 36.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF166FE5), Color(0xFF1877F2))
                                )
                            )
                            .border(3.dp, AppColors.bgCard, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Create Story",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Grouped Story Cards (one unified card per author, 6-by-6 infinite scroll with windowed thumb->feed loading)
        itemsIndexed(
            items = displayedGroups,
            key = { _, grp -> "story_${grp.authorKey}" },
            contentType = { _, _ -> "story_card" }
        ) { index, group ->
            val story = group.coverStory
            val isMyStoryGroup = currentUser.id > 0L && group.author.id == currentUser.id

            val (firstVis, lastVis) = visibleStoryRange
            val distanceFromViewport = when {
                lastVis < firstVis -> if (index <= 3) 0 else if (index <= 9) 4 else 10
                index in firstVis..lastVis -> 0
                index < firstVis -> firstVis - index
                else -> index - lastVis
            }
            // Visible + next 2 -> crisp FEED | Next 6 ahead -> THUMB_ONLY | Beyond next 6 -> strictly 0 KB (NONE)
            val cardMediaTier = when {
                distanceFromViewport <= 2 -> com.unera.social.data.FeedMediaTier.FEED
                distanceFromViewport <= 6 -> com.unera.social.data.FeedMediaTier.THUMB_ONLY
                else -> com.unera.social.data.FeedMediaTier.NONE
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                border = BorderStroke(1.dp, AppColors.border),
                modifier = Modifier
                    .width(112.dp)
                    .height(190.dp)
                    .scrollSafeClickable { onStoryClick(group.entryStory) }
                    .testTag("story_item_${group.authorKey}")
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (story.type == "text" || story.mediaUrl.isBlank()) {
                        val cardStyling = remember(story.backgroundStyle) {
                            TextPostStyling.parse(story.backgroundStyle)
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            StoryBackgroundLayer(
                                backgroundStyle = story.backgroundStyle,
                                modifier = Modifier.matchParentSize(),
                                isVisible = cardMediaTier != com.unera.social.data.FeedMediaTier.NONE,
                                useThumbnailOnly = true
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .padding(horizontal = 10.dp, vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = story.textContent.ifBlank { "Story" },
                                    color = if (cardStyling.hasExplicitColor) cardStyling.textColor else Color.White,
                                    fontSize = 11.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 4,
                                    textAlign = TextAlign.Center,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(story.mediaUrl)) {
                        SeamlessImage(
                            urls = ImageVersions(
                                original = story.mediaUrl,
                                high = story.mediaUrl,
                                medium = story.mediaUrl,
                                low = story.thumbnailUrl
                            ),
                            contentDescription = group.author.name,
                            contentScale = ContentScale.Crop,
                            loadTier = cardMediaTier,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Video story with no image poster: 0 KB video download in tray!
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFF1B2432), Color(0xFF0E131A))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayCircleOutline,
                                contentDescription = "Video story",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    // Dark vignette overlay
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.35f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.75f)
                                    )
                                )
                            )
                    )

                    // Top-left author avatar with segmented story ring (strictly 0 KB when NONE)
                    StoryGroupAvatarRing(
                        author = group.author,
                        stories = group.stories,
                        size = 40.dp,
                        allowAvatarDownload = cardMediaTier != com.unera.social.data.FeedMediaTier.NONE,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    )

                    // Top-right count badge when author has multiple stories grouped inside
                    if (group.stories.size > 1) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (group.hasUnviewed) Color(0xFF1877F2)
                                    else Color.Black.copy(alpha = 0.60f)
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${group.stories.size}",
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Bottom-left author name
                    Text(
                        text = if (isMyStoryGroup) "Your Story" else group.author.name,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
    }
}

/**
 * Main Web Post Card Component matching web Post
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebPostCard(
    post: Post,
    currentUser: User,
    isFollowing: Boolean = false,
    onFollowToggle: () -> Unit = {},
    onLike: () -> Unit = {},
    onReact: (String) -> Unit = {},
    onComment: () -> Unit = {},
    onShare: () -> Unit = {},
    onSave: () -> Unit = {},
    onUserClick: () -> Unit = {},
    onAuthorClick: ((User) -> Unit)? = null,
    onOpenGallery: (List<String>, Int) -> Unit = { _, _ -> },
    onOpenReactions: () -> Unit = {},
    onOpenProduct: (Product) -> Unit = {},
    onOpenEvent: (Event) -> Unit = {},
    onOpenGroup: (Long) -> Unit = {},
    onPlayMusic: (Song) -> Unit = {},
    onOpenVideo: ((Post) -> Unit)? = null,
    onStoryClick: ((Story) -> Unit)? = null,
    onDeletePost: (Long) -> Unit = {},
    onEditPost: (Long, String) -> Unit = { _, _ -> },
    onHidePost: (Long) -> Unit = {},
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    pushedPosts: Map<Long, Boolean> = emptyMap(),
    allUsers: List<User> = emptyList(),
    onLikeComment: ((Long, Long) -> Unit)? = null,
    onRequestAuth: () -> Unit = {},
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    hideCommentPreview: Boolean = false,
    isVisible: Boolean = true,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    modifier: Modifier = Modifier
) {
    var showReactionDock by remember { mutableStateOf(false) }
    var isExpandedText by remember { mutableStateOf(false) }

    // Track non-video post views in FeedScreen.
    // Video views are recorded strictly in Reelvideo page (ReelsScreen) when opened.
    val isVideoPost = remember(post) {
        post.postType == "video" || post.postType == "reel" ||
        post.mediaType == "video" ||
        PostsApiService.isValidVideoUrl(post.videoUrl) ||
        (post.mediaUrl?.let { PostsApiService.isValidVideoUrl(it) } == true) ||
        (post.getDefaultPlayableVideoUrl().isNotBlank() && PostsApiService.isValidVideoUrl(post.getDefaultPlayableVideoUrl())) ||
        (post.mediaMeta.firstOrNull()?.type == "video")
    }

    val isAdPost = post.isSponsored || post.postType == "ad" || post.postType == "sponsored"
    val resolvedAdId = remember(post.sponsoredMeta?.adId, post.id, isAdPost) {
        val metaId = post.sponsoredMeta?.adId ?: 0L
        when {
            metaId > 0L -> metaId
            isAdPost && post.id > 0L -> post.id
            else -> 0L
        }
    }
    val adViewerId = remember(currentUser.id, currentUser.role) {
        if (currentUser.id > 0L && !currentUser.role.equals("guest", ignoreCase = true)) currentUser.id else null
    }
    val adActionContext = LocalContext.current
    val adTrackingScope = rememberCoroutineScope()

    // Record ad impression once per session when sponsored card becomes visible.
    // Note: backend POST /api/ads/impression already increments BOTH impressions & views;
    // do NOT also call /api/ads/view on mount!
    LaunchedEffect(isAdPost, resolvedAdId, isVisible) {
        if (isAdPost && isVisible && resolvedAdId > 0L) {
            if (com.unera.social.ui.components.AdSessionTracker.shouldRecordImpression("feed", resolvedAdId)) {
                com.unera.social.data.AdsApiService.recordImpression(resolvedAdId, adViewerId)
            }
        }
    }

    LaunchedEffect(post.id, currentUser.id, isVideoPost) {
        if (!isVideoPost && post.id > 0L && currentUser.id > 0L) {
            com.unera.social.data.PostViewTracker.trackPostView(
                postId = post.id,
                authorId = if (post.author.id > 0L) post.author.id else post.userId,
                viewerId = currentUser.id
            )
        }
    }

    // Observe cache updates so preview comment reflects likes, additions, and network fetches
    val cacheVersion by CommentsCache.cacheVersion.collectAsState()

    // 1 & 2: Try post.comments[0], else cached comments
    var previewComment by remember(post.id, post.comments, cacheVersion) {
        mutableStateOf(CommentsCache.getPreviewCommentSync(post))
    }

    // 3: If not cached and commentsCount > 0, fetch asynchronously ONLY when card is visible (saves DB hits!)
    LaunchedEffect(post.id, post.commentsCount, isVisible) {
        if (isVisible && !hideCommentPreview && previewComment == null && post.commentsCount > 0) {
            val fetched = CommentsCache.ensurePreviewComment(post, currentUser.id)
            if (fetched != null) {
                previewComment = fetched
            }
        }
    }

    // 4: Resolve previewAuthor from previewComment.user_id via allUsers (with fallbacks)
    val previewAuthor = remember(previewComment, allUsers) {
        previewComment?.let { CommentsCache.resolvePreviewAuthor(it, allUsers) }
    }

    // Media list (single or multiple)
    val mediaList = remember(post.mediaUrl, post.mediaUrls) {
        if (post.mediaUrls.isNotEmpty()) post.mediaUrls
        else if (!post.mediaUrl.isNullOrBlank()) listOf(post.mediaUrl)
        else emptyList()
    }

    CompositionLocalProvider(
        LocalTextStyle provides LocalTextStyle.current.copy(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal
        )
    ) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("post_card_${post.id}"),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCard)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
        ) {
            // Header: Author / Group / Shared / Ad info
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Strict 0 KB gate on avatars when post is > 4 items from viewport
                val allowAvatarDownload = mediaTier != com.unera.social.data.FeedMediaTier.NONE
                if (post.sharedPost != null) {
                    Box(
                        modifier = Modifier.size(46.dp)
                    ) {
                        FeatheredAvatar(
                            name = post.author.name,
                            username = post.author.username,
                            imageUrl = if (allowAvatarDownload) post.author.profileImageUrl else "",
                            size = 36.dp,
                            borderWidth = 1.dp,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .scrollSafeClickable(showIndication = false) { onAuthorClick?.invoke(post.author) ?: onUserClick() }
                        )
                        FeatheredAvatar(
                            name = post.sharedPost.author.name,
                            username = post.sharedPost.author.username,
                            imageUrl = if (allowAvatarDownload) post.sharedPost.author.profileImageUrl else "",
                            size = 22.dp,
                            borderWidth = 1.5.dp,
                            fontSize = 8.sp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .scrollSafeClickable(showIndication = false) { onAuthorClick?.invoke(post.sharedPost.author) ?: onUserClick() }
                        )
                    }
                } else if (post.groupId != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .scrollSafeClickable(showIndication = false) { post.groupId?.let { onOpenGroup(it) } }
                    ) {
                        if (allowAvatarDownload && !post.groupImageUrl.isNullOrBlank()) {
                            val groupAvatarCtx = LocalContext.current
                            val groupAvatarReq = remember(post.groupImageUrl) {
                                com.unera.social.data.FeatheredMediaCache.buildAvatarRequest(groupAvatarCtx, post.groupImageUrl)
                            }
                            AsyncImage(
                                model = groupAvatarReq,
                                contentDescription = post.groupName ?: "Group",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(38.dp)
                                    .align(Alignment.TopStart)
                                    .clip(CircleShape)
                                    .border(1.dp, AppColors.border, CircleShape)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .align(Alignment.TopStart)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1877F2).copy(alpha = 0.25f))
                                    .border(1.dp, AppColors.border, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = "Group",
                                    tint = Color(0xFF1877F2),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        FeatheredAvatar(
                            name = post.author.name,
                            username = post.author.username,
                            imageUrl = if (allowAvatarDownload) post.author.profileImageUrl else "",
                            size = 22.dp,
                            borderWidth = 2.dp,
                            fontSize = 9.sp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .scrollSafeClickable(showIndication = false) { onUserClick() }
                        )
                    }
                } else {
                    FeatheredAvatar(
                        name = post.author.name,
                        username = post.author.username,
                        imageUrl = if (allowAvatarDownload) post.author.profileImageUrl else "",
                        size = 42.dp,
                        borderWidth = 1.dp,
                        fontSize = 16.sp,
                        onClick = onUserClick
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    if (post.sharedPost != null) {
                        // 1. Sharer Name (e.g. Jastin Beda)
                        val sharerDisplayName = post.author.name.takeIf { it.isNotBlank() && !it.startsWith("User") }
                            ?: post.author.username.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                            ?: post.author.name.ifBlank { "Feathered User" }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = sharerDisplayName,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                color = AppColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .scrollSafeClickable(showIndication = false) { onAuthorClick?.invoke(post.author) ?: onUserClick() }
                            )
                            if (post.author.isVerified) {
                                Spacer(modifier = Modifier.width(4.dp))
                                VerifiedBadge(size = 17.dp)
                            }
                        }

                        // 2. Shared indicator
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Shared",
                                tint = Color(0xFF1877F2),
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Shared",
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF1877F2)
                            )
                        }

                        // 3. Original Author Name (e.g. Hamis John)
                        val originalAuthorName = post.sharedPost.author.name.takeIf { it.isNotBlank() && !it.startsWith("User") }
                            ?: post.sharedPost.author.username.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                            ?: post.sharedPost.author.name.ifBlank { "Feathered User" }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = originalAuthorName,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = if (AppColors.isLight) Color(0xFF1877F2) else Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .scrollSafeClickable(showIndication = false) { onAuthorClick?.invoke(post.sharedPost.author) ?: onUserClick() }
                            )
                            if (post.sharedPost.author.isVerified) {
                                Spacer(modifier = Modifier.width(4.dp))
                                VerifiedBadge(size = 15.dp)
                            }
                        }

                        // 4. Timestamp & relative info
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            val displayTime = PostsApiService.formatRelativeTime(post.timestamp).let { if (it.isBlank()) "Just now" else it }
                            Text(
                                text = displayTime,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary
                            )
                            Text("•", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = "Public",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(11.dp)
                            )
                            val sharedDisplayLocation = post.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                                ?: post.sharedPost.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                                ?: post.sharedPost.product?.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                            if (!sharedDisplayLocation.isNullOrBlank()) {
                                Text("•", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = "Location",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = sharedDisplayLocation,
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (post.sharedPost.timestamp.isNotBlank()) {
                                Text("•", fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                                Text(
                                    text = PostsApiService.formatRelativeTime(post.sharedPost.timestamp),
                                    fontSize = 11.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textMuted
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (post.groupId != null) {
                                Text(
                                    text = post.groupName ?: "Group",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp,
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .scrollSafeClickable(showIndication = false) { post.groupId?.let { onOpenGroup(it) } }
                                )
                            } else {
                                val matchedAuthor = remember(post.author.id, post.userId, allUsers) {
                                    val uid = if (post.userId > 0L) post.userId else post.author.id
                                    if (uid > 0L) allUsers.firstOrNull { it.id == uid } else null
                                }
                                val authorDisplayName = post.author.name.takeIf { it.isNotBlank() && !it.startsWith("User") }
                                    ?: matchedAuthor?.name?.takeIf { it.isNotBlank() && !it.startsWith("User") }
                                    ?: post.author.username.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                                    ?: matchedAuthor?.username?.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                                    ?: post.author.name.ifBlank { "Feathered User" }
                                Text(
                                    text = authorDisplayName,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp,
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .scrollSafeClickable(showIndication = false, onClick = onUserClick)
                                )
                            }

                            if (post.author.isVerified) {
                                Spacer(modifier = Modifier.width(5.dp))
                                VerifiedBadge(size = 21.dp)
                            }

                            val isAdPost = post.isSponsored || post.postType == "ad" || post.postType == "sponsored"
                            if (isAdPost) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AppColors.bgChip)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Ad", fontSize = 10.sp, color = AppColors.textSecondary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        // Prominent 3D Feeling line directly under author name (matches Facebook style)
                        if (!post.feeling.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            PostFeelingInlineRow(
                                rawFeeling = post.feeling,
                                iconSize = 20.dp,
                                fontSize = 13.5.sp,
                                prefixColor = AppColors.textSecondary,
                                labelColor = AppColors.textPrimary,
                                modifier = Modifier.testTag("post_feeling_${post.id}")
                            )
                        }

                        // Sub-line: author / timestamp • globe • location / group / etc.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val isAdPost = post.isSponsored || post.postType == "ad" || post.postType == "sponsored"
                            val displayTime = if (isAdPost) "Ad" else PostsApiService.formatRelativeTime(post.timestamp).let { if (it.isBlank() || it.equals("Sponsored", ignoreCase = true)) "Ad" else it }
                            val displayLocation = post.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                                ?: post.product?.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

                            if (post.groupId != null) {
                                Text(
                                    text = post.author.name,
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.textBody,
                                    modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onUserClick)
                                )
                                Text(
                                    text = " • $displayTime • ",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary
                                )
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = "Group",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier
                                        .size(13.dp)
                                        .scrollSafeClickable(showIndication = false) { post.groupId?.let { onOpenGroup(it) } }
                                )
                            } else {
                                Text(
                                    text = displayTime,
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary
                                )
                                Text("•", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                                Icon(
                                    imageVector = Icons.Default.Public,
                                    contentDescription = "Public",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                if (!displayLocation.isNullOrBlank()) {
                                    Text("•", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = "Location",
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = displayLocation,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (post.groupId != null && !displayLocation.isNullOrBlank()) {
                                Text("•", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = "Location",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = displayLocation,
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Follow button if not current user and not ad
                val isAdPost = post.isSponsored || post.postType == "ad" || post.postType == "sponsored"
                if (post.author.id != currentUser.id && !isAdPost) {
                    Spacer(modifier = Modifier.width(6.dp))
                    val actualIsFollowing = isFollowing || post.author.isFollowing
                    Button(
                        onClick = onFollowToggle,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (actualIsFollowing) AppColors.bgChip else AppColors.primaryBlue
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("post_follow_button_${post.id}")
                    ) {
                        Icon(
                            imageVector = if (actualIsFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                            contentDescription = null,
                            tint = if (actualIsFollowing) AppColors.textPrimary else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (actualIsFollowing) "Following" else "Follow",
                            color = if (actualIsFollowing) AppColors.textPrimary else Color.White,
                            fontSize = 13.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                }

                // 3-dots PostMenu component matching web
                PostMenu(
                    item = post,
                    currentUser = currentUser,
                    onShare = { onShare() },
                    onPushMore = onPushMore,
                    onDeleteSuccess = { onDeletePost(post.id) },
                    onEditSuccess = { onEditPost(post.id, it.content) },
                    onHidePost = { onHidePost(post.id) },
                    onReportPost = { id, reason -> onReportPost?.invoke(id, reason) }
                )
            }

            // Sponsored Headline
            if (post.isSponsored && post.sponsoredHeadline.isNotBlank()) {
                Text(
                    text = post.sponsoredHeadline,
                    fontSize = 17.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                )
            }

            // Post Text Content & Media
            val cleanContent = remember(post.content) {
                post.content.trim().let { if (it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)) "" else it }
            }

            if (post.sharedPost != null) {
                // Sharer's caption if any
                if (cleanContent.isNotBlank()) {
                    ExpandablePostDescription(
                        text = cleanContent,
                        testTagPrefix = "post_${post.id}_sharer"
                    )
                }

                // Shared Original Post content & media (no container card, edge-to-edge left 0 and right 0)
                val sharedPost = post.sharedPost
                var isExpandedSharedText by remember(sharedPost.id) { mutableStateOf(false) }
                val sharedCleanContent = remember(sharedPost.content) {
                    sharedPost.content.trim().let { if (it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)) "" else it }
                }
                val sharedMediaList = remember(sharedPost.mediaUrl, sharedPost.mediaUrls) {
                    if (sharedPost.mediaUrls.isNotEmpty()) sharedPost.mediaUrls
                    else if (!sharedPost.mediaUrl.isNullOrBlank()) listOf(sharedPost.mediaUrl)
                    else emptyList()
                }
                val isSharedVideo = sharedPost.postType == "video" || sharedPost.postType == "reel" ||
                        sharedPost.mediaType == "video" ||
                        PostsApiService.isValidVideoUrl(sharedPost.videoUrl) ||
                        (sharedMediaList.size == 1 && PostsApiService.isValidVideoUrl(sharedMediaList[0])) ||
                        (sharedPost.mediaType == "video" && PostsApiService.isValidVideoUrl(sharedPost.mediaUrl)) ||
                        (sharedPost.mediaMeta.firstOrNull()?.type == "video" && PostsApiService.isValidVideoUrl(sharedPost.mediaMeta.firstOrNull()?.resolution720 ?: sharedPost.mediaMeta.firstOrNull()?.original)) ||
                        (sharedPost.getDefaultPlayableVideoUrl().isNotBlank() && PostsApiService.isValidVideoUrl(sharedPost.getDefaultPlayableVideoUrl()))

                val hasSharedMedia = sharedMediaList.isNotEmpty() || isSharedVideo || !sharedPost.mediaUrl.isNullOrBlank() || sharedPost.videoUrl != null
                val hasSharedBackground = !hasSharedMedia &&
                        !sharedPost.backgroundStyle.isNullOrBlank() &&
                        !sharedPost.backgroundStyle.equals("none", ignoreCase = true) &&
                        !sharedPost.backgroundStyle.equals("null", ignoreCase = true) &&
                        !sharedPost.backgroundStyle.startsWith("style:none") &&
                        !sharedPost.backgroundStyle.startsWith("none|")

                val sharedProductDesc = sharedPost.product?.description?.trim()?.takeIf {
                    it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("undefined", ignoreCase = true)
                }
                val resolvedSharedBody = if (sharedPost.product != null) {
                    sharedProductDesc ?: sharedCleanContent.takeIf { !it.equals(sharedPost.product.title, ignoreCase = true) }.orEmpty()
                } else {
                    sharedCleanContent
                }

                if (hasSharedBackground && resolvedSharedBody.isNotBlank()) {
                    TextPostBackgroundView(
                        backgroundStyle = sharedPost.backgroundStyle,
                        content = resolvedSharedBody,
                        isVisible = isVisible,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (resolvedSharedBody.isNotBlank()) {
                    ExpandablePostDescription(
                        text = resolvedSharedBody,
                        testTagPrefix = "shared_post_${sharedPost.id}"
                    )
                }

                // Special Post types within shared post
                if (sharedPost.product != null || sharedPost.postType == "marketplace" || sharedPost.postType == "product") {
                    val prod = sharedPost.product ?: Product(
                        id = sharedPost.id,
                        title = sharedPost.content.ifBlank { "Marketplace Item" },
                        price = 50000.0,
                        imageUrl = sharedPost.mediaUrl ?: "",
                        category = "General",
                        location = sharedPost.location ?: "Tanzania",
                        description = sharedPost.content,
                        seller = sharedPost.author
                    )
                    ProductPostCard(
                        product = prod,
                        mediaTier = mediaTier,
                        onViewProduct = { onOpenProduct(prod) }
                    )
                } else if (sharedPost.event != null || sharedPost.postType == "event") {
                    val ev = sharedPost.event ?: Event(
                        id = sharedPost.id,
                        title = sharedPost.content.ifBlank { "Event" },
                        date = "Oct 24, 2026",
                        location = sharedPost.location ?: "Tanzania",
                        imageUrl = sharedPost.mediaUrl ?: "",
                        description = sharedPost.content,
                        organizer = sharedPost.author
                    )
                    EventPostCard(
                        event = ev,
                        currentUser = currentUser,
                        onRequestAuth = onRequestAuth,
                        onRsvp = onRsvpEvent,
                        mediaTier = mediaTier,
                        onEventClick = { onOpenEvent(ev) }
                    )
                } else if (sharedPost.song != null || sharedPost.postType == "music" || sharedPost.postType == "song") {
                    val s = sharedPost.song ?: Song(
                        id = sharedPost.id.toString(),
                        title = sharedPost.content.ifBlank { "Track" },
                        artist = sharedPost.author.name,
                        audioUrl = sharedPost.mediaUrl ?: "",
                        cover = sharedPost.mediaUrl ?: ""
                    )
                    MusicPostCard(
                        song = s,
                        mediaTier = mediaTier,
                        onPlay = { onPlayMusic(s) }
                    )
                } else if (sharedPost.story != null || sharedPost.postType == "story") {
                    val storyItem = sharedPost.story ?: Story(
                        id = sharedPost.id,
                        author = sharedPost.author,
                        mediaUrl = sharedPost.mediaUrl ?: (sharedPost.mediaUrls.firstOrNull() ?: ""),
                        type = if (sharedPost.mediaUrl?.endsWith(".mp4", ignoreCase = true) == true) "video" else if (sharedPost.mediaUrl.isNullOrBlank()) "text" else "image",
                        textContent = sharedPost.content,
                        backgroundStyle = sharedPost.backgroundStyle ?: "",
                        timestamp = sharedPost.timestamp
                    )
                    FeedStoryCard(
                        story = storyItem,
                        post = sharedPost,
                        mediaTier = mediaTier,
                        onStoryClick = { onStoryClick?.invoke(storyItem) }
                    )
                }

                // Video or Image Grid for shared post:
                if (isSharedVideo) {
                    Spacer(modifier = Modifier.height(6.dp))
                    FeedVideoPostThumbnail(
                        post = sharedPost,
                        mediaTier = mediaTier,
                        onClick = {
                            onOpenVideo?.invoke(sharedPost)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (sharedMediaList.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val sharedMediaItems = remember(sharedMediaList, post.sharedPost.mediaMeta) {
                        sharedMediaList.mapIndexed { idx, url ->
                            val meta = post.sharedPost.mediaMeta.getOrNull(idx)
                            com.unera.social.ui.components.MediaItem(
                                url = url,
                                alt = "Photo ${idx + 1}",
                                thumb = meta?.thumb ?: meta?.thumbnailUrl,
                                feed = meta?.feed ?: meta?.resolution720,
                                full = meta?.full ?: meta?.resolution1080 ?: meta?.original,
                                width = meta?.width,
                                height = meta?.height
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clipToBounds()
                    ) {
                        com.unera.social.ui.components.MediaGrid(
                            media = sharedMediaItems,
                            mediaTier = mediaTier,
                            onImageClick = { idx -> onOpenGallery(sharedMediaList, idx) }
                        )
                    }
                } else if (!hasSharedMedia && !hasSharedBackground &&
                    sharedPost.product == null && sharedPost.event == null &&
                    sharedPost.song == null && sharedPost.story == null &&
                    sharedPost.postType != "story"
                ) {
                    com.unera.social.ui.components.PostLinkPreviewSection(
                        persistedPreview = sharedPost.linkPreview,
                        postContent = resolvedSharedBody,
                        mediaTier = mediaTier,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else {
                // Regular non-shared post handling
                val productDesc = post.product?.description?.trim()?.takeIf {
                    it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("undefined", ignoreCase = true)
                }
                val postBodyText = if (post.product != null) {
                    productDesc ?: cleanContent.takeIf { !it.equals(post.product.title, ignoreCase = true) }.orEmpty()
                } else {
                    cleanContent
                }

                val isDuplicateText = (post.event != null && (cleanContent.equals(post.event.title, ignoreCase = true) || cleanContent.equals(post.event.description, ignoreCase = true))) ||
                        (post.song != null && cleanContent.contains(post.song.title, ignoreCase = true))

                val hasMedia = mediaList.isNotEmpty() || !post.mediaUrl.isNullOrBlank() || post.videoUrl != null || post.product != null
                val hasBackground = !hasMedia &&
                        !post.backgroundStyle.isNullOrBlank() &&
                        !post.backgroundStyle.equals("none", ignoreCase = true) &&
                        !post.backgroundStyle.equals("null", ignoreCase = true) &&
                        !post.backgroundStyle.startsWith("style:none") &&
                        !post.backgroundStyle.startsWith("none|")

                if (!isDuplicateText && postBodyText.isNotBlank() && !hasBackground) {
                    ExpandablePostDescription(
                        text = postBodyText,
                        testTagPrefix = "post_${post.id}"
                    )
                } else if (hasBackground && postBodyText.isNotBlank()) {
                    TextPostBackgroundView(
                        backgroundStyle = post.backgroundStyle,
                        content = postBodyText,
                        isVisible = isVisible,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Special Post: Job Posting
                if (post.jobTitle != null) {
                    JobPostingCard(
                        jobTitle = post.jobTitle,
                        company = post.company ?: "",
                        location = post.location ?: "Tanzania",
                        salary = post.salary ?: "",
                        jobType = post.jobType ?: "Full-time",
                        onApply = { /* Apply */ }
                    )
                }

                // Special Post: Product / MarketPoint (standalone)
                if (post.product != null) {
                    ProductPostCard(
                        product = post.product,
                        mediaTier = mediaTier,
                        onViewProduct = { onOpenProduct(post.product) }
                    )
                }

                // Special Post: Event Post (standalone)
                if (post.event != null) {
                    EventPostCard(
                        event = post.event,
                        currentUser = currentUser,
                        onRequestAuth = onRequestAuth,
                        onRsvp = onRsvpEvent,
                        mediaTier = mediaTier,
                        onEventClick = { onOpenEvent(post.event) }
                    )
                }

                // Special Post: Music (standalone)
                if (post.song != null) {
                    MusicPostCard(
                        song = post.song,
                        mediaTier = mediaTier,
                        onPlay = { onPlayMusic(post.song) }
                    )
                }

                // Special Post: Story Post
                if (post.story != null || post.postType == "story") {
                    val storyItem = post.story ?: Story(
                        id = post.id,
                        author = post.author,
                        mediaUrl = post.mediaUrl ?: (post.mediaUrls.firstOrNull() ?: ""),
                        type = if (post.mediaUrl?.endsWith(".mp4", ignoreCase = true) == true) "video" else if (post.mediaUrl.isNullOrBlank()) "text" else "image",
                        textContent = post.content,
                        backgroundStyle = post.backgroundStyle ?: "",
                        timestamp = post.timestamp
                    )
                    FeedStoryCard(
                        story = storyItem,
                        post = post,
                        mediaTier = mediaTier,
                        onStoryClick = { onStoryClick?.invoke(storyItem) }
                    )
                }

                // Attached Video or Regular Media Grid (1, 2, 3, 4, 5, 6+ images)
                val isPostVideo = post.postType == "video" || post.postType == "reel" ||
                        post.mediaType == "video" ||
                        PostsApiService.isValidVideoUrl(post.videoUrl) ||
                        (mediaList.size == 1 && PostsApiService.isValidVideoUrl(mediaList[0])) ||
                        (post.mediaType == "video" && PostsApiService.isValidVideoUrl(post.mediaUrl)) ||
                        (post.mediaMeta.firstOrNull()?.type == "video" && PostsApiService.isValidVideoUrl(post.mediaMeta.firstOrNull()?.resolution720 ?: post.mediaMeta.firstOrNull()?.original)) ||
                        (post.getDefaultPlayableVideoUrl().isNotBlank() && PostsApiService.isValidVideoUrl(post.getDefaultPlayableVideoUrl()))

                if (post.product == null && post.event == null && post.song == null && (post.story == null && post.postType != "story") && !hasBackground) {
                    if (isPostVideo) {
                        Spacer(modifier = Modifier.height(6.dp))
                        FeedVideoPostThumbnail(
                            post = post,
                            mediaTier = mediaTier,
                            onClick = {
                                onOpenVideo?.invoke(post)
                            }
                        )
                    } else if (mediaList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val postMediaItems = remember(mediaList, post.mediaMeta) {
                            mediaList.mapIndexed { idx, url ->
                                val meta = post.mediaMeta.getOrNull(idx)
                                com.unera.social.ui.components.MediaItem(
                                    url = url,
                                    alt = "Photo ${idx + 1}",
                                    thumb = meta?.thumb ?: meta?.thumbnailUrl,
                                    feed = meta?.feed ?: meta?.resolution720,
                                    full = meta?.full ?: meta?.resolution1080 ?: meta?.original,
                                    width = meta?.width,
                                    height = meta?.height
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clipToBounds()
                        ) {
                            com.unera.social.ui.components.MediaGrid(
                                media = postMediaItems,
                                mediaTier = mediaTier,
                                onImageClick = { idx ->
                                    if (isAdPost && resolvedAdId > 0L) {
                                        if (com.unera.social.ui.components.AdSessionTracker.shouldRecordView("feed_media", resolvedAdId)) {
                                            adTrackingScope.launch {
                                                com.unera.social.data.AdsApiService.recordView(resolvedAdId, adViewerId)
                                            }
                                        }
                                    }
                                    onOpenGallery(mediaList, idx)
                                }
                            )
                        }
                    } else if (!hasMedia) {
                        com.unera.social.ui.components.PostLinkPreviewSection(
                            persistedPreview = post.linkPreview,
                            postContent = postBodyText,
                            mediaTier = mediaTier,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Sponsored CTA Button (labeled Ad) — records POST /api/ads/click & executes contact priority
            val isAd = isAdPost
            if (isAd) {
                val meta = post.sponsoredMeta
                val cta = meta?.ctaText?.takeIf { it.isNotBlank() }
                    ?: post.sponsoredCtaText.ifBlank { if (post.product != null) "Shop Now" else "Learn More" }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Button(
                        onClick = {
                            if (resolvedAdId > 0L) {
                                adTrackingScope.launch {
                                    com.unera.social.data.AdsApiService.recordClick(resolvedAdId, adViewerId)
                                }
                            }
                            if (post.product != null) {
                                onOpenProduct(post.product)
                            } else {
                                com.unera.social.ui.components.AdActionUtils.openAdAction(
                                    context = adActionContext,
                                    contactType = meta?.contactType,
                                    destinationUrl = meta?.ctaUrl?.ifBlank { post.sponsoredCtaUrl } ?: post.sponsoredCtaUrl,
                                    phoneNumber = meta?.phoneNumber,
                                    emailAddress = meta?.emailAddress
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("sponsored_cta_button_${resolvedAdId}"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2))
                    ) {
                        Text(
                            text = cta,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    }
                }
            }

            // Engagement Stats Row (19sp React.., Discuss.., Shares arranged on one horizontal row)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 3D Non-moving Overlapping Reactions & Count
                FacebookReactionSummaryRow(
                    likesCount = post.likesCount,
                    reactions = post.reactions,
                    onOpenReactions = onOpenReactions,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = InterFontFamily,
                    abbreviateLabel = true,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Discussions & Shares
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${formatCount(post.commentsCount)} Discuss..",
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onComment)
                    )
                    Text(
                        text = "•",
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                    Text(
                        text = "${formatCount(post.sharesCount)} Shares",
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onShare)
                    )
                }
            }

            HorizontalDivider(color = AppColors.border, thickness = 1.dp)

            // Action Buttons Row: React, Discuss, Share, Save (19sp numbers below)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // React Button: 3D animated Facebook reactions dock on hold/long-press
                    FacebookReactionButton(
                        isLiked = post.isLiked,
                        myReaction = post.myReaction,
                        likesCount = post.likesCount,
                        onLike = onLike,
                        onReact = onReact,
                        showReactionDock = showReactionDock,
                        onToggleReactionDock = { showReactionDock = it },
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        modifier = Modifier.testTag("like_post_btn_${post.id}")
                    )

                    // Discuss Button (Exact Web: far fa-comment 22px #F8FAFC, hover #38BDF8)
                    DiscussButton(
                        commentCount = post.commentsCount,
                        onClick = onComment,
                        testTag = "comment_post_btn_${post.id}",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily
                    )

                    // Share Button (Facing Northeast: ↗, Send icon rotated -35deg)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(postActionPillBackground())
                            .scrollSafeClickable(onClick = onShare)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("share_post_btn_${post.id}"),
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
                        if (post.sharesCount > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = formatCount(post.sharesCount),
                                color = AppColors.textPrimary,
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Save and Push Button matching web Feeds.tsx:
                // <div className="flex items-center gap-1.5">
                //   <SavePostButton post={p} />
                //   {pushButton && <div className="ml-1">{pushButton}</div>}
                // </div>
                val postAuthorId = post.userId.takeIf { it != 0L } ?: post.author.id
                val isPostOwner = currentUser.id != 0L && (currentUser.id == postAuthorId || currentUser.id == post.author.id)
                val isAdminUser = currentUser.role.equals("admin", ignoreCase = true)
                val isPushed = post.isPushed || (pushedPosts[post.id] == true)
                val showPushButton = (isPostOwner || isAdminUser) && onPushMore != null && !isPushed

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SavePostButton(
                        isSaved = post.isSaved,
                        onToggle = onSave,
                        size = 22.dp,
                        testTag = "save_post_btn_${post.id}"
                    )

                    if (showPushButton) {
                        PushButton(
                            onClick = { onPushMore?.invoke(post) },
                            testTag = "push_post_btn_${post.id}"
                        )
                    }
                }
            }

            // Inline Single Comment Preview (Matching Facebook / Web style)
            if (!hideCommentPreview && previewComment != null && previewAuthor != null) {
                val currentComment = previewComment!!
                HorizontalDivider(color = AppColors.border.copy(alpha = 0.6f), thickness = 1.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    FeatheredAvatar(
                        name = previewAuthor.name,
                        imageUrl = if (mediaTier != com.unera.social.data.FeedMediaTier.NONE) previewAuthor.profileImageUrl else "",
                        username = previewAuthor.username,
                        size = 38.dp
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        // Bubble: click opens comments sheet
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(commentBubbleBackgroundColor())
                                .scrollSafeClickable(onClick = onComment)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = previewAuthor.name,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp,
                                        color = AppColors.textPrimary
                                    )
                                    if (previewAuthor.isVerified) {
                                        Spacer(modifier = Modifier.width(5.dp))
                                        VerifiedBadge(size = 17.dp)
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = currentComment.text,
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textBody,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Sub-actions row: timestamp, Like button with like count, Reply button
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.padding(start = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (currentComment.timestamp.isNotBlank()) {
                                Text(
                                    text = currentComment.timestamp,
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary
                                )
                            }

                            val isLiked = currentComment.isLiked
                            val likesCount = currentComment.likesCount
                            val commentLikeColor = if (isLiked) AppColors.primaryBlue else AppColors.textSecondary
                            Row(
                                modifier = Modifier.scrollSafeClickable(showIndication = false) {
                                    onLikeComment?.invoke(post.id, currentComment.id)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (isLiked) "Liked" else "Like",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (isLiked) FontWeight.Bold else FontWeight.Medium,
                                    color = commentLikeColor
                                )
                                if (likesCount > 0) {
                                    Text(
                                        text = formatCount(likesCount),
                                        fontSize = 12.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = commentLikeColor
                                    )
                                }
                            }

                            Text(
                                text = "Reply",
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                color = AppColors.textSecondary,
                                modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onComment)
                            )
                        }
                    }
                }
            }
    }
}
}
}

/**
 * Media Grid Component (1, 2, 3, 4, 5, 6+ images)
 */
@Composable
fun MediaGrid(
    images: List<String>,
    onImageClick: (Int) -> Unit
) {
    com.unera.social.ui.components.MediaGrid(
        images = images,
        onImageClick = onImageClick
    )
}

/**
 * Special Post: Event Post Card
 * Exact Feed Events RSVP matching web Feeds.tsx handleRSVPClick / rsvpEventDirect
 */
@Composable
fun EventPostCard(
    event: Event,
    currentUser: User? = null,
    onRequestAuth: () -> Unit = {},
    onRsvp: ((Long, String, String) -> Unit)? = null,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onEventClick: () -> Unit
) {
    val initialStatus = remember(event.userRsvpStatus, event.isGoing, event.isInterested) {
        when {
            event.userRsvpStatus.isNotBlank() -> event.userRsvpStatus
            event.isGoing -> "going"
            event.isInterested -> "interested"
            else -> ""
        }
    }
    var rsvpStatus by remember(event.id) { mutableStateOf(initialStatus) }
    var attendeesCount by remember(event.id) { mutableStateOf(event.goingCount) }
    var interestedCount by remember(event.id) { mutableStateOf(event.interestedCount) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(event.id, initialStatus, event.goingCount, event.interestedCount) {
        rsvpStatus = initialStatus
        attendeesCount = event.goingCount
        interestedCount = event.interestedCount
    }

    val isPast = remember(event.date) {
        try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            val evDate = sdf.parse(event.date.trim())
            if (evDate != null) {
                val todayStart = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }.time
                evDate.before(todayStart)
            } else false
        } catch (_: Exception) {
            false
        }
    }

    val handleRSVPClick: (String) -> Unit = { target ->
        if (currentUser == null || currentUser.id <= 0) {
            onRequestAuth()
        } else if (!loading && !isPast) {
            loading = true
            val prevStatus = rsvpStatus
            val nextStatus = if (prevStatus == target) "" else target

            val prevAtt = attendeesCount
            val prevInt = interestedCount

            var nextAtt = prevAtt
            var nextInt = prevInt

            if (target == "going") {
                if (prevStatus == "going") nextAtt = maxOf(0, prevAtt - 1)
                else if (prevStatus == "interested") {
                    nextAtt = prevAtt + 1
                    nextInt = maxOf(0, prevInt - 1)
                } else nextAtt = prevAtt + 1
            } else {
                if (prevStatus == "interested") nextInt = maxOf(0, prevInt - 1)
                else if (prevStatus == "going") {
                    nextInt = prevInt + 1
                    nextAtt = maxOf(0, prevAtt - 1)
                } else nextInt = prevInt + 1
            }

            rsvpStatus = nextStatus
            attendeesCount = nextAtt
            interestedCount = nextInt

            scope.launch {
                try {
                    if (onRsvp != null) {
                        onRsvp(event.id, if (nextStatus.isBlank()) "not_going" else nextStatus, prevStatus)
                    } else {
                        val res = EventsApiService.rsvpEventDirect(
                            eventId = event.id,
                            userId = currentUser.id,
                            newStatus = if (nextStatus.isBlank()) "not_going" else nextStatus,
                            prevStatus = prevStatus
                        )
                        if (res.success) {
                            if (res.attendingCount != null) attendeesCount = res.attendingCount
                            if (res.interestedCount != null) interestedCount = res.interestedCount
                            if (res.myStatus != null) rsvpStatus = res.myStatus
                        } else {
                            rsvpStatus = prevStatus
                            attendeesCount = prevAtt
                            interestedCount = prevInt
                        }
                    }
                } catch (_: Exception) {
                    rsvpStatus = prevStatus
                    attendeesCount = prevAtt
                    interestedCount = prevInt
                } finally {
                    loading = false
                }
            }
        }
    }

    val dateParts = remember(event.date) {
        val clean = event.date.trim()
        val tokens = clean.split(" ", ",", "-", "/").filter { it.isNotBlank() }
        val month = tokens.firstOrNull { it.length >= 3 && !it.all { c -> c.isDigit() } }?.take(3)?.uppercase() ?: "OCT"
        val day = tokens.firstOrNull { it.all { c -> c.isDigit() } && it.length <= 2 } ?: "24"
        Pair(month, day)
    }

    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        modifier = Modifier
            .fillMaxWidth()
            .scrollSafeClickable(onClick = onEventClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                com.unera.social.ui.components.SeamlessImage(
                    url = event.imageUrl,
                    contentDescription = event.title,
                    contentScale = ContentScale.Crop,
                    loadTier = mediaTier,
                    modifier = Modifier.fillMaxSize()
                )

                // Date Box on top left
                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = AppColors.bgCard.copy(alpha = 0.94f)),
                    border = BorderStroke(1.dp, AppColors.border),
                    modifier = Modifier
                        .padding(10.dp)
                        .align(Alignment.TopStart)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(dateParts.first, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF1877F2))
                        Text(dateParts.second, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary)
                    }
                }
            }

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = event.title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    color = AppColors.textPrimary
                )

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${event.date} • ${event.location}",
                    fontSize = 13.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = AppColors.textSecondary
                )

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "$attendeesCount going • $interestedCount interested",
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    color = Color(0xFF10B981),
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Going Button (Exact Web: h-11 text-[15px] rounded-lg)
                    Button(
                        onClick = { handleRSVPClick("going") },
                        enabled = !loading && !isPast,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (rsvpStatus == "going") Color(0xFF45BD62) else Color(0xFF1877F2),
                            disabledContainerColor = if (rsvpStatus == "going") Color(0xFF45BD62).copy(alpha = 0.5f) else Color(0xFF1877F2).copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(
                            text = if (rsvpStatus == "going") "✓ Going" else "Going",
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = if (rsvpStatus == "going") FontWeight.Bold else FontWeight.Medium,
                            color = Color.White
                        )
                    }

                    // Interested Button (Exact Web: h-11 text-[15px] rounded-lg)
                    Button(
                        onClick = { handleRSVPClick("interested") },
                        enabled = !loading && !isPast,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (rsvpStatus == "interested") Color(0xFFF7B928) else AppColors.bgChip,
                            disabledContainerColor = if (rsvpStatus == "interested") Color(0xFFF7B928).copy(alpha = 0.5f) else AppColors.bgChip.copy(alpha = 0.5f)
                        ),
                        border = if (rsvpStatus == "interested") null else BorderStroke(1.dp, AppColors.borderStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(
                            text = if (rsvpStatus == "interested") "✓ Interested" else "Interested",
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = if (rsvpStatus == "interested") FontWeight.Bold else FontWeight.Medium,
                            color = if (rsvpStatus == "interested") Color.Black else AppColors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Special Post: Product / MarketPoint Card
 */
/**
 * Special Post: Product / MarketPoint Card
 */
@Composable
fun ProductPostCard(
    product: Product,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onViewProduct: (() -> Unit)? = null
) {
    val marketplaceContext = LocalMarketplaceContext.current
    val handleViewProduct = {
        onViewProduct?.invoke() ?: marketplaceContext.onViewProduct(product.id)
    }

    val productImages = remember(product) {
        val list = mutableListOf<String>()
        if (product.images.isNotEmpty()) {
            list.addAll(product.images.filter { it.isNotBlank() })
        }
        if (list.isEmpty() && product.imageUrl.isNotBlank()) {
            list.add(product.imageUrl)
        }
        list
    }

    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        modifier = Modifier
            .fillMaxWidth()
            .scrollSafeClickable(onClick = handleViewProduct)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Product Media Grid (strictly honors mediaTier: 0 KB beyond 4th post!)
            if (productImages.isNotEmpty()) {
                MediaGrid(
                    images = productImages,
                    mediaTier = mediaTier,
                    onImageClick = { handleViewProduct() }
                )
            }

            // Price Bar with "View Product" button matching web Feeds.tsx
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.bgCardElevated)
                    .border(width = 1.dp, color = AppColors.border)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .scrollSafeClickable(onClick = handleViewProduct),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (product.price > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = product.currency,
                            fontSize = 18.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary
                        )
                        Text(
                            text = "%,d".format(product.price.toLong()),
                            fontSize = 21.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary
                        )
                    }
                } else {
                    Text(
                        text = product.location.ifBlank { "MarketPoint" },
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.textSecondary
                    )
                }

                Button(
                    onClick = handleViewProduct,
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ShoppingBag,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "View Product",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }

            // Product Title (description is displayed above the image in WebPostCard at 20sp and location next to the global icon)
            if (product.title.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = product.title,
                        fontSize = 17.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * SuggestedProductsWidget - "MarketPoint for you" 4-product grid matching web Feeds.tsx
 */
@Composable
fun SuggestedProductsWidget(
    products: List<Product>,
    currentUser: User,
    onViewProduct: (Product) -> Unit,
    onSeeAll: () -> Unit,
    offset: Int = 0,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    modifier: Modifier = Modifier
) {
    val suggested = remember(products, currentUser.id, offset) {
        if (products.isEmpty()) {
            emptyList()
        } else {
            val pool = products.filter { it.seller.id != currentUser.id }.ifEmpty { products }
            if (pool.size <= 4) {
                pool
            } else {
                val start = ((offset % pool.size) + pool.size) % pool.size
                (0 until 4).map { i -> pool[(start + i) % pool.size] }.distinctBy { it.id }
            }
        }
    }

    if (suggested.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MarketPoint for you",
                color = AppColors.textPrimary,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp
            )
            Text(
                text = "See all",
                color = Color(0xFF1877F2),
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 17.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .scrollSafeClickable(onClick = onSeeAll)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        val rows = suggested.chunked(2)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rows.forEach { rowProducts ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowProducts.forEach { prod ->
                        val prodImg = prod.images.firstOrNull() ?: prod.imageUrl
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .scrollSafeClickable { onViewProduct(prod) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.bgInput)
                                    .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))
                            ) {
                                if (prodImg.isNotBlank()) {
                                    com.unera.social.ui.components.SeamlessImage(
                                        url = prodImg,
                                        contentDescription = prod.title,
                                        contentScale = ContentScale.Crop,
                                        loadTier = mediaTier,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                // Price badge bottom-left
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.75f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "${prod.currency} %,d".format(prod.price.toLong()),
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                if (prod.isSponsored) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFFF97316))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Ad",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = prod.title,
                                color = AppColors.textPrimary,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (rowProducts.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Compatibility PostCard composable for ProfileScreen and other screens
 */
@Composable
fun PostCard(
    post: Post,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onSave: () -> Unit,
    onUserClick: () -> Unit,
    currentUser: User? = null,
    isFollowing: Boolean = false,
    onFollowToggle: () -> Unit = {},
    onOpenProduct: ((Product) -> Unit)? = null,
    onOpenEvent: ((Event) -> Unit)? = null,
    onOpenGroup: ((Long) -> Unit)? = null,
    onPlayMusic: ((Song) -> Unit)? = null,
    onOpenVideo: ((Post) -> Unit)? = null,
    onOpenGallery: ((List<String>, Int) -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDeletePost: ((Long) -> Unit)? = null,
    onEditPost: ((Long, String) -> Unit)? = null,
    onHidePost: ((Long) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    pushedPosts: Map<Long, Boolean> = emptyMap(),
    onReact: ((String) -> Unit)? = null,
    onOpenReactions: () -> Unit = {},
    onAuthorClick: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    onRequestAuth: () -> Unit = {},
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    WebPostCard(
        post = post,
        currentUser = currentUser ?: post.author,
        isFollowing = isFollowing,
        onFollowToggle = onFollowToggle,
        onLike = onLike,
        onReact = onReact ?: { onLike() },
        onComment = onComment,
        onShare = { onShare?.invoke() },
        onSave = onSave,
        onUserClick = onUserClick,
        onAuthorClick = onAuthorClick,
        onOpenGallery = { list, idx -> onOpenGallery?.invoke(list, idx) },
        onOpenReactions = onOpenReactions,
        onOpenProduct = { onOpenProduct?.invoke(it) },
        onOpenEvent = { onOpenEvent?.invoke(it) },
        onOpenGroup = { onOpenGroup?.invoke(it) },
        onPlayMusic = { onPlayMusic?.invoke(it) },
        onOpenVideo = onOpenVideo,
        onDeletePost = { onDeletePost?.invoke(it) },
        onEditPost = { id, text -> onEditPost?.invoke(id, text) },
        onHidePost = { onHidePost?.invoke(it) },
        onReportPost = onReportPost,
        onPushMore = onPushMore,
        pushedPosts = pushedPosts,
        allUsers = allUsers,
        onRequestAuth = onRequestAuth,
        onRsvpEvent = onRsvpEvent,
        modifier = modifier
    )
}

@Composable
fun JobPostingCard(
    jobTitle: String,
    company: String,
    location: String,
    salary: String,
    jobType: String,
    onApply: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF10B981).copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("JOB POSTING", fontSize = 10.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF10B981))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(jobType, fontSize = 12.sp, fontFamily = InterFontFamily, color = Color(0xFFF59E0B), fontWeight = FontWeight.SemiBold)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(jobTitle, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary)

            Spacer(modifier = Modifier.height(4.dp))
            Text("$company • $location", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)

            if (salary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(salary, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF10B981))
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onApply,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Apply Now", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Special Post: Music Post Card
 */
@Composable
fun MusicPostCard(
    song: Song,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onPlay: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                contentAlignment = Alignment.Center
            ) {
                com.unera.social.ui.components.SeamlessImage(
                    url = song.cover.ifBlank { "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp" },
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    loadTier = mediaTier,
                    modifier = Modifier.fillMaxSize()
                )

                // Large play button overlay (only intentional tap on Play control starts playback)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(76.dp)
                        .clip(CircleShape)
                        .scrollSafeClickable(
                            onClickLabel = "Play song",
                            showIndication = false,
                            onClick = onPlay
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    SongCardPlayButton(
                        contentDescription = "Play"
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = AppColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${song.artist} • ${song.album}",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Button(
                    onClick = onPlay,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Play", fontFamily = InterFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Special Post: Shared Post Nested Card
 */
/**
 * Feed Story Card: Displayed in feed when post is a Story
 */
@Composable
fun FeedStoryCard(
    story: Story,
    post: Post,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onStoryClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = BorderStroke(1.dp, AppColors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 6.dp)
            .scrollSafeClickable(onClick = onStoryClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
            ) {
                val isTextStory = story.type == "text" || (story.mediaUrl.isBlank() && (story.textContent.isNotBlank() || post.content.isNotBlank()))
                if (isTextStory) {
                    TextPostBackgroundView(
                        backgroundStyle = story.backgroundStyle,
                        content = story.textContent.ifBlank { post.content },
                        modifier = Modifier.fillMaxSize(),
                        isVisible = true,
                        minHeight = 0.dp,
                        defaultFontSizeSp = 20,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)
                    )
                } else {
                    val safeStoryImage = story.mediaUrl.ifBlank { post.mediaUrl.orEmpty() }
                        .takeIf { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) }
                        .orEmpty()
                    com.unera.social.ui.components.SeamlessImage(
                        url = safeStoryImage,
                        contentDescription = "Story Media",
                        contentScale = ContentScale.Crop,
                        loadTier = mediaTier,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.7f)
                                    )
                                )
                            )
                    )
                    val caption = story.textContent.ifBlank { post.content }
                    if (caption.isNotBlank()) {
                        Text(
                            text = caption,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        )
                    }
                }

                // Story Gradient Pill Badge
                Box(
                    modifier = Modifier
                        .padding(12.dp)
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFFF59E0B), Color(0xFFEC4899), Color(0xFF8B5CF6))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "STORY",
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }

                // Center Play Button
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Watch Story",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            // Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.RemoveRedEye,
                        contentDescription = "Views",
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Story Update",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        fontWeight = FontWeight.Medium
                    )
                }

                Button(
                    onClick = onStoryClick,
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Watch Story", fontSize = 14.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Shared Product Card: When a post shares a marketplace product
 */
@Composable
fun SharedProductCard(
    product: Product,
    originalAuthor: User,
    timestamp: String,
    onViewProduct: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = BorderStroke(1.dp, AppColors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp)
            .scrollSafeClickable(onClick = onViewProduct)
    ) {
        Column {
            // Nested Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = originalAuthor.profileImageUrl,
                    contentDescription = originalAuthor.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = originalAuthor.name,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = AppColors.textPrimary
                        )
                        if (originalAuthor.isVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            VerifiedBadge(size = 12.dp)
                        }
                    }
                    Text(
                        text = "Shared a product from MarketPoint • ${PostsApiService.formatRelativeTime(timestamp)}",
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF1877F2).copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("MarketPoint", fontSize = 10.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF1877F2))
                }
            }

            val sharedProductImages = remember(product) {
                val list = mutableListOf<String>()
                if (product.images.isNotEmpty()) {
                    list.addAll(product.images.filter { it.isNotBlank() })
                }
                if (list.isEmpty() && product.imageUrl.isNotBlank()) {
                    list.add(product.imageUrl)
                }
                list
            }

            // Product Photo Grid
            if (sharedProductImages.isNotEmpty()) {
                MediaGrid(
                    images = sharedProductImages,
                    onImageClick = { onViewProduct() }
                )
            }

            // Price Bar with "View Product" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.bgCardElevated)
                    .border(width = 1.dp, color = AppColors.border)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .scrollSafeClickable(onClick = onViewProduct),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${product.currency} %,d".format(product.price.toLong()),
                    fontSize = 16.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textPrimary
                )

                Button(
                    onClick = onViewProduct,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ShoppingBag,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "View",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = Color.White
                    )
                }
            }

            // Title, location, action
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = product.title,
                    fontSize = 15.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (product.location.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(product.location, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textSecondary)
                    }
                }
                if (product.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = product.description,
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textBody,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onViewProduct,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.ShoppingBag, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View in MarketPoint", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }
            }
        }
    }
}

/**
 * Shared Event Card: When a post shares an event
 */
@Composable
fun SharedEventCard(
    event: Event,
    originalAuthor: User,
    timestamp: String,
    onEventClick: () -> Unit
) {
    val dateParts = remember(event.date) {
        val clean = event.date.trim()
        val tokens = clean.split(" ", ",", "-", "/").filter { it.isNotBlank() }
        val month = tokens.firstOrNull { it.length >= 3 && !it.all { c -> c.isDigit() } }?.take(3)?.uppercase() ?: "EVENT"
        val day = tokens.firstOrNull { it.all { c -> c.isDigit() } && it.length <= 2 } ?: "•"
        Pair(month, day)
    }

    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = BorderStroke(1.dp, AppColors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp)
            .scrollSafeClickable(onClick = onEventClick)
    ) {
        Column {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = originalAuthor.profileImageUrl,
                    contentDescription = originalAuthor.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = originalAuthor.name,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = AppColors.textPrimary
                    )
                    Text(
                        text = "Shared an event • ${PostsApiService.formatRelativeTime(timestamp)}",
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF8B5CF6).copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("EVENT", fontSize = 10.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF8B5CF6))
                }
            }

            // Cover Image with Date Badge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
            ) {
                AsyncImage(
                    model = event.imageUrl,
                    contentDescription = event.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = AppColors.bgCard.copy(alpha = 0.94f)),
                    border = BorderStroke(1.dp, AppColors.border),
                    modifier = Modifier
                        .padding(10.dp)
                        .align(Alignment.TopStart)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(dateParts.first, fontSize = 10.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFF1877F2))
                        Text(dateParts.second, fontSize = 16.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary)
                    }
                }
            }

            // Details
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = event.title,
                    fontSize = 16.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${event.date} • ${event.location}",
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = AppColors.textSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${event.goingCount} attending • ${event.interestedCount} interested",
                    fontSize = 11.sp,
                    fontFamily = InterFontFamily,
                    color = Color(0xFF10B981),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onEventClick,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Event, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Event Details", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }
            }
        }
    }
}

/**
 * Shared Story Card: When a post shares a story
 */
@Composable
fun SharedStoryCard(
    story: Story,
    originalAuthor: User,
    timestamp: String,
    onStoryClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
        border = BorderStroke(1.dp, AppColors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp)
            .scrollSafeClickable(onClick = onStoryClick)
    ) {
        Column {
            // Header with Story Ring
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFEC4899), Color(0xFF8B5CF6)))
                        )
                        .padding(2.dp)
                ) {
                    AsyncImage(
                        model = originalAuthor.profileImageUrl,
                        contentDescription = originalAuthor.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = originalAuthor.name,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = AppColors.textPrimary
                    )
                    Text(
                        text = "Shared a Story • ${PostsApiService.formatRelativeTime(timestamp)}",
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFEC4899).copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("STORY", fontSize = 10.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = Color(0xFFEC4899))
                }
            }

            // Visual Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                if (story.type == "text" || (story.mediaUrl.isBlank() && story.textContent.isNotBlank())) {
                    TextPostBackgroundView(
                        backgroundStyle = story.backgroundStyle,
                        content = story.textContent,
                        modifier = Modifier.fillMaxSize(),
                        isVisible = true,
                        minHeight = 0.dp,
                        defaultFontSizeSp = 18,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
                    )
                } else {
                    AsyncImage(
                        model = story.mediaUrl,
                        contentDescription = "Story Media",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Play icon overlay
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Watch", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }

            // Action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tap to view story",
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.textSecondary
                )
                Button(
                    onClick = onStoryClick,
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1877F2)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Watch Story", fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Special Post: Shared Post Nested Card supporting regular posts, products, events, stories, and songs
 */
@Composable
fun SharedPostNestedCard(
    sharedPost: Post,
    onOpenGallery: (List<String>, Int) -> Unit,
    onOpenProduct: (Product) -> Unit = {},
    onOpenEvent: (Event) -> Unit = {},
    onPlayMusic: (Song) -> Unit = {},
    onStoryClick: ((Story) -> Unit)? = null,
    onOpenGroup: (Long) -> Unit = {}
) {
    if (sharedPost.product != null || sharedPost.postType == "marketplace" || sharedPost.postType == "product") {
        val prod = sharedPost.product ?: Product(
            id = sharedPost.id,
            title = sharedPost.content.ifBlank { "Marketplace Item" },
            price = 50000.0,
            imageUrl = sharedPost.mediaUrl ?: "",
            category = "General",
            location = sharedPost.location ?: "Tanzania",
            description = sharedPost.content,
            seller = sharedPost.author
        )
        SharedProductCard(
            product = prod,
            originalAuthor = sharedPost.author,
            timestamp = sharedPost.timestamp,
            onViewProduct = { onOpenProduct(prod) }
        )
    } else if (sharedPost.event != null || sharedPost.postType == "event") {
        val ev = sharedPost.event ?: Event(
            id = sharedPost.id,
            title = sharedPost.content.ifBlank { "Event" },
            date = "Oct 24, 2026",
            location = sharedPost.location ?: "Tanzania",
            imageUrl = sharedPost.mediaUrl ?: "",
            description = sharedPost.content,
            organizer = sharedPost.author
        )
        SharedEventCard(
            event = ev,
            originalAuthor = sharedPost.author,
            timestamp = sharedPost.timestamp,
            onEventClick = { onOpenEvent(ev) }
        )
    } else if (sharedPost.story != null || sharedPost.postType == "story") {
        val st = sharedPost.story ?: Story(
            id = sharedPost.id,
            author = sharedPost.author,
            mediaUrl = sharedPost.mediaUrl ?: "",
            textContent = sharedPost.content,
            backgroundStyle = sharedPost.backgroundStyle ?: "",
            timestamp = sharedPost.timestamp
        )
        SharedStoryCard(
            story = st,
            originalAuthor = sharedPost.author,
            timestamp = sharedPost.timestamp,
            onStoryClick = { onStoryClick?.invoke(st) }
        )
    } else if (sharedPost.song != null || sharedPost.postType == "music" || sharedPost.postType == "song") {
        val song = sharedPost.song ?: Song(
            id = sharedPost.id.toString(),
            title = sharedPost.content.ifBlank { "Track" },
            artist = sharedPost.author.name,
            audioUrl = sharedPost.mediaUrl ?: "",
            cover = sharedPost.mediaUrl ?: ""
        )
        MusicPostCard(
            song = song,
            onPlay = { onPlayMusic(song) }
        )
    } else {
        // Standard regular post share & shared group post
        var isExpandedSharedText by remember { mutableStateOf(false) }
        val isGroup = sharedPost.groupId != null
        val mediaList = if (sharedPost.mediaUrls.isNotEmpty()) sharedPost.mediaUrls
            else if (!sharedPost.mediaUrl.isNullOrBlank()) listOf(sharedPost.mediaUrl)
            else emptyList()

        Card(
            shape = RoundedCornerShape(0.dp),
            colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
            border = BorderStroke(1.dp, AppColors.borderStrong),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 0.dp, vertical = 6.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // Nested Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isGroup) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .scrollSafeClickable(showIndication = false) { sharedPost.groupId?.let { onOpenGroup(it) } }
                        ) {
                            if (!sharedPost.groupImageUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = sharedPost.groupImageUrl,
                                    contentDescription = sharedPost.groupName ?: "Group",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .align(Alignment.TopStart)
                                        .clip(CircleShape)
                                        .border(1.dp, AppColors.border, CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .align(Alignment.TopStart)
                                        .clip(CircleShape)
                                        .background(Color(0xFF1877F2).copy(alpha = 0.25f))
                                        .border(1.dp, AppColors.border, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Groups,
                                        contentDescription = "Group",
                                        tint = Color(0xFF1877F2),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            FeatheredAvatar(
                                name = sharedPost.author.name,
                                username = sharedPost.author.username,
                                imageUrl = sharedPost.author.profileImageUrl,
                                size = 20.dp,
                                borderWidth = 1.dp,
                                fontSize = 8.sp,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                            )
                        }
                    } else {
                        FeatheredAvatar(
                            name = sharedPost.author.name,
                            username = sharedPost.author.username,
                            imageUrl = sharedPost.author.profileImageUrl,
                            size = 36.dp,
                            borderWidth = 1.dp,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val authorDisplayName = sharedPost.author.name.takeIf { it.isNotBlank() && !it.startsWith("User") }
                                ?: sharedPost.author.username.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                                ?: sharedPost.author.name.ifBlank { "Feathered User" }
                            if (isGroup) {
                                Text(
                                    text = sharedPost.groupName ?: "Group",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = AppColors.textPrimary,
                                    modifier = Modifier.scrollSafeClickable(showIndication = false) { sharedPost.groupId?.let { onOpenGroup(it) } }
                                )
                            } else {
                                Text(
                                    text = authorDisplayName,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = AppColors.textPrimary
                                )
                            }
                            if (sharedPost.author.isVerified) {
                                Spacer(modifier = Modifier.width(4.dp))
                                VerifiedBadge(size = 14.dp)
                            }
                        }
                        if (!sharedPost.feeling.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(1.dp))
                            PostFeelingInlineRow(
                                rawFeeling = sharedPost.feeling,
                                iconSize = 16.dp,
                                fontSize = 12.sp,
                                prefixColor = AppColors.textSecondary,
                                labelColor = AppColors.textPrimary
                            )
                        }
                        Text(
                            text = if (isGroup) {
                                "${sharedPost.author.name} • ${PostsApiService.formatRelativeTime(sharedPost.timestamp)}"
                            } else {
                                PostsApiService.formatRelativeTime(sharedPost.timestamp)
                            },
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textSecondary
                        )
                    }
                }

                val hasSharedMedia = mediaList.isNotEmpty() || !sharedPost.mediaUrl.isNullOrBlank() || sharedPost.videoUrl != null
                val hasSharedBackground = !hasSharedMedia &&
                    !sharedPost.backgroundStyle.isNullOrBlank() &&
                    !sharedPost.backgroundStyle.equals("none", ignoreCase = true) &&
                    !sharedPost.backgroundStyle.equals("null", ignoreCase = true) &&
                    !sharedPost.backgroundStyle.startsWith("style:none") &&
                    !sharedPost.backgroundStyle.startsWith("none|")

                if (hasSharedBackground && sharedPost.content.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextPostBackgroundView(
                        backgroundStyle = sharedPost.backgroundStyle,
                        content = sharedPost.content,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else if (sharedPost.content.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ExpandablePostDescription(
                        text = sharedPost.content,
                        contentPadding = PaddingValues(0.dp),
                        testTagPrefix = "embedded_shared_${sharedPost.id}"
                    )
                }

                if (mediaList.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    MediaGrid(
                        images = mediaList,
                        onImageClick = { idx -> onOpenGallery(mediaList, idx) }
                    )
                }
            }
        }
    }
}

/**
 * Interleaved Widget: People You May Know Section
 */
@Composable
fun PeopleYouMayKnowSection(
    currentUser: User,
    allUsers: List<User>,
    followStates: Map<Long, Boolean> = emptyMap(),
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onFollowToggle: (Long) -> Unit,
    onDismiss: ((Long) -> Unit)? = null,
    onUserClick: (User) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "People You May Know",
                fontSize = 18.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.textPrimary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val pymkRowState = androidx.compose.foundation.lazy.rememberLazyListState()
        ProvideScrollGestureGuard(pymkRowState) {
        LazyRow(
            state = pymkRowState,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(allUsers, key = { it.id }) { user ->
                val isFollowing = followStates[user.id] ?: user.isFollowing
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
                    border = BorderStroke(1.dp, AppColors.border),
                    modifier = Modifier.width(176.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Square profile photo with optional dismiss button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                        ) {
                            com.unera.social.ui.components.SeamlessImage(
                                url = user.profileImageUrl,
                                contentDescription = user.name,
                                contentScale = ContentScale.Crop,
                                loadTier = mediaTier,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .scrollSafeClickable(showIndication = false) { onUserClick(user) }
                            )

                            if (onDismiss != null) {
                                IconButton(
                                    onClick = { onDismiss(user.id) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(26.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = user.name,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp,
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .scrollSafeClickable(showIndication = false) { onUserClick(user) }
                                )
                                if (user.isVerified) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    VerifiedBadge(size = 16.dp)
                                }
                            }

                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Suggested for you",
                                fontSize = 11.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = { onFollowToggle(user.id) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isFollowing) AppColors.bgChip else AppColors.primaryBlue
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = if (isFollowing) AppColors.textPrimary else Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isFollowing) "Following" else "Follow",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isFollowing) AppColors.textPrimary else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Interleaved Widget: Groups You May Join Section
 */
@Composable
fun GroupsYouMayJoinSection(
    groups: List<Group>,
    joinedStates: Map<Long, Boolean>,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onJoinToggle: (Long) -> Unit,
    onGroupClick: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Groups You May Join",
                fontSize = 18.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.textPrimary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val groupsRowState = androidx.compose.foundation.lazy.rememberLazyListState()
        ProvideScrollGestureGuard(groupsRowState) {
        LazyRow(
            state = groupsRowState,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(groups, key = { it.id }) { group ->
                val isJoined = joinedStates[group.id] ?: group.isMember
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AppColors.bgCardElevated),
                    border = BorderStroke(1.dp, AppColors.border),
                    modifier = Modifier
                        .width(236.dp)
                        .scrollSafeClickable { onGroupClick(group.id) }
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Cover Image with Public/Private tag
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                                .scrollSafeClickable(showIndication = false) { onGroupClick(group.id) }
                        ) {
                            if (group.coverImageUrl.isNotBlank()) {
                                com.unera.social.ui.components.SeamlessImage(
                                    url = group.coverImageUrl,
                                    contentDescription = group.name,
                                    contentScale = ContentScale.Crop,
                                    loadTier = mediaTier,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.linearGradient(listOf(Color(0xFF1877F2), Color(0xFF166FE5))))
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .padding(8.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (group.isPrivate) "🔒 Private" else "🌍 Public",
                                    fontSize = 10.sp,
                                    color = Color.White,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        // Info section
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = group.name,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                lineHeight = 23.sp,
                                color = AppColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.scrollSafeClickable(showIndication = false) { onGroupClick(group.id) }
                            )

                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${group.membersCount} members • ${group.category}",
                                fontSize = 11.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = { onJoinToggle(group.id) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isJoined) AppColors.bgChip else AppColors.primaryBlue
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 38.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (isJoined) "Joined" else "Join Group",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isJoined) AppColors.textPrimary else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
