package com.unera.social

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.messaging.FirebaseMessaging
import com.unera.social.data.FcmTokenManager
import com.unera.social.data.MockData
import com.unera.social.model.*
import com.unera.social.ui.FeatheredViewModel
import com.unera.social.ui.components.FeatheredBottomNav
import com.unera.social.ui.components.FeatheredTopBar
import com.unera.social.ui.components.GlobalAudioPlayer
import com.unera.social.ui.components.MenuOverlay
import com.unera.social.ui.components.MusicCommentsSheet
import com.unera.social.ui.components.MusicShareSheet
import com.unera.social.ui.components.ProvideMarketplaceContext
import com.unera.social.ui.components.LocalMarketplaceContext
import com.unera.social.ui.components.ProvideScrollRestoration
import com.unera.social.ui.components.ScrollRestoration
import com.unera.social.ui.components.ScrollRestorationController
import com.unera.social.ui.components.ImageViewer
import com.unera.social.ui.components.ProfessionalLoader
import com.unera.social.ui.components.Spinner
import com.unera.social.ui.components.DiscussionsSheetDialog
import com.unera.social.ui.components.GalleryViewerDialog
import com.unera.social.ui.components.CallScreen
import com.unera.social.ui.components.CallMode
import com.unera.social.ui.components.CallPhase
import com.unera.social.ui.components.FacebookSplashScreen
import com.unera.social.ui.navigation.LocalSmartNavigationController
import com.unera.social.ui.navigation.destinationContentTransform
import com.unera.social.ui.navigation.isReducedMotionEnabled
import com.unera.social.ui.screens.*
import com.unera.social.service.IncomingCallCoordinator
import com.unera.social.service.IncomingCallNotificationManager
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.FeatheredTheme
import com.unera.social.ui.theme.ThemePreferences
import android.net.Uri
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val pendingCallIntentState = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("FeatheredApp", "Uncaught exception on thread ${thread.name}: ${throwable.message}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }
        FcmTokenManager.createNotificationChannel(this)
        IncomingCallNotificationManager.ensureCallChannel(this)
        com.unera.social.notifications.OfflineLocalNotificationManager.ensureNotificationChannels(this)
        ThemePreferences.init(this)
        pendingCallIntentState.value = intent
        enableEdgeToEdge()
        setContent {
            FeatheredTheme {
                FeatheredApp(pendingIntent = pendingCallIntentState.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingCallIntentState.value = intent
    }

    override fun onStart() {
        super.onStart()
        IncomingCallCoordinator.onActivityStarted()
        com.unera.social.notifications.OfflineLocalNotificationManager.onAppOpened(this)
        com.unera.social.data.StoryMusicEngine.onHostResumed()
    }

    override fun onStop() {
        com.unera.social.data.StoryMusicEngine.onHostPaused()
        IncomingCallCoordinator.onActivityStopped()
        super.onStop()
    }
}

@Composable
fun FeatheredApp(
    viewModel: FeatheredViewModel = viewModel(),
    pendingIntent: Intent? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    val navLoadingState by viewModel.navigationController.state.collectAsState()
    val scrollRestorationController = remember { ScrollRestorationController() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(pendingIntent, uiState.isLoggedIn, uiState.isGuest) {
        if (pendingIntent != null && uiState.isLoggedIn && !uiState.isGuest) {
            val extracted = IncomingCallCoordinator.extractCallFromIntent(pendingIntent)
            if (extracted != null) {
                val (action, call) = extracted
                viewModel.handleIncomingCallIntent(call, action)
                IncomingCallCoordinator.clearCallExtras(pendingIntent)
            }
        }
    }

    LaunchedEffect(uiState.activeCall != null) {
        val hasCall = uiState.activeCall != null
        if (hasCall) {
            showSplash = false
        }
        val activity = context as? ComponentActivity
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(hasCall)
            activity.setTurnScreenOn(hasCall)
        }
    }

    LaunchedEffect(uiState.isLoggedIn, uiState.currentUser.id) {
        if (!uiState.isLoggedIn && uiState.currentUser.id <= 0L) {
            scrollRestorationController.clearAll()
        }
    }

    LaunchedEffect(pendingIntent) {
        if (pendingIntent != null) {
            val offlineTarget = com.unera.social.notifications.OfflineLocalNotificationManager
                .extractNavTargetFromIntent(pendingIntent)
            if (offlineTarget != null) {
                com.unera.social.notifications.OfflineLocalNotificationManager
                    .clearNavTargetExtras(pendingIntent)
                when (offlineTarget) {
                    "feed" -> viewModel.setScreen(Screen.FEED)
                    "notifications" -> {
                        viewModel.setScreen(Screen.FEED)
                        if (uiState.isLoggedIn && !uiState.isGuest) {
                            viewModel.setShowNotificationsOverlay(true)
                        }
                    }
                    "messages" -> {
                        if (uiState.isLoggedIn && !uiState.isGuest) {
                            viewModel.setScreen(Screen.MESSAGES)
                        } else {
                            viewModel.setScreen(Screen.FEED)
                        }
                    }
                    "discover_people" -> viewModel.setScreen(Screen.DISCOVER_PEOPLE)
                }
            }
        }
    }

    LaunchedEffect(uiState.currentScreen, uiState.showNotificationsOverlay) {
        val feature = when {
            uiState.showNotificationsOverlay -> "notifications"
            uiState.currentScreen == Screen.FEED -> "feed"
            uiState.currentScreen == Screen.STORY_FEED -> "story_feed"
            uiState.currentScreen == Screen.REELS -> "reels"
            uiState.currentScreen == Screen.MESSAGES -> "messages"
            uiState.currentScreen == Screen.DISCOVER_PEOPLE -> "discover_people"
            else -> null
        }
        com.unera.social.notifications.OfflineLocalNotificationManager.setActiveFeature(feature)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        Log.d("FeatheredApp", "POST_NOTIFICATIONS permission granted: $isGranted")
        if (isGranted) {
            com.unera.social.notifications.OfflineLocalNotificationManager.onNotificationPermissionGranted(context)
        }
    }

    val callPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] != false
        if (!micGranted) {
            Toast.makeText(
                context,
                "Microphone permission is required for voice and video calls.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    var lastRequestedCallPermId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.activeCall?.callId, uiState.activeCall?.phase) {
        val activeCall = uiState.activeCall
        if (activeCall == null) {
            lastRequestedCallPermId = null
            return@LaunchedEffect
        }
        if (activeCall.phase != "incoming" && lastRequestedCallPermId != activeCall.callId) {
            val needed = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (activeCall.mode.equals("video", ignoreCase = true)) {
                    add(Manifest.permission.CAMERA)
                }
            }.filter { perm ->
                ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
            }
            if (needed.isNotEmpty()) {
                lastRequestedCallPermId = activeCall.callId
                callPermissionsLauncher.launch(needed.toTypedArray())
            }
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permissionStatus = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            )
            if (permissionStatus != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val allKnownUsers = remember(
        uiState.currentUser,
        uiState.users,
        uiState.discoverProfiles,
        uiState.peopleYouMayKnow,
        uiState.followingUsers,
        uiState.posts,
        uiState.groupPosts
    ) {
        viewModel.getAllKnownUsers()
    }
    val socialTextActions = remember(allKnownUsers, viewModel) {
        com.unera.social.ui.components.SocialTextActions(
            knownUsers = allKnownUsers,
            onHashtagClick = { tag -> viewModel.openHashtag(tag) },
            onMentionClick = { username, userId -> viewModel.openMentionedUserProfile(username, userId) },
            searchUsersForMention = { q -> viewModel.searchUsersForMention(q) }
        )
    }

    var activeDirectBrowserUrl by remember { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalSmartNavigationController provides viewModel.navigationController,
            com.unera.social.ui.components.LocalSocialTextActions provides socialTextActions,
            com.unera.social.ui.components.LocalDirectUrlOpener provides { url ->
                if (com.unera.social.data.LinkPreviewService.isSafePublicHttpUrl(url)) {
                    activeDirectBrowserUrl = url
                }
            }
        ) {
        ProvideScrollRestoration(controller = scrollRestorationController) {
        ScrollRestoration(
            currentRoute = uiState.currentScreen,
            controller = scrollRestorationController
        )

        val unreadNotificationsCount = uiState.notifications.count { !it.isRead }
        val unreadMessagesCount = uiState.conversations.sumOf { it.unreadCount }

    // System Back Handler preserving navigation history & scroll position
    BackHandler(
        enabled = uiState.canNavigateBack ||
            uiState.activeConversationId != null ||
            uiState.currentScreen != Screen.FEED ||
            uiState.showNotificationsOverlay ||
            uiState.showMenuOverlay ||
            uiState.showSearchDialog ||
            uiState.fullScreenImageViewerUrl != null
    ) {
        if (uiState.fullScreenImageViewerUrl != null) {
            viewModel.closeImageViewer()
        } else if (uiState.showMenuOverlay) {
            viewModel.setShowMenuOverlay(false)
        } else if (uiState.showNotificationsOverlay) {
            viewModel.setShowNotificationsOverlay(false)
        } else if (uiState.showSearchDialog) {
            viewModel.setShowSearchDialog(false)
            viewModel.setSearchQuery("")
        } else if (uiState.activeConversationId != null) {
            viewModel.closeConversation()
        } else {
            viewModel.navigateBack()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = AppColors.bgScreen,
        topBar = {
            val hasCustomTopBar = uiState.showSearchDialog || uiState.currentScreen in listOf(
                Screen.SEARCH,
                Screen.HASHTAG,
                Screen.TERMS,
                Screen.MARKETPLACE,
                Screen.DISCOVER_PEOPLE,
                Screen.BIRTHDAYS,
                Screen.MEMORIES,
                Screen.SAVED_POSTS,
                Screen.STORY_FEED,
                Screen.REELS,
                Screen.MUSIC,
                Screen.SETTINGS,
                Screen.ADS_MANAGER,
                Screen.AUTH
            )
            if (!uiState.showNotificationsOverlay && uiState.activeConversationId == null && !hasCustomTopBar) {
                FeatheredTopBar(
                    currentUser = uiState.currentUser,
                    isGuest = uiState.isGuest || !uiState.isLoggedIn,
                    unreadNotificationsCount = unreadNotificationsCount,
                    marketplaceBadgeCount = uiState.products.size.coerceAtMost(99),
                    isMarketplaceActive = uiState.currentScreen == Screen.MARKETPLACE,
                    onHomeClick = { viewModel.setScreen(Screen.FEED) },
                    onMarketplaceClick = { viewModel.setScreen(Screen.MARKETPLACE) },
                    onSearchClick = { viewModel.setShowSearchDialog(true) },
                    onNotificationsClick = {
                        if (uiState.isGuest || !uiState.isLoggedIn) {
                            viewModel.openAuth("login")
                        } else {
                            viewModel.setShowNotificationsOverlay(true)
                        }
                    },
                    onProfileClick = {
                        if (uiState.isGuest || !uiState.isLoggedIn) {
                            viewModel.openAuth("login")
                        } else {
                            viewModel.setScreen(Screen.PROFILE)
                        }
                    },
                    onLoginClick = { viewModel.openAuth("login") },
                    onMenuClick = { viewModel.setShowMenuOverlay(true) }
                )
            }
        },
        bottomBar = {
            if (!uiState.showNotificationsOverlay && !uiState.showSearchDialog && uiState.currentScreen != Screen.SEARCH && uiState.currentScreen != Screen.TERMS && uiState.currentScreen != Screen.AUTH && uiState.activeConversationId == null && uiState.currentScreen != Screen.REELS) {
                Column {
                    if (uiState.currentAudioTrack != null) {
                        GlobalAudioPlayer(
                            currentTrack = uiState.currentAudioTrack,
                            isPlaying = uiState.isPlayingAudio,
                            positionSeconds = uiState.audioPositionSeconds,
                            durationSeconds = uiState.audioDurationSeconds,
                            isExpanded = uiState.isPlayerExpanded,
                            isLiked = "music:${uiState.currentAudioTrack?.id}" in uiState.likedTrackKeys,
                            isShuffle = uiState.isShuffleEnabled,
                            isRepeat = uiState.isRepeatEnabled,
                            volume = uiState.audioVolume,
                            isDownloading = uiState.downloadingTrackId == uiState.currentAudioTrack?.id,
                            downloadProgress = uiState.downloadProgress,
                            downloadToast = uiState.downloadToast,
                            uploaderProfile = uiState.users.find { it.id == uiState.currentAudioTrack?.uploaderId },
                            totalPlays = uiState.currentAudioTrack?.let { active ->
                                uiState.trackPlays["music:${active.id}"]
                                    ?: uiState.songs.find { it.id == active.id }?.stats?.plays
                                    ?: 0L
                            } ?: 0L,
                            onTogglePlay = { viewModel.togglePlayAudio() },
                            onNext = { viewModel.nextTrack() },
                            onPrevious = { viewModel.prevTrack() },
                            onSeek = { viewModel.seekAudio(it) },
                            onStop = { viewModel.stopAudio() },
                            onClose = { viewModel.closeAudioPlayer() },
                            onExpand = { viewModel.setPlayerExpanded(true) },
                            onCollapse = { viewModel.setPlayerExpanded(false) },
                            onToggleLike = { uiState.currentAudioTrack?.let { viewModel.toggleLikeTrack(it.id) } },
                            onToggleShuffle = { viewModel.toggleShuffle() },
                            onToggleRepeat = { viewModel.toggleRepeat() },
                            onVolumeChange = { viewModel.setAudioVolume(it) },
                            onDownload = { uiState.currentAudioTrack?.let { viewModel.downloadTrack(it.id) } },
                            onTrackStarted = { viewModel.recordTrackPlayStarted(it) },
                            onPlaybackProgress = { posSec, durSec -> viewModel.syncAudioPlaybackState(posSec, durSec) },
                            onOpenDiscussions = { uiState.currentAudioTrack?.let { viewModel.openSongDiscussions(it) } },
                            onOpenShare = { uiState.currentAudioTrack?.let { viewModel.openShareTrack(it) } },
                            onArtistClick = { artistId ->
                                if (artistId > 0L) {
                                    viewModel.setPlayerExpanded(false)
                                    viewModel.openUserProfileById(artistId, tab = "Music")
                                }
                            }
                        )
                    }
                    FeatheredBottomNav(
                        currentScreen = uiState.currentScreen,
                        unreadMessagesCount = unreadMessagesCount,
                        loadingState = navLoadingState,
                        onTabSelected = { selectedScreen ->
                            if (selectedScreen == Screen.MESSAGES && (uiState.isGuest || !uiState.isLoggedIn)) {
                                viewModel.openAuth("login")
                            } else if (uiState.currentScreen == selectedScreen) {
                                // Tapped active tab, scroll to top (like Facebook / Instagram native behavior)
                                coroutineScope.launch {
                                    scrollRestorationController.scrollToTop(selectedScreen.name)
                                }
                            } else {
                                viewModel.setScreen(selectedScreen)
                            }
                        },
                        onPostClick = {
                            if (uiState.isGuest) viewModel.openAuth("login") else viewModel.setShowCreatePostDialog(true)
                        },
                        onMenuClick = { viewModel.setShowMenuOverlay(true) }
                    )
                }
            }
        }
    ) { innerPadding ->
        ProvideMarketplaceContext(
            products = uiState.products,
            onViewProduct = { pid: Long ->
                viewModel.openProductById(pid)
            }
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.unera.social.ui.components.LocalOnPostUpdated provides { updatedPost ->
                    viewModel.applyUpdatedPost(updatedPost)
                },
                com.unera.social.ui.components.LocalOnPostDeletedLocally provides { deletedPost ->
                    viewModel.removeDeletedPostLocally(deletedPost.id, deletedPost)
                }
            ) {
            val screenModifier = Modifier.padding(innerPadding)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.bgScreen)
            ) {
                AnimatedContent(
                    targetState = Triple(uiState.currentScreen, uiState.selectedUserProfile?.id, uiState.activeGroupId),
                    transitionSpec = {
                        destinationContentTransform(
                            targetScreen = targetState.first,
                            initialScreen = initialState.first,
                            isReturningBack = uiState.isReturningBack,
                            reducedMotion = reducedMotion
                        )
                    },
                    label = "feathered_screen_transition"
                ) { (activeScreen, _, _) ->
            when (activeScreen) {
                Screen.FEED -> {
                    FeedScreen(
                        isGuest = uiState.isGuest,
                        onRequestAuth = { viewModel.openAuth("login") },
                        currentUser = uiState.currentUser,
                        stories = uiState.stories,
                        posts = uiState.posts,
                        ads = uiState.sponsoredFeedAds,
                        products = uiState.products,
                        adCampaigns = uiState.adCampaigns,
                        onViewProduct = { productId ->
                            viewModel.openProductById(productId)
                        },
                        allUsers = uiState.users,
                        peopleYouMayKnow = uiState.peopleYouMayKnow,
                        onFollowFromPymk = { viewModel.toggleFollowUser(it) },
                        onFollowUser = { viewModel.toggleFollowUser(it) },
                        onDismissPymk = { viewModel.dismissPymk(it) },
                        pymkLoading = uiState.isPymkLoading,
                        groups = uiState.groups,
                        groupSuggestions = uiState.groupSuggestions,
                        isFeedLoading = uiState.isFeedLoading,
                        onRefresh = { viewModel.refreshFeed(forceRefresh = true) },
                        onOpenCreatePost = { viewModel.setShowCreatePostDialog(true) },
                        onPhotoClick = { viewModel.setShowCreatePostDialog(true, "photo") },
                        onVideoClick = { viewModel.setShowCreatePostDialog(true, "video") },
                        onCreateEventClick = { viewModel.setShowCreateEventDialog(true) },
                        onStoryClick = { viewModel.setSelectedStory(it) },
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onCommentPost = { viewModel.setSelectedPostForComments(it) },
                        onAddComment = { postId, text -> viewModel.addComment(postId, text) },
                        onAddReply = { postId, parentId, text -> viewModel.addReply(postId, parentId, text) },
                        onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                        onDeleteComment = { postId, commentId -> viewModel.deleteComment(postId, commentId) },
                        onToggleHideComment = { postId, commentId, isHidden -> viewModel.hideComment(postId, commentId, isHidden) },
                        onSavePost = { viewModel.toggleSavePost(it) },
                        onUserClick = { viewModel.openUserProfile(it) },
                        onAddStoryClick = { viewModel.setShowCreateStoryDialog(true) },
                        onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onSharePost = { postId -> viewModel.sharePost(postId) },
                        onOpenProduct = { product -> viewModel.setSelectedProductForDetail(product) },
                        onOpenMarketplace = { viewModel.setScreen(Screen.MARKETPLACE) },
                        onOpenEvent = { _ -> viewModel.setScreen(Screen.EVENTS) },
                        onRsvpEvent = { id, target, prev -> viewModel.rsvpEvent(id, target, prev) },
                        onOpenGroup = { groupId ->
                            viewModel.setActiveGroupId(groupId)
                            viewModel.setScreen(Screen.GROUPS)
                        },
                        onJoinGroup = { viewModel.joinGroup(it) },
                        onOpenVideos = { post ->
                            if (post != null) {
                                viewModel.openVideoReel(post)
                            } else {
                                viewModel.setScreen(Screen.REELS)
                            }
                        },
                        onDeletePost = { viewModel.deletePost(it) },
                        onEditPost = { id, text -> viewModel.editPost(id, text) },
                        onHidePost = { viewModel.hidePost(it) },
                        onReportPost = { id, reason -> viewModel.reportPost(id, reason) },
                        onPushMore = { viewModel.pushMore(it) },
                        pushedPosts = uiState.pushedPosts,
                        onPlayMusic = { song ->
                            val track = com.unera.social.model.AudioTrack(
                                id = song.id,
                                title = song.title,
                                artist = song.artist,
                                url = song.audioUrl,
                                cover = song.cover,
                                duration = song.durationSeconds,
                                uploaderId = song.uploaderId,
                                type = "music",
                                isVerified = song.isVerified,
                                likesCount = song.stats.likes
                            )
                            viewModel.playTrack(track)
                        },
                        uploadState = uiState.postUploadState,
                        onDismissUpload = { viewModel.dismissPostUpload() },
                        modifier = screenModifier
                    )
                }
                Screen.REELS -> {
                    ReelsScreen(
                        posts = if (uiState.videoPosts.isNotEmpty()) uiState.videoPosts else uiState.posts,
                        initialPostId = uiState.selectedVideoPostId,
                        ads = uiState.sponsoredFeedAds,
                        reels = uiState.reels,
                        currentUser = uiState.currentUser,
                        users = uiState.users,
                        stories = uiState.stories,
                        isLoading = uiState.isVideosLoading,
                        onReact = { post, type -> viewModel.reactToPost(post.id, type) },
                        onOpenComments = null,
                        onShare = { postId, _ -> viewModel.sharePost(postId) },
                        onFollow = { userId -> viewModel.toggleFollowUser(userId) },
                        onProfileClick = { userId -> viewModel.openUserProfileById(userId, tab = "Videos") },
                        onAddComment = { postId, text -> viewModel.addComment(postId, text) },
                        onAddReply = { postId, parentId, text -> viewModel.addReply(postId, parentId, text) },
                        onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                        onDeleteComment = { postId, commentId -> viewModel.deleteComment(postId, commentId) },
                        onToggleHideComment = { postId, commentId, isHidden -> viewModel.hideComment(postId, commentId, isHidden) },
                        isGuest = uiState.isGuest || !uiState.isLoggedIn,
                        onRequestAuth = { viewModel.openAuth("login") },
                        onStoryClick = { userId ->
                            val st = uiState.stories.find { it.author.id == userId }
                            if (st != null) {
                                viewModel.setSelectedStory(st)
                            } else {
                                viewModel.openUserProfileById(userId)
                            }
                        },
                        onLikeReel = { viewModel.toggleLikeReel(it) },
                        onSavePost = { viewModel.toggleSavePost(it) },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        onRefresh = { viewModel.refreshVideos() },
                        onNavigate = { destination -> viewModel.setScreen(destination) },
                        onOpenNotifications = { viewModel.setShowNotificationsOverlay(true) },
                        onOpenMenu = { viewModel.setShowMenuOverlay(true) },
                        unreadNotificationsCount = unreadNotificationsCount,
                        unreadMessagesCount = unreadMessagesCount,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Screen.MARKETPLACE -> {
                    MarketplaceScreen(
                        products = uiState.products,
                        selectedCategory = uiState.selectedCategory,
                        selectedCountry = uiState.selectedCountry,
                        marketMode = uiState.marketMode,
                        isLoading = uiState.isProductsLoading,
                        onCategorySelected = { viewModel.setSelectedCategory(it) },
                        onCountrySelected = { viewModel.setSelectedCountry(it) },
                        onMarketModeSelected = { viewModel.setMarketMode(it) },
                        onProductClick = { viewModel.setSelectedProductForDetail(it) },
                        onOpenCreateProduct = {
                            if (uiState.isGuest) viewModel.openAuth("login") else viewModel.setShowCreateProductDialog(true)
                        },
                        onToggleSaveProduct = { viewModel.toggleSaveProduct(it) },
                        onRefresh = { viewModel.refreshLiveProducts(forceRefresh = true) },
                        onNavigateBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.EVENTS -> {
                    EventsScreen(
                        events = uiState.events,
                        posts = uiState.posts,
                        currentUser = uiState.currentUser,
                        isGuest = uiState.isGuest,
                        onRequestAuth = { viewModel.openAuth("login") },
                        onToggleInterested = {
                            if (uiState.isGuest) viewModel.openAuth("login") else viewModel.toggleInterestedEvent(it)
                        },
                        onToggleGoing = {
                            if (uiState.isGuest) viewModel.openAuth("login") else viewModel.toggleGoingEvent(it)
                        },
                        onRsvpEvent = { id, target, prev ->
                            viewModel.rsvpEvent(id, target, prev)
                        },
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onAddComment = { postId, comment -> viewModel.addComment(postId, comment) },
                        onAddReply = { postId, parentId, reply -> viewModel.addReply(postId, parentId, reply) },
                        onSharePost = { viewModel.sharePost(it) },
                        onShareEvent = { post, destination -> viewModel.sharePost(post, destination) },
                        onOpenCreateEvent = {
                            if (uiState.isGuest) viewModel.openAuth("login") else viewModel.setShowCreateEventDialog(true)
                        },
                        onProfileClick = { userId ->
                            viewModel.openUserProfileById(userId)
                        },
                        allUsers = uiState.users,
                        modifier = screenModifier
                    )
                }
                Screen.MESSAGES -> {
                    MessagesScreen(
                        conversations = uiState.conversations,
                        followingUsers = uiState.followingUsers,
                        allUsers = uiState.users,
                        activeConversationId = uiState.activeConversationId,
                        currentUser = uiState.currentUser,
                        isConversationsLoading = uiState.isConversationsLoading,
                        recipientOnline = uiState.recipientOnline,
                        recipientLastSeen = uiState.recipientLastSeen,
                        chatDrafts = uiState.chatDrafts,
                        chatProductDrafts = uiState.chatProductDrafts,
                        onUpdateDraft = { convId, text -> viewModel.updateChatDraft(convId, text) },
                        onClearDraft = { convId -> viewModel.clearChatDraft(convId) },
                        onClearProductDraft = { convId -> viewModel.clearChatProductDraft(convId) },
                        onOpenConversation = { viewModel.openConversation(it) },
                        onCloseConversation = { viewModel.closeConversation() },
                        onSendMessage = { convId, text, replyToId, atts ->
                            viewModel.sendMessage(convId, text, replyToId, atts)
                        },
                        onSendFile = { convId, uri, text ->
                            viewModel.uploadAndSendFile(convId, uri, text)
                        },
                        onSendVoiceNote = { convId, bytes, durationSec ->
                            viewModel.uploadAndSendVoiceNote(convId, bytes, durationSec)
                        },
                        onEditMessage = { convId, msgId, text -> viewModel.editChatMessage(convId, msgId, text) },
                        onDeleteMessage = { convId, msgId, deleteForEveryone -> viewModel.deleteChatMessage(convId, msgId, deleteForEveryone) },
                        onStartCall = { user, mode -> viewModel.startCall(user, mode) },
                        onStartNewChat = { user -> viewModel.startConversationWithUser(user) },
                        onRefresh = { viewModel.refreshConversations() },
                        onViewProduct = { pid ->
                            viewModel.openProductById(pid)
                        },
                        onDownloadAttachment = { att -> viewModel.downloadChatAttachment(att) },
                        modifier = screenModifier
                    )
                }
                Screen.PROFILE -> {
                    val activeUser = uiState.selectedUserProfile ?: uiState.currentUser
                    val activeFollowerIds = uiState.userProfileFollowerIds[activeUser.id]
                    val activeProfileFollowers = uiState.userProfileFollowers[activeUser.id].orEmpty()
                    val activeFollowingIds = remember(uiState.followingUsers, uiState.users, uiState.discoverProfiles) {
                        buildSet {
                            uiState.followingUsers.forEach { if (it.id > 0L) add(it.id) }
                            uiState.users.forEach { if (it.id > 0L && it.isFollowing) add(it.id) }
                            uiState.discoverProfiles.forEach { if (it.id > 0L && it.isFollowing) add(it.id) }
                        }
                    }
                    ProfileScreen(
                        isGuest = uiState.isGuest,
                        onRequestAuth = { viewModel.openAuth("login") },
                        user = activeUser,
                        currentUser = uiState.currentUser,
                        allUsers = uiState.users,
                        profileFollowers = activeProfileFollowers,
                        profileFollowersTotalCount = activeFollowerIds?.size ?: activeUser.followersCount,
                        isFollowersLoading = uiState.loadingProfileFollowersForId == activeUser.id,
                        isLoadingMoreFollowers = uiState.loadingMoreProfileFollowersForId == activeUser.id,
                        followingIds = activeFollowingIds,
                        onLoadProfileFollowers = { uid -> viewModel.loadProfileFollowers(uid) },
                        onLoadMoreProfileFollowers = { uid -> viewModel.loadMoreProfileFollowers(uid) },
                        onSearchProfileFollowers = { uid -> viewModel.resolveProfileFollowersForSearch(uid) },
                        allPosts = uiState.userProfilePosts[activeUser.id] ?: uiState.posts.filter { it.author.id == activeUser.id },
                        allReels = uiState.reels,
                        allStories = uiState.stories,
                        allProducts = uiState.products,
                        allSongs = uiState.songs,
                        currentAudioTrack = uiState.currentAudioTrack,
                        isPlayingAudio = uiState.isPlayingAudio,
                        likedTrackKeys = uiState.likedTrackKeys,
                        trackPlays = uiState.trackPlays,
                        onPlaySong = { song ->
                            viewModel.playTrack(
                                AudioTrack(
                                    id = song.id,
                                    title = song.title,
                                    artist = song.artist,
                                    duration = song.durationSeconds,
                                    url = song.audioUrl,
                                    uploaderId = song.uploaderId,
                                    cover = song.cover,
                                    type = "music",
                                    isVerified = song.isVerified,
                                    likesCount = song.stats.likes
                                )
                            )
                        },
                        onToggleLikeSong = { songId -> viewModel.toggleLikeTrack(songId) },
                        onDeleteSong = { songId -> viewModel.deleteUploadedSong(songId) },
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onReactPostItem = { post, reaction -> viewModel.reactToPost(post, reaction) },
                        onCommentPost = { viewModel.setSelectedPostForComments(it) },
                        onSavePost = { viewModel.toggleSavePost(it) },
                        onSharePost = { viewModel.sharePost(it) },
                        onSharePostItem = { post -> viewModel.sharePost(post) },
                        onRsvpEvent = { id, target, prev -> viewModel.rsvpEvent(id, target, prev) },
                        onOpenProduct = { product -> viewModel.setSelectedProductForDetail(product) },
                        onDeleteProduct = { productId -> viewModel.deleteProductListing(productId) },
                        onUpdateUserDetails = { bio, work, edu, loc, web ->
                            viewModel.updateUserDetails(bio, work, edu, loc, web)
                        },
                        onUpdateCoverImage = { uri ->
                            viewModel.updateCoverImage(uri)
                        },
                        onFollowUser = { viewModel.toggleFollowUser(it) },
                        onProfileClick = { targetUser ->
                            viewModel.openUserProfile(targetUser)
                        },
                        onMessageUser = { targetUser ->
                            viewModel.startConversationWithUser(targetUser)
                        },
                        onAddStoryClick = {
                            viewModel.setShowCreateStoryDialog(true)
                        },
                        onVerifyUser = { viewModel.toggleVerifyUser(it) },
                        onSuspendUser = { userId, duration, reason ->
                            viewModel.suspendUser(userId, duration, reason)
                        },
                        onUnsuspendUser = { viewModel.unsuspendUser(it) },
                        onToggleModeratorRole = { viewModel.toggleModeratorRole(it) },
                        onDeletePost = { viewModel.deletePost(it) },
                        onEditPost = { id, text -> viewModel.editPost(id, text) },
                        onReportPost = { id, reason -> viewModel.reportPost(id, reason) },
                        onPushMore = { viewModel.pushMore(it) },
                        pushedPosts = uiState.pushedPosts,
                        onOpenVideo = { post -> viewModel.openVideoReel(post) },
                        initialTab = uiState.selectedUserProfileTab,
                        onBack = if (activeUser.id != uiState.currentUser.id || uiState.canNavigateBack) {
                            { viewModel.navigateBack() }
                        } else null,
                        modifier = screenModifier
                    )
                }
                Screen.DISCOVER_PEOPLE -> {
                    SuggestedProfilesPage(
                        currentUser = uiState.currentUser,
                        users = uiState.discoverProfiles,
                        isLoading = uiState.isDiscoverProfilesLoading,
                        isLoadingMore = uiState.isLoadingMoreDiscoverProfiles,
                        hasMore = uiState.hasMoreDiscoverProfiles,
                        onLoadMore = { viewModel.loadMoreDiscoverProfiles() },
                        onFollow = { viewModel.toggleFollowUser(it) },
                        onProfileClick = { userId ->
                            val targetUser = uiState.discoverProfiles.find { it.id == userId }
                                ?: uiState.users.find { it.id == userId }
                                ?: uiState.peopleYouMayKnow.find { it.id == userId }
                            if (targetUser != null) {
                                viewModel.openUserProfile(targetUser)
                            } else {
                                viewModel.openUserProfileById(userId)
                            }
                        },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.BIRTHDAYS -> {
                    BirthdaysPage(
                        currentUser = uiState.currentUser,
                        users = uiState.birthdayFollowerUsers,
                        isLoading = uiState.isBirthdaysLoading,
                        onLoadBirthdays = { viewModel.loadFollowerBirthdays() },
                        onMessage = { targetUser, isToday ->
                            val recipientName = targetUser.name.trim().ifBlank { "Friend" }
                            val wishDraft = if (isToday) {
                                "Happy Birthday, $recipientName! 🎂🎉 Wishing you a wonderful day filled with joy, good health, and continued success in the year ahead. ✨🥳"
                            } else {
                                "Happy Birthday in advance, $recipientName! 🎂🎉 Wishing you a wonderful celebration tomorrow filled with joy, good health, and continued success. ✨🥳"
                            }
                            viewModel.startConversationWithUser(
                                user = targetUser,
                                initialDraft = wishDraft
                            )
                        },
                        onProfileClick = { userId ->
                            val targetUser = uiState.birthdayFollowerUsers.find { it.id == userId }
                                ?: uiState.users.find { it.id == userId }
                            if (targetUser != null) {
                                viewModel.openUserProfile(targetUser)
                            } else {
                                viewModel.openUserProfileById(userId)
                            }
                        },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.SAVED_POSTS -> {
                    SavedPostsPage(
                        currentUser = uiState.currentUser,
                        users = uiState.users,
                        posts = (uiState.posts + uiState.savedPosts).distinctBy { it.id },
                        reels = uiState.reels,
                        savedTimestamps = uiState.savedPostTimestamps,
                        onProfileClick = { userId ->
                            val targetUser = uiState.users.find { it.id == userId }
                            if (targetUser != null) {
                                viewModel.openUserProfile(targetUser)
                            } else {
                                viewModel.openUserProfileById(userId)
                            }
                        },
                        onVideoClick = { _ ->
                            viewModel.setScreen(Screen.REELS)
                        },
                        onOpenComments = { post ->
                            viewModel.setSelectedPostForComments(post)
                        },
                        onReact = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onCommentPost = { viewModel.setSelectedPostForComments(it) },
                        onSavePost = { viewModel.toggleSavePost(it) },
                        onSaveReel = { viewModel.toggleSaveReel(it) },
                        onShare = { viewModel.sharePost(it.id) },
                        onFollowUser = { viewModel.toggleFollowUser(it) },
                        onOpenProduct = { viewModel.setSelectedProductForDetail(it) },
                        onOpenEvent = { _ -> viewModel.setScreen(Screen.EVENTS) },
                        onOpenGroup = { groupId ->
                            viewModel.setActiveGroupId(groupId)
                            viewModel.setScreen(Screen.GROUPS)
                        },
                        onPlayMusic = { song ->
                            val track = com.unera.social.model.AudioTrack(
                                id = song.id,
                                title = song.title,
                                artist = song.artist,
                                url = song.audioUrl,
                                cover = song.cover,
                                duration = song.durationSeconds,
                                uploaderId = song.uploaderId,
                                type = "music",
                                isVerified = song.isVerified,
                                likesCount = song.stats.likes
                            )
                            viewModel.playTrack(track)
                        },
                        onOpenVideo = { post -> viewModel.openVideoReel(post) },
                        onDeletePost = { viewModel.deletePost(it) },
                        onEditPost = { id, text -> viewModel.editPost(id, text) },
                        onHidePost = { viewModel.hidePost(it) },
                        onReportPost = { id, reason -> viewModel.reportPost(id, reason) },
                        onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                        onRequestAuth = { viewModel.openAuth("login") },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.MEMORIES -> {
                    val combinedMemoryPosts = remember(
                        uiState.posts,
                        uiState.userProfilePosts,
                        uiState.currentUser.id
                    ) {
                        val feedMine = uiState.posts.filter { it.author.id == uiState.currentUser.id }
                        val profileMine = uiState.userProfilePosts[uiState.currentUser.id].orEmpty()
                        (feedMine + profileMine).distinctBy { it.id }
                    }
                    MemoriesPage(
                        currentUser = uiState.currentUser,
                        posts = combinedMemoryPosts,
                        allUsers = uiState.users,
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onCommentPost = { viewModel.setSelectedPostForComments(it) },
                        onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onSharePost = { viewModel.sharePost(it) },
                        onSavePost = { viewModel.toggleSavePost(it) },
                        onFollowUser = { viewModel.toggleFollowUser(it) },
                        onUserClick = { viewModel.openUserProfile(it) },
                        onOpenProduct = { viewModel.setSelectedProductForDetail(it) },
                        onOpenEvent = { _ -> viewModel.setScreen(Screen.EVENTS) },
                        onOpenGroup = { groupId ->
                            viewModel.setActiveGroupId(groupId)
                            viewModel.setScreen(Screen.GROUPS)
                        },
                        onPlayMusic = { song ->
                            val track = com.unera.social.model.AudioTrack(
                                id = song.id,
                                title = song.title,
                                artist = song.artist,
                                url = song.audioUrl,
                                cover = song.cover,
                                duration = song.durationSeconds,
                                uploaderId = song.uploaderId,
                                type = "music",
                                isVerified = song.isVerified,
                                likesCount = song.stats.likes
                            )
                            viewModel.playTrack(track)
                        },
                        onOpenVideo = { post -> viewModel.openVideoReel(post) },
                        onDeletePost = { viewModel.deletePost(it) },
                        onEditPost = { id, text -> viewModel.editPost(id, text) },
                        onHidePost = { viewModel.hidePost(it) },
                        onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                        onRequestAuth = { viewModel.openAuth("login") },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.STORY_FEED -> {
                    StoryFeedPage(
                        currentUser = uiState.currentUser,
                        stories = uiState.stories,
                        ads = uiState.sponsoredFeedAds,
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        onAddStoryClick = { viewModel.setShowCreateStoryDialog(true) },
                        onStoryClick = { story -> viewModel.setSelectedStory(story) },
                        modifier = screenModifier
                    )
                }
                Screen.MUSIC -> {
                    MusicSystemScreen(
                        currentUser = uiState.currentUser,
                        users = uiState.users,
                        songs = uiState.songs,
                        currentTrack = uiState.currentAudioTrack,
                        isPlaying = uiState.isPlayingAudio,
                        likedTrackKeys = uiState.likedTrackKeys,
                        myTotalPlays = uiState.myTotalPlays,
                        trackPlays = uiState.trackPlays,
                        uploadProgress = uiState.songUploadProgress,
                        uploadStatus = uiState.songUploadStatus,
                        isLoading = uiState.isSongsLoading,
                        downloadingTrackId = uiState.downloadingTrackId,
                        downloadProgress = uiState.downloadProgress,
                        downloadedTrackIds = uiState.downloadedTrackIds,
                        onRefresh = { viewModel.refreshLiveSongs(force = true) },
                        onPlayTrack = { viewModel.playTrack(it) },
                        onTogglePlay = { viewModel.togglePlayAudio() },
                        onToggleLikeTrack = { viewModel.toggleLikeTrack(it) },
                        onDownloadSong = { viewModel.downloadTrack(it) },
                        onUploadSong = { title, artist, genre, album, cover, audio ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.uploadSong(title, artist, genre, album, cover, audio)
                        },
                        onPublishSingle = { title, artist, genre, album, coverUri, audioUri ->
                            viewModel.publishSingleSong(context, title, artist, genre, album, coverUri, audioUri)
                        },
                        onPublishAlbum = { albumTitle, artist, genre, coverUri, tracks ->
                            viewModel.publishAlbum(context, albumTitle, artist, genre, coverUri, tracks)
                        },
                        onDeleteUploadedSong = { viewModel.deleteUploadedSong(it) },
                        onProfileClick = { userId ->
                            viewModel.openUserProfileById(userId, tab = "Music")
                        },
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.GROUPS -> {
                    val activeGid = uiState.activeGroupId
                    GroupsScreen(
                        currentUser = uiState.currentUser,
                        groups = uiState.groups,
                        groupPosts = uiState.groupPosts,
                        groupInvites = uiState.groupInvites,
                        allEvents = uiState.events,
                        allUsers = uiState.users,
                        initialGroupId = activeGid,
                        groupSuggestions = uiState.groupSuggestions,
                        groupMembers = if (activeGid != null) uiState.groupMembers[activeGid] ?: emptyList() else emptyList(),
                        groupEvents = if (activeGid != null) uiState.groupEvents[activeGid] ?: emptyList() else emptyList(),
                        isGroupsLoading = uiState.isGroupsLoading,
                        isGroupPostsLoading = uiState.isGroupPostsLoading,
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        onSelectGroup = { gid -> viewModel.setActiveGroupId(gid) },
                        onCreateGroup = { name, desc, type, cat, prof, cov ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.createGroup(name, desc, type, cat, prof, cov)
                        },
                        onJoinGroup = {
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.joinGroup(it)
                        },
                        onLeaveGroup = { viewModel.leaveGroup(it) },
                        onDeleteGroup = { viewModel.deleteGroup(it) },
                        onUpdateGroupSettings = { gid, name, desc, postingAllowed ->
                            viewModel.updateGroupSettings(gid, name, desc, postingAllowed)
                        },
                        onPostToGroup = { gid, content, images, price, curr, cond, loc, stat, job, comp, jType, sal, appType, appVal ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.postToGroup(context, gid, content, images, price, curr, cond, loc, stat, job, comp, jType, sal, appType, appVal)
                        },
                        onToggleLikePost = { pid, r ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.toggleLikeGroupPost(pid, r)
                        },
                        onAddPostComment = { pid, text ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.addGroupPostComment(pid, text)
                        },
                        onDeletePost = { viewModel.deleteGroupPost(it) },
                        onGroupPostUpdated = { viewModel.applyUpdatedGroupPost(it) },
                        onGroupPostDeletedLocally = { viewModel.removeDeletedGroupPostLocally(it) },
                        onSharePost = {
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.shareGroupPost(it)
                        },
                        onInviteUser = { gid, uid -> viewModel.inviteUserToGroup(gid, uid) },
                        onAcceptInvite = { invId, gid -> viewModel.acceptGroupInvite(invId, gid) },
                        onDeclineInvite = { viewModel.declineGroupInvite(it) },
                        onToggleMemberPosting = { gid, uid, disabled -> viewModel.toggleMemberPosting(gid, uid, disabled) },
                        onSetMemberRole = { gid, uid, role -> viewModel.setMemberRole(gid, uid, role) },
                        onRemoveMember = { gid, uid -> viewModel.removeGroupMember(gid, uid) },
                        onProfileClick = { userId ->
                            viewModel.openUserProfileById(userId)
                        },
                        uploadState = uiState.postUploadState,
                        onDismissUpload = { viewModel.dismissPostUpload() },
                        savedPostIds = uiState.savedPostIds,
                        onSavePost = { gPost, grp ->
                            if (uiState.isGuest) viewModel.openAuth("login")
                            else viewModel.toggleSaveGroupPost(gPost, grp)
                        },
                        modifier = screenModifier
                    )
                }
                Screen.SETTINGS -> {
                    SettingsScreen(
                        currentUser = uiState.currentUser,
                        isGuest = uiState.isGuest || !uiState.isLoggedIn,
                        isLightMode = uiState.isLightMode,
                        onToggleLightMode = { enabled -> viewModel.setLightMode(enabled) },
                        onClose = { viewModel.setScreen(Screen.FEED) },
                        onLogout = { viewModel.logoutUser() },
                        onUpdateUserDetails = { name, bio, work, edu, loc, web, gender, bday ->
                            viewModel.updateFullProfileDetails(name, bio, work, edu, loc, web, gender, bday)
                        },
                        onChangePassword = { curr, new ->
                            viewModel.changePassword(curr, new)
                        },
                        onDeleteAccount = {
                            viewModel.deleteAccount()
                        },
                        onOpenHelpSupport = {
                            viewModel.setScreen(Screen.HELP_SUPPORT)
                        },
                        onOpenTerms = {
                            viewModel.setScreen(Screen.TERMS)
                        },
                        modifier = screenModifier
                    )
                }
                Screen.ADS_MANAGER -> {
                    AdsManagerScreen(
                        campaigns = uiState.adCampaigns,
                        currentUser = uiState.currentUser,
                        userPosts = uiState.posts.filter { it.author.id == uiState.currentUser.id },
                        initialPost = uiState.activeAdCampaignToBoostPost,
                        isLoading = uiState.isMyAdsLoading,
                        onRefresh = { viewModel.fetchMyAds() },
                        onPauseCampaign = { viewModel.pauseAdCampaign(it) },
                        onResumeCampaign = { viewModel.resumeAdCampaign(it) },
                        onDeleteCampaign = { viewModel.deleteAdCampaign(it) },
                        onCreateCampaign = { postId, name, type, mediaUrl, mediaUrls, desc, link, phone, email, cta, loc, budget, days, onResult ->
                            viewModel.createAdCampaign(postId, name, type, mediaUrl, mediaUrls, desc, link, phone, email, cta, loc, budget, days, onResult)
                        },
                        onBack = {
                            viewModel.setAdCampaignToBoostPost(null)
                            viewModel.setScreen(Screen.FEED)
                        },
                        modifier = screenModifier
                    )
                }
                Screen.AUTH -> {
                    AuthScreen(
                        initialMode = uiState.authMode,
                        onClose = { viewModel.setScreen(Screen.FEED) },
                        onLogin = { email, pass -> viewModel.loginUser(email, pass) },
                        onSignup = { u, e, p, nat, loc, bday, gen -> viewModel.registerUser(u, e, p, nat, loc, bday, gen) },
                        onRequestPasswordReset = { email -> viewModel.requestPasswordReset(email) },
                        onValidateResetToken = { token -> viewModel.validatePasswordResetToken(token) },
                        onSubmitPasswordReset = { token, pass, confirm -> viewModel.submitPasswordReset(token, pass, confirm) },
                        onContinueAsGuest = { viewModel.continueAsGuest() },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Screen.HELP_SUPPORT -> {
                    HelpSupportScreen(
                        currentUser = uiState.currentUser,
                        onBack = { viewModel.setScreen(Screen.FEED) },
                        modifier = screenModifier
                    )
                }
                Screen.SEARCH -> {
                    // Full page handled in outer branch
                }
                Screen.HASHTAG -> {
                    HashtagScreen(
                        displayTag = uiState.activeHashtagDisplay.ifBlank { uiState.activeHashtag },
                        canonicalTag = uiState.activeHashtag,
                        posts = uiState.hashtagPosts,
                        discussions = uiState.hashtagDiscussions,
                        activeSort = uiState.hashtagSort,
                        isLoading = uiState.isHashtagLoading,
                        isLoadingMore = uiState.isLoadingMoreHashtagPosts,
                        hasMore = uiState.hasMoreHashtagPosts,
                        errorMessage = uiState.hashtagError,
                        currentUser = uiState.currentUser,
                        isGuest = uiState.isGuest,
                        savedPostIds = uiState.savedPostIds,
                        followingIds = uiState.followingUsers.map { it.id }.toSet(),
                        pushedPosts = uiState.pushedPosts,
                        onBack = { viewModel.navigateBack() },
                        onSelectSort = { sort -> viewModel.setHashtagSort(sort) },
                        onLoadMore = { viewModel.loadMoreHashtagPosts() },
                        onRetry = { viewModel.openHashtag(uiState.activeHashtagDisplay.ifBlank { uiState.activeHashtag }) },
                        onRequestAuth = { viewModel.openAuth("login") },
                        onLikePost = { viewModel.toggleLikePost(it) },
                        onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                        onCommentPost = { post -> viewModel.setSelectedPostForComments(post) },
                        onSharePost = { postId -> viewModel.sharePost(postId) },
                        onSavePost = { postId -> viewModel.toggleSavePost(postId) },
                        onProfileClick = { userId -> viewModel.openUserProfileById(userId) },
                        onFollow = { userId -> viewModel.toggleFollowUser(userId) },
                        onOpenGroup = { groupId ->
                            viewModel.setActiveGroupId(groupId)
                            viewModel.setScreen(Screen.GROUPS)
                        },
                        onOpenProduct = { product -> viewModel.setSelectedProductForDetail(product) },
                        onOpenEvent = { _ -> viewModel.setScreen(Screen.EVENTS) },
                        onPlayMusic = { song ->
                            val track = com.unera.social.model.AudioTrack(
                                id = song.id,
                                title = song.title,
                                artist = song.artist,
                                url = song.audioUrl,
                                cover = song.cover,
                                duration = song.durationSeconds,
                                uploaderId = song.uploaderId,
                                type = "music",
                                isVerified = song.isVerified,
                                likesCount = song.stats.likes
                            )
                            viewModel.playTrack(track)
                        },
                        onOpenVideoPost = { videoPost -> viewModel.openVideoReel(videoPost) },
                        onStoryClick = { story -> viewModel.setSelectedStory(story) },
                        onDeletePost = { viewModel.deletePost(it) },
                        onEditPost = { id, text -> viewModel.editPost(id, text) },
                        onHidePost = { viewModel.hidePost(it) },
                        onReportPost = { id, reason -> viewModel.reportPost(id, reason) },
                        onPushMore = { viewModel.pushMore(it) },
                        onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                        onRsvpEvent = { id, target, prev -> viewModel.rsvpEvent(id, target, prev) },
                        modifier = screenModifier
                    )
                }
                Screen.TERMS -> {
                    TermsOfServiceScreen(
                        onBack = { viewModel.setScreen(Screen.SETTINGS) },
                        onOpenPrivacy = { viewModel.setScreen(Screen.SETTINGS) },
                        modifier = screenModifier
                    )
                }
            }
            }

            // Coordinated Notifications overlay (slide-in + fade without destroying feed scroll behind it)
            AnimatedVisibility(
                visible = uiState.showNotificationsOverlay,
                enter = fadeIn(tween(if (reducedMotion) 60 else 200, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(if (reducedMotion) 60 else 220, easing = FastOutSlowInEasing)) { it / 18 },
                exit = fadeOut(tween(if (reducedMotion) 60 else 150, easing = FastOutSlowInEasing)) +
                    slideOutVertically(tween(if (reducedMotion) 60 else 170, easing = FastOutSlowInEasing)) { it / 20 }
            ) {
                NotificationsScreen(
                    notifications = uiState.notifications,
                    users = uiState.users,
                    groups = uiState.groups,
                    currentUser = uiState.currentUser,
                    onBack = { viewModel.setShowNotificationsOverlay(false) },
                    onProfileClick = { userId ->
                        viewModel.setShowNotificationsOverlay(false)
                        viewModel.openUserProfileById(userId)
                    },
                    onOpenNotification = { notif ->
                        viewModel.openNotification(notif)
                    },
                    onMarkAllAsRead = { viewModel.markNotificationsAsRead() },
                    onDeleteNotification = { notifId -> viewModel.deleteNotification(notifId) },
                    onToggleRead = { notifId, isRead -> viewModel.markNotificationRead(notifId, isRead) },
                    onAcceptGroupInvite = { notifId, groupId -> viewModel.acceptGroupInvite(notifId, groupId) },
                    onDeclineGroupInvite = { notifId, groupId -> viewModel.declineGroupInvite(notifId, groupId) },
                    onLoadMore = { viewModel.loadMoreNotifications() },
                    hasMore = uiState.hasMoreNotifications,
                    isLoadingMore = uiState.isLoadingMoreNotifications,
                    isRefreshing = uiState.isNotificationsLoading,
                    onRefresh = { viewModel.refreshNotifications(silent = false) },
                    modifier = screenModifier
                )
            }

            // Coordinated Search overlay
            AnimatedVisibility(
                visible = uiState.showSearchDialog || uiState.currentScreen == Screen.SEARCH,
                enter = fadeIn(tween(if (reducedMotion) 60 else 180, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(if (reducedMotion) 60 else 140, easing = FastOutSlowInEasing))
            ) {
                SearchScreen(
                    onBack = {
                        viewModel.setShowSearchDialog(false)
                        viewModel.setSearchQuery("")
                        if (uiState.currentScreen == Screen.SEARCH) {
                            viewModel.navigateBack()
                        }
                    },
                    users = allKnownUsers,
                    posts = uiState.posts,
                    groupPosts = uiState.groupPosts,
                    reels = uiState.reels,
                    groups = (uiState.groups + uiState.groupSuggestions).distinctBy { it.id },
                    marketplaceItems = uiState.products,
                    currentUser = uiState.currentUser,
                    isGuest = uiState.isGuest,
                    onRequestAuth = { viewModel.openAuth("login") },
                    onProfileClick = { userId ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.openUserProfileById(userId)
                    },
                    onHashtagClick = { tag ->
                        viewModel.openHashtag(tag)
                    },
                    onOpenGroup = { groupId ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.setActiveGroupId(groupId)
                        viewModel.setScreen(Screen.GROUPS)
                    },
                    onFollow = { userId ->
                        viewModel.toggleFollowUser(userId)
                    },
                    onVideoClick = { _ ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.setScreen(Screen.REELS)
                    },
                    onPostClick = { post ->
                        viewModel.setSelectedPostForComments(post)
                    },
                    onViewProduct = { productId ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.openProductById(productId)
                    },
                    onLikePost = { viewModel.toggleLikePost(it) },
                    onReactPost = { postId, reaction -> viewModel.reactToPost(postId, reaction) },
                    onCommentPost = { post -> viewModel.setSelectedPostForComments(post) },
                    onSharePost = { postId -> viewModel.sharePost(postId) },
                    onSavePost = { postId -> viewModel.toggleSavePost(postId) },
                    onOpenProduct = { product ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.setSelectedProductForDetail(product)
                    },
                    onOpenEvent = { _ ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.setScreen(Screen.EVENTS)
                    },
                    onPlayMusic = { song ->
                        val track = com.unera.social.model.AudioTrack(
                            id = song.id,
                            title = song.title,
                            artist = song.artist,
                            url = song.audioUrl,
                            cover = song.cover,
                            duration = song.durationSeconds,
                            uploaderId = song.uploaderId,
                            type = "music",
                            isVerified = song.isVerified,
                            likesCount = song.stats.likes
                        )
                        viewModel.playTrack(track)
                    },
                    onOpenVideoPost = { videoPost ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.openVideoReel(videoPost)
                    },
                    onStoryClick = { story ->
                        viewModel.setShowSearchDialog(false)
                        viewModel.setSelectedStory(story)
                    },
                    onDeletePost = { viewModel.deletePost(it) },
                    onEditPost = { id, text -> viewModel.editPost(id, text) },
                    onHidePost = { viewModel.hidePost(it) },
                    onReportPost = { id, reason -> viewModel.reportPost(id, reason) },
                    onPushMore = { viewModel.pushMore(it) },
                    pushedPosts = uiState.pushedPosts,
                    onLikeComment = { postId, commentId -> viewModel.likeComment(postId, commentId) },
                    onRsvpEvent = { id, target, prev -> viewModel.rsvpEvent(id, target, prev) },
                    modifier = screenModifier
                )
            }
            }
            }
        }
    }

    // Modal Dialogs
    if (uiState.showCreatePostDialog) {
        val context = androidx.compose.ui.platform.LocalContext.current
        CreatePostModal(
            currentUser = uiState.currentUser,
            allUsers = allKnownUsers,
            initialOpenPicker = uiState.createPostInitialPicker,
            onDismiss = { viewModel.setShowCreatePostDialog(false) },
            onSubmit = { content, mediaUrl, mediaUrls, feeling, location, background, taggedUsers, mediaType, linkPreview ->
                viewModel.createPost(
                    context = context,
                    content = content,
                    mediaUrl = mediaUrl,
                    feeling = feeling,
                    mediaUrls = mediaUrls,
                    location = location,
                    backgroundStyle = background,
                    taggedUsers = taggedUsers,
                    explicitMediaType = mediaType,
                    linkPreview = linkPreview
                )
            },
            onCreateEventClick = {
                viewModel.setShowCreatePostDialog(false)
                viewModel.setShowCreateEventDialog(true)
            }
        )
    }

    if (uiState.selectedPostForComments != null) {
        val selectedPost = uiState.selectedPostForComments!!
        var commentsGalleryState by remember(selectedPost.id) { mutableStateOf<Pair<List<String>, Int>?>(null) }

        DiscussionsSheetDialog(
            post = selectedPost,
            currentUser = uiState.currentUser,
            isGuest = uiState.isGuest || !uiState.isLoggedIn,
            onRequestAuth = { viewModel.openAuth("login") },
            isFollowing = selectedPost.author.isFollowing,
            allUsers = allKnownUsers,
            postTarget = uiState.notificationPostTarget,
            onFollowToggle = {
                viewModel.toggleFollowUser(selectedPost.author.id)
            },
            onDismiss = { viewModel.setSelectedPostForComments(null) },
            onAddComment = { commentText ->
                viewModel.addComment(selectedPost.id, commentText)
            },
            onAddReply = { parentId, replyText ->
                viewModel.addReply(selectedPost.id, parentId, replyText)
            },
            onLikeComment = { commentId ->
                viewModel.likeComment(selectedPost.id, commentId)
            },
            onDeleteComment = { commentId ->
                viewModel.deleteComment(selectedPost.id, commentId)
            },
            onToggleHideComment = { commentId, isHidden ->
                viewModel.hideComment(selectedPost.id, commentId, isHidden)
            },
            onProfileClick = { author ->
                viewModel.setSelectedPostForComments(null)
                viewModel.openUserProfile(author)
            },
            onLikePost = {
                viewModel.reactToPost(selectedPost, "like")
            },
            onReactPost = { reactionType ->
                viewModel.reactToPost(selectedPost, reactionType)
            },
            onSharePost = {
                viewModel.sharePost(selectedPost)
            },
            onSharePostWithDestination = { dest ->
                viewModel.sharePost(selectedPost, destination = dest)
            },
            onSyncCommentLike = { commentId, isLiked, likesCount, reactionType ->
                viewModel.syncCommentLikeFromSheet(selectedPost.id, commentId, isLiked, likesCount, reactionType)
            },
            onSyncReplyAdded = { parentId, confirmedReply ->
                viewModel.syncReplyFromSheet(selectedPost.id, parentId, confirmedReply)
            },
            onSavePost = {
                viewModel.toggleSavePost(selectedPost.id)
            },
            onOpenProduct = { prod ->
                viewModel.setSelectedPostForComments(null)
                viewModel.setSelectedProductForDetail(prod)
            },
            onOpenEvent = { _ ->
                viewModel.setSelectedPostForComments(null)
                viewModel.setScreen(Screen.EVENTS)
            },
            onOpenGroup = { gid ->
                viewModel.setSelectedPostForComments(null)
                viewModel.setActiveGroupId(gid)
                viewModel.setScreen(Screen.GROUPS)
            },
            onOpenGallery = { imgs, idx ->
                if (imgs.isNotEmpty()) {
                    commentsGalleryState = Pair(imgs, idx.coerceIn(0, imgs.size - 1))
                }
            },
            onPlayMusic = { song ->
                viewModel.playTrack(
                    AudioTrack(
                        id = song.id,
                        title = song.title,
                        artist = song.artist,
                        url = song.audioUrl,
                        cover = song.cover,
                        duration = song.durationSeconds,
                        uploaderId = song.uploaderId,
                        type = "music",
                        isVerified = song.isVerified,
                        likesCount = song.stats.likes
                    )
                )
            }
        )

        commentsGalleryState?.let { (imgs, idx) ->
            GalleryViewerDialog(
                images = imgs,
                initialIndex = idx,
                post = selectedPost,
                onDismiss = { commentsGalleryState = null },
                onLike = { viewModel.toggleLikePost(selectedPost.id) },
                onReact = { reaction -> viewModel.reactToPost(selectedPost.id, reaction) },
                onComment = { commentsGalleryState = null },
                onShare = { viewModel.sharePost(selectedPost.id) },
                onSave = { viewModel.toggleSavePost(selectedPost.id) },
                onReportPost = { id, reason -> viewModel.reportPost(id, reason) }
            )
        }
    }

    if (uiState.selectedProductForDetail != null) {
        ProductDetailDialog(
            product = uiState.selectedProductForDetail!!,
            onDismiss = { viewModel.setSelectedProductForDetail(null) },
            onContactSeller = { seller ->
                viewModel.startConversationWithUser(seller, uiState.selectedProductForDetail)
            },
            onSellerClick = { seller ->
                viewModel.setSelectedProductForDetail(null)
                viewModel.openUserProfileById(seller.id, tab = "Market", fallbackUser = seller)
            }
        )
    }

    if (uiState.showCreateProductDialog) {
        val context = androidx.compose.ui.platform.LocalContext.current
        CreateProductDialog(
            currentUser = uiState.currentUser,
            onDismiss = { viewModel.setShowCreateProductDialog(false) },
            onSubmit = { title, price, discountPrice, category, location, country, description, imageUrl, images, phone ->
                viewModel.createProduct(
                    context = context,
                    title = title,
                    price = price,
                    discountPrice = discountPrice,
                    category = category,
                    location = location,
                    country = country,
                    description = description,
                    imageUrl = imageUrl,
                    images = images,
                    phone = phone
                )
            }
        )
    }

    if (uiState.showCreateEventDialog) {
        val context = androidx.compose.ui.platform.LocalContext.current
        CreateEventModal(
            currentUser = uiState.currentUser,
            onClose = { viewModel.setShowCreateEventDialog(false) },
            onCreate = { title, desc, date, time, location, visibility, coverUrl, gId, gName ->
                viewModel.createEvent(
                    context = context,
                    title = title,
                    date = if (time.isNotBlank()) "$date • $time" else date,
                    location = location,
                    description = desc,
                    imageUrl = coverUrl,
                    time = time,
                    visibility = visibility,
                    groupId = gId,
                    groupName = gName
                )
            }
        )
    }



    if (uiState.showMenuOverlay) {
        MenuOverlay(
            currentUser = uiState.currentUser,
            isGuest = uiState.isGuest || !uiState.isLoggedIn,
            unreadNotificationsCount = uiState.notifications.count { !it.isRead },
            onSearch = {
                viewModel.setShowMenuOverlay(false)
                viewModel.setShowSearchDialog(true)
            },
            onClose = { viewModel.setShowMenuOverlay(false) },
            onNavigate = { destination ->
                viewModel.setShowMenuOverlay(false)
                when (destination) {
                    "marketplace" -> viewModel.setScreen(Screen.MARKETPLACE)
                    "events" -> viewModel.setScreen(Screen.EVENTS)
                    "reels" -> viewModel.setScreen(Screen.REELS)
                    "notifications" -> viewModel.setShowNotificationsOverlay(true)
                    "profile" -> viewModel.setScreen(Screen.PROFILE)
                    "profiles" -> viewModel.setScreen(Screen.DISCOVER_PEOPLE)
                    "birthdays" -> viewModel.setScreen(Screen.BIRTHDAYS)
                    "memories" -> viewModel.setScreen(Screen.MEMORIES)
                    "saved-posts", "saved" -> viewModel.setScreen(Screen.SAVED_POSTS)
                    "story-feed" -> viewModel.setScreen(Screen.STORY_FEED)
                    "music" -> viewModel.setScreen(Screen.MUSIC)
                    "groups" -> viewModel.setScreen(Screen.GROUPS)
                    "tools" -> viewModel.setShowSearchDialog(true)
                    "ads", "ad-manager", "ads-manager", "ad_manager", "adsmanager", "ad manager", "Ad Manager" -> {
                        viewModel.setAdCampaignToBoostPost(null)
                        viewModel.setScreen(Screen.ADS_MANAGER)
                    }
                    "help" -> viewModel.setScreen(Screen.HELP_SUPPORT)
                    "settings", "privacy" -> viewModel.setScreen(Screen.SETTINGS)
                    "terms" -> viewModel.setScreen(Screen.TERMS)
                    else -> {}
                }
            },
            onLogout = {
                viewModel.setShowMenuOverlay(false)
                viewModel.logoutUser()
            }
        )
    }

    // Story Viewer Dialog (grouped by author so all stories from one user play sequentially)
    val isStoryViewerOpen = uiState.selectedStory != null
    val storySessionAuthorOrder = remember(isStoryViewerOpen) {
        if (isStoryViewerOpen) {
            groupStoriesByAuthor(uiState.stories, uiState.currentUser.id).map { it.authorKey }
        } else emptyList()
    }
    uiState.selectedStory?.let { currentStory ->
        val orderedStories = remember(uiState.stories, uiState.currentUser.id, storySessionAuthorOrder) {
            val grouped = groupStoriesByAuthor(uiState.stories, uiState.currentUser.id)
            val orderIndex = storySessionAuthorOrder.withIndex().associate { it.value to it.index }
            grouped
                .sortedBy { orderIndex[it.authorKey] ?: Int.MAX_VALUE }
                .flatMap { it.stories }
        }
        val isAuthorFollowing = uiState.users.find { it.id == currentStory.author.id }?.isFollowing
            ?: currentStory.author.isFollowing
        StoryViewerDialog(
            story = currentStory,
            allStories = orderedStories,
            currentUser = uiState.currentUser,
            onClose = { viewModel.setSelectedStory(null) },
            onNextStory = {
                val idx = orderedStories.indexOfFirst { it.id == currentStory.id }
                if (idx in 0 until orderedStories.size - 1) {
                    viewModel.setSelectedStory(orderedStories[idx + 1])
                } else {
                    viewModel.setSelectedStory(null)
                }
            },
            onPrevStory = {
                val idx = orderedStories.indexOfFirst { it.id == currentStory.id }
                if (idx > 0) {
                    viewModel.setSelectedStory(orderedStories[idx - 1])
                } else {
                    viewModel.setSelectedStory(null)
                }
            },
            onReact = { reaction ->
                viewModel.reactToStory(currentStory.id, reaction)
            },
            onShare = { destination ->
                viewModel.shareStory(currentStory.id, destination)
            },
            onDeleteStory = {
                viewModel.deleteStory(currentStory.id)
            },
            onToggleFollow = { authorId ->
                viewModel.toggleFollowUser(authorId)
            },
            onProfileClick = { authorId ->
                viewModel.setSelectedStory(null)
                val user = uiState.users.find { it.id == authorId }
                if (user != null) {
                    viewModel.openUserProfile(user)
                }
            },
            isAuthorFollowing = isAuthorFollowing,
            storyViewers = uiState.storyViewers[currentStory.id] ?: emptyList(),
            onFetchViewers = {
                viewModel.fetchStoryViewers(currentStory.id)
            },
            onReportStory = { reason ->
                viewModel.reportStory(currentStory.id, reason)
            },
            allUsers = uiState.users,
            storyComments = uiState.storyComments[currentStory.id] ?: emptyList(),
            isCommentsLoading = uiState.isStoryCommentsLoading,
            onFetchComments = {
                viewModel.fetchStoryComments(currentStory.id)
            },
            onAddComment = { content, imageUrl, parentId ->
                viewModel.addStoryComment(
                    storyId = currentStory.id,
                    content = content,
                    imageUrl = imageUrl,
                    parentId = parentId
                )
            },
            onLikeComment = { commentId ->
                viewModel.likeStoryComment(currentStory.id, commentId)
            },
            onReactComment = { commentId, reactionType ->
                viewModel.likeStoryComment(currentStory.id, commentId, reactionType)
            },
            onToggleHideComment = { commentId, hide ->
                viewModel.toggleHideStoryComment(currentStory.id, commentId, hide)
            },
            onDeleteComment = { commentId ->
                viewModel.deleteStoryComment(currentStory.id, commentId)
            },
            isGuest = uiState.isGuest || !uiState.isLoggedIn,
            onRequireAuth = {
                viewModel.openAuth("login")
            },
            storyReactionsData = uiState.storyReactions[currentStory.id]
        )
    }

    // Create Story Modal Dialog (matching Web CreateStoryModal in Storypage)
    if (uiState.showCreateStoryDialog) {
        val context = androidx.compose.ui.platform.LocalContext.current
        CreateStoryDialog(
            currentUser = uiState.currentUser,
            onDismiss = { viewModel.setShowCreateStoryDialog(false) },
            onSubmitStory = { mediaUri, isVideo, type, textContent, backgroundStyle, musicTitle, musicUrl ->
                viewModel.uploadStoryAndPost(
                    context = context,
                    mediaUri = mediaUri,
                    isVideo = isVideo,
                    type = type,
                    textContent = textContent,
                    backgroundStyle = backgroundStyle,
                    musicTitle = musicTitle,
                    musicUrl = musicUrl,
                    onSuccess = {
                        android.widget.Toast.makeText(context, "Story posted successfully!", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    onError = { err ->
                        android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_LONG).show()
                    }
                )
            },
            isSubmitting = uiState.isStoriesLoading
        )
    }

    // Music Discussions Bottom Sheet Modal
    if (uiState.activeDiscussionTrack != null) {
        MusicCommentsSheet(
            track = uiState.activeDiscussionTrack,
            currentUser = uiState.currentUser,
            isGuest = uiState.isGuest || !uiState.isLoggedIn,
            onRequestAuth = { viewModel.openAuth("login") },
            comments = uiState.songComments[uiState.activeDiscussionTrack!!.id] ?: emptyList(),
            onClose = { viewModel.closeSongDiscussions() },
            onAddComment = { text ->
                if (uiState.isGuest) viewModel.openAuth("login")
                else viewModel.addSongComment(uiState.activeDiscussionTrack!!.id, text)
            },
            onToggleHide = { commentId -> viewModel.toggleHideSongComment(uiState.activeDiscussionTrack!!.id, commentId) },
            onDeleteComment = { commentId -> viewModel.deleteSongComment(uiState.activeDiscussionTrack!!.id, commentId) },
            onProfileClick = { userId ->
                viewModel.closeSongDiscussions()
                viewModel.openUserProfileById(userId)
            }
        )
    }

    // Music Share Bottom Sheet Modal
    if (uiState.activeShareTrack != null) {
        MusicShareSheet(
            track = uiState.activeShareTrack,
            onClose = { viewModel.closeShareTrack() },
            onShareDestination = { _ ->
                viewModel.closeShareTrack()
            }
        )
    }

    // Auth Screen Full-Screen Overlay (when user logs out or requests sign in)
    if (uiState.showAuthModal) {
        AuthScreen(
            initialMode = uiState.authMode,
            onClose = { viewModel.continueAsGuest() },
            onLogin = { email, pass -> viewModel.loginUser(email, pass) },
            onSignup = { u, e, p, nat, loc, bday, gen -> viewModel.registerUser(u, e, p, nat, loc, bday, gen) },
            onRequestPasswordReset = { email -> viewModel.requestPasswordReset(email) },
            onValidateResetToken = { token -> viewModel.validatePasswordResetToken(token) },
            onSubmitPasswordReset = { token, pass, confirm -> viewModel.submitPasswordReset(token, pass, confirm) },
            onContinueAsGuest = { viewModel.continueAsGuest() },
            modifier = Modifier.fillMaxSize()
        )
    }

    // Active or Incoming Voice/Video Call Dialog
    uiState.activeCall?.let { call ->
        CallScreen(
            open = true,
            mode = CallMode.fromString(call.mode),
            phase = CallPhase.fromString(call.phase),
            peerName = call.peerName,
            peerAvatar = call.peerAvatar,
            speakerOn = call.mode.equals("video", ignoreCase = true),
            onAccept = { viewModel.acceptIncomingCall() },
            onDecline = { viewModel.declineIncomingCall() },
            onHangup = { viewModel.hangupCall() },
            onToggleMic = { /* Audio toggle handled inside CallScreen state */ },
            subtitle = if (call.phase == "active") {
                val mins = call.seconds / 60
                val secs = call.seconds % 60
                String.format("%02d:%02d", mins, secs)
            } else null
        )
    }

    // Full screen image viewer matching web ImageViewer
    if (uiState.fullScreenImageViewerUrl != null) {
        ImageViewer(
            imageUrl = uiState.fullScreenImageViewerUrl,
            onClose = { viewModel.closeImageViewer() }
        )
    }

    // Professional full-screen loader matching web ProfessionalLoader
    if (uiState.isAppLoading) {
        ProfessionalLoader()
    }

    // Direct No-Referrer In-App Browser (ensures Google Analytics reads Direct, not Referral or Social)
    val directBrowserUrl = activeDirectBrowserUrl
    if (directBrowserUrl != null) {
        com.unera.social.ui.components.DirectInAppBrowserOverlay(
            initialUrl = directBrowserUrl,
            onClose = { activeDirectBrowserUrl = null },
            modifier = Modifier.fillMaxSize()
        )
    }
        }
        }

        // Facebook/Meta 1:1 launch splash screen
        AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(),
            exit = fadeOut(animationSpec = tween(durationMillis = 350))
        ) {
            FacebookSplashScreen(
                isLoading = uiState.isFeedLoading,
                onFinished = { showSplash = false }
            )
        }
    }
}

