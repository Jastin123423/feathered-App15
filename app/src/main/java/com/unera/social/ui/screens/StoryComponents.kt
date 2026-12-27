package com.unera.social.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.unera.social.data.StoryMusicEngine
import com.unera.social.ui.components.DiscussButton
import com.unera.social.ui.components.FacebookReactionButton
import com.unera.social.ui.components.FacebookReactionSummaryRow
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.Reaction3DIcon
import com.unera.social.ui.components.ReactionsSheetDialog
import com.unera.social.ui.components.ShareBottomSheetDialog
import com.unera.social.ui.components.StoryCommentsBottomSheetDialog
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.components.TextPostBackgroundView
import com.unera.social.ui.components.rememberReactionGifLoader
import com.unera.social.ui.components.saveStoryMediaToPhone
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.model.Post
import com.unera.social.model.Story
import com.unera.social.model.StoryComment
import com.unera.social.model.StoryReactionsData
import com.unera.social.model.StoryViewer
import com.unera.social.model.User
import com.unera.social.model.UserReaction
import com.unera.social.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.unera.social.data.PostsApiService

/**
 * Facebook/Instagram-style grouped story container for a single author.
 * Holds all active stories created by one user so they appear as a single
 * unified story card in trays and play consecutively inside the viewer.
 */
data class UserStoryGroup(
    val authorKey: String,
    val author: User,
    val stories: List<Story>
) {
    val hasUnviewed: Boolean
        get() = stories.any { !it.isViewed }

    val unviewedCount: Int
        get() = stories.count { !it.isViewed }

    /** Preview card shows the first unviewed story, or the newest story if all have been viewed. */
    val coverStory: Story
        get() = stories.firstOrNull { !it.isViewed } ?: stories.last()

    /** Opening the card resumes at the first unviewed story, or replays from the first story. */
    val entryStory: Story
        get() = stories.firstOrNull { !it.isViewed } ?: stories.first()
}

/**
 * Group flat story records by author so each user appears once in the Stories tray
 * and all of their stories play sequentially inside one unified viewer session.
 */
fun groupStoriesByAuthor(
    stories: List<Story>,
    currentUserId: Long = 0L
): List<UserStoryGroup> {
    if (stories.isEmpty()) return emptyList()

    val uniqueStories = stories.distinctBy { it.id }
    val groupedMap = linkedMapOf<String, MutableList<Story>>()

    for (story in uniqueStories) {
        val key = if (story.author.id > 0L) {
            "id_${story.author.id}"
        } else {
            "u_${story.author.username.ifBlank { story.author.name }.trim().lowercase()}"
        }
        groupedMap.getOrPut(key) { mutableListOf() }.add(story)
    }

    val groups = groupedMap.entries.map { (key, list) ->
        // Play a creator's stories chronologically (oldest first -> newest last)
        val chronological = list.sortedBy { it.id }
        val latestAuthor = chronological.last().author
        UserStoryGroup(
            authorKey = key,
            author = latestAuthor,
            stories = chronological
        )
    }

    // Order: Current user's story group first (if any), then unviewed groups, then viewed groups
    return groups.sortedWith(
        compareByDescending<UserStoryGroup> { currentUserId > 0L && it.author.id == currentUserId }
            .thenByDescending { it.hasUnviewed }
            .thenByDescending { it.stories.maxOfOrNull { s -> s.id } ?: 0L }
    )
}

/**
 * Facebook-style segmented story ring around an author's avatar.
 * Renders a solid ring for a single story and distinct segmented arcs for multiple stories
 * (blue for unviewed stories, soft gray for viewed stories).
 */
@Composable
fun StoryGroupAvatarRing(
    author: User,
    stories: List<Story>,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    allowAvatarDownload: Boolean = true,
    modifier: Modifier = Modifier
) {
    val activeBlue = Color(0xFF1877F2)
    val viewedGray = Color(0xFF94A3B8)
    val segmentCount = stories.size.coerceIn(1, 12)
    val ringStrokeDp = 2.5.dp
    val avatarSize = size - 6.dp

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = ringStrokeDp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (segmentCount <= 1) {
                val color = if (stories.firstOrNull()?.isViewed == true) viewedGray else activeBlue
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            } else {
                val gapDegrees = when {
                    segmentCount <= 3 -> 14f
                    segmentCount <= 6 -> 10f
                    else -> 7f
                }
                val sweep = ((360f - gapDegrees * segmentCount) / segmentCount).coerceAtLeast(8f)
                for (i in 0 until segmentCount) {
                    val storyForArc = stories.getOrNull(i)
                    val color = if (storyForArc?.isViewed == true) viewedGray else activeBlue
                    val startAngle = -90f + i * (sweep + gapDegrees) + gapDegrees / 2f
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }

        FeatheredAvatar(
            name = author.name,
            username = author.username,
            imageUrl = if (allowAvatarDownload) author.profileImageUrl else "",
            size = avatarSize,
            borderColor = Color.Transparent,
            borderWidth = 0.dp,
            fontSize = 13.sp
        )
    }
}

/**
 * StoryViewerDialog
 *
 * Fullscreen story viewer matching the web StoryViewer component in Storypage (824000-845000):
 * - Fixed dark backdrop #050B18
 * - Progress bar segments at the top for each story
 * - Header with author avatar, name, time ago, Follow button, mute toggle, viewers eye button, and close (X)
 * - Media display: text story with gradient background, photo/video with aspect fit/cover
 * - Tap left to go previous, tap right to go next, press & hold to pause
 * - Reaction pill tray (like, love, wow, haha, sad, angry)
 * - Bottom action bar: Heart reaction button with count, Comment/Discussion button with count, Share button with count
 * - Viewers sheet when creator clicks the view counter
 * - Discussions / quick reply input
 */
@Composable
fun StoryViewerDialog(
    story: Story,
    allStories: List<Story>,
    currentUser: User,
    onClose: () -> Unit,
    onNextStory: () -> Unit,
    onPrevStory: () -> Unit,
    onReact: (String) -> Unit,
    onDeleteStory: (() -> Unit)? = null,
    onToggleFollow: ((Long) -> Unit)? = null,
    onProfileClick: ((Long) -> Unit)? = null,
    onShare: ((String) -> Unit)? = null,
    isAuthorFollowing: Boolean = story.author.isFollowing,
    storyViewers: List<StoryViewer> = emptyList(),
    onFetchViewers: (() -> Unit)? = null,
    onReportStory: ((String) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    storyComments: List<StoryComment> = emptyList(),
    isCommentsLoading: Boolean = false,
    onFetchComments: (() -> Unit)? = null,
    onAddComment: ((content: String, imageUrl: String?, parentId: Long?) -> Unit)? = null,
    onLikeComment: ((Long) -> Unit)? = null,
    onReactComment: ((Long, String) -> Unit)? = null,
    onToggleHideComment: ((Long, Boolean) -> Unit)? = null,
    onDeleteComment: ((Long) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequireAuth: () -> Unit = {},
    storyReactionsData: StoryReactionsData? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // Group progress segments strictly by the current story's author (Facebook/Instagram style)
    val authorStories = remember(allStories, story.id, story.author.id, story.author.username) {
        val sameAuthor = allStories.filter { candidate ->
            if (story.author.id > 0L) {
                candidate.author.id == story.author.id
            } else {
                candidate.author.username.equals(story.author.username, ignoreCase = true)
            }
        }
        if (sameAuthor.any { it.id == story.id }) sameAuthor else listOf(story)
    }
    val currentIndex = authorStories.indexOfFirst { it.id == story.id }.let { if (it >= 0) it else 0 }
    val isOwner = currentUser.id == story.author.id
    val isAdmin = currentUser.role.equals("admin", ignoreCase = true)
    val canSaveStoryMedia = !story.type.equals("text", ignoreCase = true) && story.mediaUrl.isNotBlank()
    val isVideoStory = story.type.equals("video", ignoreCase = true) ||
        story.mediaUrl.substringBefore('?').lowercase().let {
            it.endsWith(".mp4") || it.endsWith(".mov") || it.endsWith(".webm") ||
                it.endsWith(".mkv") || it.endsWith(".m4v")
        }

    var isPaused by remember { mutableStateOf(false) }
    var progress by remember(story.id) { mutableFloatStateOf(0f) }
    // Ensure story music starts unmuted for everyone, especially story owner and admin
    var isMuted by remember(story.id, isOwner, isAdmin) { mutableStateOf(false) }
    var showReactionsTray by remember { mutableStateOf(false) }
    var showReactionsSheet by remember { mutableStateOf(false) }
    var showViewersSheet by remember { mutableStateOf(false) }
    var showCommentSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isSavingStory by remember(story.id) { mutableStateOf(false) }
    val isStoryReacted = story.myReaction != null || story.isLiked

    val mappedStoryReactions = remember(storyReactionsData) {
        storyReactionsData?.reactions?.map { r ->
            UserReaction(
                userId = r.userId,
                userName = r.name,
                userAvatar = r.profileImageUrl,
                type = r.type
            )
        } ?: emptyList()
    }

    val effectivePaused = isPaused || showReactionsTray || showReactionsSheet || showViewersSheet || showCommentSheet || showShareSheet || showMoreMenu || showDeleteConfirmDialog

    val resolvedMusicUrl = remember(story.musicUrl) {
        StoryMusicEngine.resolveStoryMusicUrl(story.musicUrl)
    }
    val isMusicBuffering by StoryMusicEngine.isActiveBuffering.collectAsState()

    DisposableEffect(Unit) {
        onDispose {
            StoryMusicEngine.closeViewerSession()
        }
    }

    LaunchedEffect(story.id, resolvedMusicUrl) {
        if (resolvedMusicUrl.isNotBlank()) {
            // Never start muted for owner, admin, or viewer
            isMuted = false
        }
        val nextStory = StoryMusicEngine.findNextStoryForPreload(story, allStories)
        StoryMusicEngine.openStory(
            context = context,
            story = story,
            nextStory = nextStory,
            startPaused = effectivePaused,
            startMuted = if (resolvedMusicUrl.isNotBlank()) false else isMuted
        )
    }

    LaunchedEffect(effectivePaused, isMuted, resolvedMusicUrl) {
        if (resolvedMusicUrl.isNotBlank()) {
            StoryMusicEngine.setPlaybackControls(paused = effectivePaused, muted = isMuted)
        }
    }

    // Auto-advance progress timer (paused if held down, modal open, or audio briefly buffering)
    LaunchedEffect(story.id, effectivePaused, resolvedMusicUrl) {
        if (!effectivePaused) {
            val stepMs = 50L
            val totalMs = if (resolvedMusicUrl.isNotBlank()) 15000L else 5000L
            val increment = stepMs.toFloat() / totalMs.toFloat()
            var consecutiveBufferWaitMs = 0L
            while (progress < 1f) {
                delay(stepMs)
                if (!effectivePaused) {
                    val waitingForAudio = resolvedMusicUrl.isNotBlank() &&
                        isMusicBuffering &&
                        consecutiveBufferWaitMs < 3_500L
                    if (waitingForAudio) {
                        consecutiveBufferWaitMs += stepMs
                    } else {
                        consecutiveBufferWaitMs = 0L
                        progress = (progress + increment).coerceAtMost(1f)
                    }
                }
            }
            if (progress >= 1f) {
                onNextStory()
            }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("story_viewer_dialog")
        ) {
            // Main Story Content Container (max-w 480dp on tablet, full on mobile)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 480.dp)
                    .align(Alignment.Center)
                    .background(Color.Black)
                    // Gesture detection: Left tap = prev, Right tap = next, Long press = pause
                    .pointerInput(story.id) {
                        detectTapGestures(
                            onPress = {
                                isPaused = true
                                tryAwaitRelease()
                                isPaused = false
                            },
                            onTap = { offset ->
                                val width = size.width
                                if (offset.x < width * 0.35f) {
                                    onPrevStory()
                                } else if (offset.x > width * 0.65f) {
                                    onNextStory()
                                } else {
                                    isPaused = !isPaused
                                }
                            }
                        )
                    }
            ) {
                // 1. Story Media Display
                StoryMediaContent(
                    story = story,
                    modifier = Modifier.fillMaxSize()
                )

                // Top Gradient Overlay for readability
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.85f),
                                    Color.Black.copy(alpha = 0.35f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                // Bottom Gradient Overlay for action bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.78f),
                                    Color.Black
                                )
                            )
                        )
                )

                // 2. Story Progress Bars (one segment per story in this user's story group)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .statusBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    authorStories.forEachIndexed { index, _ ->
                        val segProgress = when {
                            index < currentIndex -> 1f
                            index == currentIndex -> progress
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(segProgress)
                                    .background(Color.White)
                            )
                        }
                    }
                }

                // 3. Top Header Bar: Avatar, Name (20sp) + Follow on same line, Mute, Close (no shade, 21dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 26.dp)
                        .statusBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Author info
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        FeatheredAvatar(
                            name = story.author.name,
                            username = story.author.username,
                            imageUrl = story.author.profileImageUrl,
                            size = 44.dp,
                            borderColor = Color(0xFF1877F2),
                            borderWidth = 2.dp,
                            fontSize = 16.sp,
                            onClick = {
                                isPaused = true
                                onProfileClick?.invoke(story.author.id)
                            }
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .clickable {
                                            isPaused = true
                                            onProfileClick?.invoke(story.author.id)
                                        }
                                ) {
                                    Text(
                                        text = story.author.name,
                                        fontFamily = InterFontFamily,
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (story.author.isVerified) {
                                        VerifiedBadge(size = 16.dp)
                                    }
                                }

                                // Follow button in the exact same horizontal line as Name
                                if (!isOwner && onToggleFollow != null) {
                                    val following = isAuthorFollowing || story.author.isFollowing
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onToggleFollow(story.author.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (following) Color(0xFF1E293B) else Color(0xFF1877F2)
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("story_follow_btn")
                                    ) {
                                        Icon(
                                            imageVector = if (following) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                            contentDescription = null,
                                            tint = if (following) Color(0xFFF8FAFC) else Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (following) "Following" else "Follow",
                                            fontFamily = InterFontFamily,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            color = if (following) Color(0xFFF8FAFC) else Color.White
                                        )
                                    }
                                }
                            }

                            val displayMusicLabel = remember(story.musicTitle, resolvedMusicUrl) {
                                story.musicTitle?.trim().takeUnless { it.isNullOrEmpty() }
                                    ?: if (resolvedMusicUrl.isNotBlank()) "Original Audio" else ""
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = PostsApiService.formatRelativeTime(story.timestamp),
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(
                                        shadow = Shadow(
                                            color = Color.Black.copy(alpha = 0.65f),
                                            offset = Offset(0f, 1f),
                                            blurRadius = 3f
                                        )
                                    )
                                )
                                if (displayMusicLabel.isNotBlank()) {
                                    Text(
                                        text = "•",
                                        fontFamily = InterFontFamily,
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 11.sp
                                    )
                                    StoryInlineMovingMusic(
                                        title = displayMusicLabel,
                                        isPlaying = !effectivePaused,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                            }
                        }
                    }

                    // Top-right controls: Mute toggle & unshaded Close (X) button
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (resolvedMusicUrl.isNotBlank() || !story.musicTitle.isNullOrBlank()) {
                            IconButton(
                                onClick = { isMuted = !isMuted },
                                modifier = Modifier.testTag("story_mute_btn")
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Close (X) button with no background shade
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("close_story_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }

                // 5. Bottom Action Bar: React, Discuss, and Share matching FeedScreen exactly
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                        .navigationBarsPadding()
                ) {
                    // Interaction counts summary row
                    if (story.reactionsCount > 0 || story.commentsCount > 0 || story.sharesCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (story.reactionsCount > 0) {
                                FacebookReactionSummaryRow(
                                    likesCount = story.reactionsCount,
                                    reactions = mappedStoryReactions,
                                    onOpenReactions = {
                                        isPaused = true
                                        showReactionsSheet = true
                                    },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = InterFontFamily,
                                    abbreviateLabel = true,
                                    textColor = Color.White,
                                    modifier = Modifier.testTag("story_reactions_summary")
                                )
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (story.commentsCount > 0) {
                                    Text(
                                        text = "${formatCount(story.commentsCount)} Discuss..",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.clickable {
                                            isPaused = true
                                            showCommentSheet = true
                                        }
                                    )
                                }
                                if (story.sharesCount > 0) {
                                    Text(
                                        text = "${formatCount(story.sharesCount)} Shares",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.clickable {
                                            isPaused = true
                                            showShareSheet = true
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.14f),
                        thickness = 1.dp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    // Main Action Row: React, Discuss, Share grouped closely on left (matching FeedScreen),
                    // with Three White Bold Dots menu on right corner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            FacebookReactionButton(
                                isLiked = isStoryReacted,
                                myReaction = story.myReaction,
                                likesCount = story.reactionsCount,
                                onLike = {
                                    onReact("like")
                                },
                                onReact = { reactionType ->
                                    onReact(reactionType)
                                },
                                showReactionDock = showReactionsTray,
                                onToggleReactionDock = { showReactionsTray = it },
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                unlikedTint = Color.White,
                                modifier = Modifier.testTag("story_react_btn")
                            )

                            DiscussButton(
                                commentCount = story.commentsCount,
                                onClick = {
                                    isPaused = true
                                    showCommentSheet = true
                                },
                                testTag = "story_discuss_btn",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily,
                                defaultTint = Color.White
                            )

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        isPaused = true
                                        showShareSheet = true
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("story_share_btn"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Send,
                                    contentDescription = "Share",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer(rotationZ = -35f)
                                )
                                if (story.sharesCount > 0) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = formatCount(story.sharesCount),
                                        color = Color.White,
                                        fontSize = 19.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Three White Bold Dots Menu on right corner
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { showMoreMenu = true }
                                    .testTag("story_more_menu_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    repeat(3) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(Color.White)
                                        )
                                    }
                                }
                            }

                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = Color(0xFF18181B),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Visibility,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Views (${story.viewsCount})",
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        isPaused = true
                                        if (isAdmin) {
                                            onFetchViewers?.invoke()
                                        }
                                        showViewersSheet = true
                                    },
                                    modifier = Modifier.testTag("story_menu_views")
                                )

                                // Save Story to phone under Feathered (shown for non-text-background photo/video stories)
                                if (canSaveStoryMedia) {
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Download,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = if (isSavingStory) "Saving..." else "Save",
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        },
                                        enabled = !isSavingStory,
                                        onClick = {
                                            showMoreMenu = false
                                            isSavingStory = true
                                            Toast.makeText(
                                                context,
                                                "Saving story to your phone...",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            coroutineScope.launch {
                                                val result = saveStoryMediaToPhone(
                                                    context = context,
                                                    mediaUrl = story.mediaUrl,
                                                    isVideo = isVideoStory
                                                )
                                                isSavingStory = false
                                                result.onSuccess {
                                                    Toast.makeText(
                                                        context,
                                                        "Story saved to your phone under Feathered!",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(
                                                        context,
                                                        err.message ?: "Could not save story",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        },
                                        modifier = Modifier.testTag("story_menu_save")
                                    )
                                }

                                if (isOwner && currentUser.id > 0L && onDeleteStory != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = null,
                                                    tint = Color(0xFFF43F5E),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Delete",
                                                    color = Color(0xFFF43F5E),
                                                    fontSize = 14.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            showDeleteConfirmDialog = true
                                        },
                                        modifier = Modifier.testTag("story_menu_delete")
                                    )
                                }

                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Flag,
                                                contentDescription = null,
                                                tint = Color(0xFFFBBF24),
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Report",
                                                color = Color(0xFFFBBF24),
                                                fontSize = 14.sp,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onReportStory?.invoke("Inappropriate content")
                                        Toast.makeText(
                                            context,
                                            "Thank you. This report has been submitted to moderators.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    },
                                    modifier = Modifier.testTag("story_menu_report")
                                )
                            }
                        }
                    }
                }
            }

            // 6. Story Viewers Modal Sheet (names & reactions visible to admin only; non-admin sees count)
            if (showViewersSheet) {
                val resolvedViewers = remember(storyViewers, story.viewers, isAdmin) {
                    if (!isAdmin) {
                        emptyList()
                    } else if (storyViewers.isNotEmpty()) {
                        storyViewers
                    } else {
                        story.viewers.map { u ->
                            StoryViewer(
                                id = u.id,
                                storyId = story.id,
                                userId = u.id,
                                name = u.name,
                                username = u.username,
                                profileImageUrl = u.profileImageUrl,
                                isVerified = u.isVerified,
                                role = u.role
                            )
                        }
                    }
                }
                StoryViewersModal(
                    viewers = resolvedViewers,
                    totalViews = if (isAdmin) maxOf(story.viewsCount, resolvedViewers.size) else story.viewsCount,
                    isAdmin = isAdmin,
                    onDismiss = {
                        showViewersSheet = false
                        isPaused = false
                    },
                    onProfileClick = onProfileClick
                )
            }

            // 6b. Story Reactions Sheet (with 3D reaction icons)
            if (showReactionsSheet) {
                val reactionsPostProxy = remember(story, mappedStoryReactions) {
                    Post(
                        id = story.id,
                        userId = story.author.id,
                        author = story.author,
                        content = story.textContent,
                        timestamp = story.timestamp,
                        postType = "story",
                        story = story,
                        likesCount = story.reactionsCount,
                        reactions = mappedStoryReactions
                    )
                }
                ReactionsSheetDialog(
                    post = reactionsPostProxy,
                    allUsers = allUsers,
                    onDismiss = {
                        showReactionsSheet = false
                        isPaused = false
                    },
                    onUserClick = { user ->
                        showReactionsSheet = false
                        isPaused = false
                        onProfileClick?.invoke(user.id)
                    }
                )
            }

            // 7. Story Comments / Discussion Bottom Sheet (exact ReelVideo comment panel)
            if (showCommentSheet) {
                StoryCommentsBottomSheetDialog(
                    story = story,
                    currentUser = currentUser,
                    storyComments = storyComments,
                    isLoading = isCommentsLoading,
                    isGuest = isGuest,
                    onRequireAuth = onRequireAuth,
                    onDismiss = {
                        showCommentSheet = false
                        isPaused = false
                    },
                    onRefreshComments = {
                        onFetchComments?.invoke()
                    },
                    onAddComment = { content, imageUrl, parentId ->
                        onAddComment?.invoke(content, imageUrl, parentId)
                    },
                    onLikeComment = { commentId ->
                        onLikeComment?.invoke(commentId)
                    },
                    onReactComment = { commentId, reactionType ->
                        onReactComment?.invoke(commentId, reactionType) ?: onLikeComment?.invoke(commentId)
                    },
                    onToggleHideComment = { commentId, hide ->
                        onToggleHideComment?.invoke(commentId, hide)
                    },
                    onDeleteComment = { commentId ->
                        onDeleteComment?.invoke(commentId)
                    },
                    onProfileClick = { user ->
                        showCommentSheet = false
                        isPaused = false
                        onProfileClick?.invoke(user.id)
                    },
                    allUsers = allUsers
                )
            }

            // 8. Story Share Bottom Sheet Modal
            if (showShareSheet) {
                val sharePostProxy = remember(story) {
                    Post(
                        id = story.id,
                        userId = story.author.id,
                        author = story.author,
                        content = story.textContent,
                        timestamp = story.timestamp,
                        mediaUrl = story.mediaUrl.ifBlank { null },
                        backgroundStyle = story.backgroundStyle,
                        likesCount = story.reactionsCount,
                        commentsCount = story.commentsCount,
                        sharesCount = story.sharesCount
                    )
                }
                ShareBottomSheetDialog(
                    post = sharePostProxy,
                    onDismiss = {
                        showShareSheet = false
                        isPaused = false
                    },
                    onShareToFeed = {
                        showShareSheet = false
                        isPaused = false
                        onShare?.invoke("feed")
                    },
                    onShareToGroup = {
                        showShareSheet = false
                        isPaused = false
                        onShare?.invoke("group")
                    },
                    onSendMessage = {
                        showShareSheet = false
                        isPaused = false
                        onShare?.invoke("message")
                    },
                    onCopyLink = {
                        showShareSheet = false
                        isPaused = false
                        runCatching {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(
                                    "Story link",
                                    "https://featheredsocial.site/stories/${story.id}"
                                )
                            )
                            Toast.makeText(context, "Story link copied!", Toast.LENGTH_SHORT).show()
                        }
                        onShare?.invoke("copy")
                    }
                )
            }

            if (showDeleteConfirmDialog) {
                AlertDialog(
                    onDismissRequest = { showDeleteConfirmDialog = false },
                    containerColor = Color(0xFF1C1C1E),
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            tint = Color(0xFFF43F5E),
                            modifier = Modifier.size(28.dp)
                        )
                    },
                    title = {
                        Text(
                            text = "Delete Story?",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    },
                    text = {
                        Text(
                            text = "This story and all its views and reactions will be permanently deleted.",
                            fontFamily = InterFontFamily,
                            color = Color(0xFFCBD5E1),
                            fontSize = 14.sp
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showDeleteConfirmDialog = false
                                onDeleteStory?.invoke()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFE11D48),
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("confirm_delete_story_btn")
                        ) {
                            Text("Delete", fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteConfirmDialog = false }) {
                            Text("Cancel", fontFamily = InterFontFamily, color = Color(0xFF94A3B8))
                        }
                    }
                )
            }
        }
    }
}

/**
 * Story Media View: Handles Text stories (with vibrant background) or Photo/Video stories
 */
@Composable
private fun StoryMediaContent(
    story: Story,
    modifier: Modifier = Modifier
) {
    if (story.type == "text" || story.mediaUrl.isBlank()) {
        TextPostBackgroundView(
            backgroundStyle = story.backgroundStyle,
            content = story.textContent.ifBlank { "Sharing moments on Unera ✨" },
            modifier = modifier.fillMaxSize(),
            isVisible = true,
            minHeight = 0.dp,
            defaultFontSizeSp = 28,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 104.dp)
        )
    } else {
        // Pure black dark cinema backdrop (matching Videos / ReelsScreen)
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = story.mediaUrl,
                contentDescription = "Story Media",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Story Viewers Modal Sheet
 * Matches web Viewers Dialog in StoryViewer.tsx
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewersModal(
    viewers: List<StoryViewer>,
    totalViews: Int,
    isAdmin: Boolean = false,
    onDismiss: () -> Unit,
    onProfileClick: ((Long) -> Unit)? = null
) {
    val viewersGifLoader = rememberReactionGifLoader()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121212),
        contentColor = Color.White,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color(0xFF333333)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = Color(0xFF1877F2),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isAdmin) "Story Viewers ($totalViews)" else "Views ($totalViews)",
                        fontFamily = InterFontFamily,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color(0xFF94A3B8)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!isAdmin) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF1C1C1E),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = if (totalViews == 1) "1 View" else "$totalViews Views",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Only story admins can see viewer names and reactions.",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (viewers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No viewers yet. Viewers and reactions will appear here.",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = Color(0xFF94A3B8),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 350.dp)
                ) {
                    items(viewers, key = { it.userId }) { viewer ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDismiss()
                                    onProfileClick?.invoke(viewer.userId)
                                }
                                .padding(vertical = 6.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            FeatheredAvatar(
                                name = viewer.name,
                                username = viewer.username,
                                imageUrl = viewer.profileImageUrl,
                                size = 44.dp,
                                fontSize = 16.sp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = viewer.name,
                                        fontFamily = InterFontFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (viewer.isVerified) {
                                        VerifiedBadge(size = 13.dp)
                                    }
                                }
                                Text(
                                    text = "@${viewer.username}",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 12.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                            if (!viewer.reaction.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF1E293B)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Reaction3DIcon(
                                            type = viewer.reaction,
                                            size = 16.dp,
                                            gifLoader = viewersGifLoader
                                        )
                                        Text(
                                            text = viewer.reaction.replaceFirstChar { it.uppercase() },
                                            fontFamily = InterFontFamily,
                                            fontSize = 11.sp,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "Viewed",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    color = Color(0xFF38BDF8),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * Borderless, card-free inline moving music ticker rendered beside the story timestamp.
 * Continuously glides horizontally with soft edge fades and pauses cleanly when the story pauses.
 */
@Composable
private fun StoryInlineMovingMusic(
    title: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val textStyle = remember {
        TextStyle(
            fontFamily = InterFontFamily,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.72f),
                offset = Offset(0f, 1f),
                blurRadius = 4f
            )
        )
    }
    val density = LocalDensity.current
    val gapPx = with(density) { 26.dp.toPx() }
    var textWidthPx by remember(title) { mutableIntStateOf(0) }
    var offsetPx by remember(title) { mutableFloatStateOf(0f) }

    // Silky-smooth continuous marquee glide (reads offsetPx inside placement only -> zero recomposition per frame)
    LaunchedEffect(title, textWidthPx, isPlaying) {
        if (!isPlaying || textWidthPx <= 0) return@LaunchedEffect
        val speedPxPerSec = with(density) { 34.dp.toPx() }
        val cyclePx = textWidthPx.toFloat() + gapPx
        var lastFrameNs = withFrameNanos { it }
        while (true) {
            val frameNs = withFrameNanos { it }
            val dtSec = ((frameNs - lastFrameNs).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNs = frameNs
            offsetPx = (offsetPx + speedPxPerSec * dtSec) % cyclePx
        }
    }

    val noteTransition = rememberInfiniteTransition(label = "story_music_note")
    val noteScale by noteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 560, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "story_music_note_scale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier.testTag("story_inline_music_ticker")
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = "Story music",
            tint = Color.White,
            modifier = Modifier
                .size(13.dp)
                .graphicsLayer {
                    val s = if (isPlaying) noteScale else 1f
                    scaleX = s
                    scaleY = s
                }
        )
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val edgeWidth = 8.dp.toPx().coerceAtMost(size.width * 0.22f)
                    if (edgeWidth > 0f) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, Color.Black),
                                startX = 0f,
                                endX = edgeWidth
                            ),
                            blendMode = BlendMode.DstIn
                        )
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startX = size.width - edgeWidth,
                                endX = size.width
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
                .clipToBounds()
        ) {
            Layout(
                content = {
                    Text(
                        text = title,
                        style = textStyle,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = title,
                        style = textStyle,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            ) { measurables, constraints ->
                val unconstrained = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
                val first = measurables[0].measure(unconstrained)
                val second = measurables[1].measure(unconstrained)
                if (textWidthPx != first.width) {
                    textWidthPx = first.width
                }
                val viewportWidth = first.width
                    .coerceAtMost(constraints.maxWidth)
                    .coerceAtLeast(constraints.minWidth)
                val height = first.height
                val cycle = (first.width + gapPx.toInt()).coerceAtLeast(1)
                layout(viewportWidth, height) {
                    val shift = offsetPx.toInt() % cycle
                    first.placeRelative(x = -shift, y = 0)
                    second.placeRelative(x = cycle - shift, y = 0)
                }
            }
        }
    }
}


