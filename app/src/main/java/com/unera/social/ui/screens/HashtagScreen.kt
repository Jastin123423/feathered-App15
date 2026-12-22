package com.unera.social.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unera.social.data.HashtagDiscussionItem
import com.unera.social.model.*
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.FeatheredIcons
import com.unera.social.ui.components.GalleryViewerDialog
import com.unera.social.ui.components.LocalSocialTextActions
import com.unera.social.ui.components.ProvideScrollGestureGuard
import com.unera.social.ui.components.ReactionsSheetDialog
import com.unera.social.ui.components.ShareBottomSheetDialog
import com.unera.social.ui.components.SocialRichText
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.components.scrollSafeClickable
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

/**
 * HashtagScreen
 *
 * Dedicated topic discovery page for any clicked or searched #hashtag (e.g., #GPT, #Technology).
 * Features:
 * - Header displaying #TagName and live count of public posts & discussions
 * - Latest / Popular shaded filter pills (matching app design language)
 * - Exact FeedScreen WebPostCard rendering with full reactions, discussions, share, save, & gallery preview
 * - Matching discussions/comments section tapping directly into the parent post discussion
 * - Infinite scrolling pagination, loading, empty, and error states
 */
@Composable
fun HashtagScreen(
    displayTag: String,
    canonicalTag: String,
    posts: List<Post>,
    discussions: List<HashtagDiscussionItem>,
    activeSort: String,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    errorMessage: String?,
    currentUser: User,
    isGuest: Boolean,
    savedPostIds: Set<Long>,
    followingIds: Set<Long>,
    pushedPosts: Map<Long, Boolean>,
    onBack: () -> Unit,
    onSelectSort: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onRequestAuth: () -> Unit,
    onLikePost: (Long) -> Unit,
    onReactPost: (Long, String) -> Unit,
    onCommentPost: (Post) -> Unit,
    onSharePost: (Long) -> Unit,
    onSavePost: (Long) -> Unit,
    onProfileClick: (Long) -> Unit,
    onFollow: (Long) -> Unit,
    onOpenGroup: (Long) -> Unit,
    onOpenProduct: (Product) -> Unit,
    onOpenEvent: (Event) -> Unit,
    onPlayMusic: (Song) -> Unit,
    onOpenVideoPost: (Post) -> Unit,
    onStoryClick: (Story) -> Unit,
    onDeletePost: (Long) -> Unit,
    onEditPost: (Long, String) -> Unit,
    onHidePost: (Long) -> Unit,
    onReportPost: (Long, String) -> Unit,
    onPushMore: (Post) -> Unit,
    onLikeComment: (Long, Long) -> Unit,
    onRsvpEvent: (Long, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val listState = rememberLazyListState()
    val knownUsers = LocalSocialTextActions.current.knownUsers
    var activeSection by remember(canonicalTag) { mutableStateOf("posts") } // "posts" or "discussions"

    // PostCard interactive modal states identical to FeedScreen
    var galleryImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var galleryIndex by remember { mutableIntStateOf(0) }
    var activePostForGallery by remember { mutableStateOf<Post?>(null) }
    var reactionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var shareSheetPost by remember { mutableStateOf<Post?>(null) }

    // Trigger infinite scroll pagination near the end of posts
    val shouldLoadMore by remember(posts.size, hasMore, isLoading, isLoadingMore, activeSection) {
        derivedStateOf {
            if (activeSection != "posts" || !hasMore || isLoading || isLoadingMore || posts.isEmpty()) {
                false
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= (listState.layoutInfo.totalItemsCount - 3).coerceAtLeast(0)
            }
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    val totalCount = posts.size + discussions.size
    val subtitleText = buildString {
        append("${posts.size} ${if (posts.size == 1) "post" else "posts"}")
        if (discussions.isNotEmpty()) {
            append(" · ${discussions.size} ${if (discussions.size == 1) "discussion" else "discussions"}")
        }
    }

    val shadedPillBg = if (AppColors.isLight) Color(0xFFF1F5F9) else Color(0xFF1E293B)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("hashtag_screen_$canonicalTag")
    ) {
        // Top Header Bar
        Surface(
            color = AppColors.headerBg,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("hashtag_back_button")
                    ) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back",
                            tint = AppColors.headerIconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AppColors.primaryBlue.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tag,
                            contentDescription = null,
                            tint = AppColors.primaryBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "#$displayTag",
                            color = AppColors.headerText,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = InterFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isLoading && totalCount == 0) "Loading public posts..." else subtitleText,
                            color = AppColors.headerText.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = InterFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("hashtag_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh hashtag",
                            tint = AppColors.headerIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)
            }
        }

        // Filter & Sort Strip (Latest / Popular + Posts / Discussions toggle when discussions exist)
        Surface(
            color = AppColors.bgCard,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HashtagFilterChip(
                        label = "Latest",
                        icon = Icons.Default.Schedule,
                        selected = activeSort == "latest",
                        shadedBg = shadedPillBg,
                        onClick = { onSelectSort("latest") },
                        testTag = "hashtag_sort_latest"
                    )
                    HashtagFilterChip(
                        label = "Popular",
                        icon = Icons.Default.TrendingUp,
                        selected = activeSort == "popular",
                        shadedBg = shadedPillBg,
                        onClick = { onSelectSort("popular") },
                        testTag = "hashtag_sort_popular"
                    )

                    if (discussions.isNotEmpty()) {
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            onClick = {
                                activeSection = if (activeSection == "posts") "discussions" else "posts"
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = if (activeSection == "discussions") {
                                AppColors.primaryBlue.copy(alpha = 0.14f)
                            } else {
                                shadedPillBg
                            },
                            border = BorderStroke(
                                1.dp,
                                if (activeSection == "discussions") AppColors.primaryBlue else AppColors.border
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("hashtag_toggle_discussions")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (activeSection == "discussions") AppColors.primaryBlue else AppColors.textSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (activeSection == "discussions") "Posts (${posts.size})" else "Discussions (${discussions.size})",
                                    color = if (activeSection == "discussions") AppColors.primaryBlue else AppColors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = InterFontFamily
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = AppColors.border, thickness = 1.dp)
            }
        }

        // Main Body
        when {
            isLoading && posts.isEmpty() && discussions.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = "Loading #$displayTag...",
                            color = AppColors.textSecondary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = InterFontFamily
                        )
                    }
                }
            }

            errorMessage != null && posts.isEmpty() && discussions.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tag,
                            contentDescription = null,
                            tint = AppColors.textMuted,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = errorMessage,
                            color = AppColors.textSecondary,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                            fontFamily = InterFontFamily
                        )
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.primaryBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("hashtag_retry_button")
                        ) {
                            Text("Retry", fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        }
                    }
                }
            }

            posts.isEmpty() && discussions.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(AppColors.primaryBlue.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tag,
                                contentDescription = null,
                                tint = AppColors.primaryBlue,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = "No public posts for #$displayTag yet",
                            color = AppColors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            fontFamily = InterFontFamily
                        )
                        Text(
                            text = "Be the first to publish a post or comment using #$displayTag to start the conversation.",
                            color = AppColors.textSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp,
                            fontFamily = InterFontFamily
                        )
                    }
                }
            }

            else -> {
                ProvideScrollGestureGuard(listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    if (activeSection == "discussions" || (posts.isEmpty() && discussions.isNotEmpty())) {
                        item(key = "discussions_header") {
                            Text(
                                text = "Discussions using #$displayTag",
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                        items(discussions, key = { "disc_${it.commentId}" }) { item ->
                            HashtagDiscussionCard(
                                item = item,
                                onProfileClick = onProfileClick,
                                onOpenDiscussion = { onCommentPost(item.parentPost) }
                            )
                        }
                    } else {
                        items(posts, key = { "${it.postType}:${it.id}" }) { rawPost ->
                            val post = remember(rawPost, savedPostIds, knownUsers) {
                                val uId = if (rawPost.userId > 0L) rawPost.userId else rawPost.author.id
                                val matchedUser = if (uId > 0L) knownUsers.find { it.id == uId } else null
                                val withAuthor = if (matchedUser != null) {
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
                                val withShared = if (withAuthor.sharedPost != null) {
                                    val sp = withAuthor.sharedPost
                                    val spUid = if (sp.userId > 0L) sp.userId else sp.author.id
                                    val matchedSp = if (spUid > 0L) knownUsers.find { it.id == spUid } else null
                                    if (matchedSp != null) {
                                        val spRealName = matchedSp.name.ifBlank { matchedSp.username.removePrefix("@") }
                                        val spAuthor = sp.author.copy(
                                            id = matchedSp.id,
                                            name = if (spRealName.isNotBlank() && !spRealName.startsWith("User")) spRealName else sp.author.name,
                                            username = if (matchedSp.username.isNotBlank()) matchedSp.username else sp.author.username,
                                            profileImageUrl = matchedSp.profileImageUrl.ifBlank { sp.author.profileImageUrl },
                                            isVerified = matchedSp.isVerified || sp.author.isVerified,
                                            role = matchedSp.role.ifBlank { sp.author.role }
                                        )
                                        withAuthor.copy(sharedPost = sp.copy(author = spAuthor, userId = matchedSp.id))
                                    } else withAuthor
                                } else withAuthor
                                if (savedPostIds.contains(withShared.id) && !withShared.isSaved) {
                                    withShared.copy(isSaved = true)
                                } else withShared
                            }
                            WebPostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = followingIds.contains(post.author.id) || post.author.isFollowing,
                                onFollowToggle = {
                                    if (isGuest) onRequestAuth() else onFollow(post.author.id)
                                },
                                onLike = {
                                    if (isGuest) onRequestAuth() else onLikePost(post.id)
                                },
                                onReact = { reactionType ->
                                    if (isGuest) onRequestAuth() else onReactPost(post.id, reactionType)
                                },
                                onComment = { onCommentPost(post) },
                                onShare = { shareSheetPost = post },
                                onSave = {
                                    if (isGuest) onRequestAuth() else onSavePost(post.id)
                                },
                                onUserClick = { onProfileClick(post.author.id) },
                                onAuthorClick = { author -> onProfileClick(author.id) },
                                onOpenGallery = { imgs, idx ->
                                    galleryImages = imgs
                                    galleryIndex = idx
                                    activePostForGallery = post
                                },
                                onOpenReactions = { reactionsSheetPost = post },
                                onOpenProduct = onOpenProduct,
                                onOpenEvent = onOpenEvent,
                                onOpenGroup = onOpenGroup,
                                onPlayMusic = onPlayMusic,
                                onOpenVideo = onOpenVideoPost,
                                onStoryClick = onStoryClick,
                                onDeletePost = { postId -> onDeletePost(postId) },
                                onEditPost = { postId, newText -> onEditPost(postId, newText) },
                                onHidePost = { postId -> onHidePost(postId) },
                                onReportPost = { postId, reason -> onReportPost(postId, reason) },
                                onPushMore = onPushMore,
                                pushedPosts = pushedPosts,
                                allUsers = knownUsers,
                                onLikeComment = onLikeComment,
                                onRequestAuth = onRequestAuth,
                                onRsvpEvent = onRsvpEvent
                            )
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(AppColors.bgScreen)
                            )
                        }

                        // Inline preview of matching discussions right after posts if user hasn't switched tabs
                        if (discussions.isNotEmpty()) {
                            item(key = "inline_discussions_section") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(AppColors.bgCard)
                                        .padding(top = 14.dp, bottom = 8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Discussions with #$displayTag (${discussions.size})",
                                            color = AppColors.textPrimary,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = InterFontFamily
                                        )
                                        if (discussions.size > 3) {
                                            Text(
                                                text = "See all",
                                                color = AppColors.primaryBlue,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = InterFontFamily,
                                                modifier = Modifier
                                                    .scrollSafeClickable(showIndication = false) { activeSection = "discussions" }
                                                    .padding(4.dp)
                                            )
                                        }
                                    }
                                    discussions.take(3).forEach { item ->
                                        HashtagDiscussionCard(
                                            item = item,
                                            onProfileClick = onProfileClick,
                                            onOpenDiscussion = { onCommentPost(item.parentPost) }
                                        )
                                    }
                                }
                            }
                        }

                        if (isLoadingMore) {
                            item(key = "hashtag_loading_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = AppColors.primaryBlue,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(28.dp)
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

    // Full Image Gallery Viewer matching FeedScreen
    if (galleryImages.isNotEmpty() && activePostForGallery != null) {
        val currentPost = posts.find { it.id == activePostForGallery!!.id } ?: activePostForGallery!!
        GalleryViewerDialog(
            images = galleryImages,
            initialIndex = galleryIndex,
            post = currentPost,
            onDismiss = {
                galleryImages = emptyList()
                activePostForGallery = null
            },
            onLike = {
                if (isGuest) onRequestAuth() else onLikePost(currentPost.id)
            },
            onReact = { type ->
                if (isGuest) onRequestAuth() else onReactPost(currentPost.id, type)
            },
            onComment = {
                galleryImages = emptyList()
                activePostForGallery = null
                onCommentPost(currentPost)
            },
            onShare = {
                galleryImages = emptyList()
                activePostForGallery = null
                shareSheetPost = currentPost
            },
            onSave = {
                if (isGuest) onRequestAuth() else onSavePost(currentPost.id)
            },
            onReportPost = { postId, reason ->
                onReportPost(postId, reason)
            }
        )
    }

    reactionsSheetPost?.let { rPost ->
        val livePost = posts.find { it.id == rPost.id } ?: rPost
        ReactionsSheetDialog(
            post = livePost,
            allUsers = knownUsers,
            onDismiss = { reactionsSheetPost = null },
            onUserClick = { clickedUser ->
                reactionsSheetPost = null
                onProfileClick(clickedUser.id)
            }
        )
    }

    shareSheetPost?.let { sPost ->
        ShareBottomSheetDialog(
            post = sPost,
            onDismiss = { shareSheetPost = null },
            onShareToFeed = {
                shareSheetPost = null
                if (isGuest) onRequestAuth() else onSharePost(sPost.id)
            },
            onShareToGroup = {
                shareSheetPost = null
                if (isGuest) onRequestAuth() else onSharePost(sPost.id)
            },
            onSendMessage = {
                shareSheetPost = null
                if (isGuest) onRequestAuth() else onSharePost(sPost.id)
            },
            onCopyLink = {
                shareSheetPost = null
                if (isGuest) onRequestAuth() else onSharePost(sPost.id)
            }
        )
    }
}

@Composable
private fun HashtagFilterChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    shadedBg: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) AppColors.primaryBlue else shadedBg,
        border = if (selected) null else BorderStroke(1.dp, AppColors.border),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else AppColors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (selected) Color.White else AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = InterFontFamily
            )
        }
    }
}

@Composable
private fun HashtagDiscussionCard(
    item: HashtagDiscussionItem,
    onProfileClick: (Long) -> Unit,
    onOpenDiscussion: () -> Unit
) {
    Surface(
        color = AppColors.bgCard,
        modifier = Modifier
            .fillMaxWidth()
            .scrollSafeClickable { onOpenDiscussion() }
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.bgInput.copy(alpha = 0.55f))
                .border(1.dp, AppColors.border, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FeatheredAvatar(
                    name = item.comment.author.name,
                    imageUrl = item.comment.author.profileImageUrl,
                    size = 34.dp,
                    username = item.comment.author.username,
                    modifier = Modifier.scrollSafeClickable(showIndication = false) { onProfileClick(item.comment.author.id) }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = item.comment.author.name,
                            color = AppColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = InterFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.comment.author.isVerified) {
                            VerifiedBadge(size = 14.dp)
                        }
                    }
                    Text(
                        text = "${if (item.isReply) "Replied" else "Commented"} on ${item.parentPost.author.name}'s post · ${item.comment.timestamp}",
                        color = AppColors.textSecondary,
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            SocialRichText(
                text = item.comment.text,
                color = AppColors.textBody,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Medium,
                onPlainTextClick = onOpenDiscussion
            )

            if (item.parentPost.content.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Post: ${item.parentPost.content.trim()}",
                    color = AppColors.textMuted,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
