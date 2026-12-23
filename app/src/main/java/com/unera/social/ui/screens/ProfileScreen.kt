package com.unera.social.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.ProvideScrollGestureGuard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.unera.social.data.PostsApiService
import com.unera.social.data.SongsApiService
import com.unera.social.model.*
import com.unera.social.ui.components.InstagramVideoCard
import com.unera.social.ui.components.GalleryViewerDialog
import com.unera.social.ui.components.AdminBackgroundStudioCard
import com.unera.social.ui.components.ReactionsSheetDialog
import com.unera.social.ui.components.ShareBottomSheetDialog
import com.unera.social.ui.navigation.DestinationType
import com.unera.social.ui.navigation.LocalSmartNavigationController
import com.unera.social.ui.theme.*
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/**
 * 1:1 Parity with Web UserProfile.tsx
 * Supports:
 * - Cover photo with edit overlay button
 * - Overlapping circular avatar with camera edit button
 * - Admin/Moderation controls & popover actions (Verify/Unverify, Suspend 7d/30d/Manual, Unsuspend, Role toggle, Soft delete)
 * - Suspension banner with active expiry & reason
 * - Follow / Following toggle with real-time counters
 * - "Things in common" block
 * - Tabs: Posts, Videos, Photos, About, Followers
 * - Photos 3-column media grid with lightbox expansion
 * - Videos 2/3-column grid with views badges
 * - About section: Work, Education, Location, Website with Edit Details Modal
 * - Followers grid with avatar and profile click
 * - Full EditProfileModal dialog (Bio, Work, Education, Location, Website)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    user: User,
    currentUser: User,
    allUsers: List<User> = emptyList(),
    profileFollowers: List<User> = emptyList(),
    profileFollowersTotalCount: Int = user.followersCount,
    isFollowersLoading: Boolean = false,
    isLoadingMoreFollowers: Boolean = false,
    followingIds: Set<Long> = emptySet(),
    onLoadProfileFollowers: ((Long) -> Unit)? = null,
    onLoadMoreProfileFollowers: ((Long) -> Unit)? = null,
    onSearchProfileFollowers: ((Long) -> Unit)? = null,
    allPosts: List<Post> = emptyList(),
    allReels: List<Reel> = emptyList(),
    allStories: List<Story> = emptyList(),
    allProducts: List<Product> = emptyList(),
    allSongs: List<Song> = emptyList(),
    currentAudioTrack: AudioTrack? = null,
    isPlayingAudio: Boolean = false,
    likedTrackKeys: Set<String> = emptySet(),
    trackPlays: Map<String, Long> = emptyMap(),
    onPlaySong: ((Song) -> Unit)? = null,
    onToggleLikeSong: ((String) -> Unit)? = null,
    onDeleteSong: ((String) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequestAuth: () -> Unit = {},
    onLikePost: (Long) -> Unit = {},
    onReactPost: ((Long, String) -> Unit)? = null,
    onReactPostItem: ((Post, String) -> Unit)? = null,
    onCommentPost: (Post) -> Unit = {},
    onSavePost: (Long) -> Unit = {},
    onSharePost: (Long) -> Unit = {},
    onSharePostItem: ((Post) -> Unit)? = null,
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    onOpenProduct: (Product) -> Unit = {},
    onDeleteProduct: ((Long) -> Unit)? = null,
    onUpdateUserDetails: (bio: String, work: String, education: String, location: String, website: String) -> Unit = { _, _, _, _, _ -> },
    onUpdateCoverImage: ((Uri) -> Unit)? = null,
    onFollowUser: (Long) -> Unit = {},
    onProfileClick: (User) -> Unit = {},
    onMessageUser: (User) -> Unit = {},
    onAddStoryClick: () -> Unit = {},
    onVerifyUser: (Long) -> Unit = {},
    onSuspendUser: (userId: Long, duration: String, reason: String) -> Unit = { _, _, _ -> },
    onUnsuspendUser: (Long) -> Unit = {},
    onToggleModeratorRole: (Long) -> Unit = {},
    onDeletePost: ((Long) -> Unit)? = null,
    onEditPost: ((Long, String) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    pushedPosts: Map<Long, Boolean> = emptyMap(),
    onOpenVideo: ((Post) -> Unit)? = null,
    initialTab: String = "Posts",
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isMe = user.id == currentUser.id
    val isAdminOrMod = currentUser.role == "admin" || currentUser.role == "moderator"

    val coverPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            onUpdateCoverImage?.invoke(uri)
        }
    }

    val normalizedInitialTab = remember(initialTab) {
        if (initialTab.equals("Shop", ignoreCase = true)) "Market" else initialTab
    }
    var selectedTab by remember(normalizedInitialTab, user.id) { mutableStateOf(normalizedInitialTab) }
    LaunchedEffect(normalizedInitialTab, user.id) {
        selectedTab = normalizedInitialTab
    }
    var showEditProfileModal by remember { mutableStateOf(false) }
    var showAnalyticsDashboard by remember { mutableStateOf(false) }
    var showModActionsMenu by remember { mutableStateOf(false) }
    var showProfileOptionsMenu by remember { mutableStateOf(false) }
    var showSuspendDialog by remember { mutableStateOf(false) }
    var suspendDuration by remember { mutableStateOf("week") }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var lightboxImage by remember { mutableStateOf<String?>(null) }
    var galleryState by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var activePostForGallery by remember { mutableStateOf<Post?>(null) }
    var reactionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var shareSheetPost by remember { mutableStateOf<Post?>(null) }

    val clipboardManager = LocalClipboardManager.current
    val navController = LocalSmartNavigationController.current

    val userPosts = remember(allPosts, user.id) {
        allPosts.filter { it.author.id == user.id }
    }
    val userPhotos = remember(userPosts) {
        userPosts.filter { !it.mediaUrl.isNullOrBlank() }
    }
    val userReels = remember(allReels, user.id) {
        allReels.filter { it.author.id == user.id }
    }
    val userProducts = remember(allProducts, userPosts, user.id) {
        val fromMarketplace = allProducts.filter { it.seller.id == user.id }
        val fromPosts = userPosts.filter { it.author.id == user.id }.mapNotNull { it.product }
        (fromMarketplace + fromPosts).distinctBy { it.id }
    }
    val userMarketPosts = remember(allProducts, userPosts, user.id) {
        val fromPosts = userPosts.filter { post ->
            post.product != null || post.postType == "product" || post.postType == "marketplace"
        }.map { post ->
            val liveProd = post.product?.let { p -> allProducts.find { it.id == p.id } ?: p }
            if (liveProd != null) post.copy(product = liveProd) else post
        }
        val existingProductIds = fromPosts.mapNotNull { it.product?.id ?: it.id }.toSet()
        val fromMarketplace = allProducts
            .filter { it.seller.id == user.id && it.id !in existingProductIds }
            .map { it.toPost() }
        fromPosts + fromMarketplace
    }
    val userSongs = remember(allSongs, user.id) {
        allSongs.filter { it.uploaderId == user.id }
    }
    val userMusicPosts = remember(allSongs, userPosts, user.id, likedTrackKeys) {
        val fromPosts = userPosts.filter { post ->
            post.song != null || post.postType == "music" || post.postType == "song"
        }.map { post ->
            val rawSong = post.song
            val matchedSong = if (rawSong != null) {
                allSongs.find { it.id == rawSong.id } ?: rawSong
            } else {
                allSongs.find { it.id == post.id.toString() }
            }
            val songObj = matchedSong ?: rawSong
            val isLikedTrack = songObj != null && ("music:${songObj.id}" in likedTrackKeys)
            post.copy(
                song = songObj,
                isLiked = post.isLiked || isLikedTrack,
                myReaction = post.myReaction ?: if (isLikedTrack) "like" else null
            )
        }
        val existingSongIds = fromPosts.mapNotNull { it.song?.id }.toSet()
        val fromSongs = userSongs
            .filter { it.id !in existingSongIds }
            .map { song ->
                song.toPost(
                    author = user,
                    isLiked = "music:${song.id}" in likedTrackKeys
                )
            }
        fromPosts + fromSongs
    }
    val userVideoPosts = remember(userPosts, userReels) {
        val fromPosts = userPosts.filter { post ->
            post.postType == "video" || post.postType == "reel" ||
            post.mediaType == "video" ||
            !post.videoUrl.isNullOrBlank() ||
            (post.mediaUrl?.let { PostsApiService.isValidVideoUrl(it) } == true)
        }
        val fromReels = userReels.map { reel ->
            Post(
                id = reel.id,
                author = reel.author,
                content = reel.caption,
                videoUrl = reel.videoUrl,
                mediaUrl = reel.videoUrl,
                mediaType = "video",
                postType = "video",
                createdAt = "Recently",
                likesCount = reel.likesCount,
                commentsCount = reel.commentsCount,
                sharesCount = reel.sharesCount,
                isLiked = reel.isLiked,
                isSaved = reel.isSaved
            )
        }.filter { reelPost -> fromPosts.none { it.id == reelPost.id } }
        fromPosts + fromReels
    }
    val availableTabs = remember {
        listOf("Posts", "Videos", "Music", "Market", "Photos", "About", "Followers")
    }
    val isFollowing = user.isFollowing

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            kotlinx.coroutines.delay(3000)
            toastMessage = null
        }
    }

    BackHandler(enabled = showAnalyticsDashboard) {
        showAnalyticsDashboard = false
    }

    if (showAnalyticsDashboard) {
        AnalyticsDashboardScreen(
            currentUser = currentUser,
            userPosts = userPosts,
            onBack = { showAnalyticsDashboard = false }
        )
        return
    }

    var followerSearchQuery by remember(user.id) { mutableStateOf("") }
    var visibleFollowerCount by remember(user.id, followerSearchQuery) { mutableIntStateOf(5) }
    var followersUserScrolled by remember(user.id, followerSearchQuery) { mutableStateOf(false) }

    LaunchedEffect(selectedTab, user.id) {
        if (selectedTab == "Followers") {
            onLoadProfileFollowers?.invoke(user.id)
        }
    }

    LaunchedEffect(selectedTab, followerSearchQuery, user.id) {
        if (selectedTab == "Followers" && followerSearchQuery.isNotBlank()) {
            kotlinx.coroutines.delay(180)
            onSearchProfileFollowers?.invoke(user.id)
        }
    }

    val exactProfileFollowers = remember(profileFollowers, user.id) {
        profileFollowers.filter { it.id > 0L && it.id != user.id }.distinctBy { it.id }
    }
    val filteredProfileFollowers = remember(exactProfileFollowers, followerSearchQuery) {
        val q = followerSearchQuery.trim()
        if (q.isBlank()) {
            exactProfileFollowers
        } else {
            exactProfileFollowers.filter { f ->
                f.name.contains(q, ignoreCase = true) ||
                    f.username.contains(q, ignoreCase = true) ||
                    f.location.contains(q, ignoreCase = true)
            }
        }
    }
    val displayedFollowers = remember(filteredProfileFollowers, visibleFollowerCount) {
        filteredProfileFollowers.take(visibleFollowerCount)
    }
    val totalKnownFollowersCount = remember(profileFollowersTotalCount, exactProfileFollowers.size) {
        maxOf(profileFollowersTotalCount, exactProfileFollowers.size)
    }
    val hasMoreFollowers = remember(
        visibleFollowerCount,
        filteredProfileFollowers.size,
        exactProfileFollowers.size,
        totalKnownFollowersCount
    ) {
        visibleFollowerCount < filteredProfileFollowers.size || exactProfileFollowers.size < totalKnownFollowersCount
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("profile_screen")
    ) {
        val profileListState = rememberLazyListState()

        LaunchedEffect(profileListState, selectedTab) {
            if (selectedTab != "Followers") return@LaunchedEffect
            snapshotFlow { profileListState.isScrollInProgress }.collect { scrolling ->
                if (scrolling) followersUserScrolled = true
            }
        }

        LaunchedEffect(
            profileListState,
            selectedTab,
            displayedFollowers.size,
            filteredProfileFollowers.size,
            exactProfileFollowers.size,
            hasMoreFollowers,
            isFollowersLoading,
            isLoadingMoreFollowers,
            followersUserScrolled,
            user.id
        ) {
            if (selectedTab != "Followers" || !hasMoreFollowers || isFollowersLoading || isLoadingMoreFollowers || !followersUserScrolled) {
                return@LaunchedEffect
            }
            snapshotFlow {
                val layoutInfo = profileListState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                totalItems > 0 && lastVisibleIndex >= totalItems - 2
            }
                .distinctUntilChanged()
                .filter { it }
                .collect {
                    val nextTarget = visibleFollowerCount + 5
                    visibleFollowerCount = nextTarget
                    if (nextTarget > exactProfileFollowers.size && exactProfileFollowers.size < totalKnownFollowersCount) {
                        onLoadMoreProfileFollowers?.invoke(user.id)
                    }
                }
        }

        ProvideScrollGestureGuard(profileListState) {
        LazyColumn(
            state = profileListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            // Sticky-like Top Bar
            item {
                Surface(
                    color = AppColors.headerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onBack != null) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("profile_back_btn")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.headerIconBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = FeatheredIcons.BackChevron,
                                        contentDescription = "Back",
                                        tint = AppColors.headerIconTint
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        // More options / Admin button
                        if (isAdminOrMod && !isMe) {
                            Box {
                                FilledTonalButton(
                                    onClick = { showModActionsMenu = true },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = AppColors.headerIconBg,
                                        contentColor = if (AppColors.isLight) Color.White else Color(0xFFF87171)
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Security,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (currentUser.role == "admin") "ADMIN" else "MOD",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = InterFontFamily
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.ArrowDropDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showModActionsMenu,
                                    onDismissRequest = { showModActionsMenu = false },
                                    modifier = Modifier
                                        .background(AppColors.bgCard)
                                        .border(1.dp, AppColors.borderStrong, RoundedCornerShape(8.dp))
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (user.isVerified) "Remove Verification Badge" else "Verify Profile (Blue Badge)",
                                                color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                fontFamily = InterFontFamily
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (user.isVerified) Icons.Filled.Cancel else Icons.Filled.CheckCircle,
                                                contentDescription = null,
                                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        onClick = {
                                            showModActionsMenu = false
                                            onVerifyUser(user.id)
                                            toastMessage = if (user.isVerified) "Verification removed" else "User verified with blue badge"
                                        }
                                    )

                                    if (user.suspendedUntil == null) {
                                        DropdownMenuItem(
                                            text = {
                                                Text("Suspend for 1 Week", color = Color(0xFFD97706), fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = InterFontFamily)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Filled.PauseCircle, null, tint = Color(0xFFD97706), modifier = Modifier.size(16.dp))
                                            },
                                            onClick = {
                                                showModActionsMenu = false
                                                suspendDuration = "week"
                                                showSuspendDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text("Suspend for 1 Month", color = Color(0xFFF59E0B), fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = InterFontFamily)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Filled.EventBusy, null, tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp))
                                            },
                                            onClick = {
                                                showModActionsMenu = false
                                                suspendDuration = "month"
                                                showSuspendDialog = true
                                            }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = {
                                                Text("Unsuspend Profile", color = Color(0xFF059669), fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = InterFontFamily)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF059669), modifier = Modifier.size(16.dp))
                                            },
                                            onClick = {
                                                showModActionsMenu = false
                                                onUnsuspendUser(user.id)
                                                toastMessage = "User unsuspended successfully"
                                            }
                                        )
                                    }

                                    if (currentUser.role == "admin") {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (user.role == "moderator") "Remove Moderator Role" else "Make Moderator",
                                                    color = Color(0xFF7C3AED),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    fontFamily = InterFontFamily
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Filled.Shield, null, tint = Color(0xFF7C3AED), modifier = Modifier.size(16.dp))
                                            },
                                            onClick = {
                                                showModActionsMenu = false
                                                onToggleModeratorRole(user.id)
                                                toastMessage = "Moderator role updated"
                                            }
                                        )
                                    }

                                    HorizontalDivider(color = AppColors.border)

                                    DropdownMenuItem(
                                        text = {
                                            Text("Copy Profile Link", color = AppColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = InterFontFamily)
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Link, null, tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                                        },
                                        onClick = {
                                            showModActionsMenu = false
                                            clipboardManager.setText(AnnotatedString("https://unera.social/profile/${user.id}"))
                                            toastMessage = "Profile link copied to clipboard!"
                                        }
                                    )
                                }
                            }
                        } else {
                            Box {
                                IconButton(
                                    onClick = { showProfileOptionsMenu = true },
                                    modifier = Modifier.testTag("profile_more_options_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "More options",
                                        tint = AppColors.headerIconTint
                                    )
                                }

                                DropdownMenu(
                                    expanded = showProfileOptionsMenu,
                                    onDismissRequest = { showProfileOptionsMenu = false },
                                    modifier = Modifier
                                        .background(AppColors.bgCard)
                                        .border(1.dp, AppColors.borderStrong, RoundedCornerShape(10.dp))
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Share",
                                                color = AppColors.textPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = InterFontFamily
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Share,
                                                contentDescription = null,
                                                tint = AppColors.textPrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        modifier = Modifier.testTag("profile_menu_share_item"),
                                        onClick = {
                                            showProfileOptionsMenu = false
                                            clipboardManager.setText(AnnotatedString("https://unera.social/profile/${user.id}"))
                                            toastMessage = "Profile link copied to clipboard!"
                                        }
                                    )

                                    if (isMe) {
                                        HorizontalDivider(color = AppColors.border)

                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Edit Profile",
                                                    color = AppColors.textPrimary,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontFamily = InterFontFamily
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = null,
                                                    tint = AppColors.textPrimary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            modifier = Modifier.testTag("profile_menu_edit_item"),
                                            onClick = {
                                                showProfileOptionsMenu = false
                                                if (isGuest) onRequestAuth() else { showEditProfileModal = true }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Cover and Avatar Section
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                ) {
                    // Cover photo (solid dark black when user has no cover)
                    val hasCoverImage = user.coverImageUrl.isNotBlank() &&
                        !user.coverImageUrl.equals("null", ignoreCase = true) &&
                        !user.coverImageUrl.equals("undefined", ignoreCase = true) &&
                        user.coverImageUrl != "https://images.unsplash.com/photo-1579546929518-9e396f3cc809?w=1200"
                    if (hasCoverImage) {
                        SubcomposeAsyncImage(
                            model = user.coverImageUrl,
                            contentDescription = "Cover photo",
                            contentScale = ContentScale.Crop,
                            loading = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black)
                                )
                            },
                            error = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(175.dp)
                                .background(Color.Black)
                                .clickable {
                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                        lightboxImage = user.coverImageUrl
                                    } ?: run { lightboxImage = user.coverImageUrl }
                                }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(175.dp)
                                .background(Color.Black)
                        )
                    }

                    // Edit cover button if owner
                    if (isMe) {
                        Surface(
                            onClick = {
                                if (isGuest) {
                                    onRequestAuth()
                                } else {
                                    coverPhotoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            },
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 130.dp, end = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Edit cover photo",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = InterFontFamily
                                )
                            }
                        }
                    }

                    // Avatar overlapping bottom
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp)
                    ) {
                        FeatheredAvatar(
                            name = user.name,
                            username = user.username,
                            imageUrl = user.profileImageUrl,
                            size = 96.dp,
                            borderWidth = 4.dp,
                            borderColor = AppColors.bgCard,
                            fontSize = 32.sp,
                            onClick = {
                                if (user.profileImageUrl.isNotBlank()) {
                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                        lightboxImage = user.profileImageUrl
                                    } ?: run { lightboxImage = user.profileImageUrl }
                                }
                            }
                        )

                        if (isMe) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.bgChip)
                                    .border(2.dp, AppColors.bgCard, CircleShape)
                                    .clickable {
                                        if (isGuest) onRequestAuth() else { showEditProfileModal = true }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = "Change profile photo",
                                    tint = AppColors.textPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // User Info, Badges, Metrics & Action Buttons
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.bgCard)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    // Name & Badges
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = user.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                            fontFamily = InterFontFamily,
                            color = AppColors.textPrimary
                        )
                        if (user.isVerified) {
                            VerifiedBadge(size = 20.dp)
                        }
                        if (user.role == "moderator") {
                            Surface(
                                color = if (AppColors.isLight) Color(0xFFEDE9FE) else Color(0xFF4C1D95).copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF7C3AED).copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "Mod",
                                    color = if (AppColors.isLight) Color(0xFF5B21B6) else Color(0xFFDDD6FE),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = InterFontFamily,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (user.role == "admin") {
                            Surface(
                                color = if (AppColors.isLight) Color(0xFFFEE2E2) else Color(0xFF7F1D1D).copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "Admin",
                                    color = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFFECACA),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = InterFontFamily,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (user.suspendedUntil != null) {
                            Surface(
                                color = Color(0xFF7F1D1D).copy(alpha = 0.9f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444))
                            ) {
                                Text(
                                    text = "Suspended",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = InterFontFamily,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // Followers / Posts count row (following removed as Feathered does not display following)
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { selectedTab = "Followers" }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = "$totalKnownFollowersCount",
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily,
                                color = AppColors.textPrimary,
                                fontSize = 15.sp
                            )
                            Text(
                                text = " followers",
                                color = AppColors.textSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                fontFamily = InterFontFamily
                            )
                        }
                        Text(
                            text = "  ·  ",
                            color = AppColors.textMuted,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = InterFontFamily
                        )
                        Text(
                            text = "${userPosts.size}",
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = InterFontFamily,
                            color = AppColors.textPrimary,
                            fontSize = 15.sp
                        )
                        Text(
                            text = " posts",
                            color = AppColors.textSecondary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = InterFontFamily
                        )
                    }

                    // Bio
                    Spacer(modifier = Modifier.height(10.dp))
                    if (user.bio.isNotBlank()) {
                        Text(
                            text = user.bio,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = InterFontFamily,
                            color = AppColors.textPrimary,
                            lineHeight = 22.sp
                        )
                    } else if (isMe) {
                        Text(
                            text = "+ Add bio",
                            color = AppColors.primaryBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = InterFontFamily,
                            modifier = Modifier.clickable { showEditProfileModal = true }
                        )
                    }

                    // Work & Location details quick view
                    if (user.work.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Work,
                                contentDescription = null,
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Works at ${user.work}",
                                fontSize = 14.sp,
                                color = AppColors.textPrimary,
                                fontWeight = FontWeight.Normal,
                                fontFamily = InterFontFamily
                            )
                        }
                    }

                    if (user.location.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Place,
                                contentDescription = null,
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = user.location,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Normal,
                                fontFamily = InterFontFamily,
                                color = AppColors.textSecondary
                            )
                        }
                    }

                    // Action buttons
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isMe) {
                            Button(
                                onClick = {
                                    if (isGuest) onRequestAuth() else onAddStoryClick()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryBlue),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add to story", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, fontFamily = InterFontFamily, maxLines = 1)
                            }

                            Button(
                                onClick = {
                                    if (isGuest) onRequestAuth() else { showAnalyticsDashboard = true }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.bgChip),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("profile_analytics_button")
                            ) {
                                Icon(Icons.Filled.Insights, null, tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Analytics", color = AppColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, fontFamily = InterFontFamily, maxLines = 1)
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (isGuest) onRequestAuth() else onMessageUser(user)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.bgChip),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Filled.ChatBubble, null, tint = AppColors.textPrimary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Message", color = AppColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, fontFamily = InterFontFamily, maxLines = 1)
                            }

                            Button(
                                onClick = {
                                    if (isGuest) onRequestAuth() else onFollowUser(user.id)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isFollowing) AppColors.bgChip else AppColors.primaryBlue
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = if (isFollowing) AppColors.textPrimary else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isFollowing) "Following" else "Follow",
                                    color = if (isFollowing) AppColors.textPrimary else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    fontFamily = InterFontFamily,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Platform Admin-Only Background Image Uploader
                    if (isMe && !isGuest && currentUser.role.equals("admin", ignoreCase = true)) {
                        Spacer(modifier = Modifier.height(14.dp))
                        AdminBackgroundStudioCard(
                            currentUser = currentUser,
                            onUploadSuccess = { uploadedBg ->
                                toastMessage = "\"${uploadedBg.name}\" added to Reality backgrounds!"
                            }
                        )
                    }

                    // Suspension Warning Banner if active
                    if (user.suspendedUntil != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            color = if (AppColors.isLight) AppColors.dangerBg else Color(0xFF450A0A),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = if (AppColors.isLight) AppColors.dangerText else Color(0xFFF87171),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Account is Suspended",
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = InterFontFamily,
                                        color = if (AppColors.isLight) AppColors.dangerText else Color.White,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = "Expires: ${user.suspendedUntil} · Reason: ${user.suspensionReason ?: "Violation of guidelines"}",
                                        color = if (AppColors.isLight) AppColors.textBody else Color(0xFFFECACA),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Normal,
                                        fontFamily = InterFontFamily
                                    )
                                }
                                if (isAdminOrMod) {
                                    FilledTonalButton(
                                        onClick = { onUnsuspendUser(user.id) },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = Color(0xFF059669),
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.heightIn(min = 34.dp)
                                    ) {
                                        Text("Unsuspend", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                                    }
                                }
                            }
                        }
                    }

                    // Things in Common Card (for other users)
                    if (!isMe) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            color = AppColors.bgCardElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Groups,
                                    contentDescription = null,
                                    tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Things in common",
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = InterFontFamily,
                                        color = AppColors.textPrimary,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = "You both are part of the Feathered community and explore ${user.location}",
                                        color = AppColors.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Normal,
                                        fontFamily = InterFontFamily
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Horizontal Navigation Tabs (Posts, Videos, Music, Market, Photos, About, Followers)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgCard)
                    ) {
                        val unselectedTabShade = if (AppColors.isLight) {
                            Color(0xFF0F172A).copy(alpha = 0.065f)
                        } else {
                            Color.White.copy(alpha = 0.09f)
                        }
                        val selectedTabShade = if (AppColors.isLight) {
                            AppColors.primaryBlue.copy(alpha = 0.14f)
                        } else {
                            AppColors.primaryBlue.copy(alpha = 0.24f)
                        }

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_tabs_row")
                        ) {
                            items(availableTabs, key = { it }) { tab ->
                                val isSelected = selectedTab == tab
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(if (isSelected) selectedTabShade else unselectedTabShade)
                                        .clickable { selectedTab = tab }
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                        .testTag("profile_tab_${tab.lowercase()}")
                                ) {
                                    Text(
                                        text = tab,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        fontFamily = InterFontFamily,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = if (isSelected) AppColors.primaryBlue else AppColors.textPrimary
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = AppColors.border)
                    }
                }
            }

            // Tab Content Rendering
            when (selectedTab) {
                "Posts" -> {
                    if (userPosts.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = Icons.Filled.PostAdd,
                                title = "No posts yet",
                                subtitle = if (isMe) "Create your first post to share with friends!" else "${user.name} hasn't posted anything yet.",
                                buttonText = if (isMe) "Create Post" else null,
                                onButtonClick = {
                                    if (isGuest) onRequestAuth() else onAddStoryClick()
                                }
                            )
                        }
                    } else {
                        items(userPosts, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = isFollowing,
                                onFollowToggle = {
                                    if (isGuest) onRequestAuth() else onFollowUser(user.id)
                                },
                                onLike = {
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, "like") ?: onLikePost(post.id)
                                },
                                onReact = { reaction ->
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, reaction)
                                        ?: onReactPost?.invoke(post.id, reaction)
                                        ?: onLikePost(post.id)
                                },
                                onOpenReactions = {
                                    if (isGuest) onRequestAuth() else reactionsSheetPost = post
                                },
                                onComment = {
                                    if (isGuest) onRequestAuth() else onCommentPost(post)
                                },
                                onSave = {
                                    if (isGuest) onRequestAuth() else onSavePost(post.id)
                                },
                                onShare = {
                                    if (isGuest) onRequestAuth()
                                    else navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                        shareSheetPost = post
                                    } ?: run { shareSheetPost = post }
                                },
                                onOpenVideo = { postToOpen ->
                                    onOpenVideo?.invoke(postToOpen)
                                },
                                onPushMore = onPushMore,
                                pushedPosts = pushedPosts,
                                onOpenGallery = { imgs, idx ->
                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    } ?: run {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    }
                                },
                                onOpenProduct = onOpenProduct,
                                onPlayMusic = { song -> onPlaySong?.invoke(song) },
                                onDeletePost = onDeletePost,
                                onEditPost = onEditPost,
                                onReportPost = onReportPost,
                                allUsers = allUsers,
                                onRequestAuth = onRequestAuth,
                                onRsvpEvent = onRsvpEvent,
                                onUserClick = {
                                    onProfileClick(post.author)
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                "Videos" -> {
                    if (userVideoPosts.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = Icons.Filled.VideoLibrary,
                                title = "No videos yet",
                                subtitle = if (isMe) "Share short reels or video posts!" else "${user.name} hasn't uploaded any videos yet."
                            )
                        }
                    } else {
                        items(userVideoPosts, key = { "profile_video_${it.id}" }) { post ->
                            PostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = isFollowing,
                                onFollowToggle = {
                                    if (isGuest) onRequestAuth() else onFollowUser(user.id)
                                },
                                onLike = {
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, "like") ?: onLikePost(post.id)
                                },
                                onReact = { reaction ->
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, reaction)
                                        ?: onReactPost?.invoke(post.id, reaction)
                                        ?: onLikePost(post.id)
                                },
                                onOpenReactions = {
                                    if (isGuest) onRequestAuth() else reactionsSheetPost = post
                                },
                                onComment = {
                                    if (isGuest) onRequestAuth() else onCommentPost(post)
                                },
                                onSave = {
                                    if (isGuest) onRequestAuth() else onSavePost(post.id)
                                },
                                onShare = {
                                    if (isGuest) onRequestAuth()
                                    else navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                        shareSheetPost = post
                                    } ?: run { shareSheetPost = post }
                                },
                                onOpenVideo = { postToOpen ->
                                    onOpenVideo?.invoke(postToOpen)
                                },
                                onPushMore = onPushMore,
                                pushedPosts = pushedPosts,
                                onOpenGallery = { imgs, idx ->
                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    } ?: run {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    }
                                },
                                onOpenProduct = onOpenProduct,
                                onPlayMusic = { song -> onPlaySong?.invoke(song) },
                                onDeletePost = onDeletePost,
                                onEditPost = onEditPost,
                                onReportPost = onReportPost,
                                allUsers = allUsers,
                                onRequestAuth = onRequestAuth,
                                onRsvpEvent = onRsvpEvent,
                                onUserClick = {
                                    onProfileClick(post.author)
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                "Music" -> {
                    if (userMusicPosts.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = Icons.Filled.MusicNote,
                                title = "No music yet",
                                subtitle = if (isMe) {
                                    "Publish tracks in F-Music and they will appear here on your profile!"
                                } else {
                                    "${user.name} hasn't posted any music yet."
                                }
                            )
                        }
                    } else {
                        items(userMusicPosts, key = { "profile_music_post_${it.song?.id ?: it.id}" }) { post ->
                            PostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = isFollowing,
                                onFollowToggle = {
                                    if (isGuest) onRequestAuth() else onFollowUser(user.id)
                                },
                                onLike = {
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, "like") ?: onLikePost(post.id)
                                },
                                onReact = { reaction ->
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, reaction)
                                        ?: onReactPost?.invoke(post.id, reaction)
                                        ?: onLikePost(post.id)
                                },
                                onOpenReactions = {
                                    if (isGuest) onRequestAuth() else reactionsSheetPost = post
                                },
                                onComment = {
                                    if (isGuest) onRequestAuth() else onCommentPost(post)
                                },
                                onSave = {
                                    if (isGuest) onRequestAuth() else onSavePost(post.id)
                                },
                                onShare = {
                                    if (isGuest) onRequestAuth()
                                    else navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                        shareSheetPost = post
                                    } ?: run { shareSheetPost = post }
                                },
                                onPlayMusic = { song -> onPlaySong?.invoke(song) },
                                onPushMore = onPushMore,
                                pushedPosts = pushedPosts,
                                onDeletePost = { id ->
                                    val songId = post.song?.id
                                    if (songId != null && onDeleteSong != null) {
                                        onDeleteSong(songId)
                                    } else {
                                        onDeletePost?.invoke(id)
                                    }
                                },
                                onEditPost = onEditPost,
                                onReportPost = onReportPost,
                                allUsers = allUsers,
                                onRequestAuth = onRequestAuth,
                                onRsvpEvent = onRsvpEvent,
                                onUserClick = {
                                    onProfileClick(post.author)
                                },
                                modifier = Modifier.testTag("profile_music_item_${post.song?.id ?: post.id}")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                "Market", "Shop" -> {
                    if (userMarketPosts.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = Icons.Filled.Storefront,
                                title = "No products listed",
                                subtitle = if (isMe) "List items for sale on MarketPoint!" else "${user.name} hasn't listed any items for sale."
                            )
                        }
                    } else {
                        items(userMarketPosts, key = { "profile_market_post_${it.product?.id ?: it.id}" }) { post ->
                            PostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = isFollowing,
                                onFollowToggle = {
                                    if (isGuest) onRequestAuth() else onFollowUser(user.id)
                                },
                                onLike = {
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, "like") ?: onLikePost(post.id)
                                },
                                onReact = { reaction ->
                                    if (isGuest) onRequestAuth()
                                    else onReactPostItem?.invoke(post, reaction)
                                        ?: onReactPost?.invoke(post.id, reaction)
                                        ?: onLikePost(post.id)
                                },
                                onOpenReactions = {
                                    if (isGuest) onRequestAuth() else reactionsSheetPost = post
                                },
                                onComment = {
                                    if (isGuest) onRequestAuth() else onCommentPost(post)
                                },
                                onSave = {
                                    if (isGuest) onRequestAuth() else onSavePost(post.id)
                                },
                                onShare = {
                                    if (isGuest) onRequestAuth()
                                    else navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                        shareSheetPost = post
                                    } ?: run { shareSheetPost = post }
                                },
                                onOpenProduct = { product -> onOpenProduct(product) },
                                onOpenGallery = { imgs, idx ->
                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    } ?: run {
                                        activePostForGallery = post
                                        galleryState = Pair(imgs, idx)
                                    }
                                },
                                onPushMore = onPushMore,
                                pushedPosts = pushedPosts,
                                onDeletePost = { id ->
                                    val productId = post.product?.id
                                    if (productId != null && onDeleteProduct != null) {
                                        onDeleteProduct(productId)
                                    } else {
                                        onDeletePost?.invoke(id)
                                    }
                                },
                                onEditPost = onEditPost,
                                onReportPost = onReportPost,
                                allUsers = allUsers,
                                onRequestAuth = onRequestAuth,
                                onRsvpEvent = onRsvpEvent,
                                onUserClick = {
                                    onProfileClick(post.author)
                                },
                                modifier = Modifier.testTag("profile_market_item_${post.product?.id ?: post.id}")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                "Photos" -> {
                    if (userPhotos.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = Icons.Filled.PhotoLibrary,
                                title = "No photos yet",
                                subtitle = if (isMe) "Share pictures to build your personal gallery!" else "${user.name} hasn't posted any photos yet."
                            )
                        }
                    } else {
                        item {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Photos (${userPhotos.size})",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 17.sp,
                                    fontFamily = InterFontFamily,
                                    color = AppColors.textPrimary,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )

                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 800.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(userPhotos) { post ->
                                        val mediaUrls = if (post.mediaUrls.isNotEmpty()) post.mediaUrls else listOfNotNull(post.mediaUrl)
                                        AsyncImage(
                                            model = post.mediaUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    navController?.launchInteractiveTransition(DestinationType.POST) {
                                                        activePostForGallery = post
                                                        galleryState = Pair(mediaUrls, 0)
                                                    } ?: run {
                                                        activePostForGallery = post
                                                        galleryState = Pair(mediaUrls, 0)
                                                    }
                                                }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                "About" -> {
                    item {
                        AboutProfileTab(
                            user = user,
                            isMe = isMe,
                            onEditClick = { showEditProfileModal = true }
                        )
                    }
                }

                "Followers" -> {
                    item(key = "profile_followers_search_header_${user.id}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgSurface)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            OutlinedTextField(
                                value = followerSearchQuery,
                                onValueChange = { followerSearchQuery = it },
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 14.sp,
                                    color = AppColors.textPrimary
                                ),
                                placeholder = {
                                    Text(
                                        text = "Search followers…",
                                        color = AppColors.textMuted,
                                        fontSize = 13.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = null,
                                        tint = AppColors.textMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (followerSearchQuery.isNotBlank()) {
                                        IconButton(
                                            onClick = { followerSearchQuery = "" },
                                            modifier = Modifier.testTag("profile_followers_clear_search_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Clear search",
                                                tint = AppColors.textSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(24.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = AppColors.bgInput,
                                    unfocusedContainerColor = AppColors.bgInput,
                                    focusedBorderColor = AppColors.primaryBlue,
                                    unfocusedBorderColor = AppColors.border,
                                    focusedTextColor = AppColors.textPrimary,
                                    unfocusedTextColor = AppColors.textPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_followers_search_input")
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Text(
                                text = if (followerSearchQuery.isBlank()) {
                                    "Followers ($totalKnownFollowersCount)"
                                } else {
                                    "Followers (${filteredProfileFollowers.size})"
                                },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily,
                                color = AppColors.textPrimary
                            )
                        }
                    }

                    when {
                        isFollowersLoading && exactProfileFollowers.isEmpty() -> {
                            item(key = "profile_followers_loading_${user.id}") {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(AppColors.bgSurface)
                                        .padding(vertical = 40.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = AppColors.primaryBlue,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }

                        displayedFollowers.isEmpty() -> {
                            item(key = "profile_followers_empty_${user.id}") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(AppColors.bgSurface)
                                ) {
                                    EmptyStateView(
                                        icon = Icons.Filled.PeopleOutline,
                                        title = if (followerSearchQuery.isNotBlank()) {
                                            "No followers found"
                                        } else {
                                            "No followers yet"
                                        },
                                        subtitle = if (followerSearchQuery.isNotBlank()) {
                                            "No followers match \"$followerSearchQuery\"."
                                        } else {
                                            "${user.name} doesn't have any followers yet."
                                        }
                                    )
                                }
                            }
                        }

                        else -> {
                            items(
                                items = displayedFollowers,
                                key = { follower -> "profile_follower_${user.id}_${follower.id}" }
                            ) { follower ->
                                val isFollowerFollowed = follower.isFollowing || (follower.id in followingIds)
                                DiscoverStyleFollowerRow(
                                    follower = follower,
                                    currentUserId = currentUser.id,
                                    isFollowed = isFollowerFollowed,
                                    onProfileClick = { onProfileClick(follower) },
                                    onFollowClick = {
                                        if (isGuest) onRequestAuth() else onFollowUser(follower.id)
                                    }
                                )
                            }

                            if (isLoadingMoreFollowers || hasMoreFollowers) {
                                item(key = "profile_followers_load_more_${user.id}") {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(AppColors.bgSurface)
                                            .padding(vertical = 16.dp)
                                    ) {
                                        if (isLoadingMoreFollowers) {
                                            CircularProgressIndicator(
                                                color = AppColors.primaryBlue,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        } else {
                                            TextButton(
                                                onClick = {
                                                    followersUserScrolled = true
                                                    val nextTarget = visibleFollowerCount + 5
                                                    visibleFollowerCount = nextTarget
                                                    if (nextTarget > exactProfileFollowers.size && exactProfileFollowers.size < totalKnownFollowersCount) {
                                                        onLoadMoreProfileFollowers?.invoke(user.id)
                                                    }
                                                },
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("profile_followers_load_more_btn")
                                            ) {
                                                Text(
                                                    text = "Show more followers",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontFamily = InterFontFamily,
                                                    color = AppColors.primaryBlue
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
        }
        }

        // Floating Toast Notification
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp)
        ) {
            Surface(
                color = AppColors.bgCard,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.primaryBlue),
                shadowElevation = 8.dp
            ) {
                Text(
                    text = toastMessage ?: "",
                    color = AppColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = InterFontFamily,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }

        // Fullscreen Gallery Viewer for normal full post image view
        galleryState?.let { (imgs, idx) ->
            val snapshotPost = activePostForGallery ?: Post(id = 0, author = user, content = "", timestamp = "")
            val galleryPost = userPosts.find { it.id == snapshotPost.id }
                ?: userVideoPosts.find { it.id == snapshotPost.id }
                ?: userMarketPosts.find { it.id == snapshotPost.id }
                ?: snapshotPost
            GalleryViewerDialog(
                images = imgs,
                initialIndex = idx,
                post = galleryPost,
                onDismiss = {
                    galleryState = null
                    activePostForGallery = null
                },
                onLike = {
                    if (isGuest) onRequestAuth()
                    else onReactPostItem?.invoke(galleryPost, "like") ?: onLikePost(galleryPost.id)
                },
                onReact = { reaction ->
                    if (isGuest) onRequestAuth()
                    else onReactPostItem?.invoke(galleryPost, reaction)
                        ?: onReactPost?.invoke(galleryPost.id, reaction)
                        ?: onLikePost(galleryPost.id)
                },
                onComment = {
                    if (isGuest) onRequestAuth() else onCommentPost(galleryPost)
                },
                onShare = {
                    if (isGuest) onRequestAuth()
                    else onSharePostItem?.invoke(galleryPost) ?: onSharePost(galleryPost.id)
                },
                onSave = {
                    if (isGuest) onRequestAuth() else onSavePost(galleryPost.id)
                },
                onReportPost = { postId, reason -> onReportPost?.invoke(postId, reason) }
            )
        }

        // Reactions Sheet Modal
        reactionsSheetPost?.let { snapshotPost ->
            val livePost = userPosts.find { it.id == snapshotPost.id }
                ?: userVideoPosts.find { it.id == snapshotPost.id }
                ?: userMusicPosts.find { it.id == snapshotPost.id }
                ?: userMarketPosts.find { it.id == snapshotPost.id }
                ?: snapshotPost
            ReactionsSheetDialog(
                post = livePost,
                allUsers = allUsers,
                viewerId = currentUser.id,
                onDismiss = { reactionsSheetPost = null },
                onUserClick = {
                    reactionsSheetPost = null
                    onProfileClick(it)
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
                    if (isGuest) onRequestAuth()
                    else onSharePostItem?.invoke(currentPost) ?: onSharePost(currentPost.id)
                },
                onShareToGroup = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth()
                    else onSharePostItem?.invoke(currentPost) ?: onSharePost(currentPost.id)
                },
                onSendMessage = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth()
                    else onSharePostItem?.invoke(currentPost) ?: onSharePost(currentPost.id)
                },
                onCopyLink = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth()
                    else onSharePostItem?.invoke(currentPost) ?: onSharePost(currentPost.id)
                }
            )
        }

        // Fullscreen Lightbox Viewer
        if (lightboxImage != null) {
            Dialog(
                onDismissRequest = { lightboxImage = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.95f))
                        .clickable { lightboxImage = null },
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { lightboxImage = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                    }
                    AsyncImage(
                        model = lightboxImage,
                        contentDescription = "Expanded view",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.85f)
                    )
                }
            }
        }

        // Edit Profile Modal
        if (showEditProfileModal) {
            EditProfileModal(
                user = user,
                onDismiss = { showEditProfileModal = false },
                onSave = { bio, work, edu, loc, web ->
                    onUpdateUserDetails(bio, work, edu, loc, web)
                    showEditProfileModal = false
                    toastMessage = "Profile updated successfully!"
                }
            )
        }

        // Suspend User Dialog
        if (showSuspendDialog) {
            var reason by remember { mutableStateOf("Violation of Community Standards") }
            AlertDialog(
                onDismissRequest = { showSuspendDialog = false },
                containerColor = AppColors.bgCard,
                title = {
                    Text(
                        text = "Suspend User Account",
                        color = Color(0xFFEF4444),
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily
                    )
                },
                text = {
                    Column {
                        Text(
                            text = "Suspending @${user.username} for ${if (suspendDuration == "week") "7 days" else "30 days"}.",
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = InterFontFamily
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { reason = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            label = { Text("Reason for Suspension", fontFamily = InterFontFamily, fontWeight = FontWeight.Medium) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgInput,
                                unfocusedContainerColor = AppColors.bgInput,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showSuspendDialog = false
                            onSuspendUser(user.id, suspendDuration, reason)
                            toastMessage = "User suspended successfully"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Text("Confirm Suspend", fontSize = 15.sp, color = Color.White, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSuspendDialog = false }) {
                        Text("Cancel", fontSize = 15.sp, color = AppColors.textSecondary, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                    }
                }
            )
        }
    }
}

/**
 * About tab matching Web About section (Work, Education, Location, Website, Bio)
 */
@Composable
fun AboutProfileTab(
    user: User,
    isMe: Boolean,
    onEditClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.bgCard)
            .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "About",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = InterFontFamily,
                color = AppColors.textPrimary
            )
            if (isMe) {
                TextButton(onClick = onEditClick) {
                    Text("Edit Details", fontSize = 15.sp, color = AppColors.primaryBlue, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "\"${user.bio.ifBlank { "No bio available" }}\"",
            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
            color = AppColors.textSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            fontFamily = InterFontFamily
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = AppColors.border)

        Text(
            text = "Work & Education",
            fontWeight = FontWeight.SemiBold,
            fontFamily = InterFontFamily,
            color = AppColors.textPrimary,
            fontSize = 16.sp
        )
        Spacer(modifier = Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Work, null, tint = AppColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (user.work.isNotBlank()) "Works at ${user.work}" else "No work added",
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = InterFontFamily
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.School, null, tint = AppColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (user.education.isNotBlank()) "Studied at ${user.education}" else "No education added",
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = InterFontFamily
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = AppColors.border)

        Text(
            text = "Contact & Basic Info",
            fontWeight = FontWeight.SemiBold,
            fontFamily = InterFontFamily,
            color = AppColors.textPrimary,
            fontSize = 16.sp
        )
        Spacer(modifier = Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Place, null, tint = AppColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (user.location.isNotBlank()) user.location else "Location not specified",
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = InterFontFamily
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Link, null, tint = AppColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (user.website.isNotBlank()) user.website else "No website link",
                color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = InterFontFamily
            )
        }
    }
}

/**
 * Follower row styled identically to the Discover People (SuggestedProfilesPage) user rows:
 * clean flat full-width row (no card), 56.dp circular avatar, bold name + verified badge,
 * subtitle, and Follow/Following action button on the right.
 */
@Composable
fun DiscoverStyleFollowerRow(
    follower: User,
    currentUserId: Long,
    isFollowed: Boolean,
    onProfileClick: () -> Unit,
    onFollowClick: () -> Unit
) {
    val subtitle = remember(follower.location, follower.username) {
        follower.location.takeIf { it.isNotBlank() } ?: follower.username
    }

    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgSurface)
            .clickable(onClick = onProfileClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .testTag("profile_follower_row_${follower.id}")
    ) {
        // Profile image on the left, vertically centered with the row
        Box(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .size(56.dp)
                .clip(CircleShape)
                .border(0.75.dp, AppColors.border.copy(alpha = 0.7f), CircleShape)
        ) {
            FeatheredAvatar(
                imageUrl = follower.profileImageUrl,
                name = follower.name,
                size = 56.dp,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Name in front of avatar, with subtitle directly below name
        Column(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterVertically)
                .padding(end = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = follower.name,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 19.sp,
                    lineHeight = 24.sp,
                    color = AppColors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (follower.isVerified) {
                    VerifiedBadge(size = 16.dp)
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = subtitle,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                color = AppColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Show Follow button only when viewer is not already following this user (never show "Following")
        if (follower.id != currentUserId && !isFollowed) {
            Button(
                onClick = onFollowClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.primaryBlue,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp
                ),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .minimumInteractiveComponentSize()
                    .widthIn(min = 114.dp)
                    .height(44.dp)
                    .testTag("profile_follower_follow_${follower.id}")
            ) {
                Text(
                    text = "Follow",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Empty state container with subtle icon and optional action button
 */
@Composable
fun EmptyStateView(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    buttonText: String? = null,
    onButtonClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AppColors.textMuted,
            modifier = Modifier.size(54.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = InterFontFamily,
            color = AppColors.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            fontFamily = InterFontFamily,
            color = AppColors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (buttonText != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onButtonClick,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryBlue),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(buttonText, fontSize = 15.5.sp, color = Color.White, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
            }
        }
    }
}

/**
 * Edit Profile Full Page Flat Layout (Facebook Pages Style)
 * Fields: Bio, Work, Education, Location, Website
 */
@Composable
fun EditProfileModal(
    user: User,
    onDismiss: () -> Unit,
    onSave: (bio: String, work: String, edu: String, loc: String, web: String) -> Unit
) {
    androidx.activity.compose.BackHandler { onDismiss() }

    var bio by remember { mutableStateOf(user.bio) }
    var work by remember { mutableStateOf(user.work) }
    var education by remember { mutableStateOf(user.education) }
    var location by remember { mutableStateOf(user.location) }
    var website by remember { mutableStateOf(user.website) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bgScreen)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Flat Top App Bar (Facebook Style)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.headerBg)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back",
                            tint = AppColors.headerIconTint
                        )
                    }
                    Text(
                        text = "Edit profile",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.headerText,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            onSave(bio, work, education, location, website)
                            onDismiss()
                        }
                    ) {
                        Text(
                            text = "Save",
                            color = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            fontFamily = InterFontFamily
                        )
                    }
                }

                HorizontalDivider(color = AppColors.border, thickness = 0.8.dp)

                // Flat Content without boxed containers
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Your profile details are shown to people across Feathered. Keep them updated to help people discover you.",
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        lineHeight = 18.sp
                    )

                    // Bio section
                    Column {
                        Text("Bio", color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = bio,
                            onValueChange = { bio = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("Tell people about yourself...", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }

                    HorizontalDivider(color = AppColors.border.copy(alpha = 0.7f), thickness = 0.5.dp)

                    // Work section
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Work, null, tint = AppColors.primaryBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Work", color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = work,
                            onValueChange = { work = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("Add workplace or role", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }

                    HorizontalDivider(color = AppColors.border.copy(alpha = 0.7f), thickness = 0.5.dp)

                    // Education section
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.School, null, tint = AppColors.primaryBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Education", color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = education,
                            onValueChange = { education = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("Add university or high school", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }

                    HorizontalDivider(color = AppColors.border.copy(alpha = 0.7f), thickness = 0.5.dp)

                    // Location section
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Place, null, tint = AppColors.primaryBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Location", color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("Add current city and country", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }

                    HorizontalDivider(color = AppColors.border.copy(alpha = 0.7f), thickness = 0.5.dp)

                    // Website section
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Link, null, tint = AppColors.primaryBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Website", color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = InterFontFamily)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = website,
                            onValueChange = { website = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("https://example.com", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            ),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}
