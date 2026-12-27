package com.unera.social.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.unera.social.data.AdsApiService
import com.unera.social.data.AppForegroundState
import com.unera.social.data.BackgroundsApiService
import com.unera.social.data.EventsApiService
import com.unera.social.data.FeedDiskCache
import com.unera.social.data.LinkPreviewService
import com.unera.social.data.GroupsApiService
import com.unera.social.data.GroupMemberInfo
import com.unera.social.data.MarketplaceApiService
import com.unera.social.data.MockData
import com.unera.social.data.PostsApiService
import com.unera.social.data.StoriesApiService
import com.unera.social.data.StoryMusicEngine
import com.unera.social.data.FollowDataResult
import com.unera.social.data.UserApiService
import com.unera.social.data.UserSessionManager
import com.unera.social.data.VideosApiService
import com.unera.social.data.FeedInteractionApiService
import com.unera.social.data.SongsApiService
import com.unera.social.data.MusicPlaybackUtils
import android.content.Context
import android.net.Uri
import com.unera.social.data.MediaUploadHelper
import com.unera.social.data.CommentsCache
import com.unera.social.data.FcmTokenManager
import com.unera.social.data.NotificationsApiService
import com.unera.social.data.MessagesApiService
import com.unera.social.data.MessagesCache
import com.unera.social.data.IncomingCall
import com.unera.social.data.PresenceStatus
import com.unera.social.data.CallEvent
import android.widget.Toast
import com.unera.social.data.ChatMediaStorageManager
import com.unera.social.data.ChatTimestampFormatter
import com.unera.social.data.SavedPostsManager
import com.unera.social.data.SmartNavigationCache
import com.unera.social.data.SocialEntityParser
import com.unera.social.data.HashtagDiscussionItem
import com.unera.social.model.*
import com.unera.social.service.IncomingCallCoordinator
import com.unera.social.service.IncomingCallNotificationManager
import com.unera.social.service.IncomingCallSignalEvent
import com.unera.social.service.IncomingRingtonePlayer
import com.unera.social.service.VideoUploadKeepAliveService
import com.unera.social.ui.components.PostUploadState
import com.unera.social.ui.navigation.DestinationType
import com.unera.social.ui.navigation.SmartNavigationController
import com.unera.social.ui.navigation.isReducedMotionEnabled
import com.unera.social.ui.screens.toPost
import com.unera.social.ui.theme.ThemePreferences
import org.json.JSONObject
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FeatheredUiState(
    val currentScreen: Screen = Screen.FEED,
    val currentUser: User = MockData.currentUser,
    val users: List<User> = MockData.users,
    val peopleYouMayKnow: List<User> = emptyList(),
    val isPymkLoading: Boolean = false,
    val hiddenPymkIds: Set<Long> = emptySet(),
    val discoverProfiles: List<User> = emptyList(),
    val isDiscoverProfilesLoading: Boolean = false,
    val isLoadingMoreDiscoverProfiles: Boolean = false,
    val hasMoreDiscoverProfiles: Boolean = true,
    val discoverProfilesOffset: Int = 0,
    val posts: List<Post> = emptyList(),
    val savedPosts: List<Post> = emptyList(),
    val savedPostIds: Set<Long> = emptySet(),
    val savedPostTimestamps: Map<Long, Long> = emptyMap(),
    val savedReelIds: Set<Long> = emptySet(),
    val pushedPosts: Map<Long, Boolean> = emptyMap(),
    val isFeedLoading: Boolean = false,
    val videoPosts: List<Post> = emptyList(),
    val isVideosLoading: Boolean = false,
    val selectedVideoPostId: Long? = null,
    val sponsoredFeedAds: List<SponsoredFeedAd> = emptyList(),
    val isFeedAdsLoading: Boolean = false,
    val isMyAdsLoading: Boolean = false,
    val userProfilePosts: Map<Long, List<Post>> = emptyMap(),
    val isProfilePostsLoading: Boolean = false,
    val userProfileFollowerIds: Map<Long, List<Long>> = emptyMap(),
    val userProfileFollowers: Map<Long, List<User>> = emptyMap(),
    val loadingProfileFollowersForId: Long? = null,
    val loadingMoreProfileFollowersForId: Long? = null,
    val birthdayFollowerUsers: List<User> = emptyList(),
    val isBirthdaysLoading: Boolean = false,
    val stories: List<Story> = emptyList(),
    val isStoriesLoading: Boolean = false,
    val storyViewers: Map<Long, List<StoryViewer>> = emptyMap(),
    val isStoryViewersLoading: Boolean = false,
    val storyComments: Map<Long, List<StoryComment>> = emptyMap(),
    val isStoryCommentsLoading: Boolean = false,
    val storyReactions: Map<Long, StoryReactionsData> = emptyMap(),
    val storyAnalytics: Map<Long, StoryAnalytics> = emptyMap(),
    val reels: List<Reel> = emptyList(),
    val products: List<Product> = emptyList(),
    val isProductsLoading: Boolean = false,
    val selectedCategory: String = "all",
    val selectedCountry: String = "all",
    val marketMode: String = "for_you", // "for_you", "local", "worldwide"
    val events: List<Event> = MockData.events,
    val conversations: List<Conversation> = emptyList(),
    val activeConversationId: String? = null,
    val followingUsers: List<User> = emptyList(),
    val isConversationsLoading: Boolean = false,
    val activeCall: ActiveCallState? = null,
    val recipientOnline: Boolean = false,
    val recipientLastSeen: String? = null,
    val notifications: List<Notification> = emptyList(),
    val isNotificationsLoading: Boolean = false,
    val isLoadingMoreNotifications: Boolean = false,
    val hasMoreNotifications: Boolean = true,
    val searchQuery: String = "",
    // Hashtag discovery page state
    val activeHashtag: String = "",
    val activeHashtagDisplay: String = "",
    val hashtagPosts: List<Post> = emptyList(),
    val hashtagDiscussions: List<HashtagDiscussionItem> = emptyList(),
    val hashtagSort: String = "latest", // "latest" or "popular"
    val isHashtagLoading: Boolean = false,
    val isLoadingMoreHashtagPosts: Boolean = false,
    val hasMoreHashtagPosts: Boolean = true,
    val hashtagPostsOffset: Int = 0,
    val hashtagError: String? = null,
    val showCreatePostDialog: Boolean = false,
    val createPostInitialPicker: String? = null,
    val selectedPostForComments: Post? = null,
    val notificationPostTarget: NotificationPostTarget? = null,
    val showSearchDialog: Boolean = false,
    val showNotificationsOverlay: Boolean = false,
    val showCreateEventDialog: Boolean = false,
    val showCreateProductDialog: Boolean = false,
    val selectedProductForDetail: Product? = null,
    val selectedStory: Story? = null,
    val showCreateStoryDialog: Boolean = false,
    val showMenuOverlay: Boolean = false,
    val selectedUserProfile: User? = null,
    val selectedUserProfileTab: String = "Posts",
    // Music state
    val songs: List<Song> = emptyList(),
    val isSongsLoading: Boolean = false,
    val currentAudioTrack: AudioTrack? = null,
    val isPlayingAudio: Boolean = false,
    val audioPositionSeconds: Int = 0,
    val audioDurationSeconds: Int = 0,
    val isPlayerExpanded: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val isRepeatEnabled: Boolean = false,
    val audioVolume: Float = 1.0f,
    val likedTrackKeys: Set<String> = emptySet(),
    val myTotalPlays: Long = 0L,
    val trackPlays: Map<String, Long> = emptyMap(),
    val songComments: Map<String, List<SongComment>> = mapOf(
        "1" to MockData.initialSongComments.filter { it.songId == "1" },
        "2" to MockData.initialSongComments.filter { it.songId == "2" }
    ),
    val downloadedTrackIds: Set<String> = emptySet(),
    val downloadingTrackId: String? = null,
    val downloadProgress: Int = 0,
    val downloadToast: String? = null,
    val activeDiscussionTrack: AudioTrack? = null,
    val activeShareTrack: AudioTrack? = null,
    val songUploadProgress: Int? = null,
    val songUploadStatus: String? = null,
    // Groups state
    val groups: List<Group> = emptyList(),
    val groupPosts: List<GroupPost> = emptyList(),
    val groupInvites: List<GroupInvite> = emptyList(),
    val groupSuggestions: List<Group> = emptyList(),
    val groupMembers: Map<Long, List<GroupMemberInfo>> = emptyMap(),
    val groupEvents: Map<Long, List<Event>> = emptyMap(),
    val isGroupsLoading: Boolean = false,
    val isGroupPostsLoading: Boolean = false,
    val activeGroupId: Long? = null,
    val groupMembersOverrides: Map<Long, Map<Long, String>> = emptyMap(), // groupId -> (userId -> role)
    val groupPostingDisabledOverrides: Map<Long, Set<Long>> = emptyMap(), // groupId -> Set<userId>
    // Ads Manager state (always backed by live GET /api/ads/my)
    val adCampaigns: List<AdCampaign> = emptyList(),
    val activeAdCampaignToBoostPost: Post? = null,
    // Authentication State
    val isLoggedIn: Boolean = false,
    val isGuest: Boolean = true,
    val showAuthModal: Boolean = false,
    val authMode: String = "login", // "login", "register", "forgot"
    val postUploadState: PostUploadState? = null,
    val fullScreenImageViewerUrl: String? = null,
    val isAppLoading: Boolean = false,
    val isLightMode: Boolean = false,
    val canNavigateBack: Boolean = false,
    val isReturningBack: Boolean = false,
    val chatDrafts: Map<String, String> = emptyMap(),
    val chatProductDrafts: Map<String, Product> = emptyMap()
)

class FeatheredViewModel(application: Application) : AndroidViewModel(application) {

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("FeatheredViewModel", "Caught unhandled coroutine exception", throwable)
    }

    // Dedicated IO scope supervised independently of UI recomposition lifecycles for long video/media uploads
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineExceptionHandler)

    private fun launchSafe(block: suspend CoroutineScope.() -> Unit): Job {
        return viewModelScope.launch(coroutineExceptionHandler) {
            try {
                block()
            } catch (t: Throwable) {
                Log.e("FeatheredViewModel", "Exception caught in launchSafe", t)
            }
        }
    }

    private val _uiState = MutableStateFlow(FeatheredUiState())
    val uiState: StateFlow<FeatheredUiState> = _uiState.asStateFlow()

    data class NavBackEntry(
        val screen: Screen,
        val selectedUserProfile: User? = null,
        val selectedUserProfileTab: String = "Posts",
        val activeGroupId: Long? = null
    )

    private val navBackStack = ArrayDeque<NavBackEntry>()

    val navigationController = SmartNavigationController(
        scope = viewModelScope,
        reducedMotionProvider = { isReducedMotionEnabled(getApplication<Application>().applicationContext) },
        perceptibleDelayMs = 25L,
        finishingHoldMs = 120L
    )

    private fun pushBackStackCurrent() {
        val state = _uiState.value
        val currentEntry = NavBackEntry(
            screen = state.currentScreen,
            selectedUserProfile = state.selectedUserProfile,
            selectedUserProfileTab = state.selectedUserProfileTab,
            activeGroupId = state.activeGroupId
        )
        if (navBackStack.lastOrNull() != currentEntry) {
            navBackStack.addLast(currentEntry)
            if (navBackStack.size > 24) {
                navBackStack.removeFirst()
            }
        }
    }

    fun navigateBack(): Boolean {
        navigationController.cancelActive()
        val state = _uiState.value
        if (state.fullScreenImageViewerUrl != null) {
            closeImageViewer()
            return true
        }
        if (state.showMenuOverlay) {
            setShowMenuOverlay(false)
            return true
        }
        if (state.showNotificationsOverlay) {
            setShowNotificationsOverlay(false)
            return true
        }
        if (state.showSearchDialog) {
            setShowSearchDialog(false)
            setSearchQuery("")
            return true
        }
        if (state.activeConversationId != null) {
            closeConversation()
            return true
        }
        if (navBackStack.isNotEmpty()) {
            val prev = navBackStack.removeLast()
            navigationController.recordTransition(
                when (prev.screen) {
                    Screen.PROFILE -> DestinationType.PROFILE
                    Screen.MARKETPLACE -> DestinationType.MARKETPLACE_LIST
                    Screen.MESSAGES -> DestinationType.MESSAGES
                    else -> DestinationType.FEED
                }
            )
            _uiState.update {
                it.copy(
                    currentScreen = prev.screen,
                    selectedUserProfile = prev.selectedUserProfile,
                    selectedUserProfileTab = prev.selectedUserProfileTab,
                    activeGroupId = prev.activeGroupId,
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = true
                )
            }
            return true
        }
        if (state.currentScreen != Screen.FEED) {
            navigationController.recordTransition(DestinationType.FEED)
            _uiState.update {
                it.copy(
                    currentScreen = Screen.FEED,
                    selectedUserProfile = null,
                    canNavigateBack = false,
                    isReturningBack = true
                )
            }
            return true
        }
        return false
    }

    fun prefetchProfile(user: User) {
        SmartNavigationCache.prefetchProfile(
            context = getApplication<Application>().applicationContext,
            scope = viewModelScope,
            userId = user.id,
            knownUser = user
        )
    }

    fun prefetchPost(post: Post) {
        SmartNavigationCache.prefetchPost(
            context = getApplication<Application>().applicationContext,
            scope = viewModelScope,
            post = post,
            viewerId = _uiState.value.currentUser.id
        )
    }

    fun prefetchProduct(product: Product) {
        SmartNavigationCache.prefetchProduct(
            context = getApplication<Application>().applicationContext,
            product = product
        )
    }

    init {
        // Session restore on app load matching App.tsx auto-on-app-load
        val context = getApplication<Application>().applicationContext
        ThemePreferences.init(context)
        _uiState.update { it.copy(isLightMode = ThemePreferences.isLightModeFlow.value) }
        val savedUser = UserSessionManager.getSavedUser(context)
        val savedToken = UserSessionManager.getAuthToken(context)
        if (savedUser != null && savedUser.id > 0L) {
            UserSessionManager.setCurrentUser(savedUser)
            _uiState.update {
                it.copy(
                    currentUser = savedUser,
                    isLoggedIn = true,
                    isGuest = false,
                    showAuthModal = false
                )
            }
            startMessagingServices()
            launchSafe {
                FcmTokenManager.registerFcmTokenWithBackend(
                    context = context,
                    currentUserId = savedUser.id.toString(),
                    authToken = savedToken
                )
            }
            // Refresh fresh profile from /api/auth/user/me or /api/users?id=<id> in background
            viewModelScope.launch {
                try {
                    var fresh = if (!savedToken.isNullOrBlank()) {
                        UserApiService.fetchCurrentUser(savedToken)
                    } else null
                    if (fresh == null) {
                        fresh = UserApiService.fetchUserById(savedUser.id, savedToken)
                    }
                    if (fresh != null) {
                        val updated = savedUser.copy(
                            name = fresh.name.ifBlank { savedUser.name },
                            username = fresh.username.ifBlank { savedUser.username },
                            email = if (fresh.email.isNotBlank()) fresh.email else savedUser.email,
                            profileImageUrl = fresh.profileImageUrl.ifBlank { savedUser.profileImageUrl },
                            coverImageUrl = fresh.coverImageUrl.ifBlank { savedUser.coverImageUrl },
                            bio = fresh.bio.ifBlank { savedUser.bio },
                            location = fresh.location.ifBlank { savedUser.location },
                            isVerified = fresh.isVerified || savedUser.isVerified,
                            role = fresh.role.ifBlank { savedUser.role },
                            followersCount = if (fresh.followersCount > 0) fresh.followersCount else savedUser.followersCount,
                            followingCount = if (fresh.followingCount > 0) fresh.followingCount else savedUser.followingCount
                        )
                        UserSessionManager.setCurrentUser(updated)
                        _uiState.update { it.copy(currentUser = updated) }
                        UserSessionManager.saveAuth(context, savedToken, updated)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } else {
            // Guest mode: unauthenticated user without login, using clean guest profile (id=0L)
            _uiState.update {
                it.copy(
                    currentUser = MockData.currentUser,
                    isLoggedIn = false,
                    isGuest = true,
                    showAuthModal = false
                )
            }
        }

        FeedDiskCache.init(context)
        LinkPreviewService.init(context)
        BackgroundsApiService.initCache(context)
        val activeUserIdForSaved = if (savedUser != null && savedUser.id > 0L) savedUser.id else 0L
        loadSavedPostsForUser(activeUserIdForSaved)

        // Instant cold-start hydration from persistent disk cache (0 KB network, 0 DB hits)
        launchSafe {
            val cachedFeed = PostsApiService.loadCachedFeedPosts(activeUserIdForSaved.takeIf { it > 0L })
            if (cachedFeed.isNotEmpty() && _uiState.value.posts.isEmpty()) {
                _uiState.update { state ->
                    state.copy(
                        posts = applySavedFlags(cachedFeed, state.savedPostIds),
                        isFeedLoading = false
                    )
                }
            }
            val cachedEvents = EventsApiService.loadCachedEvents(activeUserIdForSaved.takeIf { it > 0L })
            if (cachedEvents.isNotEmpty() && _uiState.value.events.isEmpty()) {
                _uiState.update { state ->
                    state.copy(events = enrichEventsWithOrganizers(cachedEvents, state.users))
                }
            }
            val cachedStories = StoriesApiService.loadCachedStories(activeUserIdForSaved)
            if (cachedStories.isNotEmpty() && _uiState.value.stories.isEmpty()) {
                _uiState.update { state ->
                    state.copy(stories = cachedStories, isStoriesLoading = false)
                }
                StoryMusicEngine.prefetchStories(getApplication<Application>().applicationContext, cachedStories)
            }
            val cachedProducts = MarketplaceApiService.loadCachedProducts()
            if (cachedProducts.isNotEmpty() && _uiState.value.products.isEmpty()) {
                _uiState.update { state ->
                    val savedIds = state.savedPostIds
                    state.copy(
                        products = enrichProductsWithSellers(cachedProducts, state.users).map { it.copy(isSaved = savedIds.contains(it.id)) },
                        isProductsLoading = false
                    )
                }
            }
        }

        fetchPeopleYouMayKnow()
        fetchLiveUsers()
        refreshLiveProducts(forceRefresh = false)
        refreshLiveEvents(forceRefresh = false)
        refreshFeed(forceRefresh = false)
        refreshGroups()
        refreshStories(forceRefresh = false)
        refreshVideos()
        refreshFeedAds()
        refreshLiveSongs()
        refreshNotifications()
        observeIncomingCallSignalBus()
        if (_uiState.value.isLoggedIn && !_uiState.value.isGuest) {
            startNotificationsPolling()
        }
    }

    private fun enrichPostsWithAuthors(posts: List<Post>, users: List<User>): List<Post> {
        if (users.isEmpty() || posts.isEmpty()) return posts
        val userMap = users.filter { it.id > 0L }.associateBy { it.id }

        fun mergeAuthor(existing: User, uId: Long): User {
            val matchedUser = userMap[uId] ?: return existing
            val realName = matchedUser.name.ifBlank { matchedUser.username.removePrefix("@") }
            val resolvedName = when {
                isValidDisplayName(realName) -> realName
                isValidDisplayName(existing.name) -> existing.name
                else -> realName.ifBlank { existing.name }
            }
            return existing.copy(
                id = matchedUser.id,
                name = resolvedName,
                username = if (matchedUser.username.isNotBlank()) matchedUser.username else existing.username,
                profileImageUrl = matchedUser.profileImageUrl.ifBlank { existing.profileImageUrl },
                isVerified = matchedUser.isVerified || existing.isVerified,
                role = matchedUser.role.ifBlank { existing.role },
                isFollowing = matchedUser.isFollowing || existing.isFollowing,
                followersCount = if (matchedUser.followersCount > 0) matchedUser.followersCount else existing.followersCount
            )
        }

        return posts.map { post ->
            val uId = if (post.userId > 0L) post.userId else post.author.id
            val author = mergeAuthor(post.author, uId)
            val updatedEvent = post.event?.let { ev ->
                if (ev.organizer.name.isBlank() || ev.organizer.name.equals("Organizer", ignoreCase = true) || ev.organizer.id == author.id) {
                    ev.copy(organizer = author)
                } else ev
            }
            val updatedShared = post.sharedPost?.let { sp ->
                val spUid = if (sp.userId > 0L) sp.userId else sp.author.id
                val spAuthor = mergeAuthor(sp.author, spUid)
                sp.copy(author = spAuthor, userId = if (spAuthor.id > 0L) spAuthor.id else sp.userId)
            }
            post.copy(
                author = author,
                userId = if (author.id > 0L) author.id else post.userId,
                event = updatedEvent,
                sharedPost = updatedShared
            )
        }
    }

    private fun enrichEventsWithOrganizers(events: List<Event>, users: List<User>): List<Event> {
        if (events.isEmpty() || users.isEmpty()) return events
        val userMap = users.associateBy { it.id }
        return events.map { ev ->
            val matched = userMap[ev.organizer.id]
                ?: if (ev.organizer.name.isBlank() || ev.organizer.name.equals("Organizer", ignoreCase = true)) {
                    users.firstOrNull { it.name.isNotBlank() && !it.name.equals("Organizer", ignoreCase = true) }
                } else null
            if (matched != null) {
                val realName = matched.name.ifBlank { matched.username.removePrefix("@") }
                ev.copy(
                    organizer = ev.organizer.copy(
                        id = matched.id,
                        name = if (realName.isNotBlank() && !realName.startsWith("User")) realName else ev.organizer.name.ifBlank { realName },
                        username = if (matched.username.isNotBlank()) matched.username else ev.organizer.username,
                        profileImageUrl = matched.profileImageUrl.ifBlank { ev.organizer.profileImageUrl },
                        isVerified = matched.isVerified || ev.organizer.isVerified
                    )
                )
            } else ev
        }
    }

    private fun isValidDisplayName(name: String?): Boolean {
        val trimmed = name?.trim().orEmpty()
        return trimmed.isNotBlank() &&
            !trimmed.equals("null", ignoreCase = true) &&
            !trimmed.equals("undefined", ignoreCase = true) &&
            !trimmed.equals("Seller", ignoreCase = true) &&
            !trimmed.equals("User", ignoreCase = true) &&
            !trimmed.matches(Regex("^User\\d+$", RegexOption.IGNORE_CASE))
    }

    private fun resolveProductSeller(product: Product, knownUsers: List<User>): Product {
        val seller = product.seller
        val sellerId = seller.id
        val userMap = knownUsers.filter { it.id > 0L }.associateBy { it.id }
        val matched = userMap[sellerId]
            ?: SmartNavigationCache.getProfile(sellerId)?.data
            ?: _uiState.value.posts.firstOrNull { it.author.id == sellerId && isValidDisplayName(it.author.name) }?.author
        val currentName = seller.name.trim()
        val matchedName = matched?.name?.trim().orEmpty()
        val cleanCurrentName = if (currentName.equals("null", ignoreCase = true) || currentName.equals("undefined", ignoreCase = true)) "" else currentName
        val cleanSellerUsername = seller.username.removePrefix("@").trim()
            .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("undefined", ignoreCase = true) }
            .orEmpty()
        val finalName = when {
            isValidDisplayName(cleanCurrentName) -> cleanCurrentName
            isValidDisplayName(matchedName) -> matchedName
            matched?.username?.removePrefix("@")?.trim()?.let { isValidDisplayName(it) } == true -> matched.username.removePrefix("@").trim()
            isValidDisplayName(cleanSellerUsername) -> cleanSellerUsername
            else -> "Seller"
        }
        val cleanAvatar = seller.profileImageUrl.trim()
            .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("undefined", ignoreCase = true) }
            .orEmpty()
            .ifBlank { matched?.profileImageUrl?.trim().orEmpty() }
        val finalUsername = if (cleanSellerUsername.isNotBlank()) seller.username else (matched?.username ?: finalName.lowercase().replace(Regex("\\s+"), "_"))
        val updatedSeller = seller.copy(
            name = finalName,
            username = finalUsername,
            profileImageUrl = cleanAvatar,
            isVerified = seller.isVerified || (matched?.isVerified == true)
        )
        return if (updatedSeller != seller) product.copy(seller = updatedSeller) else product
    }

    private fun enrichProductsWithSellers(products: List<Product>, users: List<User>): List<Product> {
        if (products.isEmpty()) return products
        val state = _uiState.value
        val combinedUsers = (users + state.users + state.peopleYouMayKnow + listOfNotNull(state.currentUser.takeIf { it.id > 0L }))
            .distinctBy { it.id }
        return products.map { resolveProductSeller(it, combinedUsers) }
    }

    private fun activeSavedUserId(state: FeatheredUiState = _uiState.value): Long =
        if (state.isLoggedIn && !state.isGuest && state.currentUser.id > 0L) state.currentUser.id else 0L

    private fun applySavedFlags(posts: List<Post>, savedIds: Set<Long>): List<Post> {
        if (posts.isEmpty()) return posts
        return posts.map { p ->
            val saved = savedIds.contains(p.id)
            if (p.isSaved != saved) p.copy(isSaved = saved) else p
        }
    }

    private fun loadSavedPostsForUser(userId: Long) {
        val context = getApplication<Application>().applicationContext
        val snapshot = SavedPostsManager.getSavedSnapshot(context, userId)
        val reelIds = SavedPostsManager.getSavedReelIds(context, userId)
        _uiState.update { state ->
            state.copy(
                savedPosts = snapshot.posts,
                savedPostIds = snapshot.savedIds,
                savedPostTimestamps = snapshot.savedTimestamps,
                savedReelIds = reelIds,
                posts = applySavedFlags(state.posts, snapshot.savedIds),
                videoPosts = applySavedFlags(state.videoPosts, snapshot.savedIds),
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    applySavedFlags(list, snapshot.savedIds)
                },
                products = state.products.map { it.copy(isSaved = snapshot.savedIds.contains(it.id)) },
                reels = state.reels.map { it.copy(isSaved = reelIds.contains(it.id)) },
                selectedPostForComments = state.selectedPostForComments?.let { sel ->
                    sel.copy(isSaved = snapshot.savedIds.contains(sel.id))
                }
            )
        }
    }

    fun refreshVideos() {
        launchSafe {
            _uiState.update { it.copy(isVideosLoading = true) }
            val uid = if (_uiState.value.isLoggedIn && !_uiState.value.isGuest) _uiState.value.currentUser.id else null
            val liveVideos = VideosApiService.fetchVideos(userId = uid, limit = 50)
            val savedIds = _uiState.value.savedPostIds
            val enriched = applySavedFlags(enrichPostsWithAuthors(liveVideos, _uiState.value.users), savedIds)
            val appContext = getApplication<Application>().applicationContext
            val refreshedSnapshot = SavedPostsManager.updateSavedSnapshots(appContext, activeSavedUserId(), enriched)
            _uiState.update { state ->
                state.copy(
                    videoPosts = applySavedFlags(enriched, state.savedPostIds),
                    savedPosts = refreshedSnapshot.posts,
                    isVideosLoading = false
                )
            }
        }
    }

    fun refreshFeedAds() {
        launchSafe {
            _uiState.update { it.copy(isFeedAdsLoading = true) }
            val liveAds = AdsApiService.fetchFeedAds()
            _uiState.update { state ->
                state.copy(
                    sponsoredFeedAds = liveAds,
                    isFeedAdsLoading = false
                )
            }
        }
        fetchMyAds()
    }

    fun fetchMyAds() {
        val currentUserId = _uiState.value.currentUser.id
        if (currentUserId <= 0L || _uiState.value.isGuest) {
            _uiState.update { it.copy(adCampaigns = emptyList(), isMyAdsLoading = false) }
            return
        }
        launchSafe {
            _uiState.update { it.copy(isMyAdsLoading = true) }
            val result = AdsApiService.fetchMyAdsDetailed(currentUserId)
            _uiState.update { state ->
                state.copy(
                    adCampaigns = if (result.success) result.campaigns else state.adCampaigns,
                    isMyAdsLoading = false
                )
            }
        }
    }

    fun refreshFeed(forceRefresh: Boolean = false) {
        val currentState = _uiState.value
        val isUserLoggedIn = currentState.isLoggedIn && !currentState.isGuest
        val activeUid = if (isUserLoggedIn) currentState.currentUser.id else 0L
        val feedCacheKey = if (activeUid > 0L) FeedDiskCache.feedKey(activeUid) else FeedDiskCache.guestPostsKey()

        if (forceRefresh || currentState.peopleYouMayKnow.isEmpty()) {
            fetchPeopleYouMayKnow()
        }
        if (forceRefresh || currentState.users.isEmpty()) {
            fetchLiveUsers()
        }
        if (currentState.products.isEmpty()) {
            refreshLiveProducts()
        }
        if (currentState.groups.isEmpty()) {
            refreshGroups()
        }
        if (forceRefresh) {
            launchSafe {
                BackgroundsApiService.fetchBackgrounds(
                    getApplication<Application>().applicationContext,
                    forceRefresh = true
                )
            }
        }
        launchSafe {
            // Hydrate from persistent disk cache immediately if feed is currently empty
            if (_uiState.value.posts.isEmpty()) {
                val cached = PostsApiService.loadCachedFeedPosts(activeUid.takeIf { it > 0L })
                if (cached.isNotEmpty()) {
                    _uiState.update { state ->
                        state.copy(
                            posts = applySavedFlags(cached, state.savedPostIds),
                            isFeedLoading = false
                        )
                    }
                }
            }

            // Skip redundant DB query if cache is fresh and not dirty (unless user pulled to refresh)
            if (!forceRefresh && FeedDiskCache.isFresh(feedCacheKey, FeedDiskCache.FEED_FRESH_TTL_MS) && _uiState.value.posts.isNotEmpty()) {
                _uiState.update { it.copy(isFeedLoading = false) }
                return@launchSafe
            }

            if (_uiState.value.posts.isEmpty() || forceRefresh) {
                _uiState.update { it.copy(isFeedLoading = true) }
            }

            val livePosts = if (isUserLoggedIn) {
                // Logged in feed fetches mixed content from /api/feeds (with ETag/304 + FeedDiskCache)
                PostsApiService.fetchFeedPosts(userId = activeUid, forceRefresh = forceRefresh)
            } else {
                // Guest feed fetches mixed content from /api/posts (with ETag/304 + FeedDiskCache)
                PostsApiService.fetchPublicPosts(forceRefresh = forceRefresh)
            }
            val myFollowData = if (activeUid > 0L) UserApiService.fetchUserFollowData(activeUid) else null
            val myFollowingSet = myFollowData?.following?.toSet() ?: emptySet()

            val currentUsers = _uiState.value.users.map { u ->
                if (myFollowingSet.contains(u.id)) u.copy(isFollowing = true) else u
            }
            val savedIdsSnapshot = _uiState.value.savedPostIds
            val liveEventsById = _uiState.value.events.associateBy { it.id }
            val enrichedPosts = enrichPostsWithAuthors(livePosts, currentUsers).map { p ->
                val uId = if (p.userId > 0L) p.userId else p.author.id
                val authorWithFollow = if (myFollowingSet.contains(uId)) {
                    p.author.copy(isFollowing = true)
                } else p.author
                val cached = CommentsCache.getCachedComments(CommentsCache.resolveItemType(p), p.id)
                val finalComments = if (p.comments.isNotEmpty()) p.comments else (cached ?: p.comments)
                val syncedEventPost = syncEventIntoPost(p, liveEventsById)
                syncedEventPost.copy(
                    author = authorWithFollow,
                    comments = finalComments,
                    isSaved = savedIdsSnapshot.contains(p.id)
                )
            }
            val appContext = getApplication<Application>().applicationContext
            val updatedSavedSnapshot = SavedPostsManager.updateSavedSnapshots(
                appContext,
                activeSavedUserId(),
                enrichedPosts
            )
            _uiState.update { state ->
                val updatedPymk = state.peopleYouMayKnow.map { u ->
                    if (myFollowingSet.contains(u.id)) u.copy(isFollowing = true) else u
                }
                val updatedDiscoverProfiles = state.discoverProfiles.map { u ->
                    if (myFollowingSet.contains(u.id)) u.copy(isFollowing = true) else u
                }
                val updatedCurrentUser = if (myFollowData != null) {
                    state.currentUser.copy(
                        followersCount = myFollowData.followers.size,
                        followingCount = myFollowData.following.size
                    )
                } else state.currentUser

                state.copy(
                    currentUser = updatedCurrentUser,
                    users = currentUsers,
                    peopleYouMayKnow = updatedPymk,
                    discoverProfiles = updatedDiscoverProfiles,
                    posts = applySavedFlags(enrichedPosts, state.savedPostIds),
                    savedPosts = updatedSavedSnapshot.posts,
                    isFeedLoading = false
                )
            }
            SmartNavigationCache.markScreenRefreshed("FEED")
            enrichedPosts.forEach { SmartNavigationCache.cachePost(it) }

            // If the feed contains event cards, ensure authoritative /api/events RSVP state & counts are synced onto FeedScreen
            val hasEventCards = enrichedPosts.any { it.event != null || it.sharedPost?.event != null }
            if (hasEventCards && (_uiState.value.events.isEmpty() || forceRefresh)) {
                refreshLiveEvents(forceRefresh = forceRefresh)
            }

            // Light author backfill (capped to 6 missing authors to protect DB read budget)
            val missingUserIds = enrichedPosts
                .map { if (it.userId > 0L) it.userId else it.author.id }
                .filter { it > 0L && currentUsers.none { u -> u.id == it } }
                .distinct()

            if (missingUserIds.isNotEmpty()) {
                val fetchedUsers = mutableListOf<User>()
                for (uid in missingUserIds.take(6)) {
                    val u = UserApiService.fetchUserById(uid)
                    if (u != null) {
                        fetchedUsers.add(u)
                    }
                }
                if (fetchedUsers.isNotEmpty()) {
                    _uiState.update { state ->
                        val combined = (state.users + fetchedUsers).distinctBy { it.id }
                        val reEnriched = applySavedFlags(enrichPostsWithAuthors(state.posts, combined), state.savedPostIds)
                        val reEnrichedVideos = applySavedFlags(enrichPostsWithAuthors(state.videoPosts, combined), state.savedPostIds)
                        state.copy(users = combined, posts = reEnriched, videoPosts = reEnrichedVideos)
                    }
                }
            }
        }
    }

    private fun activeViewerIdOrNull(): Long? {
        val state = _uiState.value
        return if (state.isLoggedIn && !state.isGuest && state.currentUser.id > 0L) {
            state.currentUser.id
        } else null
    }

    private fun syncEventIntoPost(post: Post, liveEventsById: Map<Long, Event>): Post {
        if (liveEventsById.isEmpty()) return post
        var updated = post
        post.event?.let { ev ->
            liveEventsById[ev.id]?.let { liveEv ->
                val resolvedRsvp = liveEv.userRsvpStatus.ifBlank {
                    when {
                        liveEv.isGoing -> "going"
                        liveEv.isInterested -> "interested"
                        else -> ""
                    }
                }
                updated = updated.copy(
                    event = ev.copy(
                        userRsvpStatus = resolvedRsvp,
                        isGoing = resolvedRsvp == "going",
                        isInterested = resolvedRsvp == "interested",
                        goingCount = liveEv.goingCount,
                        interestedCount = liveEv.interestedCount
                    )
                )
            }
        }
        post.sharedPost?.event?.let { sharedEv ->
            liveEventsById[sharedEv.id]?.let { liveEv ->
                val resolvedRsvp = liveEv.userRsvpStatus.ifBlank {
                    when {
                        liveEv.isGoing -> "going"
                        liveEv.isInterested -> "interested"
                        else -> ""
                    }
                }
                updated = updated.copy(
                    sharedPost = updated.sharedPost?.copy(
                        event = sharedEv.copy(
                            userRsvpStatus = resolvedRsvp,
                            isGoing = resolvedRsvp == "going",
                            isInterested = resolvedRsvp == "interested",
                            goingCount = liveEv.goingCount,
                            interestedCount = liveEv.interestedCount
                        )
                    )
                )
            }
        }
        return updated
    }

    private fun mergeKnownFeedReactionsIntoProfilePosts(posts: List<Post>): List<Post> {
        val state = _uiState.value
        val feedById = (state.posts + state.videoPosts).associateBy { it.id }
        val eventsById = state.events.associateBy { it.id }
        return posts.map { post ->
            val feedMatch = feedById[post.id]
            val withReaction = if (feedMatch != null) {
                val resolvedMyReaction = post.myReaction ?: feedMatch.myReaction
                val resolvedIsLiked = post.isLiked || feedMatch.isLiked || resolvedMyReaction != null
                val resolvedReactions = if (post.reactions.isNotEmpty()) post.reactions else feedMatch.reactions
                val resolvedLikesCount = maxOf(post.likesCount, feedMatch.likesCount, resolvedReactions.size)
                post.copy(
                    myReaction = resolvedMyReaction,
                    isLiked = resolvedIsLiked,
                    likesCount = resolvedLikesCount,
                    reactions = resolvedReactions
                )
            } else post
            syncEventIntoPost(withReaction, eventsById)
        }
    }

    /**
     * Hydrates viewer reaction state & reaction summary icons on UserProfile posts via
     * GET /api/posts/{id}/reactions?viewerId=... whenever /api/posts/by-user omits my_reaction/reactions.
     */
    private fun hydrateProfilePostReactionsIfNeeded(profileUserId: Long, posts: List<Post>, viewerId: Long?) {
        val resolvedViewerId = viewerId?.takeIf { it > 0L } ?: 0L
        if (posts.isEmpty()) return
        val candidates = posts.filter { p ->
            p.id > 0L && (
                (p.likesCount > 0 && p.reactions.isEmpty()) ||
                (resolvedViewerId > 0L && p.likesCount > 0 && p.myReaction == null)
            )
        }.take(10)
        if (candidates.isEmpty()) return

        launchSafe {
            val updatesById = mutableMapOf<Long, com.unera.social.data.LiveReactionsResult>()
            for (candidate in candidates) {
                val res = FeedInteractionApiService.fetchReactionsDetailed(candidate, resolvedViewerId)
                if (res.success) {
                    updatesById[candidate.id] = res
                }
            }
            if (updatesById.isEmpty()) return@launchSafe
            _uiState.update { state ->
                fun patchPost(p: Post): Post {
                    val live = updatesById[p.id] ?: return p
                    val finalMyReaction = live.myReaction ?: p.myReaction
                    return p.copy(
                        likesCount = live.count,
                        myReaction = finalMyReaction,
                        isLiked = finalMyReaction != null,
                        reactions = if (live.reactions.isNotEmpty()) live.reactions else p.reactions
                    )
                }
                val updatedProfileList = state.userProfilePosts[profileUserId]?.map { patchPost(it) }
                if (updatedProfileList != null) {
                    SmartNavigationCache.cacheProfilePosts(profileUserId, updatedProfileList)
                }
                state.copy(
                    userProfilePosts = if (updatedProfileList != null) {
                        state.userProfilePosts + (profileUserId to updatedProfileList)
                    } else state.userProfilePosts,
                    posts = state.posts.map { patchPost(it) }
                )
            }
        }
    }

    fun fetchUserProfilePosts(userId: Long, showLoadingIndicator: Boolean = true, forceRefresh: Boolean = false) {
        launchSafe {
            val viewerId = activeViewerIdOrNull()
            val cacheKey = FeedDiskCache.userPostsKey(userId, viewerId)
            // Instant hydration from persistent disk cache
            if (_uiState.value.userProfilePosts[userId].isNullOrEmpty()) {
                val diskCached = PostsApiService.loadCachedUserPosts(userId, viewerId = viewerId)
                if (diskCached.isNotEmpty()) {
                    val enrichedDisk = mergeKnownFeedReactionsIntoProfilePosts(
                        applySavedFlags(enrichPostsWithAuthors(diskCached, _uiState.value.users), _uiState.value.savedPostIds)
                    )
                    _uiState.update { state ->
                        state.copy(
                            userProfilePosts = state.userProfilePosts + (userId to applySavedFlags(enrichedDisk, state.savedPostIds)),
                            isProfilePostsLoading = false
                        )
                    }
                }
            }

            if (!forceRefresh && FeedDiskCache.isFresh(cacheKey, FeedDiskCache.USER_POSTS_FRESH_TTL_MS) &&
                !_uiState.value.userProfilePosts[userId].isNullOrEmpty()
            ) {
                hydrateProfilePostReactionsIfNeeded(userId, _uiState.value.userProfilePosts[userId].orEmpty(), viewerId)
                return@launchSafe
            }

            if (showLoadingIndicator && (_uiState.value.userProfilePosts[userId].isNullOrEmpty())) {
                _uiState.update { it.copy(isProfilePostsLoading = true) }
            }
            val userPosts = PostsApiService.fetchUserPosts(
                userId = userId,
                forceRefresh = forceRefresh,
                viewerId = viewerId
            )
            val currentUsers = _uiState.value.users
            val enriched = mergeKnownFeedReactionsIntoProfilePosts(
                applySavedFlags(enrichPostsWithAuthors(userPosts, currentUsers), _uiState.value.savedPostIds)
            )
            SmartNavigationCache.cacheProfilePosts(userId, enriched)
            _uiState.update { state ->
                val synced = applySavedFlags(enriched, state.savedPostIds)
                val updatedMap = state.userProfilePosts + (userId to synced)
                state.copy(
                    userProfilePosts = updatedMap,
                    isProfilePostsLoading = false
                )
            }
            hydrateProfilePostReactionsIfNeeded(userId, enriched, viewerId)
        }
    }

    fun refreshLiveProducts(forceRefresh: Boolean = false) {
        launchSafe {
            if (_uiState.value.products.isEmpty()) {
                _uiState.update { it.copy(isProductsLoading = true) }
            }
            val rawProducts = MarketplaceApiService.fetchLiveProducts(forceRefresh = forceRefresh)
            val liveProducts = enrichProductsWithSellers(rawProducts, _uiState.value.users)
            SmartNavigationCache.cacheProducts(liveProducts)
            _uiState.update { state ->
                val savedIds = state.savedPostIds
                state.copy(
                    products = liveProducts.map { it.copy(isSaved = savedIds.contains(it.id)) },
                    isProductsLoading = false
                )
            }
        }
    }

    fun refreshLiveEvents(forceRefresh: Boolean = false) {
        launchSafe {
            val uid = if (_uiState.value.isLoggedIn && !_uiState.value.isGuest) _uiState.value.currentUser.id else null
            val liveEvents = EventsApiService.fetchLiveEvents(uid, forceRefresh = forceRefresh)
            if (liveEvents.isNotEmpty()) {
                val enriched = enrichEventsWithOrganizers(liveEvents, _uiState.value.users)
                val eventsById = enriched.associateBy { it.id }
                SmartNavigationCache.markScreenRefreshed("EVENTS")
                _uiState.update { state ->
                    state.copy(
                        events = enriched,
                        posts = state.posts.map { p -> syncEventIntoPost(p, eventsById) },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p -> syncEventIntoPost(p, eventsById) }
                        },
                        hashtagPosts = state.hashtagPosts.map { p -> syncEventIntoPost(p, eventsById) },
                        savedPosts = state.savedPosts.map { p -> syncEventIntoPost(p, eventsById) }
                    )
                }
            }
        }
    }

    fun fetchPeopleYouMayKnow() {
        launchSafe {
            val isUserLoggedIn = _uiState.value.isLoggedIn && !_uiState.value.isGuest
            val currentUid = if (isUserLoggedIn) _uiState.value.currentUser.id else 0L
            _uiState.update { it.copy(isPymkLoading = true) }
            val suggestions = UserApiService.fetchSuggestions(if (currentUid > 0L) currentUid else 1L, limit = 20)
            val hidden = _uiState.value.hiddenPymkIds
            val filtered = suggestions.filter { (currentUid <= 0L || it.id != currentUid) && !hidden.contains(it.id) }
            _uiState.update { state ->
                state.copy(
                    peopleYouMayKnow = filtered,
                    isPymkLoading = false
                )
            }
        }
    }

    fun fetchLiveUsers() {
        launchSafe {
            val liveUsers = UserApiService.fetchLiveUsers(limit = 50)
            if (liveUsers.isNotEmpty()) {
                _uiState.update { state ->
                    val allCombined = if (state.isLoggedIn && !state.isGuest && state.currentUser.id > 0L) {
                        (listOf(state.currentUser) + liveUsers).distinctBy { it.id }
                    } else {
                        liveUsers.distinctBy { it.id }
                    }
                    val enrichedPosts = applySavedFlags(enrichPostsWithAuthors(state.posts, allCombined), state.savedPostIds)
                    val enrichedVideos = applySavedFlags(enrichPostsWithAuthors(state.videoPosts, allCombined), state.savedPostIds)
                    val enrichedProducts = enrichProductsWithSellers(state.products, allCombined)
                        .map { it.copy(isSaved = state.savedPostIds.contains(it.id)) }
                    SmartNavigationCache.cacheProducts(enrichedProducts)
                    state.copy(
                        users = allCombined,
                        posts = enrichedPosts,
                        videoPosts = enrichedVideos,
                        products = enrichedProducts
                    )
                }
            }
        }
    }

    private fun mergeDiscoverUserMetadata(candidate: User, knownUsers: Map<Long, User>): User {
        val known = knownUsers[candidate.id] ?: return candidate
        return candidate.copy(
            location = candidate.location.ifBlank { known.location },
            coverImageUrl = candidate.coverImageUrl.ifBlank { known.coverImageUrl },
            bio = candidate.bio.ifBlank { known.bio },
            followersCount = if (candidate.followersCount > 0) candidate.followersCount else known.followersCount,
            followingCount = if (candidate.followingCount > 0) candidate.followingCount else known.followingCount,
            isFollowing = candidate.isFollowing || known.isFollowing
        )
    }

    private fun buildDiscoverExcludedIds(
        state: FeatheredUiState,
        followData: FollowDataResult? = null
    ): Set<Long> {
        val isUserLoggedIn = state.isLoggedIn && !state.isGuest
        val currentUid = if (isUserLoggedIn) state.currentUser.id else 0L
        return buildSet {
            if (currentUid > 0L) add(currentUid)
            addAll(state.hiddenPymkIds)
            followData?.following?.forEach { if (it > 0L) add(it) }
            followData?.followers?.forEach { if (it > 0L) add(it) }
            state.followingUsers.forEach { if (it.id > 0L) add(it.id) }
            state.users.forEach { if (it.id > 0L && it.isFollowing) add(it.id) }
            state.peopleYouMayKnow.forEach { if (it.id > 0L && it.isFollowing) add(it.id) }
            state.discoverProfiles.forEach { if (it.id > 0L && it.isFollowing) add(it.id) }
            if (currentUid > 0L) {
                state.userProfileFollowerIds[currentUid]?.forEach { if (it > 0L) add(it) }
                state.userProfileFollowers[currentUid]?.forEach { if (it.id > 0L) add(it.id) }
            }
        }
    }

    fun fetchInitialDiscoverProfiles(forceRefresh: Boolean = false) {
        val snapshot = _uiState.value
        if (snapshot.isDiscoverProfilesLoading) return
        val currentUidCheck = if (snapshot.isLoggedIn && !snapshot.isGuest) snapshot.currentUser.id else 0L
        val hasCachedFollowers = currentUidCheck <= 0L || snapshot.userProfileFollowerIds.containsKey(currentUidCheck)
        if (!forceRefresh && snapshot.discoverProfiles.isNotEmpty() && hasCachedFollowers) {
            val excludedNow = buildDiscoverExcludedIds(snapshot)
            val pruned = snapshot.discoverProfiles.filter { it.id !in excludedNow && !it.isFollowing }
            if (pruned.size != snapshot.discoverProfiles.size) {
                _uiState.update { it.copy(discoverProfiles = pruned) }
            }
            if (pruned.isNotEmpty()) return
        }

        launchSafe {
            val pageSize = 10
            val currentState = _uiState.value
            val isUserLoggedIn = currentState.isLoggedIn && !currentState.isGuest
            val currentUid = if (isUserLoggedIn) currentState.currentUser.id else 0L
            val knownById = (currentState.users + currentState.peopleYouMayKnow).associateBy { it.id }

            _uiState.update {
                it.copy(
                    isDiscoverProfilesLoading = true,
                    isLoadingMoreDiscoverProfiles = false,
                    hasMoreDiscoverProfiles = true
                )
            }

            // Fetch authoritative following + followers lists so Discover only shows new people
            val myFollowData = if (currentUid > 0L) {
                UserApiService.fetchUserFollowData(currentUid)
            } else null

            val latestState = _uiState.value
            val excludedIds = buildDiscoverExcludedIds(latestState, myFollowData)

            val collected = linkedMapOf<Long, User>()
            fun addNewOnly(list: List<User>) {
                list.forEach { u ->
                    if (u.id > 0L && u.id !in excludedIds) {
                        val merged = mergeDiscoverUserMetadata(u, knownById)
                        if (!merged.isFollowing) {
                            collected.putIfAbsent(u.id, merged)
                        }
                    }
                }
            }

            val suggestions = UserApiService.fetchSuggestions(
                userId = if (currentUid > 0L) currentUid else 1L,
                limit = pageSize * 3,
                offset = 0
            )
            addNewOnly(suggestions)

            if (collected.size < pageSize) {
                val liveUsers = UserApiService.fetchLiveUsers(limit = pageSize * 4, offset = 0)
                addNewOnly(liveUsers)
            }

            val initialBatch = collected.values.take(pageSize)
            val scannedCount = maxOf(suggestions.size, initialBatch.size)
            _uiState.update { state ->
                val finalExcluded = buildDiscoverExcludedIds(state, myFollowData)
                val cleanBatch = initialBatch.filter { it.id !in finalExcluded && !it.isFollowing }
                val updatedFollowerIds = if (currentUid > 0L && myFollowData != null) {
                    state.userProfileFollowerIds + (currentUid to myFollowData.followers)
                } else state.userProfileFollowerIds
                state.copy(
                    discoverProfiles = cleanBatch,
                    userProfileFollowerIds = updatedFollowerIds,
                    isDiscoverProfilesLoading = false,
                    isLoadingMoreDiscoverProfiles = false,
                    hasMoreDiscoverProfiles = cleanBatch.size >= pageSize || collected.size > cleanBatch.size,
                    discoverProfilesOffset = scannedCount
                )
            }
        }
    }

    fun loadMoreDiscoverProfiles() {
        val snapshot = _uiState.value
        if (snapshot.isDiscoverProfilesLoading || snapshot.isLoadingMoreDiscoverProfiles || !snapshot.hasMoreDiscoverProfiles) {
            return
        }
        _uiState.update { it.copy(isLoadingMoreDiscoverProfiles = true) }

        launchSafe {
            val pageSize = 10
            val currentState = _uiState.value
            val isUserLoggedIn = currentState.isLoggedIn && !currentState.isGuest
            val currentUid = if (isUserLoggedIn) currentState.currentUser.id else 0L
            val myFollowData = if (currentUid > 0L && !currentState.userProfileFollowerIds.containsKey(currentUid)) {
                UserApiService.fetchUserFollowData(currentUid)
            } else null

            val existingIds = currentState.discoverProfiles.map { it.id }.toSet()
            val excludedIds = buildDiscoverExcludedIds(currentState, myFollowData) + existingIds
            val currentOffset = currentState.discoverProfilesOffset
            val knownById = (currentState.users + currentState.peopleYouMayKnow).associateBy { it.id }

            val newCandidates = linkedMapOf<Long, User>()
            fun addEligible(list: List<User>) {
                list.forEach { u ->
                    if (u.id > 0L && u.id !in excludedIds) {
                        val merged = mergeDiscoverUserMetadata(u, knownById)
                        if (!merged.isFollowing) {
                            newCandidates.putIfAbsent(u.id, merged)
                        }
                    }
                }
            }

            // 1. Request next batch from suggestions using offset pagination
            val nextSuggestions = UserApiService.fetchSuggestions(
                userId = if (currentUid > 0L) currentUid else 1L,
                limit = pageSize * 2,
                offset = currentOffset
            )
            addEligible(nextSuggestions)

            // 2. Top up from /api/users using offset pagination if needed
            if (newCandidates.size < pageSize) {
                addEligible(
                    UserApiService.fetchLiveUsers(
                        limit = pageSize * 2,
                        offset = currentOffset
                    )
                )
            }

            // 3. Fallback if backend endpoints ignore offset and only honor limit
            val expandedLimit = excludedIds.size + pageSize + 20
            if (newCandidates.size < pageSize) {
                addEligible(
                    UserApiService.fetchSuggestions(
                        userId = if (currentUid > 0L) currentUid else 1L,
                        limit = expandedLimit,
                        offset = 0
                    )
                )
            }
            if (newCandidates.size < pageSize) {
                addEligible(
                    UserApiService.fetchLiveUsers(
                        limit = expandedLimit,
                        offset = 0
                    )
                )
            }

            val nextBatch = newCandidates.values.take(pageSize)
            _uiState.update { state ->
                val latestExcluded = buildDiscoverExcludedIds(state, myFollowData)
                val latestIds = state.discoverProfiles.map { it.id }.toSet()
                val strictlyNew = nextBatch.filter { it.id !in latestIds && it.id !in latestExcluded && !it.isFollowing }
                val combined = state.discoverProfiles.filter { it.id !in latestExcluded && !it.isFollowing } + strictlyNew
                val updatedFollowerIds = if (currentUid > 0L && myFollowData != null) {
                    state.userProfileFollowerIds + (currentUid to myFollowData.followers)
                } else state.userProfileFollowerIds
                state.copy(
                    discoverProfiles = combined,
                    userProfileFollowerIds = updatedFollowerIds,
                    isLoadingMoreDiscoverProfiles = false,
                    hasMoreDiscoverProfiles = strictlyNew.isNotEmpty(),
                    discoverProfilesOffset = currentOffset + maxOf(nextSuggestions.size, strictlyNew.size, pageSize)
                )
            }
        }
    }

    fun dismissPymk(userId: Long) {
        _uiState.update { state ->
            state.copy(
                hiddenPymkIds = state.hiddenPymkIds + userId,
                peopleYouMayKnow = state.peopleYouMayKnow.filter { it.id != userId },
                discoverProfiles = state.discoverProfiles.filter { it.id != userId }
            )
        }
    }

    fun setScreen(screen: Screen) {
        val prevState = _uiState.value
        if (screen == Screen.MESSAGES && (prevState.isGuest || !prevState.isLoggedIn)) {
            openAuth("login")
            return
        }
        val destType = when (screen) {
            Screen.FEED -> DestinationType.FEED
            Screen.PROFILE -> DestinationType.PROFILE
            Screen.MARKETPLACE -> DestinationType.MARKETPLACE_LIST
            Screen.MESSAGES -> DestinationType.MESSAGES
            Screen.GROUPS -> DestinationType.GROUPS
            Screen.EVENTS -> DestinationType.EVENTS
            Screen.MUSIC -> DestinationType.MUSIC
            Screen.REELS -> DestinationType.REELS
            else -> DestinationType.OTHER
        }

        if (screen == Screen.PROFILE && prevState.selectedUserProfile == null) {
            openCurrentUserProfile()
            return
        }

        val hasCachedScreenData = when (screen) {
            Screen.FEED -> prevState.posts.isNotEmpty() || SmartNavigationCache.isScreenFresh("FEED")
            Screen.MARKETPLACE -> prevState.products.isNotEmpty() || SmartNavigationCache.isScreenFresh("MARKETPLACE")
            Screen.EVENTS -> prevState.events.isNotEmpty() || SmartNavigationCache.isScreenFresh("EVENTS")
            Screen.GROUPS -> prevState.groups.isNotEmpty() || SmartNavigationCache.isScreenFresh("GROUPS")
            Screen.MUSIC -> prevState.songs.isNotEmpty() || SmartNavigationCache.isScreenFresh("MUSIC")
            Screen.REELS -> prevState.videoPosts.isNotEmpty() || prevState.posts.any { !it.videoUrl.isNullOrBlank() } || SmartNavigationCache.isScreenFresh("REELS")
            Screen.MESSAGES -> {
                val uid = prevState.currentUser.id
                prevState.isGuest || uid <= 0L || prevState.conversations.isNotEmpty() ||
                    MessagesCache.getCachedConversations(getApplication<Application>().applicationContext, uid).isNotEmpty()
            }
            Screen.PROFILE -> {
                val uid = prevState.selectedUserProfile?.id ?: prevState.currentUser.id
                prevState.userProfilePosts.containsKey(uid) || SmartNavigationCache.getProfilePosts(uid) != null
            }
            else -> true
        }

        val commitScreen: () -> Unit = {
            if (prevState.currentScreen != screen) {
                if (screen == Screen.FEED) {
                    navBackStack.clear()
                } else {
                    pushBackStackCurrent()
                }
            }
            _uiState.update {
                it.copy(
                    currentScreen = screen,
                    activeConversationId = if (screen != Screen.MESSAGES) null else it.activeConversationId,
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = false
                )
            }
        }

        navigationController.navigate(
            destinationType = destType,
            hasCachedData = hasCachedScreenData,
            showBriefLoaderWhenCached = prevState.currentScreen != screen,
            onCachedCommit = {
                commitScreen()
            },
            onBackgroundRefresh = {
                when (screen) {
                    Screen.FEED -> {
                        if (!SmartNavigationCache.isScreenFresh("FEED")) {
                            refreshFeed()
                            refreshStories()
                        }
                    }
                    Screen.MARKETPLACE -> {
                        if (!SmartNavigationCache.isScreenFresh("MARKETPLACE")) {
                            refreshLiveProducts()
                        }
                    }
                    Screen.EVENTS -> {
                        if (!SmartNavigationCache.isScreenFresh("EVENTS")) {
                            refreshLiveEvents()
                        }
                    }
                    Screen.DISCOVER_PEOPLE -> {
                        fetchInitialDiscoverProfiles()
                    }
                    Screen.REELS -> {
                        if (!SmartNavigationCache.isScreenFresh("REELS")) {
                            refreshVideos()
                            refreshFeedAds()
                        }
                    }
                    Screen.PROFILE -> {
                        val uid = _uiState.value.selectedUserProfile?.id ?: _uiState.value.currentUser.id
                        val cachedPosts = SmartNavigationCache.getProfilePosts(uid)
                        if (cachedPosts == null || !cachedPosts.isFresh()) {
                            fetchUserProfilePosts(uid, showLoadingIndicator = false)
                        }
                    }
                    Screen.GROUPS -> {
                        if (!SmartNavigationCache.isScreenFresh("GROUPS")) {
                            refreshGroups()
                        }
                    }
                    Screen.MUSIC -> {
                        if (!SmartNavigationCache.isScreenFresh("MUSIC")) {
                            refreshLiveSongs()
                        }
                    }
                    Screen.MESSAGES -> {
                        refreshConversations(silent = true)
                    }
                    Screen.ADS_MANAGER -> {
                        fetchMyAds()
                    }
                    Screen.MEMORIES -> {
                        val uid = _uiState.value.currentUser.id
                        if (uid > 0L && !_uiState.value.isGuest) {
                            val cachedPosts = SmartNavigationCache.getProfilePosts(uid)
                            if (cachedPosts == null || !cachedPosts.isFresh()) {
                                fetchUserProfilePosts(uid, showLoadingIndicator = false)
                            }
                        }
                    }
                    Screen.BIRTHDAYS -> {
                        loadFollowerBirthdays(forceRefresh = true)
                    }
                    else -> Unit
                }
            },
            onFetchData = { reportProgress ->
                when (screen) {
                    Screen.MARKETPLACE -> {
                        val rawProducts = MarketplaceApiService.fetchLiveProducts()
                        val liveProducts = enrichProductsWithSellers(rawProducts, _uiState.value.users)
                        reportProgress(0.85f)
                        SmartNavigationCache.cacheProducts(liveProducts)
                        _uiState.update { it.copy(products = liveProducts, isProductsLoading = false) }
                        true
                    }
                    Screen.GROUPS -> {
                        val viewerId = _uiState.value.currentUser.id
                        val liveGroups = GroupsApiService.fetchGroups(viewerId)
                        reportProgress(0.55f)
                        val rawSuggestions = GroupsApiService.fetchGroupSuggestions(viewerId)
                        val joinedIds = liveGroups.filter { g ->
                            g.isMember || (viewerId > 0L && (g.adminId == viewerId || g.members.contains(viewerId)))
                        }.map { it.id }.toSet()
                        val suggestions = rawSuggestions.filter { g ->
                            g.id !in joinedIds && !g.isMember && (viewerId <= 0L || (g.adminId != viewerId && !g.members.contains(viewerId)))
                        }
                        val invites = GroupsApiService.fetchGroupInvites(viewerId)
                        SmartNavigationCache.markScreenRefreshed("GROUPS")
                        _uiState.update {
                            it.copy(
                                groups = liveGroups,
                                groupSuggestions = suggestions,
                                groupInvites = invites,
                                isGroupsLoading = false
                            )
                        }
                        true
                    }
                    Screen.MUSIC -> {
                        val liveSongs = SongsApiService.fetchSongs()
                        reportProgress(0.85f)
                        SmartNavigationCache.markScreenRefreshed("MUSIC")
                        _uiState.update { it.copy(songs = liveSongs, isSongsLoading = false) }
                        true
                    }
                    Screen.MESSAGES -> {
                        val uid = _uiState.value.currentUser.id
                        val ctx = getApplication<Application>().applicationContext
                        val token = UserSessionManager.getAuthToken(ctx)
                        val live = MessagesApiService.fetchConversations(uid, token)
                        reportProgress(0.85f)
                        if (live.isNotEmpty()) {
                            applyLiveConversations(ctx, uid, live)
                        } else {
                            _uiState.update { it.copy(isConversationsLoading = false) }
                        }
                        true
                    }
                    Screen.FEED -> {
                        refreshFeed()
                        refreshStories()
                        true
                    }
                    Screen.EVENTS -> {
                        refreshLiveEvents()
                        true
                    }
                    Screen.REELS -> {
                        refreshVideos()
                        refreshFeedAds()
                        true
                    }
                    else -> true
                }
            },
            onCommit = {
                commitScreen()
                if (screen == Screen.DISCOVER_PEOPLE) {
                    fetchInitialDiscoverProfiles()
                }
            },
            onUnavailableOrError = {
                commitScreen()
            }
        )
    }

    fun setMarketMode(mode: String) {
        _uiState.update { it.copy(marketMode = mode) }
    }

    fun setSelectedCountry(country: String) {
        _uiState.update { it.copy(selectedCountry = country) }
    }

    fun setSelectedCategory(category: String) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun toggleLikePost(postId: Long) {
        reactToPost(postId, "like")
    }

    private fun resolveSongPost(song: Song): Post {
        val state = _uiState.value
        val author = state.users.find { it.id == song.uploaderId }
            ?: state.selectedUserProfile?.takeIf { it.id == song.uploaderId }
            ?: state.currentUser.takeIf { it.id == song.uploaderId }
            ?: User(
                id = song.uploaderId,
                name = song.artist,
                username = "@${song.artist.lowercase().replace(Regex("[^a-z0-9]"), "")}",
                isVerified = song.isVerified
            )
        return song.toPost(
            author = author,
            isLiked = "music:${song.id}" in state.likedTrackKeys
        )
    }

    private fun isMatchingPostTarget(candidate: Post, target: Post): Boolean {
        val targetProductId = target.product?.id
        val targetSongId = target.song?.id
        val targetEventId = target.event?.id
        return when {
            targetProductId != null || target.postType == "product" || target.postType == "marketplace" -> {
                val pid = targetProductId ?: target.id
                (candidate.product?.id == pid) ||
                    (candidate.id == target.id && (candidate.product != null || candidate.postType == "product" || candidate.postType == "marketplace"))
            }
            targetSongId != null || target.postType == "music" || target.postType == "song" -> {
                val sid = targetSongId ?: target.id.toString()
                (candidate.song?.id == sid) ||
                    (candidate.id == target.id && (candidate.song != null || candidate.postType == "music" || candidate.postType == "song"))
            }
            targetEventId != null || target.postType == "event" -> {
                val eid = targetEventId ?: target.id
                (candidate.event?.id == eid) ||
                    (candidate.id == target.id && (candidate.event != null || candidate.postType == "event"))
            }
            else -> {
                candidate.id == target.id &&
                    candidate.product == null && candidate.postType != "product" && candidate.postType != "marketplace" &&
                    candidate.song == null && candidate.postType != "music" && candidate.postType != "song" &&
                    candidate.event == null && candidate.postType != "event"
            }
        }
    }

    fun reactToPost(postId: Long, reaction: String) {
        val state = _uiState.value
        val post = state.posts.find { it.id == postId }
            ?: state.videoPosts.find { it.id == postId }
            ?: state.userProfilePosts.values.asSequence().flatten().find { it.id == postId }
            ?: state.events.find { it.id == postId }?.toPost()
            ?: state.products.find { it.id == postId }?.toPost()
            ?: state.songs.find {
                val sid = it.id.toLongOrNull() ?: kotlin.math.abs(it.id.hashCode().toLong()).let { h -> if (h == 0L) 1L else h }
                sid == postId
            }?.let { resolveSongPost(it) }
            ?: state.selectedPostForComments?.takeIf { it.id == postId }
            ?: return
        reactToPost(post, reaction)
    }

    fun reactToPost(post: Post, reaction: String) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }

        val isSame = post.myReaction == reaction
        val newReaction = if (isSame) null else reaction
        val finalReactionToSend = newReaction ?: "unlike"
        val prevHadReaction = post.myReaction != null
        val optimisticCount = when {
            !prevHadReaction && newReaction != null -> post.likesCount + 1
            prevHadReaction && newReaction == null -> (post.likesCount - 1).coerceAtLeast(0)
            else -> post.likesCount
        }

        val isProductTarget = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isMusicTarget = post.song != null || post.postType == "music" || post.postType == "song"
        val isEventTarget = post.event != null || post.postType == "event"
        val targetProductId = post.product?.id ?: post.id
        val targetSongId = post.song?.id ?: post.id.toString()
        val targetEventId = post.event?.id ?: post.id

        fun applyOptimisticToPost(p: Post): Post {
            val prevHad = p.myReaction != null
            val newCount = when {
                !prevHad && newReaction != null -> p.likesCount + 1
                prevHad && newReaction == null -> (p.likesCount - 1).coerceAtLeast(0)
                else -> p.likesCount
            }
            val currentUid = _uiState.value.currentUser.id
            val existingWithoutMe = p.reactions.filter { it.userId != currentUid }
            val updatedReactions = if (newReaction != null) {
                existingWithoutMe + UserReaction(
                    currentUid,
                    _uiState.value.currentUser.name,
                    _uiState.value.currentUser.profileImageUrl,
                    newReaction
                )
            } else existingWithoutMe
            return p.copy(
                isLiked = newReaction != null,
                myReaction = newReaction,
                likesCount = newCount,
                reactions = updatedReactions,
                product = p.product?.copy(
                    isLiked = newReaction != null,
                    myReaction = newReaction,
                    likesCount = newCount
                ),
                song = p.song?.copy(
                    stats = p.song.stats.copy(likes = newCount.toLong())
                )
            )
        }

        _uiState.update { state ->
            val updatedPosts = state.posts.map { p -> if (isMatchingPostTarget(p, post)) applyOptimisticToPost(p) else p }
            val updatedVideoPosts = state.videoPosts.map { p -> if (isMatchingPostTarget(p, post)) applyOptimisticToPost(p) else p }
            val updatedProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                list.map { p -> if (isMatchingPostTarget(p, post)) applyOptimisticToPost(p) else p }
            }
            val updatedEvents = if (isEventTarget) {
                state.events.map { ev ->
                    if (ev.id == targetEventId) {
                        val prevHad = ev.myReaction != null
                        val newCount = when {
                            !prevHad && newReaction != null -> ev.likesCount + 1
                            prevHad && newReaction == null -> (ev.likesCount - 1).coerceAtLeast(0)
                            else -> ev.likesCount
                        }
                        ev.copy(isLiked = newReaction != null, myReaction = newReaction, likesCount = newCount)
                    } else ev
                }
            } else state.events
            val updatedProducts = if (isProductTarget) {
                state.products.map { prod ->
                    if (prod.id == targetProductId) {
                        val prevHad = prod.myReaction != null
                        val newCount = when {
                            !prevHad && newReaction != null -> prod.likesCount + 1
                            prevHad && newReaction == null -> (prod.likesCount - 1).coerceAtLeast(0)
                            else -> prod.likesCount
                        }
                        prod.copy(isLiked = newReaction != null, myReaction = newReaction, likesCount = newCount)
                    } else prod
                }
            } else state.products
            val updatedSongs = if (isMusicTarget) {
                state.songs.map { s ->
                    if (s.id == targetSongId) s.copy(stats = s.stats.copy(likes = optimisticCount.toLong())) else s
                }
            } else state.songs
            val updatedLikedTrackKeys = if (isMusicTarget) {
                val trackKey = "music:$targetSongId"
                if (newReaction != null) state.likedTrackKeys + trackKey else state.likedTrackKeys - trackKey
            } else state.likedTrackKeys
            val updatedSel = state.selectedPostForComments?.let { sel ->
                if (isMatchingPostTarget(sel, post)) applyOptimisticToPost(sel) else sel
            }
            val updatedHashtagPosts = state.hashtagPosts.map { p ->
                if (isMatchingPostTarget(p, post)) applyOptimisticToPost(p) else p
            }

            state.copy(
                posts = updatedPosts,
                videoPosts = updatedVideoPosts,
                userProfilePosts = updatedProfilePosts,
                hashtagPosts = updatedHashtagPosts,
                events = updatedEvents,
                products = updatedProducts,
                songs = updatedSongs,
                likedTrackKeys = updatedLikedTrackKeys,
                selectedPostForComments = updatedSel
            )
        }

        viewModelScope.launch {
            val currentUserSnapshot = _uiState.value.currentUser
            val liveResult = FeedInteractionApiService.reactToFeedItem(
                post = post,
                userId = currentUserSnapshot.id,
                reactionType = finalReactionToSend
            )
            if (!liveResult.success) {
                // Roll back optimistic state on server/network failure
                val prevReaction = post.myReaction
                val prevLiked = post.isLiked || prevReaction != null
                val prevCount = post.likesCount
                _uiState.update { state ->
                    fun rollbackPost(p: Post): Post {
                        val existingWithoutMe = p.reactions.filter { it.userId != currentUserSnapshot.id }
                        val restoredReactions = if (prevReaction != null) {
                            existingWithoutMe + UserReaction(
                                currentUserSnapshot.id,
                                currentUserSnapshot.name,
                                currentUserSnapshot.profileImageUrl,
                                prevReaction
                            )
                        } else existingWithoutMe
                        return p.copy(
                            isLiked = prevLiked,
                            myReaction = prevReaction,
                            likesCount = prevCount,
                            reactions = restoredReactions,
                            product = p.product?.copy(isLiked = prevLiked, myReaction = prevReaction, likesCount = prevCount),
                            song = p.song?.copy(stats = p.song.stats.copy(likes = prevCount.toLong()))
                        )
                    }
                    val rolledProfilePosts = state.userProfilePosts.mapValues { (profileUid, list) ->
                        val mapped = list.map { p -> if (isMatchingPostTarget(p, post)) rollbackPost(p) else p }
                        if (mapped !== list) SmartNavigationCache.cacheProfilePosts(profileUid, mapped)
                        mapped
                    }
                    state.copy(
                        posts = state.posts.map { p -> if (isMatchingPostTarget(p, post)) rollbackPost(p) else p },
                        videoPosts = state.videoPosts.map { p -> if (isMatchingPostTarget(p, post)) rollbackPost(p) else p },
                        userProfilePosts = rolledProfilePosts,
                        hashtagPosts = state.hashtagPosts.map { p -> if (isMatchingPostTarget(p, post)) rollbackPost(p) else p },
                        savedPosts = state.savedPosts.map { p -> if (isMatchingPostTarget(p, post)) rollbackPost(p) else p },
                        selectedPostForComments = state.selectedPostForComments?.let { sel ->
                            if (isMatchingPostTarget(sel, post)) rollbackPost(sel) else sel
                        }
                    )
                }
                return@launch
            }

            _uiState.update { state ->
                val finalMyReaction = liveResult.myReaction
                val finalCount = liveResult.reactionsCount
                val finalLiked = finalMyReaction != null
                fun applyLiveToPost(p: Post): Post {
                    val existingWithoutMe = p.reactions.filter { it.userId != currentUserSnapshot.id }
                    val updatedReactions = if (finalMyReaction != null) {
                        existingWithoutMe + UserReaction(
                            currentUserSnapshot.id,
                            currentUserSnapshot.name,
                            currentUserSnapshot.profileImageUrl,
                            finalMyReaction
                        )
                    } else existingWithoutMe
                    return p.copy(
                        isLiked = finalLiked,
                        myReaction = finalMyReaction,
                        likesCount = finalCount,
                        reactions = updatedReactions,
                        sharesCount = liveResult.sharesCount ?: p.sharesCount,
                        commentsCount = liveResult.commentsCount ?: p.commentsCount,
                        product = p.product?.copy(
                            isLiked = finalLiked,
                            myReaction = finalMyReaction,
                            likesCount = finalCount,
                            sharesCount = liveResult.sharesCount ?: p.product.sharesCount,
                            commentsCount = liveResult.commentsCount ?: p.product.commentsCount
                        ),
                        song = p.song?.copy(
                            stats = p.song.stats.copy(
                                likes = finalCount.toLong(),
                                shares = (liveResult.sharesCount ?: p.sharesCount).toLong()
                            )
                        )
                    )
                }
                val updatedPosts = state.posts.map { p -> if (isMatchingPostTarget(p, post)) applyLiveToPost(p) else p }
                val updatedVideoPosts = state.videoPosts.map { p -> if (isMatchingPostTarget(p, post)) applyLiveToPost(p) else p }
                val updatedProfilePosts = state.userProfilePosts.mapValues { (profileUid, list) ->
                    val mapped = list.map { p -> if (isMatchingPostTarget(p, post)) applyLiveToPost(p) else p }
                    if (list.any { isMatchingPostTarget(it, post) }) {
                        SmartNavigationCache.cacheProfilePosts(profileUid, mapped)
                    }
                    mapped
                }
                val updatedHashtagPosts = state.hashtagPosts.map { p -> if (isMatchingPostTarget(p, post)) applyLiveToPost(p) else p }
                val updatedSavedPosts = state.savedPosts.map { p -> if (isMatchingPostTarget(p, post)) applyLiveToPost(p) else p }
                val updatedEvents = if (isEventTarget) {
                    state.events.map { ev ->
                        if (ev.id == targetEventId) {
                            ev.copy(
                                isLiked = finalLiked,
                                myReaction = finalMyReaction,
                                likesCount = finalCount,
                                sharesCount = liveResult.sharesCount ?: ev.sharesCount,
                                commentsCount = liveResult.commentsCount ?: ev.commentsCount
                            )
                        } else ev
                    }
                } else state.events
                val updatedProducts = if (isProductTarget) {
                    state.products.map { prod ->
                        if (prod.id == targetProductId) {
                            prod.copy(
                                isLiked = finalLiked,
                                myReaction = finalMyReaction,
                                likesCount = finalCount,
                                sharesCount = liveResult.sharesCount ?: prod.sharesCount,
                                commentsCount = liveResult.commentsCount ?: prod.commentsCount
                            )
                        } else prod
                    }
                } else state.products
                val updatedSongs = if (isMusicTarget) {
                    state.songs.map { s ->
                        if (s.id == targetSongId) {
                            s.copy(
                                stats = s.stats.copy(
                                    likes = finalCount.toLong(),
                                    shares = (liveResult.sharesCount?.toLong() ?: s.stats.shares)
                                )
                            )
                        } else s
                    }
                } else state.songs
                val updatedLikedTrackKeys = if (isMusicTarget) {
                    val trackKey = "music:$targetSongId"
                    if (finalLiked) state.likedTrackKeys + trackKey else state.likedTrackKeys - trackKey
                } else state.likedTrackKeys
                val updatedSel = state.selectedPostForComments?.let { sel ->
                    if (isMatchingPostTarget(sel, post)) applyLiveToPost(sel) else sel
                }

                state.copy(
                    posts = updatedPosts,
                    videoPosts = updatedVideoPosts,
                    userProfilePosts = updatedProfilePosts,
                    hashtagPosts = updatedHashtagPosts,
                    savedPosts = updatedSavedPosts,
                    events = updatedEvents,
                    products = updatedProducts,
                    songs = updatedSongs,
                    likedTrackKeys = updatedLikedTrackKeys,
                    selectedPostForComments = updatedSel
                )
            }
            // Persist verified reaction to disk cache & invalidate stale profile/feed snapshots
            FeedDiskCache.recordPostReaction(
                postId = post.id,
                myReaction = liveResult.myReaction,
                likesCount = liveResult.reactionsCount,
                commentsCount = liveResult.commentsCount,
                sharesCount = liveResult.sharesCount
            )
            val authorUid = if (post.author.id > 0L) post.author.id else post.userId
            if (authorUid > 0L) {
                FeedDiskCache.markAllUserPostsDirty(authorUid)
            }
            FeedDiskCache.markAllFeedsDirty()
        }
    }

    private fun resolvePostById(state: FeatheredUiState, postId: Long): Post? {
        state.posts.find { it.id == postId }?.let { return it }
        state.videoPosts.find { it.id == postId }?.let { return it }
        state.userProfilePosts.values.asSequence().flatten().find { it.id == postId }?.let { return it }
        state.selectedPostForComments?.takeIf { it.id == postId }?.let { return it }
        state.savedPosts.find { it.id == postId }?.let { return it }
        state.products.find { it.id == postId }?.let { return it.toPost() }
        state.events.find { it.id == postId }?.let { return it.toPost() }
        state.songs.forEach { song ->
            val songAuthor = state.users.find { it.id == song.uploaderId }
                ?: User(id = song.uploaderId, name = song.artist.ifBlank { "Artist" }, username = "")
            val candidate = song.toPost(author = songAuthor)
            if (candidate.id == postId) return candidate
        }
        return null
    }

    fun toggleSavePost(postId: Long) {
        val stateSnapshot = _uiState.value
        val appContext = getApplication<Application>().applicationContext
        val uid = activeSavedUserId(stateSnapshot)
        val targetPost = resolvePostById(stateSnapshot, postId)
        val isNowSaved: Boolean
        val savedSnap: SavedPostsManager.SavedSnapshot

        if (targetPost != null) {
            val res = SavedPostsManager.toggleSavePost(appContext, uid, targetPost)
            isNowSaved = res.first
            savedSnap = res.second
        } else {
            val currentlySaved = stateSnapshot.savedPostIds.contains(postId)
            if (currentlySaved) {
                isNowSaved = false
                savedSnap = SavedPostsManager.removeSavedPost(appContext, uid, postId)
            } else {
                return
            }
        }

        _uiState.update { state ->
            state.copy(
                savedPosts = savedSnap.posts,
                savedPostIds = savedSnap.savedIds,
                savedPostTimestamps = savedSnap.savedTimestamps,
                posts = state.posts.map {
                    if (it.id == postId) it.copy(isSaved = isNowSaved) else it
                },
                videoPosts = state.videoPosts.map {
                    if (it.id == postId) it.copy(isSaved = isNowSaved) else it
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { if (it.id == postId) it.copy(isSaved = isNowSaved) else it }
                },
                products = state.products.map {
                    if (it.id == postId) it.copy(isSaved = isNowSaved) else it
                },
                selectedPostForComments = state.selectedPostForComments?.let { sel ->
                    if (sel.id == postId) sel.copy(isSaved = isNowSaved) else sel
                }
            )
        }

        Toast.makeText(
            appContext,
            if (isNowSaved) "Saved to Saved Posts" else "Removed from Saved Posts",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun toggleSaveGroupPost(groupPost: GroupPost, group: Group? = null) {
        val stateSnapshot = _uiState.value
        val appContext = getApplication<Application>().applicationContext
        val uid = activeSavedUserId(stateSnapshot)
        val postEquivalent = groupPost.toPost(group)
        val (isNowSaved, savedSnap) = SavedPostsManager.toggleSavePost(appContext, uid, postEquivalent)

        _uiState.update { state ->
            state.copy(
                savedPosts = savedSnap.posts,
                savedPostIds = savedSnap.savedIds,
                savedPostTimestamps = savedSnap.savedTimestamps,
                posts = state.posts.map {
                    if (it.id == groupPost.id) it.copy(isSaved = isNowSaved) else it
                }
            )
        }

        Toast.makeText(
            appContext,
            if (isNowSaved) "Saved to Saved Posts" else "Removed from Saved Posts",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun toggleSaveReel(reelId: Long) {
        val appContext = getApplication<Application>().applicationContext
        val uid = activeSavedUserId()
        val updatedIds = SavedPostsManager.toggleSaveReelId(appContext, uid, reelId)
        val isNowSaved = updatedIds.contains(reelId)
        _uiState.update { state ->
            state.copy(
                savedReelIds = updatedIds,
                reels = state.reels.map {
                    if (it.id == reelId) it.copy(isSaved = isNowSaved) else it
                }
            )
        }
        Toast.makeText(
            appContext,
            if (isNowSaved) "Saved to Saved Posts" else "Removed from Saved Posts",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun removeSavedItem(itemId: Long) {
        val appContext = getApplication<Application>().applicationContext
        val uid = activeSavedUserId()
        val savedSnap = SavedPostsManager.removeSavedPost(appContext, uid, itemId)
        val updatedReelIds = SavedPostsManager.removeSavedReelId(appContext, uid, itemId)
        _uiState.update { state ->
            state.copy(
                savedPosts = savedSnap.posts,
                savedPostIds = savedSnap.savedIds,
                savedPostTimestamps = savedSnap.savedTimestamps,
                savedReelIds = updatedReelIds,
                posts = state.posts.map {
                    if (it.id == itemId) it.copy(isSaved = false) else it
                },
                videoPosts = state.videoPosts.map {
                    if (it.id == itemId) it.copy(isSaved = false) else it
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { if (it.id == itemId) it.copy(isSaved = false) else it }
                },
                products = state.products.map {
                    if (it.id == itemId) it.copy(isSaved = false) else it
                },
                reels = state.reels.map {
                    if (it.id == itemId) it.copy(isSaved = false) else it
                }
            )
        }
    }

    fun toggleFollowUser(userId: Long) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val currentUid = _uiState.value.currentUser.id
        if (userId <= 0L || userId == currentUid) return
        var newFollowState = false
        _uiState.update { state ->
            val targetUser = state.users.find { it.id == userId }
                ?: state.peopleYouMayKnow.find { it.id == userId }
                ?: state.discoverProfiles.find { it.id == userId }
                ?: state.userProfileFollowers.values.flatten().find { it.id == userId }
                ?: state.posts.find { it.author.id == userId || it.userId == userId }?.author
                ?: (if (state.selectedUserProfile?.id == userId) state.selectedUserProfile else null)
            val currentFollowing = targetUser?.isFollowing ?: false
            val newFollowing = !currentFollowing
            newFollowState = newFollowing
            val newCount = if (newFollowing) {
                (targetUser?.followersCount ?: 0) + 1
            } else {
                ((targetUser?.followersCount ?: 1) - 1).coerceAtLeast(0)
            }

            val updatedUsers = state.users.map { user ->
                if (user.id == userId) {
                    user.copy(isFollowing = newFollowing, followersCount = newCount)
                } else user
            }
            val updatedPymk = state.peopleYouMayKnow.map { user ->
                if (user.id == userId) {
                    user.copy(isFollowing = newFollowing, followersCount = newCount)
                } else user
            }
            val updatedDiscoverProfiles = if (newFollowing) {
                state.discoverProfiles.filterNot { it.id == userId }
            } else {
                state.discoverProfiles.map { user ->
                    if (user.id == userId) {
                        user.copy(isFollowing = false, followersCount = newCount)
                    } else user
                }
            }
            val updatedSelectedProfile = if (state.selectedUserProfile?.id == userId) {
                state.selectedUserProfile.copy(isFollowing = newFollowing, followersCount = newCount)
            } else state.selectedUserProfile

            val updatedPosts = state.posts.map { post ->
                if (post.author.id == userId || post.userId == userId) {
                    post.copy(author = post.author.copy(isFollowing = newFollowing, followersCount = newCount))
                } else post
            }
            val updatedVideoPosts = state.videoPosts.map { post ->
                if (post.author.id == userId || post.userId == userId) {
                    post.copy(author = post.author.copy(isFollowing = newFollowing, followersCount = newCount))
                } else post
            }
            val updatedStories = state.stories.map { story ->
                if (story.author.id == userId) {
                    story.copy(author = story.author.copy(isFollowing = newFollowing, followersCount = newCount))
                } else story
            }
            val updatedUserProfPosts = state.userProfilePosts.mapValues { (_, postList) ->
                postList.map { post ->
                    if (post.author.id == userId || post.userId == userId) {
                        post.copy(author = post.author.copy(isFollowing = newFollowing, followersCount = newCount))
                    } else post
                }
            }

            val updatedCurrentUser = if (newFollowState) {
                state.currentUser.copy(followingCount = state.currentUser.followingCount + 1)
            } else {
                state.currentUser.copy(followingCount = (state.currentUser.followingCount - 1).coerceAtLeast(0))
            }

            val updatedSelectedStory = state.selectedStory?.let { sel ->
                if (sel.author.id == userId) {
                    sel.copy(author = sel.author.copy(isFollowing = newFollowing, followersCount = newCount))
                } else sel
            }

            val updatedProfileFollowers = state.userProfileFollowers.mapValues { (ownerId, list) ->
                val updatedItems = list.map { u ->
                    if (u.id == userId) u.copy(isFollowing = newFollowing, followersCount = newCount) else u
                }
                if (ownerId == userId) {
                    if (newFollowing) {
                        if (updatedItems.any { it.id == currentUid }) updatedItems else listOf(updatedCurrentUser) + updatedItems
                    } else {
                        updatedItems.filter { it.id != currentUid }
                    }
                } else {
                    updatedItems
                }
            }
            val updatedProfileFollowerIds = state.userProfileFollowerIds.mapValues { (ownerId, ids) ->
                if (ownerId == userId) {
                    if (newFollowing) {
                        if (currentUid in ids) ids else listOf(currentUid) + ids
                    } else {
                        ids.filter { it != currentUid }
                    }
                } else ids
            }

            val updatedFollowingUsers = if (newFollowing) {
                val baseUser = targetUser?.copy(isFollowing = true, followersCount = newCount)
                if (baseUser != null && state.followingUsers.none { it.id == userId }) {
                    state.followingUsers + baseUser
                } else {
                    state.followingUsers.map { u ->
                        if (u.id == userId) u.copy(isFollowing = true, followersCount = newCount) else u
                    }
                }
            } else {
                state.followingUsers.filter { it.id != userId }
            }

            state.copy(
                currentUser = updatedCurrentUser,
                users = updatedUsers,
                followingUsers = updatedFollowingUsers,
                peopleYouMayKnow = updatedPymk,
                discoverProfiles = updatedDiscoverProfiles,
                selectedUserProfile = updatedSelectedProfile,
                selectedStory = updatedSelectedStory,
                posts = updatedPosts,
                videoPosts = updatedVideoPosts,
                stories = updatedStories,
                userProfilePosts = updatedUserProfPosts,
                userProfileFollowers = updatedProfileFollowers,
                userProfileFollowerIds = updatedProfileFollowerIds
            )
        }
        viewModelScope.launch {
            if (newFollowState) {
                UserApiService.followUser(currentUid, userId)
            } else {
                UserApiService.unfollowUser(currentUid, userId)
            }
            val targetData = UserApiService.fetchUserFollowData(userId)
            val meData = UserApiService.fetchUserFollowData(currentUid)
            _uiState.update { state ->
                var nextState = state
                if (targetData != null) {
                    val isF = targetData.followers.contains(currentUid)
                    val followersCount = targetData.followers.size
                    val followingCount = targetData.following.size

                    val syncedFollowingUsers = if (isF) {
                        val existing = nextState.followingUsers.find { it.id == userId }
                        if (existing != null) {
                            nextState.followingUsers.map {
                                if (it.id == userId) it.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = true
                                ) else it
                            }
                        } else {
                            val found = nextState.users.find { it.id == userId }
                                ?: nextState.userProfileFollowers.values.flatten().find { it.id == userId }
                                ?: nextState.discoverProfiles.find { it.id == userId }
                            if (found != null) {
                                nextState.followingUsers + found.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = true
                                )
                            } else nextState.followingUsers
                        }
                    } else {
                        nextState.followingUsers.filter { it.id != userId }
                    }

                    nextState = nextState.copy(
                        users = nextState.users.map {
                            if (it.id == userId) it.copy(
                                followersCount = followersCount,
                                followingCount = followingCount,
                                isFollowing = isF
                            ) else it
                        },
                        followingUsers = syncedFollowingUsers,
                        peopleYouMayKnow = nextState.peopleYouMayKnow.map {
                            if (it.id == userId) it.copy(
                                followersCount = followersCount,
                                followingCount = followingCount,
                                isFollowing = isF
                            ) else it
                        },
                        discoverProfiles = if (isF) {
                            nextState.discoverProfiles.filterNot { it.id == userId }
                        } else {
                            nextState.discoverProfiles.map {
                                if (it.id == userId) it.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = false
                                ) else it
                            }
                        },
                        selectedUserProfile = if (nextState.selectedUserProfile?.id == userId) {
                            nextState.selectedUserProfile?.copy(
                                followersCount = followersCount,
                                followingCount = followingCount,
                                isFollowing = isF
                            )
                        } else nextState.selectedUserProfile,
                        userProfileFollowerIds = nextState.userProfileFollowerIds + (userId to targetData.followers),
                        userProfileFollowers = nextState.userProfileFollowers.mapValues { (ownerId, list) ->
                            val synced = list.map { u ->
                                if (u.id == userId) u.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = isF
                                ) else u
                            }
                            if (ownerId == userId) {
                                val exactSet = targetData.followers.toSet()
                                synced.filter { it.id in exactSet }
                            } else synced
                        },
                        posts = nextState.posts.map { post ->
                            if (post.author.id == userId || post.userId == userId) {
                                post.copy(author = post.author.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = isF
                                ))
                            } else post
                        },
                        videoPosts = nextState.videoPosts.map { post ->
                            if (post.author.id == userId || post.userId == userId) {
                                post.copy(author = post.author.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = isF
                                ))
                            } else post
                        },
                        stories = nextState.stories.map { story ->
                            if (story.author.id == userId) {
                                story.copy(author = story.author.copy(
                                    followersCount = followersCount,
                                    followingCount = followingCount,
                                    isFollowing = isF
                                ))
                            } else story
                        }
                    )
                }
                if (meData != null) {
                    val connectedIds = (meData.following + meData.followers).toSet()
                    nextState = nextState.copy(
                        currentUser = nextState.currentUser.copy(
                            followersCount = meData.followers.size,
                            followingCount = meData.following.size
                        ),
                        discoverProfiles = nextState.discoverProfiles.filter { it.id !in connectedIds && !it.isFollowing },
                        userProfileFollowerIds = nextState.userProfileFollowerIds + (currentUid to meData.followers),
                        selectedUserProfile = if (nextState.selectedUserProfile?.id == currentUid) {
                            nextState.selectedUserProfile?.copy(
                                followersCount = meData.followers.size,
                                followingCount = meData.following.size
                            )
                        } else nextState.selectedUserProfile
                    )
                }
                nextState
            }
        }
    }

    fun addComment(postId: Long, commentText: String) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        if (commentText.isBlank()) return
        val post = _uiState.value.selectedPostForComments?.takeIf { it.id == postId }
            ?: _uiState.value.posts.find { it.id == postId }
            ?: _uiState.value.videoPosts.find { it.id == postId }
            ?: _uiState.value.userProfilePosts.values.asSequence().flatten().find { it.id == postId }
            ?: _uiState.value.events.find { it.id == postId }?.toPost()
            ?: _uiState.value.products.find { it.id == postId }?.toPost()
            ?: _uiState.value.songs.find {
                val sid = it.id.toLongOrNull() ?: kotlin.math.abs(it.id.hashCode().toLong()).let { h -> if (h == 0L) 1L else h }
                sid == postId
            }?.let { resolveSongPost(it) }

        val tempId = -System.currentTimeMillis()
        val author = _uiState.value.currentUser
        val newComment = Comment(
            id = tempId,
            author = author,
            text = commentText.trim(),
            timestamp = "Just now"
        )
        _uiState.update { state ->
            fun matchesCommentTarget(p: Post): Boolean = if (post != null) isMatchingPostTarget(p, post) else p.id == postId
            val updatedPosts = state.posts.map { p ->
                if (matchesCommentTarget(p)) {
                    val filtered = p.comments.filterNot { it.id == tempId || (it.id < 0 && it.text.trim() == newComment.text.trim() && it.author.id == author.id) }
                    p.copy(
                        comments = listOf(newComment) + filtered,
                        commentsCount = p.commentsCount + 1
                    )
                } else p
            }
            val updatedVideoPosts = state.videoPosts.map { p ->
                if (matchesCommentTarget(p)) {
                    val filtered = p.comments.filterNot { it.id == tempId || (it.id < 0 && it.text.trim() == newComment.text.trim() && it.author.id == author.id) }
                    p.copy(
                        comments = listOf(newComment) + filtered,
                        commentsCount = p.commentsCount + 1
                    )
                } else p
            }
            val updatedProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                list.map { p ->
                    if (matchesCommentTarget(p)) {
                        val filtered = p.comments.filterNot { it.id == tempId || (it.id < 0 && it.text.trim() == newComment.text.trim() && it.author.id == author.id) }
                        p.copy(
                            comments = listOf(newComment) + filtered,
                            commentsCount = p.commentsCount + 1
                        )
                    } else p
                }
            }
            val updatedEvents = state.events.map { ev ->
                if (ev.id == postId) {
                    ev.copy(commentsCount = ev.commentsCount + 1)
                } else ev
            }
            val isProd = post?.product != null || post?.postType == "product" || post?.postType == "marketplace"
            val pid = post?.product?.id ?: postId
            val updatedProducts = if (isProd) {
                state.products.map { prod ->
                    if (prod.id == pid) prod.copy(commentsCount = prod.commentsCount + 1) else prod
                }
            } else state.products
            val updatedSel = if (state.selectedPostForComments?.id == postId) {
                val existing = state.selectedPostForComments?.comments ?: emptyList()
                val filtered = existing.filterNot { it.id == tempId || (it.id < 0 && it.text.trim() == newComment.text.trim() && it.author.id == author.id) }
                state.selectedPostForComments?.copy(
                    comments = listOf(newComment) + filtered,
                    commentsCount = (state.selectedPostForComments?.commentsCount ?: 0) + 1
                )
            } else state.selectedPostForComments
            state.copy(
                posts = updatedPosts,
                videoPosts = updatedVideoPosts,
                userProfilePosts = updatedProfilePosts,
                events = updatedEvents,
                products = updatedProducts,
                selectedPostForComments = updatedSel
            )
        }

        val targetPost = post ?: Post(id = postId, author = _uiState.value.currentUser, content = "", timestamp = "")
        val resolvedCommentMentionIds = SocialEntityParser.resolveMentionedUserIds(
            text = commentText.trim(),
            knownUsers = getAllKnownUsers(),
            excludeUserId = author.id
        )
        viewModelScope.launch {
            val result = FeedInteractionApiService.addComment(
                post = targetPost,
                userId = _uiState.value.currentUser.id,
                text = commentText.trim(),
                mentionedUserIds = resolvedCommentMentionIds
            )
            val liveComment = result?.comment
            val serverCommentsCount = result?.commentsCount
            if (resolvedCommentMentionIds.isNotEmpty()) {
                NotificationsApiService.sendMentionNotifications(
                    actorId = author.id,
                    mentionedUserIds = resolvedCommentMentionIds,
                    entityType = "comment",
                    entityId = targetPost.id,
                    commentId = liveComment?.id,
                    groupId = targetPost.groupId,
                    previewText = commentText.trim()
                )
            }
            refreshActiveHashtagIfNeeded()

            if (liveComment != null) {
                val fullLiveComment = liveComment.copy(
                    author = liveComment.author.copy(
                        name = liveComment.author.name.ifBlank { author.name },
                        profileImageUrl = liveComment.author.profileImageUrl.ifBlank { author.profileImageUrl },
                        isVerified = liveComment.author.isVerified || author.isVerified
                    )
                )

                _uiState.update { state ->
                    val updatedPosts = state.posts.map { p ->
                        if (p.id == postId) {
                            val finalCount = serverCommentsCount ?: p.commentsCount
                            val reconciled = p.comments.map { c ->
                                if (c.id == tempId || (c.id < 0 && c.text.trim() == newComment.text.trim() && c.author.id == author.id)) {
                                    fullLiveComment
                                } else c
                            }.distinctBy { it.id }
                            p.copy(
                                comments = if (reconciled.any { it.id == fullLiveComment.id }) reconciled else listOf(fullLiveComment) + reconciled,
                                commentsCount = finalCount
                            )
                        } else p
                    }
                    val updatedVideoPosts = state.videoPosts.map { p ->
                        if (p.id == postId) {
                            val finalCount = serverCommentsCount ?: p.commentsCount
                            val reconciled = p.comments.map { c ->
                                if (c.id == tempId || (c.id < 0 && c.text.trim() == newComment.text.trim() && c.author.id == author.id)) {
                                    fullLiveComment
                                } else c
                            }.distinctBy { it.id }
                            p.copy(
                                comments = if (reconciled.any { it.id == fullLiveComment.id }) reconciled else listOf(fullLiveComment) + reconciled,
                                commentsCount = finalCount
                            )
                        } else p
                    }
                    val updatedSel = if (state.selectedPostForComments?.id == postId) {
                        val finalCount = serverCommentsCount ?: (state.selectedPostForComments?.commentsCount ?: 1)
                        val existing = state.selectedPostForComments?.comments ?: emptyList()
                        val reconciled = existing.map { c ->
                            if (c.id == tempId || (c.id < 0 && c.text.trim() == newComment.text.trim() && c.author.id == author.id)) {
                                fullLiveComment
                            } else c
                        }.distinctBy { it.id }
                        state.selectedPostForComments?.copy(
                            comments = if (reconciled.any { it.id == fullLiveComment.id }) reconciled else listOf(fullLiveComment) + reconciled,
                            commentsCount = finalCount
                        )
                    } else state.selectedPostForComments

                    state.copy(
                        posts = updatedPosts,
                        videoPosts = updatedVideoPosts,
                        selectedPostForComments = updatedSel
                    )
                }
            }

            // fetchCommentsSilently() to reconcile from database
            try {
                val freshComments = FeedInteractionApiService.fetchComments(targetPost, _uiState.value.currentUser.id)
                if (freshComments.isNotEmpty()) {
                    _uiState.update { state ->
                        val updatedPosts = state.posts.map { p ->
                            if (p.id == postId) {
                                p.copy(comments = freshComments)
                            } else p
                        }
                        val updatedVideoPosts = state.videoPosts.map { p ->
                            if (p.id == postId) {
                                p.copy(comments = freshComments)
                            } else p
                        }
                        val updatedSel = if (state.selectedPostForComments?.id == postId) {
                            state.selectedPostForComments?.copy(comments = freshComments)
                        } else state.selectedPostForComments

                        state.copy(
                            posts = updatedPosts,
                            videoPosts = updatedVideoPosts,
                            selectedPostForComments = updatedSel
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun syncReplyFromSheet(postId: Long, parentCommentId: Long, confirmedReply: Comment) {
        fun attachReply(comments: List<Comment>): List<Comment> {
            return comments.map { c ->
                if (c.id == parentCommentId) {
                    val mergedReplies = (c.replies.filter { it.id != confirmedReply.id } + confirmedReply)
                        .distinctBy { it.id }
                        .sortedBy { it.id }
                    c.copy(replies = mergedReplies)
                } else c
            }
        }
        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { p ->
                    if (p.id == postId) p.copy(comments = attachReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                videoPosts = state.videoPosts.map { p ->
                    if (p.id == postId) p.copy(comments = attachReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                hashtagPosts = state.hashtagPosts.map { p ->
                    if (p.id == postId) p.copy(comments = attachReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p ->
                        if (p.id == postId) p.copy(comments = attachReply(p.comments), commentsCount = p.commentsCount + 1) else p
                    }
                },
                groupPosts = state.groupPosts.map { gp ->
                    if (gp.id == postId) gp.copy(comments = attachReply(gp.comments), commentsCount = gp.commentsCount + 1) else gp
                },
                selectedPostForComments = state.selectedPostForComments?.let { sel ->
                    if (sel.id == postId) sel.copy(comments = attachReply(sel.comments), commentsCount = sel.commentsCount + 1) else sel
                }
            )
        }
        refreshActiveHashtagIfNeeded()
    }

    fun addReply(postId: Long, parentCommentId: Long, replyText: String, replyToAuthorName: String? = null) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        if (replyText.isBlank()) return

        val tempId = -System.currentTimeMillis()
        val author = _uiState.value.currentUser
        val newReply = Comment(
            id = tempId,
            author = author,
            text = replyText.trim(),
            timestamp = "Just now",
            parentCommentId = parentCommentId,
            replyToAuthorName = replyToAuthorName
        )

        fun insertReply(comments: List<Comment>): List<Comment> {
            return comments.map { c ->
                if (c.id == parentCommentId) {
                    c.copy(replies = c.replies.filter { it.id != tempId } + newReply)
                } else c
            }
        }

        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { p ->
                    if (p.id == postId) p.copy(comments = insertReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                videoPosts = state.videoPosts.map { p ->
                    if (p.id == postId) p.copy(comments = insertReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                hashtagPosts = state.hashtagPosts.map { p ->
                    if (p.id == postId) p.copy(comments = insertReply(p.comments), commentsCount = p.commentsCount + 1) else p
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p ->
                        if (p.id == postId) p.copy(comments = insertReply(p.comments), commentsCount = p.commentsCount + 1) else p
                    }
                },
                groupPosts = state.groupPosts.map { gp ->
                    if (gp.id == postId) gp.copy(comments = insertReply(gp.comments), commentsCount = gp.commentsCount + 1) else gp
                },
                selectedPostForComments = state.selectedPostForComments?.let { sel ->
                    if (sel.id == postId) sel.copy(comments = insertReply(sel.comments), commentsCount = sel.commentsCount + 1) else sel
                }
            )
        }

        val targetPost = _uiState.value.selectedPostForComments?.takeIf { it.id == postId }
            ?: _uiState.value.posts.find { it.id == postId }
            ?: _uiState.value.videoPosts.find { it.id == postId }
            ?: _uiState.value.hashtagPosts.find { it.id == postId }
            ?: _uiState.value.userProfilePosts.values.flatten().find { it.id == postId }
            ?: Post(id = postId, author = author, content = "", timestamp = "")
        val resolvedReplyMentionIds = SocialEntityParser.resolveMentionedUserIds(
            text = replyText.trim(),
            knownUsers = getAllKnownUsers(),
            excludeUserId = author.id
        )
        viewModelScope.launch {
            val result = FeedInteractionApiService.addComment(
                post = targetPost,
                userId = author.id,
                text = replyText.trim(),
                parentCommentId = parentCommentId,
                mentionedUserIds = resolvedReplyMentionIds
            )
            if (result?.comment != null) {
                val confirmed = result.comment.copy(
                    parentCommentId = parentCommentId,
                    replyToAuthorName = result.comment.replyToAuthorName ?: replyToAuthorName
                )
                fun replaceTemp(comments: List<Comment>): List<Comment> {
                    return comments.map { c ->
                        if (c.id == parentCommentId) {
                            val updated = c.replies.map { r -> if (r.id == tempId) confirmed else r }.distinctBy { it.id }
                            c.copy(replies = updated)
                        } else c
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        posts = state.posts.map { p -> if (p.id == postId) p.copy(comments = replaceTemp(p.comments)) else p },
                        videoPosts = state.videoPosts.map { p -> if (p.id == postId) p.copy(comments = replaceTemp(p.comments)) else p },
                        hashtagPosts = state.hashtagPosts.map { p -> if (p.id == postId) p.copy(comments = replaceTemp(p.comments)) else p },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p -> if (p.id == postId) p.copy(comments = replaceTemp(p.comments)) else p }
                        },
                        groupPosts = state.groupPosts.map { gp -> if (gp.id == postId) gp.copy(comments = replaceTemp(gp.comments)) else gp },
                        selectedPostForComments = state.selectedPostForComments?.let { sel ->
                            if (sel.id == postId) sel.copy(comments = replaceTemp(sel.comments)) else sel
                        }
                    )
                }
            }
            if (resolvedReplyMentionIds.isNotEmpty()) {
                NotificationsApiService.sendMentionNotifications(
                    actorId = author.id,
                    mentionedUserIds = resolvedReplyMentionIds,
                    entityType = "reply",
                    entityId = targetPost.id,
                    commentId = result?.comment?.id ?: parentCommentId,
                    groupId = targetPost.groupId,
                    previewText = replyText.trim()
                )
            }
            refreshActiveHashtagIfNeeded()
        }
    }

    fun deleteComment(postId: Long, commentId: Long) {
        val post = _uiState.value.posts.find { it.id == postId }
            ?: _uiState.value.videoPosts.find { it.id == postId }
            ?: _uiState.value.selectedPostForComments
        _uiState.update { state ->
            val updatedPosts = state.posts.map { p ->
                if (p.id == postId) {
                    val remaining = p.comments.filter { it.id != commentId }
                    p.copy(
                        comments = remaining,
                        commentsCount = (p.commentsCount - 1).coerceAtLeast(0)
                    )
                } else p
            }
            val updatedVideoPosts = state.videoPosts.map { p ->
                if (p.id == postId) {
                    val remaining = p.comments.filter { it.id != commentId }
                    p.copy(
                        comments = remaining,
                        commentsCount = (p.commentsCount - 1).coerceAtLeast(0)
                    )
                } else p
            }
            val updatedGroupPosts = state.groupPosts.map { gp ->
                if (gp.id == postId) {
                    val remaining = gp.comments.filter { it.id != commentId }
                    gp.copy(
                        comments = remaining,
                        commentsCount = (gp.commentsCount - 1).coerceAtLeast(0)
                    )
                } else gp
            }
            state.copy(
                posts = updatedPosts,
                videoPosts = updatedVideoPosts,
                groupPosts = updatedGroupPosts,
                selectedPostForComments = updatedPosts.find { it.id == postId } ?: updatedVideoPosts.find { it.id == postId }
            )
        }
        val targetPost = post ?: Post(id = postId, author = _uiState.value.currentUser, content = "", timestamp = "")
        viewModelScope.launch {
            FeedInteractionApiService.deleteComment(
                itemType = targetPost.postType,
                commentId = commentId,
                userId = _uiState.value.currentUser.id,
                parentId = targetPost.id
            )
        }
    }

    fun hideComment(postId: Long, commentId: Long, isHidden: Boolean) {
        val post = _uiState.value.posts.find { it.id == postId }
            ?: _uiState.value.videoPosts.find { it.id == postId }
            ?: _uiState.value.selectedPostForComments
        _uiState.update { state ->
            fun updateCommentList(comments: List<Comment>): List<Comment> {
                return comments.map { c ->
                    if (c.id == commentId) c.copy(isHidden = isHidden) else c
                }
            }
            val updatedPosts = state.posts.map { p ->
                if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentList(p.comments)) else p
            }
            val updatedVideoPosts = state.videoPosts.map { p ->
                if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentList(p.comments)) else p
            }
            val updatedGroupPosts = state.groupPosts.map { gp ->
                if (postId <= 0L || gp.id == postId) gp.copy(comments = updateCommentList(gp.comments)) else gp
            }
            state.copy(
                posts = updatedPosts,
                videoPosts = updatedVideoPosts,
                groupPosts = updatedGroupPosts,
                selectedPostForComments = state.selectedPostForComments?.let {
                    if (postId <= 0L || it.id == postId) it.copy(comments = updateCommentList(it.comments)) else it
                }
            )
        }
        val targetPost = post ?: Post(id = postId, author = _uiState.value.currentUser, content = "", timestamp = "")
        viewModelScope.launch {
            FeedInteractionApiService.hideComment(
                itemType = targetPost.postType,
                commentId = commentId,
                userId = _uiState.value.currentUser.id,
                parentId = targetPost.id,
                action = if (isHidden) "hide" else "unhide"
            )
        }
    }

    private fun updateCommentTree(
        comments: List<Comment>,
        commentId: Long,
        transform: (Comment) -> Comment
    ): List<Comment> {
        return comments.map { c ->
            when {
                c.id == commentId -> transform(c)
                c.replies.isNotEmpty() -> c.copy(replies = updateCommentTree(c.replies, commentId, transform))
                else -> c
            }
        }
    }

    fun syncCommentLikeFromSheet(
        postId: Long,
        commentId: Long,
        isLiked: Boolean,
        likesCount: Int,
        reactionType: String?
    ) {
        val apply: (Comment) -> Comment = { c ->
            c.copy(isLiked = isLiked, likesCount = likesCount, myReaction = reactionType)
        }
        CommentsCache.updateCachedComment(commentId, apply)
        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, apply)) else p
                },
                videoPosts = state.videoPosts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, apply)) else p
                },
                hashtagPosts = state.hashtagPosts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, apply)) else p
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p ->
                        if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, apply)) else p
                    }
                },
                groupPosts = state.groupPosts.map { gp ->
                    if (postId <= 0L || gp.id == postId) gp.copy(comments = updateCommentTree(gp.comments, commentId, apply)) else gp
                },
                selectedPostForComments = state.selectedPostForComments?.let {
                    if (postId <= 0L || it.id == postId) it.copy(comments = updateCommentTree(it.comments, commentId, apply)) else it
                }
            )
        }
    }

    fun likeComment(commentId: Long) {
        likeComment(0L, commentId)
    }

    fun likeComment(postId: Long, commentId: Long) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || _uiState.value.currentUser.id <= 0L) {
            openAuth("login")
            return
        }
        if (commentId <= 0L) return

        val toggle: (Comment) -> Comment = { c ->
            val newLiked = !c.isLiked
            val newCount = if (newLiked) c.likesCount + 1 else (c.likesCount - 1).coerceAtLeast(0)
            c.copy(
                isLiked = newLiked,
                myReaction = if (newLiked) (c.myReaction ?: "like") else null,
                likesCount = newCount
            )
        }
        CommentsCache.updateCachedComment(commentId, toggle)
        val post = _uiState.value.selectedPostForComments?.takeIf { postId <= 0L || it.id == postId }
            ?: _uiState.value.posts.find { it.id == postId }
            ?: _uiState.value.videoPosts.find { it.id == postId }
            ?: _uiState.value.hashtagPosts.find { it.id == postId }
            ?: _uiState.value.userProfilePosts.values.flatten().find { it.id == postId }

        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, toggle)) else p
                },
                videoPosts = state.videoPosts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, toggle)) else p
                },
                hashtagPosts = state.hashtagPosts.map { p ->
                    if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, toggle)) else p
                },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p ->
                        if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, toggle)) else p
                    }
                },
                groupPosts = state.groupPosts.map { gp ->
                    if (postId <= 0L || gp.id == postId) gp.copy(comments = updateCommentTree(gp.comments, commentId, toggle)) else gp
                },
                selectedPostForComments = state.selectedPostForComments?.let {
                    if (postId <= 0L || it.id == postId) it.copy(comments = updateCommentTree(it.comments, commentId, toggle)) else it
                }
            )
        }
        val targetPost = post ?: Post(id = postId, author = _uiState.value.currentUser, content = "", timestamp = "")
        val itemType = CommentsCache.resolveItemType(targetPost)
        val userId = _uiState.value.currentUser.id
        viewModelScope.launch {
            val res = FeedInteractionApiService.likeCommentDetailed(
                itemType = itemType,
                commentId = commentId,
                userId = userId
            )
            if (res.success && (res.isLiked != null || res.likesCount != null)) {
                val reconcile: (Comment) -> Comment = { c ->
                    val finalLiked = res.isLiked ?: c.isLiked
                    val finalCount = res.likesCount ?: c.likesCount
                    c.copy(
                        isLiked = finalLiked,
                        myReaction = if (finalLiked) (c.myReaction ?: "like") else null,
                        likesCount = finalCount
                    )
                }
                CommentsCache.updateCachedComment(commentId, reconcile)
                _uiState.update { state ->
                    state.copy(
                        posts = state.posts.map { p ->
                            if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, reconcile)) else p
                        },
                        videoPosts = state.videoPosts.map { p ->
                            if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, reconcile)) else p
                        },
                        hashtagPosts = state.hashtagPosts.map { p ->
                            if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, reconcile)) else p
                        },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p ->
                                if (postId <= 0L || p.id == postId) p.copy(comments = updateCommentTree(p.comments, commentId, reconcile)) else p
                            }
                        },
                        groupPosts = state.groupPosts.map { gp ->
                            if (postId <= 0L || gp.id == postId) gp.copy(comments = updateCommentTree(gp.comments, commentId, reconcile)) else gp
                        },
                        selectedPostForComments = state.selectedPostForComments?.let {
                            if (postId <= 0L || it.id == postId) it.copy(comments = updateCommentTree(it.comments, commentId, reconcile)) else it
                        }
                    )
                }
            }
        }
    }

    fun editComment(commentId: Long, newText: String) {
        viewModelScope.launch {
            VideosApiService.editComment(commentId, _uiState.value.currentUser.id, newText)
        }
    }

    fun createPost(
        context: Context? = null,
        content: String,
        mediaUrl: String? = null,
        feeling: String? = null,
        mediaUrls: List<String> = emptyList(),
        location: String? = null,
        backgroundStyle: String? = null,
        taggedUsers: List<Long> = emptyList(),
        explicitMediaType: String? = null,
        linkPreview: LinkPreview? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val trimmed = content.trim()
        val allMedia = if (mediaUrls.isNotEmpty()) mediaUrls else if (!mediaUrl.isNullOrBlank()) listOf(mediaUrl) else emptyList()
        if (trimmed.isBlank() && allMedia.isEmpty() && backgroundStyle.isNullOrBlank() && feeling.isNullOrBlank()) return

        val currentUser = _uiState.value.currentUser

        var hasVideos = false
        var hasPhotos = false
        if (explicitMediaType == "video") {
            hasVideos = true
        } else if (explicitMediaType == "image") {
            hasPhotos = allMedia.isNotEmpty()
        } else {
            for (m in allMedia) {
                if (isVideoMediaUri(context, m)) {
                    hasVideos = true
                } else {
                    hasPhotos = true
                }
            }
            if (hasVideos) hasPhotos = false
        }

        // Preview for the progress banner
        val previewUrl = allMedia.firstOrNull()

        // 1. Initial State: 15% - "Uploading your post…"
        _uiState.update { state ->
            state.copy(
                showCreatePostDialog = false,
                postUploadState = PostUploadState(
                    isUploading = true,
                    progress = 15f,
                    title = "Uploading your post…",
                    secondaryStatus = if (hasPhotos) {
                        "Please wait while your photos are being uploaded."
                    } else if (hasVideos) {
                        "Uploading and processing video..."
                    } else {
                        "Publishing post to your timeline..."
                    },
                    previewUrl = previewUrl,
                    isSuccess = false
                )
            )
        }

        val appContext = context?.applicationContext ?: getApplication<Application>().applicationContext

        uploadScope.launch {
            if (hasVideos) {
                VideoUploadKeepAliveService.startOrUpdate(appContext, "Preparing video upload...", 15)
            }
            var lastNotifPct = 15
            var lastNotifStatus = ""
            try {
                var finalMediaUrl: String? = null
                var finalMediaType: String? = null
                val finalMediaUrls = mutableListOf<String>()
                val finalMediaTypes = mutableListOf<String>()
                val finalMediaMeta = mutableListOf<MediaMetaItem>()
                var primaryVideoUrl: String? = null
                var primaryThumbUrl: String? = null

                if (hasPhotos && !hasVideos && allMedia.isNotEmpty()) {
                    // ==========================================
                    // BRANCH 1: IMAGE(S) — Compression -> R2
                    // ==========================================
                    _uiState.update { state ->
                        state.copy(
                            postUploadState = state.postUploadState?.copy(
                                progress = 30f,
                                secondaryStatus = "Preparing and optimizing photos..."
                            )
                        )
                    }

                    var completedFiles = 0
                    for ((idx, item) in allMedia.withIndex()) {
                        if (item.startsWith("content://") || item.startsWith("file://")) {
                            val uri = Uri.parse(item)
                            val bundleResult = MediaUploadHelper.buildImageBundleAndUpload(appContext, uri)
                            if (bundleResult != null) {
                                val feed = bundleResult.feedUrl
                                val thumb = bundleResult.thumbUrl
                                val full = bundleResult.originalUrl
                                finalMediaUrls.add(feed)
                                finalMediaTypes.add("image")
                                finalMediaMeta.add(
                                    MediaMetaItem(
                                        thumb = thumb,
                                        feed = feed,
                                        full = full,
                                        original = null,
                                        thumbnailUrl = null,
                                        resolution720 = null,
                                        resolution1080 = null,
                                        type = "image",
                                        width = bundleResult.width,
                                        height = bundleResult.height
                                    )
                                )
                            } else {
                                finalMediaUrls.add(item)
                                finalMediaTypes.add("image")
                                finalMediaMeta.add(
                                    MediaMetaItem(
                                        thumb = item,
                                        feed = item,
                                        full = item,
                                        original = null,
                                        thumbnailUrl = null,
                                        resolution720 = null,
                                        resolution1080 = null,
                                        type = "image"
                                    )
                                )
                            }
                        } else {
                            finalMediaUrls.add(item)
                            finalMediaTypes.add("image")
                            finalMediaMeta.add(
                                MediaMetaItem(
                                    thumb = item,
                                    feed = item,
                                    full = item,
                                    original = null,
                                    thumbnailUrl = null,
                                    resolution720 = null,
                                    resolution1080 = null,
                                    type = "image"
                                )
                            )
                        }

                        completedFiles++
                        val pct = minOf(85f, 30f + ((completedFiles.toFloat() / allMedia.size) * 55f))
                        _uiState.update { state ->
                            state.copy(
                                postUploadState = state.postUploadState?.copy(
                                    progress = pct,
                                    secondaryStatus = if (allMedia.size > 1) {
                                        "Uploaded photo $completedFiles of ${allMedia.size}..."
                                    } else {
                                        "Please wait while your photos are being uploaded."
                                    }
                                )
                            )
                        }
                    }

                    finalMediaUrl = finalMediaUrls.firstOrNull()
                    finalMediaType = "image"

                } else if (hasVideos && allMedia.isNotEmpty()) {
                    // ==========================================
                    // BRANCH 2: VIDEO(S) — R2 (no /api/reels call)
                    // ==========================================
                    _uiState.update { state ->
                        state.copy(
                            postUploadState = state.postUploadState?.copy(
                                progress = 40f,
                                secondaryStatus = "Uploading and processing video..."
                            )
                        )
                    }

                    val videoItem = allMedia.find {
                        val mime = try { appContext.contentResolver.getType(Uri.parse(it)) ?: "" } catch (_: Exception) { "" }
                        mime.startsWith("video") || PostsApiService.isValidVideoUrl(it)
                    } ?: allMedia.first()

                    if (videoItem.startsWith("content://") || videoItem.startsWith("file://")) {
                        val uri = Uri.parse(videoItem)
                        val videoResult = MediaUploadHelper.processAndUploadVideo(
                            context = appContext,
                            uri = uri
                        ) { statusMsg, progressPct ->
                            val mappedPct = 40f + (progressPct * 0.45f) // 40% to 85%
                            val overallInt = mappedPct.toInt().coerceIn(0, 99)
                            if (kotlin.math.abs(overallInt - lastNotifPct) >= 5 || statusMsg != lastNotifStatus) {
                                lastNotifPct = overallInt
                                lastNotifStatus = statusMsg
                                VideoUploadKeepAliveService.startOrUpdate(appContext, statusMsg, overallInt)
                            }
                            _uiState.update { state ->
                                state.copy(
                                    postUploadState = state.postUploadState?.copy(
                                        progress = mappedPct,
                                        secondaryStatus = statusMsg
                                    )
                                )
                            }
                        }

                        if (videoResult != null) {
                            val origUrl = videoResult.originalUrl
                            val high1080Url = videoResult.url1080
                            val low720Url = videoResult.url720
                            val thumbUrl = videoResult.thumbUrl
                            val primaryPlaybackUrl = low720Url.ifBlank { origUrl }

                            primaryVideoUrl = primaryPlaybackUrl
                            primaryThumbUrl = thumbUrl

                            finalMediaUrl = primaryPlaybackUrl
                            finalMediaType = "video"

                            if (!thumbUrl.isNullOrBlank()) {
                                finalMediaUrls.addAll(listOf(origUrl, high1080Url, low720Url, thumbUrl))
                                finalMediaTypes.addAll(listOf("video", "video", "video", "image"))
                            } else {
                                finalMediaUrls.addAll(listOf(origUrl, high1080Url, low720Url))
                                finalMediaTypes.addAll(listOf("video", "video", "video"))
                            }

                            finalMediaMeta.add(
                                MediaMetaItem(
                                    original = origUrl,
                                    resolution1080 = high1080Url,
                                    resolution720 = low720Url,
                                    thumbnailUrl = thumbUrl,
                                    thumb = thumbUrl,
                                    feed = low720Url,
                                    full = high1080Url,
                                    type = "video",
                                    width = videoResult.width,
                                    height = videoResult.height,
                                    duration = videoResult.durationSec
                                )
                            )
                        } else {
                            throw IllegalStateException("Video upload failed or timed out. Please check your connection and try again.")
                        }
                    } else {
                        primaryVideoUrl = videoItem
                        finalMediaUrl = videoItem
                        finalMediaType = "video"
                        finalMediaUrls.add(videoItem)
                        finalMediaTypes.add("video")
                        finalMediaMeta.add(MediaMetaItem(original = videoItem, type = "video"))
                    }
                } else if (allMedia.isNotEmpty()) {
                    // Already uploaded HTTP URLs
                    finalMediaUrls.addAll(allMedia)
                    val isVid = if (explicitMediaType == "video") true else if (explicitMediaType == "image") false else allMedia.any { isVideoMediaUri(context, it) }
                    finalMediaType = if (isVid) "video" else "image"
                    finalMediaUrl = allMedia.firstOrNull()
                    if (isVid) primaryVideoUrl = finalMediaUrl
                    finalMediaTypes.addAll(allMedia.map { if (isVid) "video" else "image" })
                    if (isVid) {
                        finalMediaMeta.add(MediaMetaItem(original = finalMediaUrl, resolution720 = finalMediaUrl, type = "video"))
                    } else {
                        finalMediaMeta.add(
                            MediaMetaItem(
                                thumb = finalMediaUrl,
                                feed = finalMediaUrl,
                                full = finalMediaUrl,
                                original = null,
                                thumbnailUrl = null,
                                resolution720 = null,
                                resolution1080 = null,
                                type = "image"
                            )
                        )
                    }
                }

                // ==========================================
                // 90%: Publishing post to timeline...
                // ==========================================
                if (hasVideos) {
                    VideoUploadKeepAliveService.startOrUpdate(appContext, "Publishing post to your timeline...", 90)
                }
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 90f,
                            secondaryStatus = "Publishing post to your timeline..."
                        )
                    )
                }

                val postType = if (finalMediaType == "video") "video" else if (finalMediaType == "image") "image" else "text"

                val isMediaPost = finalMediaUrls.isNotEmpty() || !finalMediaUrl.isNullOrBlank() || postType == "video" || postType == "image" || allMedia.isNotEmpty()
                val resolvedBackground = if (isMediaPost) null else {
                    if (backgroundStyle.isNullOrBlank() || backgroundStyle.startsWith("style:none") || backgroundStyle.equals("none", ignoreCase = true)) {
                        null
                    } else {
                        backgroundStyle
                    }
                }

                val resolvedPostMentionIds = (taggedUsers + SocialEntityParser.resolveMentionedUserIds(
                    text = trimmed,
                    knownUsers = getAllKnownUsers(),
                    excludeUserId = currentUser.id
                )).distinct().filter { it > 0L && it != currentUser.id }

                val effectiveLinkPreview = if (!isMediaPost && resolvedBackground == null) linkPreview else null

                // SINGLE FINAL INSERT — images AND videos use /api/posts
                val livePost = PostsApiService.createPost(
                    userId = currentUser.id,
                    content = trimmed,
                    mediaUrl = finalMediaUrl,
                    mediaUrls = finalMediaUrls,
                    mediaType = finalMediaType,
                    mediaTypes = finalMediaTypes,
                    videoUrl = primaryVideoUrl,
                    thumbnailUrl = primaryThumbUrl,
                    mediaMeta = finalMediaMeta,
                    feeling = feeling,
                    location = location,
                    background = resolvedBackground,
                    taggedUsers = resolvedPostMentionIds,
                    type = postType,
                    visibility = "public",
                    linkPreview = effectiveLinkPreview
                )

                val newPost = Post(
                    id = livePost?.id ?: System.currentTimeMillis(),
                    author = currentUser,
                    content = trimmed,
                    mediaUrl = finalMediaUrl,
                    mediaUrls = finalMediaUrls,
                    mediaTypes = finalMediaTypes,
                    mediaMeta = finalMediaMeta,
                    timestamp = "Just now",
                    feeling = feeling,
                    location = location,
                    backgroundStyle = resolvedBackground,
                    taggedUsers = resolvedPostMentionIds,
                    postType = postType,
                    videoUrl = primaryVideoUrl,
                    mediaType = finalMediaType,
                    linkPreview = effectiveLinkPreview,
                    likesCount = 0,
                    commentsCount = 0,
                    sharesCount = 0
                )

                val resolvedPost = (livePost?.copy(
                    author = currentUser,
                    feeling = livePost.feeling?.takeIf { it.isNotBlank() } ?: feeling?.takeIf { it.isNotBlank() },
                    location = livePost.location?.takeIf { it.isNotBlank() } ?: location?.takeIf { it.isNotBlank() },
                    taggedUsers = livePost.taggedUsers.ifEmpty { resolvedPostMentionIds },
                    linkPreview = livePost.linkPreview ?: effectiveLinkPreview
                ) ?: newPost)
                if (resolvedPost.linkPreview != null) {
                    LinkPreviewService.cachePreview(resolvedPost.linkPreview)
                }
                FeedDiskCache.recordPostCreated(resolvedPost, currentUser.id)

                _uiState.update { state ->
                    state.copy(
                        posts = listOf(resolvedPost) + state.posts.filter { it.id != resolvedPost.id },
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = true,
                            progress = 100f,
                            title = "Post uploaded successfully!",
                            secondaryStatus = "Your post is now visible on your timeline."
                        )
                    )
                }

                if (resolvedPostMentionIds.isNotEmpty()) {
                    NotificationsApiService.sendMentionNotifications(
                        actorId = currentUser.id,
                        mentionedUserIds = resolvedPostMentionIds,
                        entityType = "post",
                        entityId = resolvedPost.id,
                        previewText = trimmed
                    )
                }
                refreshActiveHashtagIfNeeded()

                // Auto-clear success banner after 2.8s matching web
                delay(2800)
                _uiState.update { it.copy(postUploadState = null) }

            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                t.printStackTrace()
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = false,
                            progress = 0f,
                            title = "Upload failed",
                            secondaryStatus = t.message ?: "Failed to upload files. Please try again.",
                            error = t.message ?: "Upload error"
                        )
                    )
                }
                delay(4000)
                _uiState.update { it.copy(postUploadState = null) }
            } finally {
                if (hasVideos) {
                    withContext(NonCancellable) {
                        VideoUploadKeepAliveService.stop(appContext)
                    }
                }
            }
        }
    }

    private fun isVideoMediaUri(context: Context?, uriString: String): Boolean {
        val u = uriString.trim().lowercase()
        // 1. Explicit image extensions -> always image!
        if (u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png") ||
            u.endsWith(".webp") || u.endsWith(".gif") || u.endsWith(".bmp") ||
            u.endsWith(".heic") || u.endsWith(".heif") ||
            u.contains(".jpg?") || u.contains(".jpeg?") || u.contains(".png?") || u.contains(".webp?")
        ) {
            return false
        }
        // 2. Explicit video extensions -> video!
        if (u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mov") ||
            u.endsWith(".m4v") || u.endsWith(".mkv") || u.endsWith(".3gp") ||
            u.contains(".mp4?") || u.contains(".webm?") || u.contains(".mov?")
        ) {
            return true
        }
        // 3. ContentResolver MIME type
        if (context != null && (u.startsWith("content://") || u.startsWith("file://"))) {
            val mime = try {
                context.contentResolver.getType(Uri.parse(uriString))?.lowercase()
            } catch (_: Exception) { null }

            if (!mime.isNullOrBlank()) {
                if (mime.startsWith("image/")) return false
                if (mime.startsWith("video/")) return true
            }
        }
        // 4. Remote HTTP URL
        if (u.startsWith("http://") || u.startsWith("https://")) {
            if (u.contains("/videos/") || u.contains("/reels/")) return true
        }
        return false
    }

    fun dismissPostUpload() {
        _uiState.update { it.copy(postUploadState = null) }
    }

    fun sharePost(postId: Long, destination: String = "feed", message: String = "") {
        val state = _uiState.value
        val post = state.posts.find { it.id == postId }
            ?: state.videoPosts.find { it.id == postId }
            ?: state.userProfilePosts.values.asSequence().flatten().find { it.id == postId }
            ?: state.events.find { it.id == postId }?.toPost()
            ?: state.products.find { it.id == postId }?.toPost()
            ?: state.songs.find {
                val sid = it.id.toLongOrNull() ?: kotlin.math.abs(it.id.hashCode().toLong()).let { h -> if (h == 0L) 1L else h }
                sid == postId
            }?.let { resolveSongPost(it) }
            ?: state.selectedPostForComments?.takeIf { it.id == postId }
            ?: return
        sharePost(post, destination, message)
    }

    fun sharePost(post: Post, destination: String = "feed", message: String = "") {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }

        val isProd = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isMusic = post.song != null || post.postType == "music" || post.postType == "song"
        val isEvent = post.event != null ||
            post.postType == "event" ||
            post.postType == "event_share" ||
            post.sharedPost?.event != null ||
            post.sharedPost?.postType == "event"
        val pid = post.product?.id ?: post.id
        val sid = post.song?.id ?: post.id.toString()
        val eid = post.event?.id ?: post.sharedPost?.event?.id ?: post.id

        _uiState.update { state ->
            val updatedPosts = state.posts.map { p ->
                if (isMatchingPostTarget(p, post)) p.copy(sharesCount = p.sharesCount + 1) else p
            }
            val updatedHashtagPosts = state.hashtagPosts.map { p ->
                if (isMatchingPostTarget(p, post)) p.copy(sharesCount = p.sharesCount + 1) else p
            }
            val updatedVideoPosts = state.videoPosts.map { p ->
                if (isMatchingPostTarget(p, post)) p.copy(sharesCount = p.sharesCount + 1) else p
            }
            val updatedProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                list.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = p.sharesCount + 1) else p }
            }
            val updatedEvents = if (isEvent) {
                state.events.map { ev -> if (ev.id == eid) ev.copy(sharesCount = ev.sharesCount + 1) else ev }
            } else state.events
            val updatedProducts = if (isProd) {
                state.products.map { prod -> if (prod.id == pid) prod.copy(sharesCount = prod.sharesCount + 1) else prod }
            } else state.products
            val updatedSongs = if (isMusic) {
                state.songs.map { s -> if (s.id == sid) s.copy(stats = s.stats.copy(shares = s.stats.shares + 1)) else s }
            } else state.songs
            val updatedSel = state.selectedPostForComments?.let { sel ->
                if (isMatchingPostTarget(sel, post)) sel.copy(sharesCount = sel.sharesCount + 1) else sel
            }
            state.copy(
                posts = updatedPosts,
                hashtagPosts = updatedHashtagPosts,
                videoPosts = updatedVideoPosts,
                userProfilePosts = updatedProfilePosts,
                events = updatedEvents,
                products = updatedProducts,
                songs = updatedSongs,
                selectedPostForComments = updatedSel
            )
        }
        if (isEvent) {
            FeedDiskCache.markAllEventsDirty()
        }
        if (isProd) {
            FeedDiskCache.markAllProductsDirty()
        }

        viewModelScope.launch {
            val liveShare = FeedInteractionApiService.shareItem(
                post = post,
                userId = _uiState.value.currentUser.id,
                destination = destination,
                message = message
            )
            if (!liveShare.success) {
                // Revert optimistic increment when server reports failure
                _uiState.update { state ->
                    val revertedCount = post.sharesCount
                    state.copy(
                        posts = state.posts.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = revertedCount) else p },
                        hashtagPosts = state.hashtagPosts.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = revertedCount) else p },
                        videoPosts = state.videoPosts.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = revertedCount) else p },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = revertedCount) else p }
                        },
                        events = if (isEvent) state.events.map { ev -> if (ev.id == eid) ev.copy(sharesCount = revertedCount) else ev } else state.events,
                        products = if (isProd) state.products.map { prod -> if (prod.id == pid) prod.copy(sharesCount = revertedCount) else prod } else state.products,
                        songs = if (isMusic) state.songs.map { s -> if (s.id == sid) s.copy(stats = s.stats.copy(shares = revertedCount.toLong())) else s } else state.songs,
                        selectedPostForComments = state.selectedPostForComments?.let { sel ->
                            if (isMatchingPostTarget(sel, post)) sel.copy(sharesCount = revertedCount) else sel
                        }
                    )
                }
                Toast.makeText(
                    getApplication(),
                    liveShare.error ?: "Unable to share right now. Please try again.",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }

            _uiState.update { state ->
                val finalSharesCount = liveShare.sharesCount
                val updatedPosts = state.posts.map { p ->
                    if (isMatchingPostTarget(p, post)) p.copy(sharesCount = finalSharesCount) else p
                }
                val updatedHashtagPosts = state.hashtagPosts.map { p ->
                    if (isMatchingPostTarget(p, post)) p.copy(sharesCount = finalSharesCount) else p
                }
                val updatedVideoPosts = state.videoPosts.map { p ->
                    if (isMatchingPostTarget(p, post)) p.copy(sharesCount = finalSharesCount) else p
                }
                val updatedProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p -> if (isMatchingPostTarget(p, post)) p.copy(sharesCount = finalSharesCount) else p }
                }
                val updatedEvents = if (isEvent) {
                    state.events.map { ev -> if (ev.id == eid) ev.copy(sharesCount = finalSharesCount) else ev }
                } else state.events
                val updatedProducts = if (isProd) {
                    state.products.map { prod -> if (prod.id == pid) prod.copy(sharesCount = finalSharesCount) else prod }
                } else state.products
                val updatedSongs = if (isMusic) {
                    state.songs.map { s -> if (s.id == sid) s.copy(stats = s.stats.copy(shares = finalSharesCount.toLong())) else s }
                } else state.songs
                val updatedSel = state.selectedPostForComments?.let { sel ->
                    if (isMatchingPostTarget(sel, post)) sel.copy(sharesCount = finalSharesCount) else sel
                }
                val withSharedPost = if (liveShare.newPost != null && destination == "feed") {
                    val shared = enrichPostsWithAuthors(listOf(liveShare.newPost), state.users).firstOrNull() ?: liveShare.newPost
                    listOf(shared) + updatedPosts.filter { it.id != shared.id }
                } else updatedPosts
                state.copy(
                    posts = withSharedPost,
                    hashtagPosts = updatedHashtagPosts,
                    videoPosts = updatedVideoPosts,
                    userProfilePosts = updatedProfilePosts,
                    events = updatedEvents,
                    products = updatedProducts,
                    songs = updatedSongs,
                    selectedPostForComments = updatedSel
                )
            }
            if (isEvent && destination == "feed") {
                Toast.makeText(getApplication(), "Event shared to feed", Toast.LENGTH_SHORT).show()
                FeedDiskCache.markAllFeedsDirty()
                refreshFeed(forceRefresh = true)
            }
        }
    }

    private fun resolvePostById(postId: Long): Post? {
        val s = _uiState.value
        return s.posts.find { it.id == postId }
            ?: s.hashtagPosts.find { it.id == postId }
            ?: s.userProfilePosts.values.asSequence().flatten().find { it.id == postId }
            ?: s.videoPosts.find { it.id == postId }
            ?: s.selectedPostForComments?.takeIf { it.id == postId }
            ?: s.events.find { it.id == postId }?.toPost()
            ?: s.products.find { it.id == postId }?.toPost()
    }

    /**
     * Local-only removal after a verified backend DELETE (avoids double network calls).
     */
    fun removeDeletedPostLocally(postId: Long, item: Post? = null) {
        val post = item ?: resolvePostById(postId)
        val pid = post?.product?.id ?: postId
        val eid = post?.event?.id ?: postId
        val sid = post?.story?.id ?: postId
        val isProduct = post?.product != null || post?.postType == "product"
        val isEvent = post?.event != null || post?.postType == "event"
        val isStory = post?.story != null || post?.postType == "story"
        val isGroupPost = post?.postType == "group_post"
        val songId = post?.song?.id

        SmartNavigationCache.invalidatePost(postId)
        FeedDiskCache.recordPostDeleted(postId)
        if (isProduct) SmartNavigationCache.invalidateProduct(pid)

        _uiState.update { state ->
            state.copy(
                posts = state.posts.filterNot { it.id == postId || (isProduct && it.product?.id == pid) || (isEvent && it.event?.id == eid) || (isStory && it.story?.id == sid) },
                hashtagPosts = state.hashtagPosts.filterNot { it.id == postId || (isProduct && it.product?.id == pid) || (isEvent && it.event?.id == eid) },
                hashtagDiscussions = state.hashtagDiscussions.filterNot { it.parentPost.id == postId },
                videoPosts = state.videoPosts.filterNot { it.id == postId },
                groupPosts = if (isGroupPost) state.groupPosts.filterNot { it.id == postId } else state.groupPosts,
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.filterNot { it.id == postId || (isProduct && it.product?.id == pid) || (isEvent && it.event?.id == eid) }
                },
                products = if (isProduct) state.products.filterNot { it.id == pid } else state.products,
                events = if (isEvent) state.events.filterNot { it.id == eid } else state.events,
                stories = if (isStory) state.stories.filterNot { it.id == sid } else state.stories,
                selectedStory = if (isStory && state.selectedStory?.id == sid) null else state.selectedStory,
                songs = if (!songId.isNullOrBlank()) state.songs.filterNot { it.id == songId } else state.songs,
                currentAudioTrack = if (!songId.isNullOrBlank() && state.currentAudioTrack?.id == songId) null else state.currentAudioTrack,
                selectedPostForComments = if (state.selectedPostForComments?.id == postId) null else state.selectedPostForComments,
                selectedProductForDetail = if (isProduct && state.selectedProductForDetail?.id == pid) null else state.selectedProductForDetail
            )
        }
        refreshActiveHashtagIfNeeded()
    }

    /**
     * Local-only merge after a verified backend PATCH/PUT (avoids double network calls).
     */
    fun applyUpdatedPost(updatedPost: Post) {
        val postId = updatedPost.id
        val updatedEvent = updatedPost.event
        val updatedProduct = updatedPost.product
        val isGroupPost = updatedPost.postType == "group_post"
        FeedDiskCache.recordPostUpdated(updatedPost)
        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { if (it.id == postId) updatedPost else it },
                hashtagPosts = state.hashtagPosts.map { if (it.id == postId) updatedPost else it },
                videoPosts = state.videoPosts.map { if (it.id == postId) updatedPost else it },
                groupPosts = if (isGroupPost) {
                    state.groupPosts.map { gp ->
                        if (gp.id == postId) gp.copy(
                            content = updatedPost.content,
                            imageUrls = updatedPost.mediaUrls,
                            mediaTypes = updatedPost.mediaTypes,
                            mediaMeta = updatedPost.mediaMeta
                        ) else gp
                    }
                } else state.groupPosts,
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { if (it.id == postId) updatedPost else it }
                },
                events = if (updatedEvent != null) {
                    state.events.map { if (it.id == updatedEvent.id) updatedEvent else it }
                } else state.events,
                products = if (updatedProduct != null) {
                    state.products.map { if (it.id == updatedProduct.id) updatedProduct else it }
                } else state.products,
                selectedPostForComments = if (state.selectedPostForComments?.id == postId) updatedPost else state.selectedPostForComments,
                selectedProductForDetail = if (updatedProduct != null && state.selectedProductForDetail?.id == updatedProduct.id) updatedProduct else state.selectedProductForDetail
            )
        }
        refreshActiveHashtagIfNeeded()
    }

    fun deletePost(postId: Long) {
        val snapshot = _uiState.value
        val post = resolvePostById(postId)
        val pid = post?.product?.id ?: postId
        val eid = post?.event?.id ?: postId
        val sid = post?.story?.id ?: postId
        val isProduct = post?.product != null || post?.postType == "product"
        val isEvent = post?.event != null || post?.postType == "event"
        val isSong = post?.song != null || post?.postType == "music"
        val isStory = post?.story != null || post?.postType == "story"
        val isGroupPost = post?.postType == "group_post"
        val uid = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)

        removeDeletedPostLocally(postId, post)

        viewModelScope.launch {
            val result = when {
                isProduct -> {
                    FeedDiskCache.markAllProductsDirty()
                    MarketplaceApiService.deleteProductWithResult(pid, uid, token)
                }
                isEvent -> {
                    FeedDiskCache.markAllEventsDirty()
                    EventsApiService.deleteEvent(eid, uid, token)
                }
                isSong && post?.song != null -> SongsApiService.deleteSongWithResult(post.song.id, uid, token)
                isStory -> {
                    FeedDiskCache.markAllStoriesDirty()
                    StoriesApiService.deleteStoryWithResult(sid, uid, token)
                }
                isGroupPost -> GroupsApiService.deleteGroupPostWithResult(postId, uid, token)
                else -> PostsApiService.deletePost(postId, uid, token)
            }
            if (!result.success) {
                // Roll back all affected lists on failure
                _uiState.update { state ->
                    state.copy(
                        posts = snapshot.posts,
                        hashtagPosts = snapshot.hashtagPosts,
                        hashtagDiscussions = snapshot.hashtagDiscussions,
                        videoPosts = snapshot.videoPosts,
                        groupPosts = snapshot.groupPosts,
                        userProfilePosts = snapshot.userProfilePosts,
                        products = snapshot.products,
                        events = snapshot.events,
                        stories = snapshot.stories,
                        selectedStory = snapshot.selectedStory,
                        songs = snapshot.songs,
                        currentAudioTrack = snapshot.currentAudioTrack
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete item",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun deleteProductListing(productId: Long) {
        val snapshot = _uiState.value
        val uid = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
        SmartNavigationCache.invalidateProduct(productId)
        _uiState.update { state ->
            state.copy(
                posts = state.posts.filterNot { (it.product?.id == productId) || (it.postType == "product" && it.id == productId) },
                hashtagPosts = state.hashtagPosts.filterNot { (it.product?.id == productId) || (it.postType == "product" && it.id == productId) },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.filterNot { (it.product?.id == productId) || (it.postType == "product" && it.id == productId) }
                },
                products = state.products.filterNot { it.id == productId },
                selectedProductForDetail = if (state.selectedProductForDetail?.id == productId) null else state.selectedProductForDetail
            )
        }
        viewModelScope.launch {
            FeedDiskCache.markAllProductsDirty()
            val result = MarketplaceApiService.deleteProductWithResult(productId, uid, token)
            if (!result.success) {
                _uiState.update { state ->
                    state.copy(
                        posts = snapshot.posts,
                        hashtagPosts = snapshot.hashtagPosts,
                        userProfilePosts = snapshot.userProfilePosts,
                        products = snapshot.products,
                        selectedProductForDetail = snapshot.selectedProductForDetail
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete product",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun editPost(postId: Long, newContent: String) {
        val snapshot = _uiState.value
        val post = resolvePostById(postId)
        val pid = post?.product?.id ?: postId
        val eid = post?.event?.id ?: postId
        val isProduct = post?.product != null || post?.postType == "product"
        val isEvent = post?.event != null || post?.postType == "event"
        val isGroupPost = post?.postType == "group_post"
        val uid = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)

        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { p -> if (p.id == postId) p.copy(content = newContent) else p },
                hashtagPosts = state.hashtagPosts.map { p -> if (p.id == postId) p.copy(content = newContent) else p },
                videoPosts = state.videoPosts.map { p -> if (p.id == postId) p.copy(content = newContent) else p },
                groupPosts = if (isGroupPost) state.groupPosts.map { gp -> if (gp.id == postId) gp.copy(content = newContent) else gp } else state.groupPosts,
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p -> if (p.id == postId) p.copy(content = newContent) else p }
                },
                products = if (isProduct) state.products.map { prod -> if (prod.id == pid) prod.copy(description = newContent) else prod } else state.products,
                events = if (isEvent) state.events.map { ev -> if (ev.id == eid) ev.copy(description = newContent) else ev } else state.events
            )
        }
        refreshActiveHashtagIfNeeded()

        viewModelScope.launch {
            val result = when {
                isProduct -> {
                    val payload = org.json.JSONObject().apply {
                        put("user_id", uid)
                        put("seller_id", uid)
                        put("description", newContent)
                    }
                    FeedDiskCache.markAllProductsDirty()
                    MarketplaceApiService.updateProductWithResult(pid, uid, payload, token)
                }
                isEvent -> {
                    val payload = org.json.JSONObject().apply {
                        put("user_id", uid)
                        put("description", newContent)
                    }
                    FeedDiskCache.markAllEventsDirty()
                    EventsApiService.updateEvent(eid, uid, payload, token)
                }
                isGroupPost -> {
                    val existingGp = snapshot.groupPosts.find { it.id == postId }
                    val payload = if (existingGp != null) {
                        GroupsApiService.buildGroupPostUpdatePayload(uid, existingGp.copy(content = newContent))
                    } else {
                        org.json.JSONObject().apply {
                            put("user_id", uid)
                            put("content", newContent)
                            put("job_title", post?.jobTitle ?: org.json.JSONObject.NULL)
                            put("company", post?.company ?: org.json.JSONObject.NULL)
                            put("job_type", post?.jobType ?: org.json.JSONObject.NULL)
                            put("salary", post?.salary ?: org.json.JSONObject.NULL)
                            put("street", org.json.JSONObject.NULL)
                            put("district", org.json.JSONObject.NULL)
                            put("region", org.json.JSONObject.NULL)
                            put("country", org.json.JSONObject.NULL)
                            put("location", post?.location ?: org.json.JSONObject.NULL)
                            put("application_type", org.json.JSONObject.NULL)
                            put("application_value", post?.applicationValue ?: org.json.JSONObject.NULL)
                            put("expiry_date", org.json.JSONObject.NULL)
                        }
                    }
                    GroupsApiService.updateGroupPost(postId, uid, payload, token)
                }
                else -> {
                    val payload = org.json.JSONObject().apply {
                        put("user_id", uid)
                        put("content", newContent)
                    }
                    PostsApiService.updatePost(postId, uid, payload, token)
                }
            }
            if (!result.success) {
                _uiState.update { state ->
                    state.copy(
                        posts = snapshot.posts,
                        hashtagPosts = snapshot.hashtagPosts,
                        videoPosts = snapshot.videoPosts,
                        groupPosts = snapshot.groupPosts,
                        userProfilePosts = snapshot.userProfilePosts,
                        products = snapshot.products,
                        events = snapshot.events
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to save changes",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun hidePost(postId: Long) {
        SmartNavigationCache.invalidatePost(postId)
        _uiState.update { state ->
            state.copy(
                posts = state.posts.filterNot { it.id == postId },
                hashtagPosts = state.hashtagPosts.filterNot { it.id == postId },
                hashtagDiscussions = state.hashtagDiscussions.filterNot { it.parentPost.id == postId }
            )
        }
    }

    fun toggleLikeReel(reelId: Long) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        _uiState.update { state ->
            state.copy(
                reels = state.reels.map { reel ->
                    if (reel.id == reelId) {
                        val newLiked = !reel.isLiked
                        val newLikes = if (newLiked) reel.likesCount + 1 else (reel.likesCount - 1).coerceAtLeast(0)
                        reel.copy(isLiked = newLiked, likesCount = newLikes)
                    } else reel
                }
            )
        }
    }

    fun toggleSaveProduct(productId: Long) {
        toggleSavePost(productId)
    }

    fun createProduct(
        context: Context? = null,
        title: String,
        price: Double,
        discountPrice: Double? = null,
        category: String,
        location: String,
        country: String = "TZ",
        description: String,
        imageUrl: String,
        images: List<String> = emptyList(),
        phone: String = ""
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val initialImages = if (images.isNotEmpty()) images else if (imageUrl.isNotBlank()) listOf(imageUrl) else listOf("https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f?w=800")
        val productTitle = title.trim().ifBlank { "Product" }

        // 1. Initial State: 20% progress banner
        _uiState.update { state ->
            state.copy(
                showCreateProductDialog = false,
                postUploadState = PostUploadState(
                    isUploading = true,
                    progress = 20f,
                    title = "Publishing \"$productTitle\"…",
                    secondaryStatus = "Preparing product details...",
                    previewUrl = initialImages.firstOrNull(),
                    isSuccess = false
                )
            )
        }

        viewModelScope.launch {
            try {
                // 2. Upload any local image content uris to Cloudflare R2
                val finalUploadedImages = mutableListOf<String>()
                for ((index, img) in initialImages.withIndex()) {
                    if ((img.startsWith("content://") || img.startsWith("file://")) && context != null) {
                        _uiState.update { state ->
                            state.copy(
                                postUploadState = state.postUploadState?.copy(
                                    progress = 30f + ((index + 1).toFloat() / initialImages.size * 25f),
                                    secondaryStatus = "Uploading product photo ${index + 1} of ${initialImages.size}..."
                                )
                            )
                        }
                        val bundle = try {
                            MediaUploadHelper.buildImageBundleAndUpload(context, Uri.parse(img))
                        } catch (e: Exception) {
                            null
                        }
                        if (bundle != null && bundle.feedUrl.isNotBlank()) {
                            finalUploadedImages.add(bundle.feedUrl)
                        } else {
                            finalUploadedImages.add(img)
                        }
                    } else {
                        finalUploadedImages.add(img)
                    }
                }

                val primaryImage = finalUploadedImages.firstOrNull() ?: "https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f?w=800"

                // 3. Registering with Marketplace API
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 65f,
                            secondaryStatus = "Registering product in Marketplace..."
                        )
                    )
                }

                val productToSend = Product(
                    id = System.currentTimeMillis(),
                    title = productTitle,
                    price = price,
                    discountPrice = discountPrice,
                    category = category,
                    location = location.trim(),
                    country = country,
                    currency = if (country.equals("TZ", ignoreCase = true)) "TZS" else "USD",
                    imageUrl = primaryImage,
                    images = finalUploadedImages,
                    description = description.trim(),
                    seller = _uiState.value.currentUser,
                    phoneNumber = phone.ifBlank { "+255 712 345 678" },
                    isFresh = true
                )

                val published = MarketplaceApiService.publishProduct(productToSend)
                val finalProduct = published ?: productToSend

                // 4. Inject into local state
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 85f,
                            secondaryStatus = "Displaying product in feed & marketplace..."
                        )
                    )
                }

                val feedPost = Post(
                    id = finalProduct.id,
                    author = _uiState.value.currentUser,
                    content = finalProduct.description,
                    mediaUrl = finalProduct.imageUrl,
                    mediaUrls = finalProduct.images,
                    location = finalProduct.location.takeIf { it.isNotBlank() },
                    timestamp = "Just now",
                    postType = "product",
                    product = finalProduct
                )

                _uiState.update { state ->
                    val userProfilePosts = state.userProfilePosts.toMutableMap()
                    val myPosts = userProfilePosts[state.currentUser.id] ?: emptyList()
                    userProfilePosts[state.currentUser.id] = listOf(feedPost) + myPosts
                    state.copy(
                        products = listOf(finalProduct) + state.products.filter { it.id != finalProduct.id },
                        posts = listOf(feedPost) + state.posts.filter { it.id != feedPost.id },
                        userProfilePosts = userProfilePosts
                    )
                }
                FeedDiskCache.markAllProductsDirty()

                // 5. Success
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = true,
                            progress = 100f,
                            title = "Listing published!",
                            secondaryStatus = "Your product is now live in the marketplace."
                        )
                    )
                }

                delay(2800)
                _uiState.update { it.copy(postUploadState = null) }
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = false,
                            progress = 0f,
                            title = "Failed to publish listing",
                            secondaryStatus = e.message ?: "Something went wrong. Please try again."
                        )
                    )
                }
                delay(3500)
                _uiState.update { it.copy(postUploadState = null) }
            }
        }
    }

    fun rsvpEvent(eventId: Long, newStatus: String, prevStatus: String = "") {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val currentEvent = _uiState.value.events.find { it.id == eventId }
            ?: _uiState.value.posts.find { it.event?.id == eventId }?.event
            ?: _uiState.value.posts.find { it.sharedPost?.event?.id == eventId }?.sharedPost?.event
            ?: _uiState.value.userProfilePosts.values.asSequence().flatten().mapNotNull { it.event ?: it.sharedPost?.event }.find { it.id == eventId }

        val actualPrevStatus = if (prevStatus.isNotBlank()) prevStatus else (currentEvent?.userRsvpStatus ?: if (currentEvent?.isGoing == true) "going" else if (currentEvent?.isInterested == true) "interested" else "")

        // Optimistic counts logic exactly matching web handleRSVPClick
        val prevAtt = currentEvent?.goingCount ?: 0
        val prevInt = currentEvent?.interestedCount ?: 0

        var nextAtt = prevAtt
        var nextInt = prevInt

        if (newStatus == "going") {
            if (actualPrevStatus == "going") nextAtt = maxOf(0, prevAtt - 1)
            else if (actualPrevStatus == "interested") {
                nextAtt = prevAtt + 1
                nextInt = maxOf(0, prevInt - 1)
            } else nextAtt = prevAtt + 1
        } else if (newStatus == "interested") {
            if (actualPrevStatus == "interested") nextInt = maxOf(0, prevInt - 1)
            else if (actualPrevStatus == "going") {
                nextInt = prevInt + 1
                nextAtt = maxOf(0, prevAtt - 1)
            } else nextInt = prevInt + 1
        } else {
            // not_going / remove
            if (actualPrevStatus == "going") nextAtt = maxOf(0, prevAtt - 1)
            if (actualPrevStatus == "interested") nextInt = maxOf(0, prevInt - 1)
        }

        val targetStatus = if (newStatus == "not_going") "" else newStatus

        fun applyRsvpToEvent(ev: Event, status: String, att: Int, intCount: Int): Event = ev.copy(
            userRsvpStatus = status,
            isGoing = status == "going",
            isInterested = status == "interested",
            goingCount = att.coerceAtLeast(0),
            interestedCount = intCount.coerceAtLeast(0)
        )

        fun applyRsvpToPost(p: Post, status: String, att: Int, intCount: Int): Post {
            var resPost = p
            if (resPost.event != null && resPost.event.id == eventId) {
                resPost = resPost.copy(event = applyRsvpToEvent(resPost.event, status, att, intCount))
            }
            val sharedEv = resPost.sharedPost?.event
            if (sharedEv != null && sharedEv.id == eventId) {
                resPost = resPost.copy(
                    sharedPost = resPost.sharedPost?.copy(
                        event = applyRsvpToEvent(sharedEv, status, att, intCount)
                    )
                )
            }
            return resPost
        }

        _uiState.update { state ->
            state.copy(
                events = state.events.map { ev ->
                    if (ev.id == eventId) applyRsvpToEvent(ev, targetStatus, nextAtt, nextInt) else ev
                },
                posts = state.posts.map { p -> applyRsvpToPost(p, targetStatus, nextAtt, nextInt) },
                userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                    list.map { p -> applyRsvpToPost(p, targetStatus, nextAtt, nextInt) }
                },
                hashtagPosts = state.hashtagPosts.map { p -> applyRsvpToPost(p, targetStatus, nextAtt, nextInt) },
                savedPosts = state.savedPosts.map { p -> applyRsvpToPost(p, targetStatus, nextAtt, nextInt) }
            )
        }

        viewModelScope.launch {
            val res = EventsApiService.rsvpEventDirect(
                eventId = eventId,
                userId = _uiState.value.currentUser.id,
                newStatus = newStatus,
                prevStatus = actualPrevStatus
            )
            if (res.success) {
                val finalStatus = res.myStatus ?: targetStatus
                val finalGoing = res.attendingCount ?: nextAtt
                val finalInterested = res.interestedCount ?: nextInt
                _uiState.update { state ->
                    state.copy(
                        events = state.events.map { ev ->
                            if (ev.id == eventId) applyRsvpToEvent(ev, finalStatus, finalGoing, finalInterested) else ev
                        },
                        posts = state.posts.map { p -> applyRsvpToPost(p, finalStatus, finalGoing, finalInterested) },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p -> applyRsvpToPost(p, finalStatus, finalGoing, finalInterested) }
                        },
                        hashtagPosts = state.hashtagPosts.map { p -> applyRsvpToPost(p, finalStatus, finalGoing, finalInterested) },
                        savedPosts = state.savedPosts.map { p -> applyRsvpToPost(p, finalStatus, finalGoing, finalInterested) }
                    )
                }
                FeedDiskCache.recordEventRsvp(
                    eventId = eventId,
                    userRsvpStatus = finalStatus,
                    goingCount = finalGoing,
                    interestedCount = finalInterested
                )
            } else {
                // Rollback to previous state
                _uiState.update { state ->
                    state.copy(
                        events = state.events.map { ev ->
                            if (ev.id == eventId) applyRsvpToEvent(ev, actualPrevStatus, prevAtt, prevInt) else ev
                        },
                        posts = state.posts.map { p -> applyRsvpToPost(p, actualPrevStatus, prevAtt, prevInt) },
                        userProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                            list.map { p -> applyRsvpToPost(p, actualPrevStatus, prevAtt, prevInt) }
                        },
                        hashtagPosts = state.hashtagPosts.map { p -> applyRsvpToPost(p, actualPrevStatus, prevAtt, prevInt) },
                        savedPosts = state.savedPosts.map { p -> applyRsvpToPost(p, actualPrevStatus, prevAtt, prevInt) }
                    )
                }
            }
        }
    }

    fun toggleInterestedEvent(eventId: Long) {
        val currentEvent = _uiState.value.events.find { it.id == eventId }
            ?: _uiState.value.posts.find { it.id == eventId && it.event != null }?.event
            ?: _uiState.value.posts.mapNotNull { it.event }.find { it.id == eventId }
        val prev = currentEvent?.userRsvpStatus ?: if (currentEvent?.isInterested == true) "interested" else if (currentEvent?.isGoing == true) "going" else ""
        val next = if (prev == "interested") "" else "interested"
        rsvpEvent(eventId, next, prev)
    }

    fun toggleGoingEvent(eventId: Long) {
        val currentEvent = _uiState.value.events.find { it.id == eventId }
            ?: _uiState.value.posts.find { it.id == eventId && it.event != null }?.event
            ?: _uiState.value.posts.mapNotNull { it.event }.find { it.id == eventId }
        val prev = currentEvent?.userRsvpStatus ?: if (currentEvent?.isGoing == true) "going" else if (currentEvent?.isInterested == true) "interested" else ""
        val next = if (prev == "going") "" else "going"
        rsvpEvent(eventId, next, prev)
    }

    fun createEvent(
        context: Context? = null,
        title: String,
        date: String,
        location: String,
        description: String,
        imageUrl: String,
        time: String = "",
        visibility: String = "worldwide",
        groupId: Long? = null,
        groupName: String? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val eventTitle = title.trim().ifBlank { "Event" }
        val rawCover = imageUrl.trim().ifBlank { "https://images.unsplash.com/photo-1501281668745-f7f57925c3b4?w=800" }

        // 1. Initial State: 20% progress banner
        _uiState.update { state ->
            state.copy(
                showCreateEventDialog = false,
                postUploadState = PostUploadState(
                    isUploading = true,
                    progress = 20f,
                    title = "Publishing \"$eventTitle\"…",
                    secondaryStatus = "Preparing event details...",
                    previewUrl = rawCover,
                    isSuccess = false
                )
            )
        }

        viewModelScope.launch {
            try {
                // 2. Upload cover if local uri
                var finalCover = rawCover
                if ((rawCover.startsWith("content://") || rawCover.startsWith("file://")) && context != null) {
                    _uiState.update { state ->
                        state.copy(
                            postUploadState = state.postUploadState?.copy(
                                progress = 40f,
                                secondaryStatus = "Uploading event cover image..."
                            )
                        )
                    }
                    val bundle = try {
                        MediaUploadHelper.buildImageBundleAndUpload(context, Uri.parse(rawCover))
                    } catch (e: Exception) {
                        null
                    }
                    if (bundle != null && bundle.feedUrl.isNotBlank()) {
                        finalCover = bundle.feedUrl
                    }
                }

                // Format ISO date
                val d = date.substringBefore(" • ").trim()
                val t = time.ifBlank { "12:00" }
                val eventDateISO = try {
                    if (d.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) {
                        "${d}T${t}:00.000Z"
                    } else {
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }
                        sdf.format(java.util.Date())
                    }
                } catch (_: Exception) {
                    "${d}T12:00:00.000Z"
                }

                // 3. Register with API
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 55f,
                            secondaryStatus = "Registering event with Feathered..."
                        )
                    )
                }

                val currentUser = _uiState.value.currentUser
                val createdEvent = EventsApiService.createEvent(
                    title = eventTitle,
                    description = description.trim(),
                    eventDateISO = eventDateISO,
                    eventTime = t,
                    location = location.trim(),
                    visibility = visibility.ifBlank { "worldwide" },
                    coverUrl = finalCover,
                    creator = currentUser,
                    groupId = groupId
                )
                FeedDiskCache.markAllEventsDirty()

                val newEvent = createdEvent ?: Event(
                    id = System.currentTimeMillis(),
                    title = eventTitle,
                    date = date,
                    location = location.trim(),
                    description = description.trim(),
                    imageUrl = finalCover,
                    organizer = currentUser,
                    time = t,
                    visibility = visibility,
                    groupId = groupId,
                    groupName = groupName,
                    createdAt = "Just now"
                )

                // 4. Inject into feed & events state
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 85f,
                            secondaryStatus = "Displaying event in feed..."
                        )
                    )
                }

                // In web App.tsx, Events are stored in events table and a feed post is injected locally:
                val eventFeedPost = Post(
                    id = newEvent.id,
                    author = currentUser,
                    content = newEvent.title,
                    mediaUrl = newEvent.imageUrl,
                    mediaUrls = if (newEvent.imageUrl.isNotBlank()) listOf(newEvent.imageUrl) else emptyList(),
                    timestamp = "Just now",
                    postType = "event",
                    event = newEvent
                )

                _uiState.update { state ->
                    state.copy(
                        events = listOf(newEvent) + state.events.filter { it.id != newEvent.id },
                        posts = listOf(eventFeedPost) + state.posts.filter { it.id != eventFeedPost.id }
                    )
                }

                // 5. Success
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = true,
                            progress = 100f,
                            title = "Event published!",
                            secondaryStatus = "Your event is now live for attendees."
                        )
                    )
                }

                delay(2800)
                _uiState.update { it.copy(postUploadState = null) }
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = false,
                            progress = 0f,
                            title = "Failed to create event",
                            secondaryStatus = e.message ?: "Something went wrong. Please try again."
                        )
                    )
                }
                delay(3500)
                _uiState.update { it.copy(postUploadState = null) }
            }
        }
    }

    // ==========================================
    // MESSAGING & CALLING LIVE SYSTEM
    // ==========================================

    private var conversationsPollJob: Job? = null
    private var heartbeatJob: Job? = null
    private var incomingCallJob: Job? = null
    private var inChatPollJob: Job? = null
    private var callEventPollJob: Job? = null
    private var callTimerJob: Job? = null
    private var callSignalCollectorJob: Job? = null
    private var lastIncomingCallId: String? = null
    private val handledIncomingCallIds = LinkedHashSet<String>()

    private fun markCallHandled(callId: String) {
        if (callId.isBlank()) return
        handledIncomingCallIds.add(callId)
        while (handledIncomingCallIds.size > 40) {
            val first = handledIncomingCallIds.firstOrNull() ?: break
            handledIncomingCallIds.remove(first)
        }
    }

    private fun observeIncomingCallSignalBus() {
        if (callSignalCollectorJob?.isActive == true) return
        callSignalCollectorJob = viewModelScope.launch {
            IncomingCallCoordinator.events.collect { event ->
                when (event) {
                    is IncomingCallSignalEvent.Incoming -> handleIncomingCallDetected(event.call)
                    is IncomingCallSignalEvent.Answer -> handleIncomingCallIntent(event.call, IncomingCallCoordinator.ACTION_ANSWER_CALL)
                    is IncomingCallSignalEvent.Cancelled -> {
                        val active = _uiState.value.activeCall
                        if (active != null && (event.callId.isBlank() || active.callId == event.callId)) {
                            markCallHandled(active.callId)
                            endCallInternal(logMissed = false)
                        } else if (event.callId.isNotBlank()) {
                            markCallHandled(event.callId)
                        }
                    }
                }
            }
        }
    }

    private fun handleIncomingCallDetected(inc: IncomingCall) {
        val state = _uiState.value
        val curUid = state.currentUser.id
        if (curUid <= 0L || state.isGuest || !state.isLoggedIn) return
        if (inc.callerId > 0L && inc.callerId == curUid) return
        if (inc.id in handledIncomingCallIds) return
        if (state.activeCall != null) return

        val context = getApplication<Application>().applicationContext
        lastIncomingCallId = inc.id
        _uiState.update { current ->
            if (current.activeCall != null) return@update current
            current.copy(
                activeCall = ActiveCallState(
                    callId = inc.id,
                    peerId = inc.callerId,
                    peerName = inc.callerName.ifBlank { "User" },
                    peerAvatar = inc.callerAvatar,
                    mode = inc.callType,
                    phase = "incoming",
                    isInitiator = false
                )
            )
        }

        startCallPolling(inc.id, inc.callerId)

        if (!IncomingCallCoordinator.isAppInForeground) {
            IncomingCallNotificationManager.showIncomingCallNotification(context, inc)
        }
    }

    fun handleIncomingCallIntent(call: IncomingCall, action: String) {
        val context = getApplication<Application>().applicationContext
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest || !_uiState.value.isLoggedIn) return

        IncomingRingtonePlayer.stop()
        IncomingCallNotificationManager.dismiss(context)

        when (action) {
            IncomingCallCoordinator.ACTION_ANSWER_CALL -> {
                markCallHandled(call.id)
                lastIncomingCallId = call.id
                val existing = _uiState.value.activeCall
                val peerId = if (call.callerId > 0L) call.callerId else (existing?.peerId ?: 0L)
                val alreadyActive = existing?.callId == call.id && existing.phase == "active"
                _uiState.update { state ->
                    state.copy(
                        activeCall = ActiveCallState(
                            callId = call.id,
                            peerId = peerId,
                            peerName = call.callerName.ifBlank { existing?.peerName ?: "User" },
                            peerAvatar = call.callerAvatar ?: existing?.peerAvatar,
                            mode = call.callType.ifBlank { existing?.mode ?: "voice" },
                            phase = "active",
                            isInitiator = false,
                            seconds = existing?.seconds ?: 0
                        )
                    )
                }
                if (!alreadyActive) {
                    startCallTimer()
                }
                startCallPolling(call.id, peerId)
                val token = UserSessionManager.getAuthToken(context)
                launchSafe {
                    MessagesApiService.sendSignalWithRetry(
                        callId = call.id,
                        toUserId = peerId,
                        type = "accept",
                        payload = null,
                        userId = uid,
                        token = token,
                        maxAttempts = 3
                    )
                }
            }
            IncomingCallCoordinator.ACTION_SHOW_INCOMING_CALL -> {
                if (_uiState.value.activeCall == null && call.id !in handledIncomingCallIds) {
                    handleIncomingCallDetected(call)
                }
            }
        }
    }

    fun startMessagingServices() {
        val context = getApplication<Application>().applicationContext
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest || !_uiState.value.isLoggedIn) return

        // 1. Instantly load cached conversations and following from disk
        val cachedConvos = MessagesCache.getCachedConversations(context, uid)
        val cachedFollowing = MessagesCache.getCachedFollowing(context, uid)
        if (cachedConvos.isNotEmpty() || cachedFollowing.isNotEmpty()) {
            _uiState.update { state ->
                state.copy(
                    conversations = if (cachedConvos.isNotEmpty()) cachedConvos else state.conversations,
                    followingUsers = if (cachedFollowing.isNotEmpty()) cachedFollowing else state.followingUsers
                )
            }
        }

        // 2. Fetch live data
        refreshConversations(silent = cachedConvos.isNotEmpty())
        refreshFollowing()

        // 3. Start foreground-aware, database-saving recurring jobs
        conversationsPollJob?.cancel()
        conversationsPollJob = viewModelScope.launch {
            while (true) {
                AppForegroundState.awaitForeground()
                val curScreen = _uiState.value.currentScreen
                // Active Messages screen polls every 12s; other tabs poll lazily every 60s
                val intervalMs = if (curScreen == Screen.MESSAGES) 12_000L else 60_000L
                delay(intervalMs)
                AppForegroundState.awaitForeground()
                if (_uiState.value.isLoggedIn && !_uiState.value.isGuest) {
                    refreshConversations(silent = true)
                }
            }
        }

        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            var lastBeatMs = 0L
            while (true) {
                AppForegroundState.awaitForeground()
                val now = System.currentTimeMillis()
                val curUid = _uiState.value.currentUser.id
                if (curUid > 0L && _uiState.value.isLoggedIn && !_uiState.value.isGuest && (now - lastBeatMs) >= 60_000L) {
                    val token = UserSessionManager.getAuthToken(context)
                    MessagesApiService.sendHeartbeat(curUid, token)
                    lastBeatMs = System.currentTimeMillis()
                }
                // 75s foreground-only presence heartbeat (~80% fewer DB writes, 0 writes in background)
                delay(75_000L)
            }
        }

        incomingCallJob?.cancel()
        incomingCallJob = viewModelScope.launch {
            var missedRingPolls = 0
            while (true) {
                AppForegroundState.awaitForeground()
                val curUid = _uiState.value.currentUser.id
                val token = UserSessionManager.getAuthToken(context)
                val curState = _uiState.value
                val active = curState.activeCall
                if (curUid > 0L && curState.isLoggedIn && !curState.isGuest) {
                    if (active == null || active.phase == "incoming") {
                        try {
                            val inc = MessagesApiService.pollIncomingCall(curUid, token)
                            if (inc != null) {
                                missedRingPolls = 0
                                if (active == null && inc.id != lastIncomingCallId && inc.id !in handledIncomingCallIds) {
                                    handleIncomingCallDetected(inc)
                                }
                            } else if (active != null && active.phase == "incoming" && !active.callId.startsWith("fcm_call_")) {
                                missedRingPolls++
                                if (missedRingPolls >= 2) {
                                    missedRingPolls = 0
                                    markCallHandled(active.callId)
                                    endCallInternal(logMissed = false)
                                }
                            }
                        } catch (_: Exception) {
                            // ignore transient poll errors
                        }
                    } else {
                        missedRingPolls = 0
                    }
                }
                // Adaptive database-saving interval:
                // - 1.5s only while an incoming call is actively ringing
                // - 5s while on Messages screen
                // - 20s idle in foreground (FCM wakes incoming calls instantly; paused in background)
                val pollDelayMs = when {
                    _uiState.value.activeCall?.phase == "incoming" -> 1_500L
                    _uiState.value.currentScreen == Screen.MESSAGES -> 5_000L
                    else -> 20_000L
                }
                delay(pollDelayMs)
            }
        }
    }

    fun stopMessagingServices() {
        conversationsPollJob?.cancel()
        conversationsPollJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        incomingCallJob?.cancel()
        incomingCallJob = null
        inChatPollJob?.cancel()
        inChatPollJob = null
        callEventPollJob?.cancel()
        callEventPollJob = null
        callTimerJob?.cancel()
        callTimerJob = null
    }

    private fun sanitizeConversationPreview(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (
            trimmed.equals("Started a conversation", ignoreCase = true) ||
            trimmed.equals("Started conversation", ignoreCase = true) ||
            trimmed.equals("null", ignoreCase = true)
        ) return ""
        return when {
            com.unera.social.ui.components.ChatMessageUtils.isCallPreviewText(trimmed) ->
                com.unera.social.ui.components.ChatMessageUtils.sanitizeCallMessageText(trimmed)
            com.unera.social.ui.components.ChatMessageUtils.extractProductId(trimmed) != null ->
                com.unera.social.ui.components.ChatMessageUtils.stripProductTag(trimmed).ifBlank { "MarketPoint product" }
            else -> trimmed
        }
    }

    private fun formatMessagePreview(msg: ChatMessage): String {
        if (msg.isCallMessage && msg.isMissedCall && msg.isMine) return ""
        if (msg.isCallMessage) {
            return com.unera.social.ui.components.ChatMessageUtils.sanitizeCallMessageText(msg.text)
                .ifBlank { if (msg.isMissedCall) "Missed ${msg.callType} call" else "${msg.callType.replaceFirstChar { it.uppercase() }} call" }
        }
        if (msg.text.isNotBlank()) {
            return com.unera.social.ui.components.ChatMessageUtils.stripProductTag(msg.text)
                .ifBlank { "MarketPoint product" }
        }
        if (msg.attachments.isNotEmpty()) {
            val att = msg.attachments.first()
            return when {
                att.fileType.contains("audio", ignoreCase = true) || att.mimeType.startsWith("audio/") -> "🎤 Voice message"
                att.fileType.contains("image", ignoreCase = true) || att.mimeType.startsWith("image/") -> "📷 Photo"
                att.fileType.contains("video", ignoreCase = true) || att.mimeType.startsWith("video/") -> "🎥 Video"
                else -> "📎 ${att.filename}"
            }
        }
        return ""
    }

    private fun latestVisiblePreview(messages: List<ChatMessage>): String {
        return messages
            .lastOrNull { com.unera.social.ui.components.ChatMessageUtils.shouldDisplayChatMessage(it) }
            ?.let { formatMessagePreview(it) }
            .orEmpty()
    }

    private fun applyLiveConversations(
        context: Context,
        uid: Long,
        live: List<Conversation>
    ): List<Conversation> {
        var finalMerged: List<Conversation> = emptyList()
        _uiState.update { state ->
            val enriched = live.map { newConv ->
                val existing = state.conversations.find {
                    it.id == newConv.id ||
                        (it.rawConversationId > 0 && it.rawConversationId == newConv.rawConversationId) ||
                        (newConv.participant.id > 0L && it.participant.id == newConv.participant.id)
                }
                val diskMsgs = if (newConv.participant.id > 0L) {
                    MessagesCache.getCachedMessages(context, uid, newConv.participant.id)
                } else {
                    emptyList()
                }
                val mergedMsgs = when {
                    existing != null && existing.messages.isNotEmpty() && diskMsgs.isNotEmpty() ->
                        mergeMessages(diskMsgs, existing.messages)
                    existing != null && existing.messages.isNotEmpty() -> existing.messages
                    else -> diskMsgs
                }
                var preview = sanitizeConversationPreview(newConv.lastMessage)
                val lastCached = mergedMsgs.lastOrNull()
                if (lastCached != null &&
                    !com.unera.social.ui.components.ChatMessageUtils.shouldDisplayChatMessage(lastCached) &&
                    com.unera.social.ui.components.ChatMessageUtils.isMissedCallPreviewText(preview)
                ) {
                    preview = ""
                }
                if (preview.isBlank()) {
                    preview = latestVisiblePreview(mergedMsgs)
                }
                newConv.copy(
                    lastMessage = preview,
                    messages = mergedMsgs
                )
            }
            val mergeResult = com.unera.social.ui.components.ChatMessageUtils.mergeConversationsPreservingPending(
                liveConversations = enriched,
                existingConversations = state.conversations,
                activeConversationId = state.activeConversationId,
                draftConversationIds = state.chatDrafts.keys + state.chatProductDrafts.keys
            )
            val updatedDrafts = state.chatDrafts.toMutableMap()
            val updatedProductDrafts = state.chatProductDrafts.toMutableMap()
            for ((oldId, newId) in mergeResult.migratedIdPairs) {
                updatedDrafts.remove(oldId)?.let { draft ->
                    if (!updatedDrafts.containsKey(newId)) updatedDrafts[newId] = draft
                }
                updatedProductDrafts.remove(oldId)?.let { prod ->
                    if (!updatedProductDrafts.containsKey(newId)) updatedProductDrafts[newId] = prod
                }
            }
            finalMerged = mergeResult.conversations
            MessagesCache.setCachedConversations(context, uid, mergeResult.conversations.filter { it.rawConversationId > 0L })
            state.copy(
                conversations = mergeResult.conversations,
                activeConversationId = mergeResult.remappedActiveConversationId,
                chatDrafts = updatedDrafts,
                chatProductDrafts = updatedProductDrafts,
                isConversationsLoading = false
            )
        }
        return finalMerged
    }

    fun refreshConversations(silent: Boolean = false) {
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        if (!silent) {
            _uiState.update { it.copy(isConversationsLoading = true) }
        }

        launchSafe {
            val live = MessagesApiService.fetchConversations(uid, token)
            if (live.isNotEmpty()) {
                val distinctMerged = applyLiveConversations(context, uid, live)

                // Backfill latest message for any top conversations whose API preview was blank
                val needsLatest = distinctMerged.take(10).filter { it.lastMessage.isBlank() && it.rawConversationId > 0L }
                if (needsLatest.isNotEmpty()) {
                    for (conv in needsLatest) {
                        try {
                            val history = MessagesApiService.fetchMessageHistory(conv.rawConversationId, uid, token)
                            val latest = history.lastOrNull()
                            if (latest != null) {
                                val latestPreview = latestVisiblePreview(history)
                                if (conv.participant.id > 0L) {
                                    MessagesCache.setCachedMessages(context, uid, conv.participant.id, history)
                                }
                                _uiState.update { state ->
                                    val updated = state.conversations.map { c ->
                                        if (c.id == conv.id || (c.rawConversationId > 0L && c.rawConversationId == conv.rawConversationId)) {
                                            val mergedMsgs = mergeMessages(c.messages, history)
                                            c.copy(
                                                lastMessage = latestPreview.ifBlank { c.lastMessage },
                                                messages = mergedMsgs
                                            )
                                        } else c
                                    }
                                    MessagesCache.setCachedConversations(context, uid, updated.filter { it.rawConversationId > 0L })
                                    state.copy(conversations = updated)
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
            } else {
                _uiState.update { it.copy(isConversationsLoading = false) }
            }
        }
    }

    fun refreshFollowing() {
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        launchSafe {
            val list = MessagesApiService.fetchFollowing(uid, token)
            if (list.isNotEmpty()) {
                MessagesCache.setCachedFollowing(context, uid, list)
                _uiState.update { it.copy(followingUsers = list) }
            }
        }
    }

    private fun mergeMessages(prev: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
        val map = LinkedHashMap<String, ChatMessage>()
        for (m in prev) {
            val key = if (m.rawId > 0) "raw_${m.rawId}" else m.id
            map[key] = m
        }
        for (m in incoming) {
            val key = if (m.rawId > 0) "raw_${m.rawId}" else m.id
            val optKey = map.entries.firstOrNull { (_, v) ->
                v.id.startsWith("temp_") && v.senderId == m.senderId && v.text == m.text
            }?.key
            if (optKey != null) {
                map.remove(optKey)
            }
            map[key] = m
        }
        return map.values.toList().sortedBy { m ->
            m.rawId.takeIf { it > 0 } ?: m.id.toLongOrNull() ?: 0L
        }
    }

    fun openConversation(convId: String) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val context = getApplication<Application>().applicationContext
        val uid = _uiState.value.currentUser.id
        val token = UserSessionManager.getAuthToken(context)

        val conv = com.unera.social.ui.components.ChatMessageUtils.findConversationByIdOrParticipant(
            _uiState.value.conversations,
            convId
        ) ?: return
        val resolvedConvKey = conv.id
        val otherId = conv.participant.id
        val diskCachedMsgs = if (conv.messages.isEmpty() && uid > 0 && otherId > 0) {
            MessagesCache.getCachedMessages(context, uid, otherId)
        } else {
            emptyList()
        }
        val initialMsgs = if (conv.messages.isNotEmpty()) conv.messages else diskCachedMsgs
        val isBrandNewEmptyChat = conv.rawConversationId <= 0L && conv.lastMessage.isBlank() && initialMsgs.isEmpty()
        val hasCachedChat = initialMsgs.isNotEmpty() || isBrandNewEmptyChat || SmartNavigationCache.hasVisited("conv:$resolvedConvKey")

        val commitOpen: (List<ChatMessage>, Long?) -> Unit = { msgsToShow, resolvedCid ->
            SmartNavigationCache.markVisited("conv:$resolvedConvKey")
            var activeIdForPolling = resolvedConvKey
            _uiState.update { state ->
                val updated = state.conversations.map {
                    if (it.id == resolvedConvKey || (otherId > 0L && it.participant.id == otherId)) {
                        activeIdForPolling = it.id
                        val merged = if (msgsToShow.isNotEmpty()) mergeMessages(it.messages, msgsToShow) else it.messages
                        it.copy(
                            unreadCount = 0,
                            messages = merged,
                            rawConversationId = resolvedCid ?: it.rawConversationId
                        )
                    } else it
                }
                state.copy(
                    conversations = updated,
                    activeConversationId = activeIdForPolling,
                    recipientOnline = conv.participant.isOnline,
                    recipientLastSeen = null
                )
            }
            startInChatPolling(activeIdForPolling, otherId, resolvedCid ?: conv.rawConversationId)
        }

        navigationController.navigate(
            destinationType = DestinationType.MESSAGES,
            hasCachedData = hasCachedChat,
            showBriefLoaderWhenCached = true,
            onCachedCommit = {
                commitOpen(initialMsgs, conv.rawConversationId.takeIf { it > 0 })
            },
            onFetchData = { reportProgress ->
                var cid = conv.rawConversationId.takeIf { it > 0 }
                    ?: MessagesCache.getCachedConversationId(context, uid, otherId).takeIf { it > 0 }
                    ?: conv.id.toLongOrNull()

                if ((cid == null || cid <= 0L) && uid > 0 && otherId > 0) {
                    val all = MessagesApiService.fetchConversations(uid, token)
                    val match = all.find { it.participant.id == otherId }
                    if (match != null && match.rawConversationId > 0) {
                        cid = match.rawConversationId
                        MessagesCache.setCachedConversationId(context, uid, otherId, cid)
                    }
                    reportProgress(0.45f)
                }

                val history = if (cid != null && cid > 0L && uid > 0) {
                    val fetched = MessagesApiService.fetchMessageHistory(cid, uid, token)
                    if (fetched.isNotEmpty() && otherId > 0) {
                        MessagesCache.setCachedMessages(context, uid, otherId, fetched)
                    }
                    reportProgress(0.85f)
                    fetched
                } else emptyList()

                Pair(history, cid)
            },
            onCommit = { (history, resolvedCid) ->
                commitOpen(history, resolvedCid)
            },
            onUnavailableOrError = {
                commitOpen(initialMsgs, conv.rawConversationId.takeIf { it > 0 })
            }
        )
    }

    private fun startInChatPolling(convId: String, otherId: Long, knownCid: Long) {
        val context = getApplication<Application>().applicationContext
        val uid = _uiState.value.currentUser.id
        val token = UserSessionManager.getAuthToken(context)
        val conv = com.unera.social.ui.components.ChatMessageUtils.findConversationByIdOrParticipant(
            _uiState.value.conversations,
            convId
        ) ?: return

        // Start live in-chat polling
        inChatPollJob?.cancel()
        inChatPollJob = viewModelScope.launch {
            var cid = knownCid.takeIf { it > 0 }
                ?: MessagesCache.getCachedConversationId(context, uid, otherId).takeIf { it > 0 }
                ?: conv.id.toLongOrNull()

            while (true) {
                AppForegroundState.awaitForeground()
                if (uid > 0 && otherId > 0) {
                    try {
                        // 1. If conversation ID is unknown, resolve from /api/messages/conversations
                        if (cid == null || cid <= 0L) {
                            val all = MessagesApiService.fetchConversations(uid, token)
                            val match = all.find { it.participant.id == otherId }
                            if (match != null && match.rawConversationId > 0) {
                                cid = match.rawConversationId
                                MessagesCache.setCachedConversationId(context, uid, otherId, cid)
                            }
                        }

                        // 2. Fetch history
                        if (cid != null && cid > 0L) {
                            val history = MessagesApiService.fetchMessageHistory(cid, uid, token)
                            if (history.isNotEmpty()) {
                                _uiState.update { state ->
                                    val updatedConvs = state.conversations.map { c ->
                                        if (c.id == convId || (otherId > 0L && c.participant.id == otherId)) {
                                            val merged = mergeMessages(c.messages, history)
                                            MessagesCache.setCachedMessages(context, uid, otherId, merged)
                                            val latestPreview = latestVisiblePreview(merged)
                                            val fallbackPrev = sanitizeConversationPreview(c.lastMessage).let { prev ->
                                                val lastRaw = merged.lastOrNull()
                                                if (lastRaw != null && !com.unera.social.ui.components.ChatMessageUtils.shouldDisplayChatMessage(lastRaw) &&
                                                    com.unera.social.ui.components.ChatMessageUtils.isMissedCallPreviewText(prev)
                                                ) "" else prev
                                            }
                                            c.copy(
                                                messages = merged,
                                                rawConversationId = cid,
                                                lastMessage = latestPreview.ifBlank { fallbackPrev }
                                            )
                                        } else c
                                    }
                                    state.copy(conversations = updatedConvs)
                                }
                            }
                            // Mark read
                            MessagesApiService.markRead(cid, uid, token)
                        }

                        // 3. Recipient presence
                        val presence = MessagesApiService.fetchRecipientPresence(otherId, uid, token)
                        _uiState.update { state ->
                            state.copy(
                                recipientOnline = presence.online,
                                recipientLastSeen = presence.lastSeenAt,
                                conversations = state.conversations.map { c ->
                                    if (c.participant.id == otherId) {
                                        c.copy(participant = c.participant.copy(isOnline = presence.online))
                                    } else c
                                }
                            )
                        }
                    } catch (e: Exception) {
                        // ignore network glitches
                    }
                }
                delay(8000)
            }
        }
    }

    fun closeConversation() {
        inChatPollJob?.cancel()
        inChatPollJob = null
        _uiState.update {
            it.copy(
                activeConversationId = null,
                recipientOnline = false,
                recipientLastSeen = null
            )
        }
    }

    fun sendMessage(
        convId: String,
        text: String,
        replyToId: Long? = null,
        attachments: List<ChatAttachment> = emptyList()
    ) {
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val trimmed = text.trim()
        if (trimmed.isBlank() && attachments.isEmpty()) return

        val conv = com.unera.social.ui.components.ChatMessageUtils.findConversationByIdOrParticipant(
            _uiState.value.conversations,
            convId
        ) ?: return
        val targetConvId = conv.id
        val recipientId = conv.participant.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        val nowIso = ChatTimestampFormatter.nowIsoUtc()
        val tempId = "temp_${System.currentTimeMillis()}"
        val isCall = com.unera.social.ui.components.ChatMessageUtils.isCallPreviewText(trimmed)
        val optimisticMsg = ChatMessage(
            id = tempId,
            senderId = uid,
            recipientId = recipientId,
            text = trimmed,
            timestamp = "now",
            createdAt = nowIso,
            isMine = true,
            isSeen = false,
            isDelivered = false,
            attachments = attachments,
            parentMessageId = replyToId?.toString(),
            isCallMessage = isCall,
            callType = if (isCall && trimmed.contains("video", ignoreCase = true)) "video" else "voice",
            isMissedCall = isCall && trimmed.contains("missed", ignoreCase = true)
        )

        // Optimistic UI update
        _uiState.update { state ->
            val updated = state.conversations.map { c ->
                if (c.id == targetConvId || (recipientId > 0L && c.participant.id == recipientId)) {
                    val hideCallerMissedPreview = optimisticMsg.isCallMessage && optimisticMsg.isMissedCall
                    val preview = if (hideCallerMissedPreview) {
                        latestVisiblePreview(c.messages).ifBlank { sanitizeConversationPreview(c.lastMessage) }
                    } else if (trimmed.isNotBlank()) {
                        sanitizeConversationPreview(trimmed)
                    } else if (attachments.isNotEmpty()) {
                        "📎 ${attachments[0].filename}"
                    } else ""
                    c.copy(
                        lastMessage = preview,
                        lastTimestamp = if (hideCallerMissedPreview) c.lastTimestamp else nowIso,
                        messages = c.messages + optimisticMsg
                    )
                } else c
            }
            state.copy(conversations = updated)
        }

        launchSafe {
            val serverMsg = MessagesApiService.sendMessage(
                senderId = uid,
                recipientId = recipientId,
                textContent = trimmed.takeIf { it.isNotBlank() },
                parentMessageId = replyToId,
                attachments = attachments,
                token = token
            )

            if (serverMsg != null) {
                val mergedAttachments = if (serverMsg.attachments.isNotEmpty() && attachments.isNotEmpty()) {
                    serverMsg.attachments.mapIndexed { idx, sAtt ->
                        val localMatch = attachments.getOrNull(idx)?.localPath
                            ?: attachments.firstOrNull { it.url == sAtt.url }?.localPath
                        if (!localMatch.isNullOrBlank() && sAtt.localPath.isNullOrBlank()) {
                            sAtt.copy(localPath = localMatch)
                        } else {
                            sAtt
                        }
                    }
                } else {
                    serverMsg.attachments
                }
                val finalServerMsg = if (mergedAttachments != serverMsg.attachments) {
                    serverMsg.copy(attachments = mergedAttachments)
                } else {
                    serverMsg
                }
                _uiState.update { state ->
                    val updated = state.conversations.map { c ->
                        if (c.id == targetConvId || (recipientId > 0L && c.participant.id == recipientId)) {
                            val replaced = mergeMessages(
                                c.messages.filterNot { it.id == tempId },
                                listOf(finalServerMsg)
                            )
                            MessagesCache.setCachedMessages(context, uid, recipientId, replaced)
                            c.copy(messages = replaced)
                        } else c
                    }
                    state.copy(conversations = updated)
                }
                refreshConversations(silent = true)
            }
        }
    }

    fun sendAttachmentMessage(convId: String, attachment: ChatAttachment, text: String = "") {
        sendMessage(convId, text, attachments = listOf(attachment))
    }

    fun uploadAndSendFile(convId: String, uri: Uri, text: String = "") {
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        if (uid <= 0L || _uiState.value.isGuest) {
            openAuth("login")
            return
        }

        uploadScope.launch {
            val contentResolver = context.contentResolver
            val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
            val rawName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
            val filename = "upload_${System.currentTimeMillis()}_$rawName"
            val localFile = ChatMediaStorageManager.saveUriToLocal(context, uri, filename, mimeType)
            val isLargeOrVideo = mimeType.startsWith("video/") || (localFile?.length() ?: 0L) > 5L * 1024L * 1024L
            if (isLargeOrVideo) {
                VideoUploadKeepAliveService.startOrUpdate(context, "Sending chat media...", 25)
            }
            try {
                val att = if (localFile != null) {
                    MessagesApiService.uploadAttachmentFromFile(localFile, filename, mimeType, "chat", token)
                } else {
                    MessagesApiService.uploadAttachment(context, uri, "chat", token)
                }
                if (att != null) {
                    if (localFile != null) {
                        ChatMediaStorageManager.registerLocalFile(context, att.url, localFile)
                    }
                    val finalAtt = if (localFile != null) att.copy(localPath = localFile.absolutePath) else att
                    sendMessage(convId, text, attachments = listOf(finalAtt))
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Failed to send attachment. Please check your connection.", Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                if (isLargeOrVideo) {
                    withContext(NonCancellable) {
                        VideoUploadKeepAliveService.stop(context)
                    }
                }
            }
        }
    }

    fun uploadAndSendVoiceNote(convId: String, fileBytes: ByteArray, durationSec: Int) {
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        if (uid <= 0L || _uiState.value.isGuest) {
            openAuth("login")
            return
        }

        uploadScope.launch {
            // Detect format: OGG (OggS magic header 0x4F, 0x67, 0x67, 0x53) or M4A/AAC
            val isOgg = fileBytes.size >= 4 && fileBytes[0] == 0x4F.toByte() && fileBytes[1] == 0x67.toByte()
            val mimeType = if (isOgg) "audio/ogg" else "audio/mp4"
            val extension = if (isOgg) ".ogg" else ".m4a"
            val filename = "voice-${System.currentTimeMillis()}$extension"

            val localFile = ChatMediaStorageManager.saveBytesToLocal(context, fileBytes, filename, mimeType)
            val att = if (localFile != null) {
                MessagesApiService.uploadAttachmentFromFile(
                    file = localFile,
                    filename = filename,
                    mimeType = mimeType,
                    folder = "chat",
                    token = token,
                    durationSeconds = durationSec
                )
            } else {
                MessagesApiService.uploadBytes(
                    bytes = fileBytes,
                    filename = filename,
                    mimeType = mimeType,
                    folder = "chat",
                    token = token,
                    durationSeconds = durationSec
                )
            }
            if (att != null) {
                if (localFile != null) {
                    ChatMediaStorageManager.registerLocalFile(context, att.url, localFile)
                }
                val finalAtt = if (localFile != null) att.copy(localPath = localFile.absolutePath) else att
                sendMessage(convId, "", attachments = listOf(finalAtt))
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Failed to send voice note.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun downloadChatAttachment(attachment: ChatAttachment) {
        val context = getApplication<Application>().applicationContext
        uploadScope.launch {
            val res = ChatMediaStorageManager.downloadAttachment(
                context = context,
                remoteUrl = attachment.url,
                filenameHint = attachment.filename,
                mimeType = attachment.mimeType,
                expectedSizeBytes = attachment.sizeBytes
            )
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                if (err !is CancellationException && err !is IllegalStateException) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Download failed. Tap to retry.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun editChatMessage(convId: String, messageId: String, newText: String) {
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        val trimmed = newText.trim()
        if (trimmed.isBlank()) return

        // Optimistic UI update
        _uiState.update { state ->
            val updated = state.conversations.map { c ->
                if (c.id == convId) {
                    val msgs = c.messages.map { if (it.id == messageId) it.copy(text = trimmed, isEdited = true) else it }
                    val latestPreview = latestVisiblePreview(msgs)
                    c.copy(messages = msgs, lastMessage = latestPreview.ifBlank { sanitizeConversationPreview(c.lastMessage) })
                } else c
            }
            state.copy(conversations = updated)
        }

        val rawId = messageId.toLongOrNull()
        if (rawId != null && rawId > 0) {
            launchSafe {
                MessagesApiService.editMessage(rawId, trimmed, uid, token)
            }
        }
    }

    fun deleteChatMessage(convId: String, messageId: String, deleteForEveryone: Boolean = false) {
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        // Optimistic UI update
        _uiState.update { state ->
            val updated = state.conversations.map { c ->
                if (c.id == convId) {
                    val filtered = c.messages.filterNot { it.id == messageId }
                    val latestPreview = latestVisiblePreview(filtered)
                    c.copy(messages = filtered, lastMessage = latestPreview)
                } else c
            }
            state.copy(conversations = updated)
        }

        val rawId = messageId.toLongOrNull()
        if (rawId != null && rawId > 0) {
            launchSafe {
                MessagesApiService.deleteMessage(rawId, deleteForEveryone, uid, token)
            }
        }
    }

    fun updateChatDraft(convId: String, text: String) {
        _uiState.update { state ->
            val updated = if (text.isEmpty()) {
                state.chatDrafts - convId
            } else {
                state.chatDrafts + (convId to text)
            }
            state.copy(chatDrafts = updated)
        }
    }

    fun clearChatDraft(convId: String) {
        _uiState.update { state ->
            state.copy(
                chatDrafts = state.chatDrafts - convId,
                chatProductDrafts = state.chatProductDrafts - convId
            )
        }
    }

    fun clearChatProductDraft(convId: String) {
        _uiState.update { state ->
            state.copy(chatProductDrafts = state.chatProductDrafts - convId)
        }
    }

    fun startConversationWithUser(user: User, product: Product? = null, initialDraft: String? = null) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val resolvedUser = if (user.id > 0L) {
            user
        } else {
            _uiState.value.users.find {
                (user.username.isNotBlank() && it.username.equals(user.username, ignoreCase = true)) ||
                    it.name.equals(user.name, ignoreCase = true)
            } ?: user
        }

        val existing = _uiState.value.conversations.find {
            (resolvedUser.id > 0L && it.participant.id == resolvedUser.id) ||
                it.participant.name.equals(resolvedUser.name, ignoreCase = true)
        }
        val draftMessage = initialDraft?.takeIf { it.isNotBlank() }
            ?: product?.let { "Hello, I am interested in \"${it.title}\". Is it still available?" }

        val targetConvId = existing?.id ?: "conv_${resolvedUser.id}"

        if (_uiState.value.currentScreen != Screen.MESSAGES) {
            pushBackStackCurrent()
        }

        if (existing != null) {
            _uiState.update { state ->
                state.copy(
                    currentScreen = Screen.MESSAGES,
                    activeConversationId = targetConvId,
                    selectedProductForDetail = null,
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = false,
                    chatDrafts = if (draftMessage != null) state.chatDrafts + (targetConvId to draftMessage) else state.chatDrafts,
                    chatProductDrafts = if (product != null) state.chatProductDrafts + (targetConvId to product) else state.chatProductDrafts
                )
            }
            openConversation(targetConvId)
        } else {
            val newConv = Conversation(
                id = targetConvId,
                participant = resolvedUser,
                lastMessage = "",
                lastTimestamp = "Just now",
                unreadCount = 0,
                messages = emptyList(),
                rawConversationId = 0L
            )
            _uiState.update { state ->
                val remaining = state.conversations.filter {
                    !(resolvedUser.id > 0L && it.participant.id == resolvedUser.id) &&
                        !it.participant.name.equals(resolvedUser.name, ignoreCase = true)
                }
                state.copy(
                    conversations = listOf(newConv) + remaining,
                    activeConversationId = newConv.id,
                    currentScreen = Screen.MESSAGES,
                    selectedProductForDetail = null,
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = false,
                    chatDrafts = if (draftMessage != null) state.chatDrafts + (targetConvId to draftMessage) else state.chatDrafts,
                    chatProductDrafts = if (product != null) state.chatProductDrafts + (targetConvId to product) else state.chatProductDrafts
                )
            }
            openConversation(targetConvId)
        }
    }

    // ==========================================
    // CALL MANAGEMENT (VOICE & VIDEO)
    // ==========================================

    fun startCall(peer: User, mode: String) {
        val uid = _uiState.value.currentUser.id
        if (uid <= 0L || _uiState.value.isGuest) {
            openAuth("login")
            return
        }
        if (_uiState.value.activeCall != null) return

        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        val pendingCallId = "pending_${System.currentTimeMillis()}_${uid}_${peer.id}"

        _uiState.update { state ->
            if (state.activeCall != null) return@update state
            state.copy(
                activeCall = ActiveCallState(
                    callId = pendingCallId,
                    peerId = peer.id,
                    peerName = peer.name,
                    peerAvatar = peer.profileImageUrl,
                    mode = mode,
                    phase = "outgoing",
                    isInitiator = true,
                    seconds = 0
                )
            )
        }

        launchSafe {
            var realCallId = MessagesApiService.createCall(peer.id, mode, uid, token)
            if (realCallId.isNullOrBlank()) {
                delay(250)
                realCallId = MessagesApiService.createCall(peer.id, mode, uid, token)
            }

            if (realCallId.isNullOrBlank()) {
                if (_uiState.value.activeCall?.callId == pendingCallId) {
                    endCallInternal(logMissed = false)
                }
                android.widget.Toast.makeText(
                    context,
                    "Could not start call. Please try again.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return@launchSafe
            }

            // If user already hung up while call setup was in flight, cancel on server and exit cleanly.
            val current = _uiState.value.activeCall
            if (current == null || current.callId != pendingCallId) {
                MessagesApiService.sendSignalWithRetry(
                    callId = realCallId,
                    toUserId = peer.id,
                    type = "hangup",
                    payload = null,
                    userId = uid,
                    token = token,
                    maxAttempts = 2
                )
                return@launchSafe
            }

            _uiState.update { state ->
                val active = state.activeCall
                if (active != null && active.callId == pendingCallId) {
                    state.copy(activeCall = active.copy(callId = realCallId))
                } else {
                    state
                }
            }

            startCallPolling(realCallId, peer.id)
            MessagesApiService.sendSignalWithRetry(
                callId = realCallId,
                toUserId = peer.id,
                type = "offer",
                payload = null,
                userId = uid,
                token = token,
                maxAttempts = 2
            )
        }
    }

    fun acceptIncomingCall() {
        val call = _uiState.value.activeCall ?: return
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        IncomingRingtonePlayer.stop()
        IncomingCallNotificationManager.dismiss(context)
        markCallHandled(call.callId)

        val wasAlreadyActive = call.phase == "active"
        _uiState.update { state ->
            val cur = state.activeCall ?: return@update state
            state.copy(activeCall = cur.copy(phase = "active"))
        }
        if (!wasAlreadyActive) {
            startCallTimer()
        }
        startCallPolling(call.callId, call.peerId)

        launchSafe {
            MessagesApiService.sendSignalWithRetry(
                callId = call.callId,
                toUserId = call.peerId,
                type = "accept",
                payload = null,
                userId = uid,
                token = token,
                maxAttempts = 3
            )
        }
    }

    fun declineIncomingCall() {
        val call = _uiState.value.activeCall ?: return
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        endCallInternal(logMissed = false)

        if (!call.callId.startsWith("pending_")) {
            launchSafe {
                MessagesApiService.sendSignalWithRetry(
                    callId = call.callId,
                    toUserId = call.peerId,
                    type = "decline",
                    payload = null,
                    userId = uid,
                    token = token,
                    maxAttempts = 2
                )
            }
        }
    }

    fun hangupCall() {
        val call = _uiState.value.activeCall ?: return
        val uid = _uiState.value.currentUser.id
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        val wasOutgoingMissed = call.isInitiator && call.phase != "active" && !call.callId.startsWith("pending_")
        endCallInternal(logMissed = wasOutgoingMissed)

        if (!call.callId.startsWith("pending_")) {
            launchSafe {
                MessagesApiService.sendSignalWithRetry(
                    callId = call.callId,
                    toUserId = call.peerId,
                    type = "hangup",
                    payload = null,
                    userId = uid,
                    token = token,
                    maxAttempts = 2
                )
            }
        }
    }

    private fun endCallInternal(logMissed: Boolean = false) {
        val call = _uiState.value.activeCall
        callEventPollJob?.cancel()
        callEventPollJob = null
        callTimerJob?.cancel()
        callTimerJob = null

        val context = getApplication<Application>().applicationContext
        IncomingRingtonePlayer.stop()
        IncomingCallNotificationManager.dismiss(context)
        if (call != null) {
            markCallHandled(call.callId)
        }

        if (call != null && logMissed && call.isInitiator) {
            val conv = _uiState.value.conversations.find { it.participant.id == call.peerId }
            val convId = conv?.id ?: "conv_${call.peerId}"
            val text = if (call.mode == "video") "Missed video call" else "Missed voice call"
            sendMessage(convId, text)
        }

        _uiState.update { it.copy(activeCall = null) }
    }

    private fun startCallTimer() {
        if (callTimerJob?.isActive == true) return
        callTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _uiState.update { state ->
                    val cur = state.activeCall ?: return@update state
                    if (cur.phase != "active") return@update state
                    state.copy(activeCall = cur.copy(seconds = cur.seconds + 1))
                }
            }
        }
    }

    private fun startCallPolling(callId: String, peerId: Long) {
        if (callId.isBlank() || callId.startsWith("pending_")) return
        callEventPollJob?.cancel()
        callEventPollJob = viewModelScope.launch {
            var cursor = 0L
            val uid = _uiState.value.currentUser.id
            val context = getApplication<Application>().applicationContext
            val token = UserSessionManager.getAuthToken(context)
            val ringStartedAtMs = System.currentTimeMillis()

            fun transitionToActive() {
                val cur = _uiState.value.activeCall ?: return
                if (cur.callId != callId) return
                IncomingRingtonePlayer.stop()
                IncomingCallNotificationManager.dismiss(context)
                val transitioned = cur.phase != "active"
                if (transitioned) {
                    _uiState.update { state ->
                        val active = state.activeCall ?: return@update state
                        if (active.callId == callId && active.phase != "active") {
                            state.copy(activeCall = active.copy(phase = "active"))
                        } else {
                            state
                        }
                    }
                    startCallTimer()
                }
            }

            while (true) {
                val currentCall = _uiState.value.activeCall ?: break
                if (currentCall.callId != callId) break

                try {
                    val pollResult = MessagesApiService.pollCallState(callId, cursor, uid, token)
                    cursor = pollResult.nextCursor

                    val status = pollResult.callStatus
                    when {
                        IncomingCallCoordinator.isAcceptSignalType(status) -> {
                            transitionToActive()
                        }
                        IncomingCallCoordinator.isDeclineSignalType(status) -> {
                            endCallInternal(logMissed = currentCall.isInitiator)
                            break
                        }
                        IncomingCallCoordinator.isTerminalSignalType(status) -> {
                            endCallInternal(logMissed = false)
                            break
                        }
                    }

                    var terminated = false
                    for (ev in pollResult.events) {
                        val evType = ev.type
                        when {
                            IncomingCallCoordinator.isAcceptSignalType(evType) -> {
                                transitionToActive()
                            }
                            evType.equals("ice", ignoreCase = true) ||
                                evType.equals("connecting", ignoreCase = true) -> {
                                val latest = _uiState.value.activeCall
                                if (latest != null && latest.callId == callId && latest.phase == "outgoing") {
                                    _uiState.update { state ->
                                        val active = state.activeCall ?: return@update state
                                        if (active.callId == callId && active.phase == "outgoing") {
                                            state.copy(activeCall = active.copy(phase = "connecting"))
                                        } else {
                                            state
                                        }
                                    }
                                }
                            }
                            IncomingCallCoordinator.isDeclineSignalType(evType) -> {
                                endCallInternal(logMissed = currentCall.isInitiator)
                                terminated = true
                                break
                            }
                            IncomingCallCoordinator.isTerminalSignalType(evType) -> {
                                endCallInternal(logMissed = false)
                                terminated = true
                                break
                            }
                        }
                    }
                    if (terminated) break
                } catch (_: Exception) {
                    // ignore transient network errors and retry on next poll tick
                }

                val latestAfterPoll = _uiState.value.activeCall ?: break
                if (latestAfterPoll.callId != callId) break
                if (latestAfterPoll.isInitiator &&
                    latestAfterPoll.phase != "active" &&
                    System.currentTimeMillis() - ringStartedAtMs >= 45_000L
                ) {
                    MessagesApiService.sendSignalWithRetry(
                        callId = callId,
                        toUserId = peerId,
                        type = "timeout",
                        payload = null,
                        userId = uid,
                        token = token,
                        maxAttempts = 2
                    )
                    endCallInternal(logMissed = true)
                    break
                }

                val nextDelayMs = if (_uiState.value.activeCall?.phase == "active") 1200L else 400L
                delay(nextDelayMs)
            }
        }
    }

    private var notificationsPollJob: Job? = null

    fun startNotificationsPolling() {
        notificationsPollJob?.cancel()
        notificationsPollJob = viewModelScope.launch {
            while (true) {
                AppForegroundState.awaitForeground()
                delay(90_000L) // Foreground-only 90s check (instant refresh when bell is opened)
                AppForegroundState.awaitForeground()
                val curUid = _uiState.value.currentUser.id
                if (curUid > 0L && _uiState.value.isLoggedIn && !_uiState.value.isGuest) {
                    refreshNotifications(silent = true)
                }
            }
        }
    }

    fun stopNotificationsPolling() {
        notificationsPollJob?.cancel()
        notificationsPollJob = null
    }

    fun refreshNotifications(silent: Boolean = false) {
        val curUid = _uiState.value.currentUser.id
        if (curUid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        if (!silent) {
            _uiState.update { it.copy(isNotificationsLoading = true) }
        }

        val existingCount = _uiState.value.notifications.size
        val fetchLimit = if (silent && existingCount > 10) existingCount else 10

        viewModelScope.launch {
            try {
                val liveNotifs = NotificationsApiService.fetchNotifications(
                    userId = curUid,
                    token = token,
                    knownUsers = _uiState.value.users,
                    knownGroups = _uiState.value.groups,
                    limit = fetchLimit,
                    offset = 0
                )
                SmartNavigationCache.cacheNotifications(curUid, liveNotifs)
                _uiState.update { state ->
                    state.copy(
                        notifications = liveNotifs,
                        isNotificationsLoading = false,
                        hasMoreNotifications = if (silent && existingCount > 10) {
                            state.hasMoreNotifications
                        } else {
                            liveNotifs.size >= 10
                        }
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.update { it.copy(isNotificationsLoading = false) }
            }
        }
    }

    fun loadMoreNotifications() {
        val curUid = _uiState.value.currentUser.id
        if (curUid <= 0L || _uiState.value.isGuest) return
        if (_uiState.value.isLoadingMoreNotifications) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)

        val currentOffset = _uiState.value.notifications.size
        _uiState.update { it.copy(isLoadingMoreNotifications = true) }

        viewModelScope.launch {
            try {
                val liveNotifs = NotificationsApiService.fetchNotifications(
                    userId = curUid,
                    token = token,
                    knownUsers = _uiState.value.users,
                    knownGroups = _uiState.value.groups,
                    limit = 5,
                    offset = currentOffset
                )
                if (liveNotifs.isNotEmpty()) {
                    _uiState.update { state ->
                        val existingIds = state.notifications.map { it.id }.toSet()
                        val newItems = liveNotifs.filter { !existingIds.contains(it.id) }
                        if (newItems.isEmpty()) {
                            state.copy(
                                hasMoreNotifications = false,
                                isLoadingMoreNotifications = false
                            )
                        } else {
                            val combined = state.notifications + newItems
                            SmartNavigationCache.cacheNotifications(curUid, combined)
                            state.copy(
                                notifications = combined,
                                hasMoreNotifications = liveNotifs.size >= 5,
                                isLoadingMoreNotifications = false
                            )
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            hasMoreNotifications = false,
                            isLoadingMoreNotifications = false
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.update {
                    it.copy(
                        isLoadingMoreNotifications = false
                    )
                }
            }
        }
    }

    fun markNotificationsAsRead() {
        val curUid = _uiState.value.currentUser.id
        _uiState.update { state ->
            state.copy(
                notifications = state.notifications.map { it.copy(isRead = true) }
            )
        }
        if (curUid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        viewModelScope.launch {
            NotificationsApiService.markAllAsRead(curUid, token)
        }
    }

    fun markNotificationRead(id: String, isRead: Boolean = true) {
        val curUid = _uiState.value.currentUser.id
        _uiState.update { state ->
            state.copy(
                notifications = state.notifications.map {
                    if (it.id == id) it.copy(isRead = isRead) else it
                }
            )
        }
        if (isRead && curUid > 0L && !_uiState.value.isGuest) {
            val context = getApplication<Application>().applicationContext
            val token = UserSessionManager.getAuthToken(context)
            viewModelScope.launch {
                NotificationsApiService.markOneAsRead(id, curUid, token)
            }
        }
    }

    fun deleteNotification(id: String) {
        val curUid = _uiState.value.currentUser.id
        val snapshot = _uiState.value.notifications
        _uiState.update { state ->
            state.copy(
                notifications = state.notifications.filter { it.id != id }
            )
        }
        if (curUid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        viewModelScope.launch {
            val success = NotificationsApiService.deleteNotification(id, curUid, token)
            if (!success) {
                // If remote deletion failed, restore local state
                _uiState.update { it.copy(notifications = snapshot) }
            }
        }
    }

    fun acceptGroupInvite(notificationId: String, groupId: Long?) {
        val curUid = _uiState.value.currentUser.id
        val notif = _uiState.value.notifications.find { it.id == notificationId }
        val targetGroupId = groupId ?: notif?.groupId ?: notif?.entityId ?: 0L
        val inviteId = notif?.inviteId ?: 0L

        _uiState.update { state ->
            state.copy(
                notifications = state.notifications.map {
                    if (it.id == notificationId) it.copy(isRead = true) else it
                }
            )
        }

        if (curUid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        viewModelScope.launch {
            val ok = NotificationsApiService.respondGroupInvite(
                inviteId = inviteId,
                groupId = targetGroupId,
                userId = curUid,
                status = "accepted",
                token = token
            )
            if (ok) {
                refreshGroups()
            }
        }
    }

    fun declineGroupInvite(notificationId: String, groupId: Long?) {
        val curUid = _uiState.value.currentUser.id
        val notif = _uiState.value.notifications.find { it.id == notificationId }
        val targetGroupId = groupId ?: notif?.groupId ?: notif?.entityId ?: 0L
        val inviteId = notif?.inviteId ?: 0L

        _uiState.update { state ->
            state.copy(
                notifications = state.notifications.map {
                    if (it.id == notificationId) it.copy(isRead = true) else it
                }
            )
        }

        if (curUid <= 0L || _uiState.value.isGuest) return
        val context = getApplication<Application>().applicationContext
        val token = UserSessionManager.getAuthToken(context)
        viewModelScope.launch {
            NotificationsApiService.respondGroupInvite(
                inviteId = inviteId,
                groupId = targetGroupId,
                userId = curUid,
                status = "declined",
                token = token
            )
        }
    }

    fun openNotification(notification: Notification) {
        if (!notification.isRead) {
            markNotificationRead(notification.id, true)
        }
        setShowNotificationsOverlay(false)

        val entityType = notification.entityType.lowercase(java.util.Locale.ROOT)
        val rawType = notification.rawType.lowercase(java.util.Locale.ROOT)
        val lowerContent = notification.content.lowercase(java.util.Locale.ROOT)
        val entityId = notification.entityId

        val isCommentAction = rawType in listOf("discuss", "comment", "reply", "comment_reply", "post_comment", "mention") ||
            rawType.contains("comment") || rawType.contains("discuss") || rawType.contains("reply") ||
            notification.type == NotificationType.COMMENT ||
            lowerContent.contains("discussed") || lowerContent.contains("commented") || lowerContent.contains("replied")

        val isReactionOrShareAction = rawType in listOf("react", "reaction", "like", "share", "post_reaction", "like_post") ||
            rawType.contains("react") || rawType.contains("like") ||
            notification.type in listOf(NotificationType.REACTION, NotificationType.LIKE, NotificationType.SHARE) ||
            lowerContent.contains("reacted") || lowerContent.contains("liked") || lowerContent.contains("loved") || lowerContent.contains("shared")

        val resolvedReactionOrActionType = when {
            rawType == "share" || notification.type == NotificationType.SHARE || lowerContent.contains("shared") -> "share"
            notification.reactionType.isNotBlank() -> notification.reactionType
            else -> null
        }

        val postTarget = NotificationPostTarget(
            mode = if (isCommentAction) NotificationPostMode.FOCUS_COMMENT else NotificationPostMode.VIEW_POST_TOP,
            actorId = notification.user.id.takeIf { it > 0L },
            actorName = notification.user.name.takeIf { it.isNotBlank() },
            reactionType = resolvedReactionOrActionType,
            commentId = notification.commentId,
            commentPreview = notification.previewText?.takeIf { it.isNotBlank() }
        )

        fun openPostWithTarget(targetPost: Post) {
            _uiState.update {
                it.copy(
                    selectedPostForComments = targetPost,
                    notificationPostTarget = postTarget
                )
            }
            setSelectedPostForComments(targetPost, preserveNotificationTarget = true)
        }

        when {
            // 1. Group / Group Invite / Group Post
            entityType == "group" || entityType == "group_invite" || rawType == "group_invite" || rawType == "group_request" -> {
                val targetGroupId = notification.groupId ?: entityId
                if (targetGroupId != null && targetGroupId > 0L) {
                    setActiveGroupId(targetGroupId)
                    setScreen(Screen.GROUPS)
                } else {
                    setScreen(Screen.GROUPS)
                }
            }
            entityType == "group_post" -> {
                val targetGroupId = notification.groupId
                if (targetGroupId != null && targetGroupId > 0L) {
                    setActiveGroupId(targetGroupId)
                    setScreen(Screen.GROUPS)
                } else {
                    setScreen(Screen.GROUPS)
                }
                if (entityId != null && entityId > 0L && (isCommentAction || isReactionOrShareAction)) {
                    val foundPost = _uiState.value.posts.find { it.id == entityId }
                        ?: _uiState.value.userProfilePosts.values.flatten().find { it.id == entityId }
                        ?: SmartNavigationCache.getPost(entityId)?.data
                    if (foundPost != null) {
                        openPostWithTarget(foundPost)
                    } else {
                        val curUid = _uiState.value.currentUser.id
                        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
                        navigationController.navigate(
                            destinationType = DestinationType.POST,
                            hasCachedData = false,
                            onFetchData = { reportProgress ->
                                val fetched = PostsApiService.fetchPostById(entityId, curUid, token)
                                reportProgress(0.82f)
                                fetched?.let { enrichPostsWithAuthors(listOf(it), _uiState.value.users).firstOrNull() ?: it }
                            },
                            onCommit = { enriched ->
                                SmartNavigationCache.cachePost(enriched)
                                openPostWithTarget(enriched)
                            }
                        )
                    }
                }
            }
            // 2. Event
            entityType == "event" || rawType == "going" || rawType == "interested" -> {
                setScreen(Screen.EVENTS)
            }
            // 3. Product / Marketplace
            entityType == "product" || rawType == "product" -> {
                if (entityId != null && entityId > 0L) {
                    openProductById(entityId)
                } else {
                    setScreen(Screen.MARKETPLACE)
                }
            }
            // 4. Song / Music
            entityType == "song" || rawType == "song" || notification.type == NotificationType.MUSIC -> {
                setScreen(Screen.MUSIC)
            }
            // 5. Reel / Video
            entityType == "reel" || entityType == "video" -> {
                if (entityId != null && entityId > 0L && (isCommentAction || isReactionOrShareAction)) {
                    val foundVideo = _uiState.value.videoPosts.find { it.id == entityId }
                        ?: _uiState.value.posts.find { it.id == entityId }
                        ?: _uiState.value.userProfilePosts.values.flatten().find { it.id == entityId }
                        ?: SmartNavigationCache.getPost(entityId)?.data
                    if (foundVideo != null) {
                        if (isCommentAction) {
                            openPostWithTarget(foundVideo)
                        } else {
                            openVideoReel(foundVideo)
                        }
                    } else {
                        val curUid = _uiState.value.currentUser.id
                        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
                        navigationController.navigate(
                            destinationType = if (isCommentAction) DestinationType.COMMENTS else DestinationType.REELS,
                            hasCachedData = false,
                            onFetchData = { reportProgress ->
                                val fetched = PostsApiService.fetchPostById(entityId, curUid, token)
                                reportProgress(0.82f)
                                fetched?.let { enrichPostsWithAuthors(listOf(it), _uiState.value.users).firstOrNull() ?: it }
                            },
                            onCommit = { enriched ->
                                SmartNavigationCache.cachePost(enriched)
                                if (isCommentAction) {
                                    openPostWithTarget(enriched)
                                } else {
                                    openVideoReel(enriched)
                                }
                            },
                            onUnavailableOrError = {
                                setScreen(Screen.REELS)
                            }
                        )
                    }
                } else {
                    setScreen(Screen.REELS)
                }
            }
            // 6. Direct Message
            rawType == "message" || notification.type == NotificationType.MESSAGE -> {
                if (notification.user.id > 0L) {
                    startConversationWithUser(notification.user)
                }
            }
            // 7. Post / Comments / Reactions / Shares
            entityType == "post" || entityType == "feed" || entityType == "status" || entityType == "photo" ||
                isCommentAction || isReactionOrShareAction -> {
                if (entityId != null && entityId > 0L) {
                    val targetPost = _uiState.value.posts.find { it.id == entityId }
                        ?: _uiState.value.videoPosts.find { it.id == entityId }
                        ?: _uiState.value.userProfilePosts.values.flatten().find { it.id == entityId }
                        ?: SmartNavigationCache.getPost(entityId)?.data
                    if (targetPost != null) {
                        openPostWithTarget(targetPost)
                    } else {
                        val curUid = _uiState.value.currentUser.id
                        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
                        navigationController.navigate(
                            destinationType = if (isCommentAction) DestinationType.COMMENTS else DestinationType.POST,
                            hasCachedData = false,
                            onFetchData = { reportProgress ->
                                val fetched = PostsApiService.fetchPostById(entityId, curUid, token)
                                reportProgress(0.84f)
                                fetched?.let { enrichPostsWithAuthors(listOf(it), _uiState.value.users).firstOrNull() ?: it }
                            },
                            onCommit = { enriched ->
                                SmartNavigationCache.cachePost(enriched)
                                openPostWithTarget(enriched)
                            },
                            onUnavailableOrError = {
                                if (notification.user.id > 0L) {
                                    openUserProfileById(notification.user.id)
                                } else {
                                    setScreen(Screen.FEED)
                                }
                            }
                        )
                    }
                } else if (notification.user.id > 0L && (entityType == "profile" || rawType == "follow")) {
                    openUserProfileById(notification.user.id)
                } else {
                    setScreen(Screen.FEED)
                }
            }
            // 8. Profile / Follow / Default
            notification.user.id > 0L -> {
                openUserProfileById(notification.user.id)
            }
            else -> {
                setScreen(Screen.FEED)
            }
        }
    }

    fun updateBio(newBio: String) {
        _uiState.update { state ->
            val updatedUser = state.currentUser.copy(bio = newBio.trim())
            state.copy(
                currentUser = updatedUser,
                selectedUserProfile = if (state.selectedUserProfile?.id == updatedUser.id) updatedUser else state.selectedUserProfile
            )
        }
    }

    fun updateCoverImage(uri: Uri) {
        val current = _uiState.value.currentUser
        val previousCover = current.coverImageUrl
        // 1. Instant optimistic display (0ms)
        val previewUrl = uri.toString()
        val optimUser = current.copy(coverImageUrl = previewUrl)
        _uiState.update { state ->
            val updatedUsers = state.users.map { if (it.id == optimUser.id) optimUser else it }
            state.copy(
                currentUser = optimUser,
                users = updatedUsers,
                selectedUserProfile = if (state.selectedUserProfile?.id == optimUser.id) optimUser else state.selectedUserProfile
            )
        }

        launchSafe {
            try {
                val context = getApplication<Application>()
                // 2. Compress and 3. Upload to covers folder
                val finalUrl = MediaUploadHelper.uploadCoverImage(context, uri)
                if (finalUrl.isNullOrBlank()) {
                    // Revert if failed
                    _uiState.update { state ->
                        val reverted = state.currentUser.copy(coverImageUrl = previousCover)
                        val revertedUsers = state.users.map { if (it.id == reverted.id) reverted else it }
                        state.copy(
                            currentUser = reverted,
                            users = revertedUsers,
                            selectedUserProfile = if (state.selectedUserProfile?.id == reverted.id) reverted else state.selectedUserProfile
                        )
                    }
                    return@launchSafe
                }

                // 4. Update user record in database
                UserApiService.updateUserDetails(current.id, mapOf("cover_image_url" to finalUrl))

                // 5. Update state with final URL and cache in session
                val finalUser = _uiState.value.currentUser.copy(coverImageUrl = finalUrl)
                _uiState.update { state ->
                    val finalUsers = state.users.map { if (it.id == finalUser.id) finalUser else it }
                    state.copy(
                        currentUser = finalUser,
                        users = finalUsers,
                        selectedUserProfile = if (state.selectedUserProfile?.id == finalUser.id) finalUser else state.selectedUserProfile
                    )
                }
                UserSessionManager.saveUser(context, finalUser)
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.update { state ->
                    val reverted = state.currentUser.copy(coverImageUrl = previousCover)
                    val revertedUsers = state.users.map { if (it.id == reverted.id) reverted else it }
                    state.copy(
                        currentUser = reverted,
                        users = revertedUsers,
                        selectedUserProfile = if (state.selectedUserProfile?.id == reverted.id) reverted else state.selectedUserProfile
                    )
                }
            }
        }
    }

    fun updateUserDetails(
        bio: String,
        work: String,
        education: String,
        location: String,
        website: String,
        coverImageUrl: String? = null,
        profileImageUrl: String? = null
    ) {
        val current = _uiState.value.currentUser
        val updatedUser = current.copy(
            bio = bio.trim(),
            work = work.trim(),
            education = education.trim(),
            location = location.trim(),
            website = website.trim(),
            coverImageUrl = coverImageUrl ?: current.coverImageUrl,
            profileImageUrl = profileImageUrl ?: current.profileImageUrl
        )
        _uiState.update { state ->
            val updatedUsers = state.users.map { if (it.id == updatedUser.id) updatedUser else it }
            state.copy(
                currentUser = updatedUser,
                users = updatedUsers,
                selectedUserProfile = if (state.selectedUserProfile?.id == updatedUser.id) updatedUser else state.selectedUserProfile
            )
        }
        val context = getApplication<Application>()
        UserSessionManager.saveUser(context, updatedUser)
        launchSafe {
            val payload = mutableMapOf<String, Any?>(
                "bio" to bio.trim(),
                "work" to work.trim(),
                "education" to education.trim(),
                "location" to location.trim(),
                "website" to website.trim()
            )
            if (coverImageUrl != null) payload["cover_image_url"] = coverImageUrl
            if (profileImageUrl != null) payload["profile_image_url"] = profileImageUrl
            UserApiService.updateUserDetails(current.id, payload)
        }
    }

    fun updateFullProfileDetails(
        name: String,
        bio: String,
        work: String,
        education: String,
        location: String,
        website: String,
        gender: String,
        birthDate: String
    ) {
        _uiState.update { state ->
            val updatedUser = state.currentUser.copy(
                name = name.ifBlank { state.currentUser.name }.trim(),
                bio = bio.trim(),
                work = work.trim(),
                education = education.trim(),
                location = location.trim(),
                website = website.trim(),
                gender = gender.trim(),
                birthDate = birthDate.trim().ifBlank { state.currentUser.birthDate }
            )
            val updatedUsers = state.users.map { if (it.id == updatedUser.id) updatedUser else it }
            state.copy(
                currentUser = updatedUser,
                users = updatedUsers,
                selectedUserProfile = if (state.selectedUserProfile?.id == updatedUser.id) updatedUser else state.selectedUserProfile
            )
        }
    }

    fun changePassword(current: String, new: String): Boolean {
        return true
    }

    fun deleteAccount() {
        _uiState.update { state ->
            val deletedUser = state.currentUser.copy(isDeleted = true, name = "[Deleted User]")
            state.copy(
                currentUser = deletedUser,
                currentScreen = Screen.FEED
            )
        }
    }

    fun openUserProfile(user: User, tab: String = "Posts") {
        // Close any open discussion/comment modal immediately so profile navigation is never blocked behind it
        if (_uiState.value.selectedPostForComments != null) {
            _uiState.update { it.copy(selectedPostForComments = null) }
        }
        if (_uiState.value.songs.isEmpty() || tab == "Music") {
            refreshLiveSongs()
        }
        if (_uiState.value.products.isEmpty() || tab == "Market") {
            refreshLiveProducts()
        }
        val currentState = _uiState.value
        if (currentState.currentScreen == Screen.PROFILE && currentState.selectedUserProfile?.id == user.id) {
            _uiState.update { it.copy(selectedUserProfileTab = tab, selectedPostForComments = null) }
            return
        }
        val cachedPostsEntry = SmartNavigationCache.getProfilePosts(user.id)
        val cachedPosts = cachedPostsEntry?.data ?: currentState.userProfilePosts[user.id]
        val hasCachedProfile = cachedPosts != null || SmartNavigationCache.hasVisited("profile:${user.id}")

        val commitProfile: (User, List<Post>?) -> Unit = { resolvedUser, fetchedPosts ->
            SmartNavigationCache.cacheProfile(resolvedUser)
            val flaggedPosts = fetchedPosts?.let { applySavedFlags(it, _uiState.value.savedPostIds) }
            if (flaggedPosts != null) {
                SmartNavigationCache.cacheProfilePosts(resolvedUser.id, flaggedPosts)
            }
            pushBackStackCurrent()
            _uiState.update { state ->
                val syncedPosts = flaggedPosts?.let { applySavedFlags(it, state.savedPostIds) }
                val updatedMap = if (syncedPosts != null) {
                    state.userProfilePosts + (resolvedUser.id to syncedPosts)
                } else {
                    state.userProfilePosts
                }
                state.copy(
                    selectedUserProfile = resolvedUser,
                    selectedUserProfileTab = tab,
                    selectedPostForComments = null,
                    currentScreen = Screen.PROFILE,
                    userProfilePosts = updatedMap,
                    users = (state.users.map { if (it.id == resolvedUser.id) resolvedUser else it } +
                        if (state.users.none { it.id == resolvedUser.id }) listOf(resolvedUser) else emptyList()),
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = false
                )
            }
        }

        navigationController.navigate(
            destinationType = DestinationType.PROFILE,
            hasCachedData = hasCachedProfile,
            showBriefLoaderWhenCached = true,
            onCachedCommit = {
                val bestUser = SmartNavigationCache.getProfile(user.id)?.data ?: user
                commitProfile(bestUser, cachedPosts)
            },
            onBackgroundRefresh = {
                val isFresh = cachedPostsEntry?.isFresh() == true
                if (!isFresh) {
                    fetchUserProfilePosts(user.id, showLoadingIndicator = false)
                } else {
                    hydrateProfilePostReactionsIfNeeded(user.id, cachedPosts.orEmpty(), activeViewerIdOrNull())
                }
                val followData = UserApiService.fetchUserFollowData(user.id)
                if (followData != null) {
                    applyFollowDataToProfile(user.id, followData)
                }
            },
            onFetchData = { reportProgress ->
                val viewerId = activeViewerIdOrNull()
                val posts = PostsApiService.fetchUserPosts(user.id, viewerId = viewerId)
                val enriched = mergeKnownFeedReactionsIntoProfilePosts(
                    enrichPostsWithAuthors(posts, _uiState.value.users)
                )
                reportProgress(0.65f)
                val followData = UserApiService.fetchUserFollowData(user.id)
                val currentUid = _uiState.value.currentUser.id
                val finalUser = if (followData != null) {
                    user.copy(
                        followersCount = followData.followers.size,
                        followingCount = followData.following.size,
                        isFollowing = followData.followers.contains(currentUid)
                    )
                } else user
                reportProgress(0.90f)
                Pair(finalUser, enriched)
            },
            onCommit = { (finalUser, enriched) ->
                commitProfile(finalUser, enriched)
                hydrateProfilePostReactionsIfNeeded(finalUser.id, enriched, activeViewerIdOrNull())
            },
            onUnavailableOrError = {
                commitProfile(user, cachedPosts)
            }
        )
    }

    private fun applyFollowDataToProfile(userId: Long, followData: FollowDataResult) {
        val currentUid = _uiState.value.currentUser.id
        val exactFollowerIds = followData.followers.filter { it > 0L && it != userId }.distinct()
        val isF = exactFollowerIds.contains(currentUid)
        _uiState.update { state ->
            val updatedProfile = if (state.selectedUserProfile?.id == userId) {
                state.selectedUserProfile?.copy(
                    followersCount = exactFollowerIds.size,
                    followingCount = followData.following.size,
                    isFollowing = isF
                )
            } else state.selectedUserProfile
            updatedProfile?.let { SmartNavigationCache.cacheProfile(it) }

            val mergedUsers = if (followData.followerUsers.isNotEmpty()) {
                val existingIds = state.users.map { it.id }.toSet()
                state.users + followData.followerUsers.filter { it.id !in existingIds }
            } else {
                state.users
            }

            state.copy(
                selectedUserProfile = updatedProfile,
                userProfileFollowerIds = state.userProfileFollowerIds + (userId to exactFollowerIds),
                users = mergedUsers.map {
                    if (it.id == userId) it.copy(
                        followersCount = exactFollowerIds.size,
                        followingCount = followData.following.size,
                        isFollowing = isF
                    ) else it
                }
            )
        }
    }

    private fun buildKnownUsersMap(state: FeatheredUiState): Map<Long, User> {
        val map = LinkedHashMap<Long, User>()
        fun putIfBetter(u: User) {
            if (u.id <= 0L) return
            val existing = map[u.id]
            if (existing == null) {
                map[u.id] = u
            } else {
                map[u.id] = existing.copy(
                    name = existing.name.ifBlank { u.name },
                    username = existing.username.ifBlank { u.username },
                    profileImageUrl = existing.profileImageUrl.ifBlank { u.profileImageUrl },
                    location = existing.location.ifBlank { u.location },
                    birthDate = existing.birthDate?.takeIf { it.isNotBlank() } ?: u.birthDate?.takeIf { it.isNotBlank() },
                    isVerified = existing.isVerified || u.isVerified,
                    isFollowing = existing.isFollowing || u.isFollowing
                )
            }
        }
        if (state.currentUser.id > 0L) putIfBetter(state.currentUser)
        state.selectedUserProfile?.let(::putIfBetter)
        state.users.forEach(::putIfBetter)
        state.discoverProfiles.forEach(::putIfBetter)
        state.followingUsers.forEach { putIfBetter(it.copy(isFollowing = true)) }
        state.peopleYouMayKnow.forEach(::putIfBetter)
        state.userProfileFollowers.values.flatten().forEach(::putIfBetter)
        state.birthdayFollowerUsers.forEach(::putIfBetter)
        state.posts.forEach { putIfBetter(it.author) }
        state.videoPosts.forEach { putIfBetter(it.author) }
        state.conversations.forEach { putIfBetter(it.participant) }
        return map
    }

    private fun collectViewerFollowingIds(state: FeatheredUiState): Set<Long> {
        val ids = HashSet<Long>()
        state.followingUsers.forEach { if (it.id > 0L) ids.add(it.id) }
        state.users.forEach { if (it.id > 0L && it.isFollowing) ids.add(it.id) }
        state.discoverProfiles.forEach { if (it.id > 0L && it.isFollowing) ids.add(it.id) }
        state.peopleYouMayKnow.forEach { if (it.id > 0L && it.isFollowing) ids.add(it.id) }
        state.userProfileFollowers.values.flatten().forEach { if (it.id > 0L && it.isFollowing) ids.add(it.id) }
        return ids
    }

    /**
     * Loads the exact followers of [profileUserId] from /api/user-follows/list?userId={profileUserId}
     * and resolves only the initial batch of 5 follower profiles (saving DB & bandwidth).
     */
    fun loadProfileFollowers(profileUserId: Long, forceRefresh: Boolean = false) {
        if (profileUserId <= 0L) return
        val snapshot = _uiState.value
        if (snapshot.loadingProfileFollowersForId == profileUserId) return

        val existingIds = snapshot.userProfileFollowerIds[profileUserId]
        val existingLoaded = snapshot.userProfileFollowers[profileUserId]
        if (!forceRefresh && existingIds != null && existingLoaded != null &&
            existingLoaded.size >= minOf(5, existingIds.size)
        ) {
            return
        }

        _uiState.update { it.copy(loadingProfileFollowersForId = profileUserId) }

        launchSafe {
            try {
                val context = getApplication<Application>().applicationContext
                val token = UserSessionManager.getAuthToken(context)

                val followData = if (forceRefresh || existingIds == null) {
                    UserApiService.fetchUserFollowData(profileUserId)
                } else null

                val exactFollowerIds = (followData?.followers ?: existingIds.orEmpty())
                    .filter { it > 0L && it != profileUserId }
                    .distinct()

                if (followData != null) {
                    applyFollowDataToProfile(profileUserId, followData)
                }

                if (exactFollowerIds.isEmpty()) {
                    _uiState.update { state ->
                        state.copy(
                            userProfileFollowerIds = state.userProfileFollowerIds + (profileUserId to emptyList()),
                            userProfileFollowers = state.userProfileFollowers + (profileUserId to emptyList()),
                            loadingProfileFollowersForId = if (state.loadingProfileFollowersForId == profileUserId) null else state.loadingProfileFollowersForId
                        )
                    }
                    return@launchSafe
                }

                val latestState = _uiState.value
                val knownMap = buildKnownUsersMap(latestState).toMutableMap()
                followData?.followerUsers?.forEach { knownMap[it.id] = it }
                val viewerUid = latestState.currentUser.id
                val myLiveFollowData = if (viewerUid > 0L) {
                    if (viewerUid == profileUserId && followData != null) followData
                    else UserApiService.fetchUserFollowData(viewerUid)
                } else null
                val authoritativeFollowingIds: Set<Long>? = myLiveFollowData?.following
                    ?.filter { it > 0L }
                    ?.toSet()
                val followingIds = authoritativeFollowingIds ?: collectViewerFollowingIds(latestState)

                val firstBatchIds = exactFollowerIds.take(5)
                val missingIds = firstBatchIds.filter { id ->
                    val existing = knownMap[id]
                    existing == null || existing.name.isBlank()
                }
                val fetchedUsers = if (missingIds.isNotEmpty()) {
                    UserApiService.fetchUsersByIds(missingIds, token)
                } else emptyList()
                fetchedUsers.forEach { knownMap[it.id] = it }

                val resolvedBatch = firstBatchIds.mapNotNull { id ->
                    knownMap[id]?.let { u ->
                        val isFollowed = if (authoritativeFollowingIds != null) {
                            id in authoritativeFollowingIds
                        } else {
                            u.isFollowing || (id in followingIds)
                        }
                        u.copy(isFollowing = isFollowed)
                    }
                }

                _uiState.update { state ->
                    val existingUserIds = state.users.map { it.id }.toSet()
                    val combinedUsers = state.users + fetchedUsers.filter { it.id !in existingUserIds }
                    val syncedUsers = if (authoritativeFollowingIds != null) {
                        combinedUsers.map { u -> u.copy(isFollowing = u.id in authoritativeFollowingIds) }
                    } else combinedUsers
                    val syncedFollowingUsers = if (authoritativeFollowingIds != null) {
                        state.followingUsers.filter { it.id in authoritativeFollowingIds }
                    } else state.followingUsers
                    state.copy(
                        users = syncedUsers,
                        followingUsers = syncedFollowingUsers,
                        userProfileFollowerIds = state.userProfileFollowerIds + (profileUserId to exactFollowerIds),
                        userProfileFollowers = state.userProfileFollowers + (profileUserId to resolvedBatch),
                        loadingProfileFollowersForId = if (state.loadingProfileFollowersForId == profileUserId) null else state.loadingProfileFollowersForId
                    )
                }
            } catch (_: Exception) {
                _uiState.update { state ->
                    state.copy(
                        loadingProfileFollowersForId = if (state.loadingProfileFollowersForId == profileUserId) null else state.loadingProfileFollowersForId
                    )
                }
            }
        }
    }

    /**
     * Loads the next 5 followers of [profileUserId] on infinite scroll.
     */
    fun loadMoreProfileFollowers(profileUserId: Long) {
        if (profileUserId <= 0L) return
        val snapshot = _uiState.value
        if (snapshot.loadingProfileFollowersForId == profileUserId ||
            snapshot.loadingMoreProfileFollowersForId == profileUserId
        ) return

        val exactFollowerIds = snapshot.userProfileFollowerIds[profileUserId].orEmpty()
        val alreadyLoaded = snapshot.userProfileFollowers[profileUserId].orEmpty()
        val loadedIds = alreadyLoaded.map { it.id }.toSet()
        val nextBatchIds = exactFollowerIds.filter { it !in loadedIds }.take(5)
        if (nextBatchIds.isEmpty()) return

        _uiState.update { it.copy(loadingMoreProfileFollowersForId = profileUserId) }

        launchSafe {
            try {
                val context = getApplication<Application>().applicationContext
                val token = UserSessionManager.getAuthToken(context)
                val latestState = _uiState.value
                val knownMap = buildKnownUsersMap(latestState).toMutableMap()
                val followingIds = collectViewerFollowingIds(latestState)

                val missingIds = nextBatchIds.filter { id ->
                    val existing = knownMap[id]
                    existing == null || existing.name.isBlank()
                }
                val fetchedUsers = if (missingIds.isNotEmpty()) {
                    UserApiService.fetchUsersByIds(missingIds, token)
                } else emptyList()
                fetchedUsers.forEach { knownMap[it.id] = it }

                val newResolved = nextBatchIds.mapNotNull { id ->
                    knownMap[id]?.let { u ->
                        u.copy(isFollowing = u.isFollowing || (id in followingIds))
                    }
                }

                _uiState.update { state ->
                    val currentList = state.userProfileFollowers[profileUserId].orEmpty()
                    val combined = (currentList + newResolved).distinctBy { it.id }
                    val existingUserIds = state.users.map { it.id }.toSet()
                    val mergedUsers = state.users + fetchedUsers.filter { it.id !in existingUserIds }
                    state.copy(
                        users = mergedUsers,
                        userProfileFollowers = state.userProfileFollowers + (profileUserId to combined),
                        loadingMoreProfileFollowersForId = if (state.loadingMoreProfileFollowersForId == profileUserId) null else state.loadingMoreProfileFollowersForId
                    )
                }
            } catch (_: Exception) {
                _uiState.update { state ->
                    state.copy(
                        loadingMoreProfileFollowersForId = if (state.loadingMoreProfileFollowersForId == profileUserId) null else state.loadingMoreProfileFollowersForId
                    )
                }
            }
        }
    }

    /**
     * Resolves remaining followers of [profileUserId] when the user searches in the Followers tab,
     * strictly bounded to [userProfileFollowerIds] so only real followers of the profile owner can appear.
     */
    fun resolveProfileFollowersForSearch(profileUserId: Long) {
        if (profileUserId <= 0L) return
        val snapshot = _uiState.value
        val exactFollowerIds = snapshot.userProfileFollowerIds[profileUserId].orEmpty()
        val alreadyLoaded = snapshot.userProfileFollowers[profileUserId].orEmpty()
        if (exactFollowerIds.isEmpty() || alreadyLoaded.size >= exactFollowerIds.size) return
        if (snapshot.loadingMoreProfileFollowersForId == profileUserId) return

        _uiState.update { it.copy(loadingMoreProfileFollowersForId = profileUserId) }

        launchSafe {
            try {
                val context = getApplication<Application>().applicationContext
                val token = UserSessionManager.getAuthToken(context)
                val latestState = _uiState.value
                val knownMap = buildKnownUsersMap(latestState).toMutableMap()
                val followingIds = collectViewerFollowingIds(latestState)

                val loadedIds = alreadyLoaded.map { it.id }.toSet()
                val remainingIds = exactFollowerIds.filter { it !in loadedIds }
                val missingIds = remainingIds.filter { knownMap[it] == null }

                // If several followers are missing, try one lightweight directory lookup first before individual ID fetches
                val directoryFetched = if (missingIds.size > 5) {
                    UserApiService.fetchLiveUsers(limit = 100, offset = 0)
                } else emptyList()
                directoryFetched.forEach { knownMap[it.id] = it }

                val stillMissing = remainingIds.filter { knownMap[it] == null }.take(40)
                val fetchedById = if (stillMissing.isNotEmpty()) {
                    UserApiService.fetchUsersByIds(stillMissing, token)
                } else emptyList()
                fetchedById.forEach { knownMap[it.id] = it }

                val allResolved = exactFollowerIds.mapNotNull { id ->
                    knownMap[id]?.let { u ->
                        u.copy(isFollowing = u.isFollowing || (id in followingIds))
                    }
                }

                _uiState.update { state ->
                    val existingUserIds = state.users.map { it.id }.toSet()
                    val newlyFetched = (directoryFetched + fetchedById).filter { it.id !in existingUserIds }
                    state.copy(
                        users = state.users + newlyFetched,
                        userProfileFollowers = state.userProfileFollowers + (profileUserId to allResolved),
                        loadingMoreProfileFollowersForId = if (state.loadingMoreProfileFollowersForId == profileUserId) null else state.loadingMoreProfileFollowersForId
                    )
                }
            } catch (_: Exception) {
                _uiState.update { state ->
                    state.copy(
                        loadingMoreProfileFollowersForId = if (state.loadingMoreProfileFollowersForId == profileUserId) null else state.loadingMoreProfileFollowersForId
                    )
                }
            }
        }
    }

    /**
     * Loads strictly the logged-in user's real followers (with their birth dates resolved)
     * for the Birthdays page so non-followers never appear.
     */
    fun loadFollowerBirthdays(forceRefresh: Boolean = false) {
        val snapshot = _uiState.value
        val uid = snapshot.currentUser.id
        if (uid <= 0L || snapshot.isGuest) {
            _uiState.update { it.copy(birthdayFollowerUsers = emptyList(), isBirthdaysLoading = false) }
            return
        }
        if (snapshot.isBirthdaysLoading) return
        if (!forceRefresh && snapshot.birthdayFollowerUsers.isNotEmpty()) return

        _uiState.update { it.copy(isBirthdaysLoading = true) }

        launchSafe {
            try {
                val context = getApplication<Application>().applicationContext
                val token = UserSessionManager.getAuthToken(context)

                val followData = UserApiService.fetchUserFollowData(uid)
                val exactFollowerIds = (followData?.followers ?: _uiState.value.userProfileFollowerIds[uid].orEmpty())
                    .filter { it > 0L && it != uid }
                    .distinct()

                if (exactFollowerIds.isEmpty()) {
                    _uiState.update { state ->
                        state.copy(
                            birthdayFollowerUsers = emptyList(),
                            isBirthdaysLoading = false,
                            userProfileFollowerIds = if (followData != null) {
                                state.userProfileFollowerIds + (uid to emptyList())
                            } else state.userProfileFollowerIds
                        )
                    }
                    return@launchSafe
                }

                val latestState = _uiState.value
                val knownMap = buildKnownUsersMap(latestState).toMutableMap()
                fun mergeFollower(u: User) {
                    if (u.id <= 0L) return
                    val existing = knownMap[u.id]
                    if (existing == null) {
                        knownMap[u.id] = u
                    } else {
                        knownMap[u.id] = existing.copy(
                            name = existing.name.ifBlank { u.name },
                            username = existing.username.ifBlank { u.username },
                            profileImageUrl = existing.profileImageUrl.ifBlank { u.profileImageUrl },
                            location = existing.location.ifBlank { u.location },
                            birthDate = u.birthDate?.takeIf { it.isNotBlank() } ?: existing.birthDate?.takeIf { it.isNotBlank() },
                            isVerified = existing.isVerified || u.isVerified,
                            isFollowing = existing.isFollowing || u.isFollowing
                        )
                    }
                }
                followData?.followerUsers?.forEach(::mergeFollower)

                val needProfileOrBirthDate = exactFollowerIds.filter { id ->
                    val existing = knownMap[id]
                    existing == null || existing.name.isBlank() || existing.birthDate.isNullOrBlank()
                }

                // Batch-enrich via directory lookup first when many followers need birthDate resolution
                val directoryFetched = if (needProfileOrBirthDate.size > 5) {
                    UserApiService.fetchLiveUsers(limit = 100, offset = 0)
                } else emptyList()
                directoryFetched.forEach(::mergeFollower)

                val stillMissing = exactFollowerIds.filter { id ->
                    val existing = knownMap[id]
                    existing == null || existing.name.isBlank() || existing.birthDate.isNullOrBlank()
                }.take(60)

                val fetchedById = if (stillMissing.isNotEmpty()) {
                    UserApiService.fetchUsersByIds(stillMissing, token)
                } else emptyList()
                fetchedById.forEach(::mergeFollower)

                val resolvedFollowers = exactFollowerIds.mapNotNull { id -> knownMap[id] }
                val enrichedById = resolvedFollowers.associateBy { it.id }

                _uiState.update { state ->
                    val existingUserIds = state.users.map { it.id }.toSet()
                    val updatedExistingUsers = state.users.map { u ->
                        val enriched = enrichedById[u.id]
                        if (enriched != null) {
                            u.copy(
                                birthDate = enriched.birthDate?.takeIf { it.isNotBlank() } ?: u.birthDate,
                                location = u.location.ifBlank { enriched.location },
                                profileImageUrl = u.profileImageUrl.ifBlank { enriched.profileImageUrl }
                            )
                        } else u
                    }
                    val newlyAdded = resolvedFollowers.filter { it.id !in existingUserIds }
                    state.copy(
                        users = updatedExistingUsers + newlyAdded,
                        birthdayFollowerUsers = resolvedFollowers,
                        isBirthdaysLoading = false,
                        userProfileFollowerIds = if (followData != null) {
                            state.userProfileFollowerIds + (uid to exactFollowerIds)
                        } else state.userProfileFollowerIds
                    )
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isBirthdaysLoading = false) }
            }
        }
    }

    fun openUserProfileById(userId: Long, tab: String = "Posts", fallbackUser: User? = null) {
        if (_uiState.value.selectedPostForComments != null) {
            _uiState.update { it.copy(selectedPostForComments = null) }
        }
        val cachedUser = SmartNavigationCache.getProfile(userId)?.data
            ?: _uiState.value.users.find { it.id == userId }
        if (cachedUser != null) {
            openUserProfile(cachedUser, tab = tab)
            return
        }

        navigationController.navigate(
            destinationType = DestinationType.PROFILE,
            hasCachedData = false,
            onFetchData = { reportProgress ->
                if (_uiState.value.songs.isEmpty() || tab == "Music") {
                    refreshLiveSongs()
                }
                if (_uiState.value.products.isEmpty() || tab == "Market") {
                    refreshLiveProducts()
                }
                val liveUser = VideosApiService.fetchUser(userId)
                    ?: UserApiService.fetchUserById(userId)
                    ?: _uiState.value.posts.find { it.author.id == userId }?.author
                    ?: _uiState.value.videoPosts.find { it.author.id == userId }?.author
                    ?: _uiState.value.products.find { it.seller.id == userId }?.seller
                    ?: _uiState.value.songs.find { it.uploaderId == userId }?.let { song ->
                        User(
                            id = song.uploaderId,
                            name = song.artist,
                            username = "@${song.artist.lowercase().replace(Regex("[^a-z0-9]"), "")}",
                            isVerified = song.isVerified
                        )
                    }
                    ?: fallbackUser?.takeIf { it.id == userId }
                    ?: return@navigate null
                reportProgress(0.45f)
                val viewerId = activeViewerIdOrNull()
                val posts = PostsApiService.fetchUserPosts(userId, viewerId = viewerId)
                val enriched = mergeKnownFeedReactionsIntoProfilePosts(
                    enrichPostsWithAuthors(posts, _uiState.value.users + liveUser)
                )
                reportProgress(0.80f)
                val followData = UserApiService.fetchUserFollowData(userId)
                val currentUid = _uiState.value.currentUser.id
                val finalUser = if (followData != null) {
                    liveUser.copy(
                        followersCount = followData.followers.size,
                        followingCount = followData.following.size,
                        isFollowing = followData.followers.contains(currentUid)
                    )
                } else liveUser
                Pair(finalUser, enriched)
            },
            onCommit = { (finalUser, enriched) ->
                val flagged = applySavedFlags(enriched, _uiState.value.savedPostIds)
                SmartNavigationCache.cacheProfile(finalUser)
                SmartNavigationCache.cacheProfilePosts(finalUser.id, flagged)
                pushBackStackCurrent()
                _uiState.update { state ->
                    val synced = applySavedFlags(flagged, state.savedPostIds)
                    state.copy(
                        users = (state.users + finalUser).distinctBy { it.id },
                        userProfilePosts = state.userProfilePosts + (finalUser.id to synced),
                        selectedUserProfile = finalUser,
                        selectedUserProfileTab = tab,
                        currentScreen = Screen.PROFILE,
                        canNavigateBack = navBackStack.isNotEmpty(),
                        isReturningBack = false
                    )
                }
                hydrateProfilePostReactionsIfNeeded(finalUser.id, flagged, activeViewerIdOrNull())
            }
        )
    }

    fun openCurrentUserProfile() {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val current = _uiState.value.currentUser
        openUserProfile(current, tab = "Posts")
    }

    fun toggleVerifyUser(userId: Long) {
        _uiState.update { state ->
            val updatedUsers = state.users.map { u ->
                if (u.id == userId) u.copy(isVerified = !u.isVerified) else u
            }
            val updatedCurrent = if (state.currentUser.id == userId) state.currentUser.copy(isVerified = !state.currentUser.isVerified) else state.currentUser
            val updatedSelected = if (state.selectedUserProfile?.id == userId) state.selectedUserProfile.copy(isVerified = !state.selectedUserProfile.isVerified) else state.selectedUserProfile
            state.copy(users = updatedUsers, currentUser = updatedCurrent, selectedUserProfile = updatedSelected)
        }
    }

    fun suspendUser(userId: Long, duration: String, reason: String) {
        val until = when (duration) {
            "week" -> "In 7 days"
            "month" -> "In 30 days"
            else -> "Indefinitely"
        }
        _uiState.update { state ->
            val updatedUsers = state.users.map { u ->
                if (u.id == userId) u.copy(suspendedUntil = until, suspensionReason = reason) else u
            }
            val updatedSelected = if (state.selectedUserProfile?.id == userId) state.selectedUserProfile.copy(suspendedUntil = until, suspensionReason = reason) else state.selectedUserProfile
            state.copy(users = updatedUsers, selectedUserProfile = updatedSelected)
        }
    }

    fun unsuspendUser(userId: Long) {
        _uiState.update { state ->
            val updatedUsers = state.users.map { u ->
                if (u.id == userId) u.copy(suspendedUntil = null, suspensionReason = null) else u
            }
            val updatedSelected = if (state.selectedUserProfile?.id == userId) state.selectedUserProfile.copy(suspendedUntil = null, suspensionReason = null) else state.selectedUserProfile
            state.copy(users = updatedUsers, selectedUserProfile = updatedSelected)
        }
    }

    fun toggleModeratorRole(userId: Long) {
        _uiState.update { state ->
            val updatedUsers = state.users.map { u ->
                if (u.id == userId) {
                    val nextRole = if (u.role == "moderator") "user" else "moderator"
                    u.copy(role = nextRole)
                } else u
            }
            val updatedSelected = if (state.selectedUserProfile?.id == userId) {
                val nextRole = if (state.selectedUserProfile.role == "moderator") "user" else "moderator"
                state.selectedUserProfile.copy(role = nextRole)
            } else state.selectedUserProfile
            state.copy(users = updatedUsers, selectedUserProfile = updatedSelected)
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setShowCreatePostDialog(show: Boolean, initialPicker: String? = null) {
        if (!show) {
            navigationController.cancelActive()
            _uiState.update { it.copy(showCreatePostDialog = false, createPostInitialPicker = null) }
            return
        }
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        navigationController.launchInteractiveTransition(DestinationType.OTHER) {
            _uiState.update { it.copy(showCreatePostDialog = true, createPostInitialPicker = initialPicker) }
        }
    }

    fun setSelectedPostForComments(post: Post?, preserveNotificationTarget: Boolean = false) {
        if (post == null) {
            navigationController.cancelActive()
            _uiState.update {
                it.copy(
                    selectedPostForComments = null,
                    notificationPostTarget = null
                )
            }
            return
        }

        val itemType = CommentsCache.resolveItemType(post)
        val cachedComments = CommentsCache.getCachedComments(itemType, post.id)
        val initialComments = when {
            post.comments.isNotEmpty() -> post.comments
            !cachedComments.isNullOrEmpty() -> cachedComments
            else -> emptyList()
        }
        val hasCachedComments = initialComments.isNotEmpty() || post.commentsCount <= 0

        val commitPostSheet: (Post) -> Unit = { resolvedPost ->
            SmartNavigationCache.cachePost(resolvedPost)
            SmartNavigationCache.markVisited("comments:${resolvedPost.id}")
            _uiState.update {
                it.copy(
                    selectedPostForComments = resolvedPost,
                    notificationPostTarget = if (!preserveNotificationTarget) null else it.notificationPostTarget
                )
            }
        }

        val fetchCommentsForPost: suspend () -> List<Comment> = {
            val pid = post.product?.id ?: post.id
            if (post.product != null || post.postType == "product") {
                MarketplaceApiService.fetchProductReviews(pid, _uiState.value.currentUser.id)
            } else {
                FeedInteractionApiService.fetchComments(post, _uiState.value.currentUser.id)
            }
        }

        val applyFetchedComments: (List<Comment>) -> Unit = { liveComments ->
            if (liveComments.isNotEmpty()) {
                CommentsCache.setCachedComments(itemType, post.id, liveComments)
                _uiState.update { state ->
                    val updatedPosts = state.posts.map { p ->
                        if (isMatchingPostTarget(p, post)) p.copy(comments = liveComments, commentsCount = liveComments.size) else p
                    }
                    val updatedVideoPosts = state.videoPosts.map { p ->
                        if (isMatchingPostTarget(p, post)) p.copy(comments = liveComments, commentsCount = liveComments.size) else p
                    }
                    val updatedSel = state.selectedPostForComments?.let { sel ->
                        if (isMatchingPostTarget(sel, post)) sel.copy(comments = liveComments, commentsCount = liveComments.size) else sel
                    }
                    val updatedProfilePosts = state.userProfilePosts.mapValues { (_, list) ->
                        list.map { p ->
                            if (isMatchingPostTarget(p, post)) p.copy(comments = liveComments, commentsCount = liveComments.size) else p
                        }
                    }
                    val targetProdId = post.product?.id ?: post.id
                    val updatedProducts = if (post.product != null || post.postType == "product" || post.postType == "marketplace") {
                        state.products.map { prod ->
                            if (prod.id == targetProdId) prod.copy(commentsCount = liveComments.size) else prod
                        }
                    } else state.products
                    state.copy(
                        posts = updatedPosts,
                        videoPosts = updatedVideoPosts,
                        userProfilePosts = updatedProfilePosts,
                        products = updatedProducts,
                        selectedPostForComments = updatedSel
                    )
                }
            }
        }

        navigationController.navigate(
            destinationType = if (preserveNotificationTarget && _uiState.value.notificationPostTarget?.mode == NotificationPostMode.VIEW_POST_TOP) {
                DestinationType.POST
            } else {
                DestinationType.COMMENTS
            },
            hasCachedData = hasCachedComments,
            showBriefLoaderWhenCached = true,
            onCachedCommit = {
                val preparedPost = if (initialComments.isNotEmpty() && post.comments.isEmpty()) {
                    post.copy(comments = initialComments)
                } else post
                commitPostSheet(preparedPost)
            },
            onBackgroundRefresh = {
                if (!CommentsCache.isFresh(itemType, post.id)) {
                    val liveComments = fetchCommentsForPost()
                    applyFetchedComments(liveComments)
                }
            },
            onFetchData = { reportProgress ->
                val liveComments = fetchCommentsForPost()
                reportProgress(0.85f)
                if (liveComments.isNotEmpty()) {
                    CommentsCache.setCachedComments(itemType, post.id, liveComments)
                    post.copy(comments = liveComments, commentsCount = liveComments.size)
                } else {
                    post
                }
            },
            onCommit = { preparedPost ->
                commitPostSheet(preparedPost)
                if (preparedPost.comments.isNotEmpty()) {
                    applyFetchedComments(preparedPost.comments)
                }
            },
            onUnavailableOrError = {
                commitPostSheet(post)
            }
        )
    }

    fun setShowSearchDialog(show: Boolean) {
        if (!show) {
            navigationController.cancelActive()
            _uiState.update { it.copy(showSearchDialog = false) }
            return
        }
        navigationController.launchInteractiveTransition(DestinationType.OTHER) {
            _uiState.update { it.copy(showSearchDialog = true) }
        }
    }

    fun setShowNotificationsOverlay(show: Boolean) {
        if (!show) {
            navigationController.cancelActive()
            _uiState.update { it.copy(showNotificationsOverlay = false) }
            return
        }
        val curUid = _uiState.value.currentUser.id
        val cachedEntry = SmartNavigationCache.getNotifications(curUid)
        val hasCached = _uiState.value.notifications.isNotEmpty() || cachedEntry != null || curUid <= 0L || _uiState.value.isGuest

        navigationController.navigate(
            destinationType = DestinationType.NOTIFICATIONS,
            hasCachedData = hasCached,
            showBriefLoaderWhenCached = true,
            onCachedCommit = {
                if (_uiState.value.notifications.isEmpty() && cachedEntry != null) {
                    _uiState.update { it.copy(notifications = cachedEntry.data) }
                }
                _uiState.update { it.copy(showNotificationsOverlay = true) }
            },
            onBackgroundRefresh = {
                if (cachedEntry == null || !cachedEntry.isFresh()) {
                    refreshNotifications(silent = _uiState.value.notifications.isNotEmpty())
                }
            },
            onFetchData = { reportProgress ->
                val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
                val liveNotifs = NotificationsApiService.fetchNotifications(
                    userId = curUid,
                    token = token,
                    knownUsers = _uiState.value.users,
                    knownGroups = _uiState.value.groups,
                    limit = 10,
                    offset = 0
                )
                reportProgress(0.88f)
                SmartNavigationCache.cacheNotifications(curUid, liveNotifs)
                liveNotifs
            },
            onCommit = { liveNotifs ->
                _uiState.update {
                    it.copy(
                        notifications = liveNotifs,
                        hasMoreNotifications = liveNotifs.size >= 10,
                        isNotificationsLoading = false,
                        showNotificationsOverlay = true
                    )
                }
            },
            onUnavailableOrError = {
                _uiState.update { it.copy(showNotificationsOverlay = true) }
            }
        )
    }

    fun setShowCreateEventDialog(show: Boolean) {
        if (show && (_uiState.value.isGuest || !_uiState.value.isLoggedIn)) {
            openAuth("login")
            return
        }
        _uiState.update { it.copy(showCreateEventDialog = show) }
    }

    fun setShowCreateProductDialog(show: Boolean) {
        if (show && (_uiState.value.isGuest || !_uiState.value.isLoggedIn)) {
            openAuth("login")
            return
        }
        _uiState.update { it.copy(showCreateProductDialog = show) }
    }

    fun setSelectedProductForDetail(product: Product?) {
        if (product != null) {
            val state = _uiState.value
            val resolvedProduct = resolveProductSeller(
                product,
                state.users + state.peopleYouMayKnow + listOfNotNull(state.currentUser.takeIf { it.id > 0L })
            )
            SmartNavigationCache.cacheProduct(resolvedProduct)
            SmartNavigationCache.markVisited("product:${resolvedProduct.id}")
            navigationController.launchInteractiveTransition(DestinationType.MARKETPLACE_ITEM) {
                _uiState.update { it.copy(selectedProductForDetail = resolvedProduct) }
            }
            if (!isValidDisplayName(resolvedProduct.seller.name) && resolvedProduct.seller.id > 0L) {
                val sellerId = resolvedProduct.seller.id
                viewModelScope.launch {
                    val fetchedUser = UserApiService.fetchUserById(sellerId)
                        ?: VideosApiService.fetchUser(sellerId)
                    if (fetchedUser != null && isValidDisplayName(fetchedUser.name)) {
                        SmartNavigationCache.cacheProfile(fetchedUser)
                        _uiState.update { cur ->
                            val updatedProd = resolveProductSeller(
                                cur.selectedProductForDetail?.takeIf { it.id == resolvedProduct.id } ?: resolvedProduct,
                                listOf(fetchedUser)
                            )
                            SmartNavigationCache.cacheProduct(updatedProd)
                            cur.copy(
                                users = (cur.users + fetchedUser).distinctBy { it.id },
                                products = cur.products.map { if (it.id == updatedProd.id) updatedProd else it },
                                selectedProductForDetail = if (cur.selectedProductForDetail?.id == updatedProd.id) updatedProd else cur.selectedProductForDetail
                            )
                        }
                    }
                }
            }
        } else {
            navigationController.cancelActive()
            _uiState.update { it.copy(selectedProductForDetail = null) }
        }
    }

    fun openVideoReel(post: Post) {
        navigationController.launchInteractiveTransition(DestinationType.REELS) {
            pushBackStackCurrent()
            _uiState.update { state ->
                val existing = state.videoPosts
                val updated = if (existing.any { it.id == post.id }) existing else listOf(post) + existing
                state.copy(
                    selectedVideoPostId = post.id,
                    videoPosts = updated,
                    currentScreen = Screen.REELS,
                    canNavigateBack = navBackStack.isNotEmpty(),
                    isReturningBack = false
                )
            }
        }
    }

    fun openProductById(pid: Long) {
        if (pid <= 0L) return
        val existing = _uiState.value.products.find { it.id == pid }
            ?: SmartNavigationCache.getProduct(pid)?.data
        if (existing != null) {
            setSelectedProductForDetail(existing)
        } else {
            navigationController.navigate(
                destinationType = DestinationType.MARKETPLACE_ITEM,
                hasCachedData = false,
                onFetchData = { reportProgress ->
                    val prod = MarketplaceApiService.fetchProductById(pid)
                    reportProgress(0.86f)
                    prod
                },
                onCommit = { prod ->
                    val state = _uiState.value
                    val resolvedProd = resolveProductSeller(
                        prod,
                        state.users + state.peopleYouMayKnow + listOfNotNull(state.currentUser.takeIf { it.id > 0L })
                    )
                    SmartNavigationCache.cacheProduct(resolvedProd)
                    _uiState.update { cur ->
                        val updated = if (cur.products.any { it.id == resolvedProd.id }) cur.products else listOf(resolvedProd) + cur.products
                        cur.copy(products = updated)
                    }
                    setSelectedProductForDetail(resolvedProd)
                },
                onUnavailableOrError = {
                    val ctx = getApplication<Application>().applicationContext
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        android.widget.Toast.makeText(ctx, "Product is no longer available", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    fun openImageViewer(url: String?) {
        if (url.isNullOrBlank()) {
            _uiState.update { it.copy(fullScreenImageViewerUrl = null) }
            return
        }
        SmartNavigationCache.prefetchThumbnail(getApplication<Application>().applicationContext, url, 1080)
        navigationController.launchInteractiveTransition(DestinationType.POST) {
            _uiState.update { it.copy(fullScreenImageViewerUrl = url) }
        }
    }

    fun closeImageViewer() {
        _uiState.update { it.copy(fullScreenImageViewerUrl = null) }
    }

    fun setAppLoading(loading: Boolean) {
        _uiState.update { it.copy(isAppLoading = loading) }
    }

    fun refreshStories(forceRefresh: Boolean = false) {
        launchSafe {
            if (_uiState.value.stories.isEmpty()) {
                _uiState.update { it.copy(isStoriesLoading = true) }
            }
            val viewerId = _uiState.value.currentUser.id
            val liveStories = StoriesApiService.fetchStories(viewerId, forceRefresh = forceRefresh)
            _uiState.update { state ->
                val updatedSelected = state.selectedStory?.let { sel ->
                    liveStories.find { it.id == sel.id } ?: sel
                }
                state.copy(
                    stories = liveStories,
                    selectedStory = updatedSelected,
                    isStoriesLoading = false
                )
            }
            if (liveStories.isNotEmpty()) {
                StoryMusicEngine.prefetchStories(getApplication<Application>().applicationContext, liveStories)
            }
        }
    }

    private fun updateStoryInState(storyId: Long, transform: (Story) -> Story) {
        _uiState.update { state ->
            state.copy(
                stories = state.stories.map { s -> if (s.id == storyId) transform(s) else s },
                selectedStory = state.selectedStory?.let { sel ->
                    if (sel.id == storyId) transform(sel) else sel
                }
            )
        }
    }

    fun setSelectedStory(story: Story?) {
        val appCtx = getApplication<Application>().applicationContext
        if (story == null) {
            navigationController.cancelActive()
            StoryMusicEngine.closeViewerSession()
            _uiState.update { it.copy(selectedStory = null) }
            return
        }

        val isInitialOpen = _uiState.value.selectedStory == null
        if (story.mediaUrl.isNotBlank()) {
            SmartNavigationCache.prefetchThumbnail(
                appCtx,
                story.mediaUrl,
                1080
            )
        }

        // Pause global F-Music player if a story with attached music is opened so tracks never overlap
        if (_uiState.value.isPlayingAudio && !story.musicUrl.isNullOrBlank()) {
            _uiState.update { it.copy(isPlayingAudio = false) }
        }

        // Kick off zero-delay 20s story audio playback / hot-swap IMMEDIATELY on tap (before Dialog composes)
        val nextStory = StoryMusicEngine.findNextStoryForPreload(story, _uiState.value.stories)
        StoryMusicEngine.openStory(
            context = appCtx,
            story = story,
            nextStory = nextStory,
            startPaused = false,
            startMuted = false
        )

        val openAndSyncStory: () -> Unit = {
            _uiState.update { state ->
                val viewedStory = story.copy(isViewed = true)
                state.copy(
                    selectedStory = viewedStory,
                    stories = state.stories.map { s ->
                        if (s.id == story.id) s.copy(isViewed = true) else s
                    }
                )
            }
            val viewerId = _uiState.value.currentUser.id
            viewModelScope.launch {
                // 1. Record view (authenticated viewers)
                if (viewerId > 0L) {
                    StoriesApiService.recordView(story.id, viewerId)
                }
                // 2. Fetch live reactions & sync onto story
                val reactionsData = StoriesApiService.fetchReactions(story.id, viewerId)
                if (reactionsData != null) {
                    val liveReactionsTotal = reactionsData.counts.values.sum().let { sum ->
                        if (sum > 0) sum else reactionsData.reactions.size
                    }
                    _uiState.update { state ->
                        val syncStory: (Story) -> Story = { s ->
                            if (s.id == story.id) {
                                s.copy(
                                    reactionsCount = liveReactionsTotal,
                                    myReaction = reactionsData.myReaction,
                                    isLiked = reactionsData.myReaction != null,
                                    commentsCount = maxOf(s.commentsCount, reactionsData.commentsCount)
                                )
                            } else s
                        }
                        state.copy(
                            storyReactions = state.storyReactions + (story.id to reactionsData),
                            stories = state.stories.map(syncStory),
                            selectedStory = state.selectedStory?.let(syncStory)
                        )
                    }
                }
                // 3. Fetch live comments via GET /api/stories/:id/comments?viewerId=X
                _uiState.update { it.copy(isStoryCommentsLoading = true) }
                val comments = StoriesApiService.fetchComments(story.id, viewerId)
                _uiState.update { state ->
                    val syncStory: (Story) -> Story = { s ->
                        if (s.id == story.id) s.copy(commentsCount = comments.size) else s
                    }
                    state.copy(
                        storyComments = state.storyComments + (story.id to comments),
                        isStoryCommentsLoading = false,
                        stories = state.stories.map(syncStory),
                        selectedStory = state.selectedStory?.let(syncStory)
                    )
                }
                // 4. Only Story Admin can see names of who viewed and their reactions
                val isAdminUser = _uiState.value.currentUser.role.equals("admin", ignoreCase = true)
                if (isAdminUser) {
                    val viewers = StoriesApiService.fetchViewers(story.id)
                    val analytics = StoriesApiService.fetchAnalytics(story.id)
                    _uiState.update { state ->
                        val updatedViewers = state.storyViewers + (story.id to viewers)
                        val updatedAnalytics = if (analytics != null) state.storyAnalytics + (story.id to analytics) else state.storyAnalytics
                        state.copy(storyViewers = updatedViewers, storyAnalytics = updatedAnalytics)
                    }
                }
            }
        }

        if (isInitialOpen) {
            navigationController.launchInteractiveTransition(DestinationType.POST) {
                openAndSyncStory()
            }
        } else {
            openAndSyncStory()
        }
    }

    fun setShowCreateStoryDialog(show: Boolean) {
        if (show && (_uiState.value.isGuest || !_uiState.value.isLoggedIn)) {
            openAuth("login")
            return
        }
        _uiState.update { it.copy(showCreateStoryDialog = show) }
    }

    fun createStory(
        mediaUrl: String = "",
        type: String = "image",
        textContent: String = "",
        mediaUrls: List<String> = emptyList(),
        mediaTypes: List<String> = emptyList(),
        mediaMeta: List<Map<String, Any?>> = emptyList(),
        backgroundStyle: String = "linear-gradient(45deg, #1877F2, #0055FF)",
        musicTitle: String? = null,
        musicUrl: String? = null,
        duration: Int = 90,
        onSuccess: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val currentUserId = _uiState.value.currentUser.id
        viewModelScope.launch {
            _uiState.update { it.copy(isStoriesLoading = true, showCreateStoryDialog = false) }
            val finalMediaUrls = if (mediaUrls.isNotEmpty()) mediaUrls else if (mediaUrl.isNotBlank()) listOf(mediaUrl) else emptyList()
            val finalMediaTypes = if (mediaTypes.isNotEmpty()) mediaTypes else if (mediaUrl.isNotBlank()) listOf(type) else emptyList()
            val finalMediaMeta = if (mediaMeta.isNotEmpty()) mediaMeta else if (mediaUrl.isNotBlank()) {
                listOf(mapOf(
                    "thumb" to mediaUrl,
                    "feed" to mediaUrl,
                    "full" to mediaUrl,
                    "type" to type
                ))
            } else emptyList()

            val created = StoriesApiService.createStory(
                userId = currentUserId,
                type = type,
                textContent = textContent.takeIf { it.isNotBlank() },
                mediaUrl = mediaUrl.takeIf { it.isNotBlank() },
                mediaUrls = finalMediaUrls,
                mediaTypes = finalMediaTypes,
                mediaMeta = finalMediaMeta,
                backgroundStyle = backgroundStyle.takeIf { it.isNotBlank() },
                musicUrl = musicUrl,
                musicTitle = musicTitle,
                musicStart = if (!musicUrl.isNullOrBlank()) StoryMusicEngine.DEFAULT_STORY_MUSIC_START_SEC else 0,
                duration = duration
            )
            if (created != null) {
                FeedDiskCache.markAllStoriesDirty()
                val finalStory = if (created.author.id == currentUserId && created.author.name.isBlank()) {
                    created.copy(author = _uiState.value.currentUser)
                } else created

                _uiState.update { state ->
                    state.copy(
                        stories = listOf(finalStory) + state.stories.filter { it.id != finalStory.id },
                        isStoriesLoading = false
                    )
                }
                StoryMusicEngine.prefetchStory(getApplication<Application>().applicationContext, finalStory)
                onSuccess?.invoke()
            } else {
                refreshStories(forceRefresh = true)
                _uiState.update { it.copy(isStoriesLoading = false) }
                onError?.invoke("Failed to post story. Please try again.")
            }
        }
    }

    /**
     * Uploads media bundle (image or video) and calls createStory matching exact web implementation.
     */
    fun uploadStoryAndPost(
        context: Context,
        mediaUri: Uri?,
        isVideo: Boolean,
        type: String, // "text" or "media"
        textContent: String,
        backgroundStyle: String,
        musicTitle: String?,
        musicUrl: String? = null,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }

        val hasText = textContent.trim().isNotEmpty()
        val hasMedia = mediaUri != null

        if (!hasText && !hasMedia) {
            onError("Please add text or media to your story")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isStoriesLoading = true) }
            try {
                val resolvedMusicUrl = if (!musicUrl.isNullOrBlank() &&
                    (musicUrl.startsWith("content://") || musicUrl.startsWith("file://"))
                ) {
                    MediaUploadHelper.uploadAudioFile(context, Uri.parse(musicUrl)) ?: musicUrl
                } else {
                    musicUrl
                }

                if (type == "text" || (hasText && !hasMedia)) {
                    createStory(
                        type = "text",
                        textContent = textContent.trim(),
                        backgroundStyle = backgroundStyle,
                        musicTitle = musicTitle,
                        musicUrl = resolvedMusicUrl,
                        onSuccess = {
                            _uiState.update { it.copy(showCreateStoryDialog = false, isStoriesLoading = false) }
                            onSuccess()
                        },
                        onError = { err ->
                            _uiState.update { it.copy(isStoriesLoading = false) }
                            onError(err)
                        }
                    )
                    return@launch
                }

                if (mediaUri != null) {
                    if (isVideo) {
                        _uiState.update { it.copy(isStoriesLoading = false) }
                        onError("Video stories are disabled. Only photos can be posted to stories.")
                        return@launch
                    }
                    val bundle = MediaUploadHelper.uploadStoryImageBundle(context, mediaUri)

                    if (bundle == null || bundle.mediaUrl.isBlank()) {
                        _uiState.update { it.copy(isStoriesLoading = false) }
                        onError("Failed to upload story image. Please check your connection and try again.")
                        return@launch
                    }

                    createStory(
                        mediaUrl = bundle.mediaUrl,
                        type = "image",
                        textContent = textContent.trim(),
                        mediaUrls = bundle.mediaUrls,
                        mediaTypes = bundle.mediaTypes,
                        mediaMeta = bundle.mediaMeta,
                        backgroundStyle = backgroundStyle,
                        musicTitle = musicTitle,
                        musicUrl = resolvedMusicUrl,
                        onSuccess = {
                            _uiState.update { it.copy(showCreateStoryDialog = false, isStoriesLoading = false) }
                            onSuccess()
                        },
                        onError = { err ->
                            _uiState.update { it.copy(isStoriesLoading = false) }
                            onError(err)
                        }
                    )
                }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(isStoriesLoading = false) }
                onError(e.message ?: "Invalid story media")
            } catch (e: Exception) {
                _uiState.update { it.copy(isStoriesLoading = false) }
                onError(e.message ?: "Failed to upload story")
            }
        }
    }

    fun deleteStory(storyId: Long) {
        val snapshot = _uiState.value
        val currentUserId = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
        viewModelScope.launch {
            _uiState.update { state ->
                val updatedStories = state.stories.filter { it.id != storyId }
                state.copy(
                    stories = updatedStories,
                    posts = state.posts.filterNot { it.story?.id == storyId || (it.postType == "story" && it.id == storyId) },
                    selectedStory = if (state.selectedStory?.id == storyId) null else state.selectedStory,
                    storyViewers = state.storyViewers - storyId,
                    storyComments = state.storyComments - storyId,
                    storyReactions = state.storyReactions - storyId
                )
            }
            val result = StoriesApiService.deleteStoryWithResult(storyId, currentUserId, token)
            if (result.success) {
                FeedDiskCache.markAllStoriesDirty()
                Toast.makeText(getApplication(), "Story deleted", Toast.LENGTH_SHORT).show()
            } else {
                _uiState.update { state ->
                    state.copy(
                        stories = snapshot.stories,
                        posts = snapshot.posts,
                        selectedStory = snapshot.selectedStory,
                        storyViewers = snapshot.storyViewers,
                        storyComments = snapshot.storyComments,
                        storyReactions = snapshot.storyReactions
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete story",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun reactToStory(storyId: Long, reaction: String) {
        val currentUserId = _uiState.value.currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            // Optimistic update
            updateStoryInState(storyId) { s ->
                val isSame = s.myReaction.equals(reaction, ignoreCase = true)
                s.copy(
                    myReaction = if (isSame) null else reaction,
                    reactionsCount = if (isSame) maxOf(0, s.reactionsCount - 1) else if (s.myReaction == null) s.reactionsCount + 1 else s.reactionsCount,
                    isLiked = !isSame
                )
            }
            StoriesApiService.reactToStory(storyId, currentUserId, reaction)
            val updatedReactions = StoriesApiService.fetchReactions(storyId, currentUserId)
            if (updatedReactions != null) {
                val liveTotal = updatedReactions.counts.values.sum().let { sum ->
                    if (sum > 0) sum else updatedReactions.reactions.size
                }
                _uiState.update { state ->
                    val syncStory: (Story) -> Story = { s ->
                        if (s.id == storyId) {
                            s.copy(
                                reactionsCount = liveTotal,
                                myReaction = updatedReactions.myReaction,
                                isLiked = updatedReactions.myReaction != null,
                                commentsCount = maxOf(s.commentsCount, updatedReactions.commentsCount)
                            )
                        } else s
                    }
                    state.copy(
                        storyReactions = state.storyReactions + (storyId to updatedReactions),
                        stories = state.stories.map(syncStory),
                        selectedStory = state.selectedStory?.let(syncStory)
                    )
                }
            }
        }
    }

    fun fetchStoryViewers(storyId: Long) {
        if (!_uiState.value.currentUser.role.equals("admin", ignoreCase = true)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isStoryViewersLoading = true) }
            val viewers = StoriesApiService.fetchViewers(storyId)
            _uiState.update { state ->
                state.copy(
                    storyViewers = state.storyViewers + (storyId to viewers),
                    isStoryViewersLoading = false
                )
            }
        }
    }

    fun fetchStoryComments(storyId: Long) {
        val viewerId = _uiState.value.currentUser.id
        viewModelScope.launch {
            _uiState.update { it.copy(isStoryCommentsLoading = true) }
            val comments = StoriesApiService.fetchComments(storyId, viewerId)
            _uiState.update { state ->
                val syncStory: (Story) -> Story = { s ->
                    if (s.id == storyId) s.copy(commentsCount = comments.size) else s
                }
                state.copy(
                    storyComments = state.storyComments + (storyId to comments),
                    isStoryCommentsLoading = false,
                    stories = state.stories.map(syncStory),
                    selectedStory = state.selectedStory?.let(syncStory)
                )
            }
        }
    }

    fun addStoryComment(storyId: Long, content: String, imageUrl: String? = null, parentId: Long? = null) {
        val currentUser = _uiState.value.currentUser
        val currentUserId = currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        val trimmed = content.trim()
        if (trimmed.isBlank() && imageUrl.isNullOrBlank()) return

        viewModelScope.launch {
            val tempId = -System.currentTimeMillis()
            val optimistic = StoryComment(
                id = tempId,
                storyId = storyId,
                userId = currentUserId,
                parentId = parentId,
                content = trimmed,
                imageUrl = imageUrl,
                createdAt = "Just now",
                name = currentUser.name.ifBlank { currentUser.username },
                username = currentUser.username,
                profileImageUrl = currentUser.profileImageUrl,
                isVerified = currentUser.isVerified
            )
            _uiState.update { state ->
                val existing = state.storyComments[storyId] ?: emptyList()
                val updated = existing + optimistic
                val syncStory: (Story) -> Story = { s ->
                    if (s.id == storyId) s.copy(commentsCount = updated.size) else s
                }
                state.copy(
                    storyComments = state.storyComments + (storyId to updated),
                    stories = state.stories.map(syncStory),
                    selectedStory = state.selectedStory?.let(syncStory)
                )
            }

            // Upload local image attachment if present
            val resolvedImageUrl: String? = if (!imageUrl.isNullOrBlank() &&
                (imageUrl.startsWith("content://") || imageUrl.startsWith("file://"))
            ) {
                try {
                    val ctx = getApplication<Application>().applicationContext
                    val bundle = MediaUploadHelper.buildImageBundleAndUpload(ctx, Uri.parse(imageUrl))
                    bundle?.feedUrl?.takeIf { it.isNotBlank() } ?: imageUrl
                } catch (_: Exception) {
                    imageUrl
                }
            } else {
                imageUrl
            }

            val created = StoriesApiService.addComment(storyId, currentUserId, trimmed, resolvedImageUrl, parentId)
            if (created != null) {
                val enriched = created.copy(
                    name = if (created.name.isBlank() || created.name.startsWith("User ")) currentUser.name else created.name,
                    username = if (created.username.isBlank() || created.username.startsWith("user")) currentUser.username else created.username,
                    profileImageUrl = created.profileImageUrl.ifBlank { currentUser.profileImageUrl },
                    isVerified = created.isVerified || currentUser.isVerified
                )
                _uiState.update { state ->
                    val existing = state.storyComments[storyId] ?: emptyList()
                    val updated = existing.map { if (it.id == tempId) enriched else it }.distinctBy { it.id }
                    val syncStory: (Story) -> Story = { s ->
                        if (s.id == storyId) s.copy(commentsCount = updated.size) else s
                    }
                    state.copy(
                        storyComments = state.storyComments + (storyId to updated),
                        stories = state.stories.map(syncStory),
                        selectedStory = state.selectedStory?.let(syncStory)
                    )
                }
            } else {
                fetchStoryComments(storyId)
            }
        }
    }

    fun toggleHideStoryComment(storyId: Long, commentId: Long, hide: Boolean) {
        val currentUserId = _uiState.value.currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            _uiState.update { state ->
                val existing = state.storyComments[storyId] ?: emptyList()
                val updated = existing.map { if (it.id == commentId) it.copy(isHidden = hide) else it }
                state.copy(storyComments = state.storyComments + (storyId to updated))
            }
            val ok = StoriesApiService.toggleHideComment(storyId, currentUserId, commentId, if (hide) "hide" else "unhide")
            if (!ok) {
                fetchStoryComments(storyId)
            }
        }
    }

    fun deleteStoryComment(storyId: Long, commentId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            _uiState.update { state ->
                val existing = state.storyComments[storyId] ?: emptyList()
                val updated = existing.filter { it.id != commentId && it.parentId != commentId }
                val syncStory: (Story) -> Story = { s ->
                    if (s.id == storyId) s.copy(commentsCount = updated.size) else s
                }
                state.copy(
                    storyComments = state.storyComments + (storyId to updated),
                    stories = state.stories.map(syncStory),
                    selectedStory = state.selectedStory?.let(syncStory)
                )
            }
            val ok = StoriesApiService.deleteComment(storyId, commentId, currentUserId)
            if (!ok) {
                fetchStoryComments(storyId)
            }
        }
    }

    fun likeStoryComment(storyId: Long, commentId: Long, reactionType: String = "like") {
        val currentUserId = _uiState.value.currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            _uiState.update { state ->
                val existing = state.storyComments[storyId] ?: emptyList()
                val updated = existing.map { c ->
                    if (c.id == commentId) {
                        val isSameReaction = c.likedByMe &&
                            (c.myReaction == null || c.myReaction.equals(reactionType, ignoreCase = true))
                        if (isSameReaction) {
                            c.copy(
                                likedByMe = false,
                                likesCount = (c.likesCount - 1).coerceAtLeast(0),
                                myReaction = null
                            )
                        } else {
                            c.copy(
                                likedByMe = true,
                                likesCount = if (c.likedByMe) c.likesCount else c.likesCount + 1,
                                myReaction = reactionType
                            )
                        }
                    } else c
                }
                state.copy(storyComments = state.storyComments + (storyId to updated))
            }
            StoriesApiService.likeComment(commentId, currentUserId)
        }
    }

    fun replyToStory(storyId: Long, text: String) {
        val currentUserId = _uiState.value.currentUser.id
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn || currentUserId <= 0L) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            StoriesApiService.replyToStory(storyId, currentUserId, text)
        }
    }

    fun shareStory(storyId: Long, destination: String = "feed", message: String = "") {
        val currentUserId = _uiState.value.currentUser.id
        viewModelScope.launch {
            updateStoryInState(storyId) { s -> s.copy(sharesCount = s.sharesCount + 1) }
            StoriesApiService.shareStory(storyId, currentUserId, destination, message)
        }
    }

    fun reportStory(storyId: Long, reason: String = "Inappropriate content") {
        val currentUserId = _uiState.value.currentUser.id
        viewModelScope.launch {
            StoriesApiService.reportStory(storyId, currentUserId, reason)
        }
    }

    fun reportPost(postId: Long, reason: String = "Inappropriate content") {
        val currentUserId = _uiState.value.currentUser.id
        viewModelScope.launch {
            PostsApiService.reportPost(postId, currentUserId, reason)
        }
    }

    fun setShowMenuOverlay(show: Boolean) {
        _uiState.update { it.copy(showMenuOverlay = show) }
    }

    // ==========================================
    // MUSIC AUDIO PLAYER & CATALOG METHODS
    // ==========================================

    private var playbackJob: Job? = null
    private var downloadJob: Job? = null
    private var lastSongsFetchedAtMs: Long = 0L
    private val songsCacheTtlMs: Long = 60_000L

    fun playTrack(track: AudioTrack) {
        // Songs only — normalize type to "music" and do NOT fabricate play counts before playback starts
        val normalizedTrack = track.copy(type = "music")
        playbackJob?.cancel()
        _uiState.update { state ->
            state.copy(
                currentAudioTrack = normalizedTrack,
                isPlayingAudio = true,
                audioPositionSeconds = 0,
                audioDurationSeconds = if (normalizedTrack.duration > 0) normalizedTrack.duration else 0
            )
        }
    }

    /**
     * Called by GlobalAudioPlayer once per loaded track when ExoPlayer actually begins playing
     * (matching web MusicSystem.tsx onStarted -> POST /api/songs/:id/play).
     * Never double-counts pause/resume; updates live plays_count from the server response.
     */
    fun recordTrackPlayStarted(track: AudioTrack) {
        val songId = track.id.trim()
        if (songId.isEmpty()) return
        val state = _uiState.value
        val viewerId: Long? = if (state.isGuest || !state.isLoggedIn || state.currentUser.id <= 0L) {
            null
        } else {
            state.currentUser.id
        }
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
        viewModelScope.launch {
            val serverPlays = SongsApiService.recordSongPlay(
                songId = songId,
                userId = viewerId,
                token = token
            ) ?: return@launch

            val trackKey = MusicPlaybackUtils.trackPlayKey(songId, "music")
            _uiState.update { current ->
                val updatedTrackPlays = current.trackPlays + (trackKey to serverPlays)
                val updatedSongs = current.songs.map { song ->
                    if (song.id == songId) {
                        song.copy(stats = song.stats.copy(plays = serverPlays))
                    } else {
                        song
                    }
                }
                val liveCreatorPlays = MusicPlaybackUtils.computeCreatorTotalPlays(
                    songs = updatedSongs,
                    uploaderId = current.currentUser.id,
                    trackPlays = updatedTrackPlays
                )
                current.copy(
                    songs = updatedSongs,
                    trackPlays = updatedTrackPlays,
                    myTotalPlays = liveCreatorPlays
                )
            }
        }
    }

    /**
     * Syncs real playback position & duration reported by ExoPlayer.
     */
    fun syncAudioPlaybackState(positionSec: Int, durationSec: Int) {
        _uiState.update { state ->
            val safeDuration = if (durationSec > 0) durationSec else state.audioDurationSeconds
            val safePosition = if (safeDuration > 0) positionSec.coerceIn(0, safeDuration) else positionSec.coerceAtLeast(0)
            if (state.audioPositionSeconds == safePosition && state.audioDurationSeconds == safeDuration) {
                state
            } else {
                state.copy(
                    audioPositionSeconds = safePosition,
                    audioDurationSeconds = safeDuration
                )
            }
        }
    }

    fun togglePlayAudio() {
        val currentlyPlaying = _uiState.value.isPlayingAudio
        if (currentlyPlaying) {
            playbackJob?.cancel()
            _uiState.update { it.copy(isPlayingAudio = false) }
        } else {
            if (_uiState.value.currentAudioTrack != null) {
                _uiState.update { it.copy(isPlayingAudio = true) }
            }
        }
    }

    fun seekAudio(seconds: Int) {
        _uiState.update { state ->
            val maxDur = state.audioDurationSeconds.coerceAtLeast(0)
            val clamped = if (maxDur > 0) seconds.coerceIn(0, maxDur) else seconds.coerceAtLeast(0)
            state.copy(audioPositionSeconds = clamped)
        }
    }

    fun nextTrack() {
        val state = _uiState.value
        val songs = state.songs
        if (songs.isEmpty()) return

        val currentId = state.currentAudioTrack?.id
        val currentIndex = songs.indexOfFirst { it.id == currentId }

        val nextIndex = if (state.isShuffleEnabled && songs.size > 1) {
            var rand = (songs.indices).random()
            while (rand == currentIndex) {
                rand = (songs.indices).random()
            }
            rand
        } else {
            if (currentIndex >= 0) (currentIndex + 1) % songs.size else 0
        }

        val nextSong = songs[nextIndex]
        val audioTrack = AudioTrack(
            id = nextSong.id,
            title = nextSong.title,
            artist = nextSong.artist,
            duration = nextSong.durationSeconds,
            url = nextSong.audioUrl,
            uploaderId = nextSong.uploaderId,
            cover = nextSong.cover,
            type = "music",
            isVerified = nextSong.isVerified,
            likesCount = nextSong.stats.likes
        )
        playTrack(audioTrack)
    }

    fun prevTrack() {
        val state = _uiState.value
        if (state.audioPositionSeconds > 3) {
            _uiState.update { it.copy(audioPositionSeconds = 0) }
            return
        }

        val songs = state.songs
        if (songs.isEmpty()) return

        val currentId = state.currentAudioTrack?.id
        val currentIndex = songs.indexOfFirst { it.id == currentId }
        val prevIndex = if (currentIndex > 0) currentIndex - 1 else songs.size - 1

        val prevSong = songs[prevIndex]
        val audioTrack = AudioTrack(
            id = prevSong.id,
            title = prevSong.title,
            artist = prevSong.artist,
            duration = prevSong.durationSeconds,
            url = prevSong.audioUrl,
            uploaderId = prevSong.uploaderId,
            cover = prevSong.cover,
            type = "music",
            isVerified = prevSong.isVerified,
            likesCount = prevSong.stats.likes
        )
        playTrack(audioTrack)
    }

    fun stopAudio() {
        playbackJob?.cancel()
        _uiState.update { it.copy(isPlayingAudio = false, audioPositionSeconds = 0) }
    }

    fun closeAudioPlayer() {
        playbackJob?.cancel()
        _uiState.update {
            it.copy(
                currentAudioTrack = null,
                isPlayingAudio = false,
                audioPositionSeconds = 0,
                isPlayerExpanded = false
            )
        }
    }

    fun setPlayerExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isPlayerExpanded = expanded) }
    }

    fun toggleShuffle() {
        _uiState.update { it.copy(isShuffleEnabled = !it.isShuffleEnabled) }
    }

    fun toggleRepeat() {
        _uiState.update { it.copy(isRepeatEnabled = !it.isRepeatEnabled) }
    }

    fun setAudioVolume(vol: Float) {
        _uiState.update { it.copy(audioVolume = vol.coerceIn(0f, 1f)) }
    }

    fun toggleLikeTrack(trackId: String, type: String = "music") {
        _uiState.update { state ->
            val key = "$type:$trackId"
            val isLiked = key in state.likedTrackKeys
            val updatedKeys = if (isLiked) state.likedTrackKeys - key else state.likedTrackKeys + key

            val updatedSongs = state.songs.map { s ->
                if (s.id == trackId) {
                    val newLikes = if (isLiked) maxOf(0L, s.stats.likes - 1) else s.stats.likes + 1
                    s.copy(stats = s.stats.copy(likes = newLikes))
                } else s
            }

            val updatedTrack = state.currentAudioTrack?.let { curr ->
                if (curr.id == trackId) {
                    curr.copy(likesCount = if (isLiked) maxOf(0L, curr.likesCount - 1) else curr.likesCount + 1)
                } else curr
            }

            state.copy(
                likedTrackKeys = updatedKeys,
                songs = updatedSongs,
                currentAudioTrack = updatedTrack
            )
        }
    }

    fun downloadTrack(trackId: String) {
        val state = _uiState.value
        val song = state.songs.find { it.id == trackId }
        val activeTrack = state.currentAudioTrack?.takeIf { it.id == trackId }
        val trackTitle = song?.title ?: activeTrack?.title ?: "Track"
        val trackArtist = song?.artist ?: activeTrack?.artist ?: "Unknown Artist"
        val audioUrl = song?.audioUrl?.takeIf { it.isNotBlank() }
            ?: activeTrack?.url?.takeIf { it.isNotBlank() }
            ?: ""

        if (audioUrl.isBlank()) {
            viewModelScope.launch {
                _uiState.update { it.copy(downloadToast = "Audio file unavailable for \"$trackTitle\"") }
                delay(3000)
                _uiState.update { it.copy(downloadToast = null) }
            }
            return
        }

        if (state.downloadingTrackId == trackId) return

        val appContext = getApplication<Application>().applicationContext
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadingTrackId = trackId,
                    downloadProgress = 2,
                    downloadToast = "Downloading \"$trackTitle\"..."
                )
            }
            val result = SongsApiService.downloadSongToDevice(
                context = appContext,
                audioUrl = audioUrl,
                title = trackTitle,
                artist = trackArtist,
                onProgress = { pct ->
                    _uiState.update { curr ->
                        if (curr.downloadingTrackId == trackId) {
                            curr.copy(downloadProgress = pct)
                        } else curr
                    }
                }
            )
            result.fold(
                onSuccess = { savedName ->
                    _uiState.update {
                        it.copy(
                            downloadingTrackId = null,
                            downloadProgress = 0,
                            downloadedTrackIds = it.downloadedTrackIds + trackId,
                            downloadToast = "Saved \"$savedName\" to Music"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            downloadingTrackId = null,
                            downloadProgress = 0,
                            downloadToast = err.message ?: "Download failed for \"$trackTitle\""
                        )
                    }
                }
            )
            delay(3500)
            _uiState.update { it.copy(downloadToast = null) }
        }
    }

    fun dismissDownloadToast() {
        _uiState.update { it.copy(downloadToast = null) }
    }

    fun openSongDiscussions(track: AudioTrack) {
        _uiState.update { it.copy(activeDiscussionTrack = track) }
    }

    fun closeSongDiscussions() {
        _uiState.update { it.copy(activeDiscussionTrack = null) }
    }

    fun addSongComment(songId: String, text: String) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        if (text.isBlank()) return
        val currentUser = _uiState.value.currentUser
        val newComment = SongComment(
            id = System.currentTimeMillis(),
            songId = songId,
            userId = currentUser.id,
            userName = currentUser.name,
            userAvatar = currentUser.profileImageUrl,
            text = text.trim(),
            createdAt = System.currentTimeMillis()
        )
        _uiState.update { state ->
            val existing = state.songComments[songId] ?: emptyList()
            state.copy(
                songComments = state.songComments + (songId to (listOf(newComment) + existing))
            )
        }
    }

    fun toggleHideSongComment(songId: String, commentId: Long) {
        _uiState.update { state ->
            val list = state.songComments[songId] ?: emptyList()
            val updated = list.map { c ->
                if (c.id == commentId) c.copy(isHidden = !c.isHidden) else c
            }
            state.copy(songComments = state.songComments + (songId to updated))
        }
    }

    fun deleteSongComment(songId: String, commentId: Long) {
        _uiState.update { state ->
            val list = state.songComments[songId] ?: emptyList()
            state.copy(songComments = state.songComments + (songId to list.filter { it.id != commentId }))
        }
    }

    fun openShareTrack(track: AudioTrack) {
        _uiState.update { it.copy(activeShareTrack = track) }
    }

    fun closeShareTrack() {
        _uiState.update { it.copy(activeShareTrack = null) }
    }

    fun refreshLiveSongs(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && _uiState.value.songs.isNotEmpty() && (now - lastSongsFetchedAtMs) < songsCacheTtlMs) {
            // Recompute creator total plays in case account changed, without hitting DB again
            _uiState.update { state ->
                val liveCreatorPlays = MusicPlaybackUtils.computeCreatorTotalPlays(
                    songs = state.songs,
                    uploaderId = state.currentUser.id,
                    trackPlays = state.trackPlays
                )
                if (state.myTotalPlays == liveCreatorPlays) state else state.copy(myTotalPlays = liveCreatorPlays)
            }
            return
        }
        launchSafe {
            if (_uiState.value.songs.isEmpty()) {
                _uiState.update { it.copy(isSongsLoading = true) }
            }
            val liveSongs = SongsApiService.fetchSongs()
            lastSongsFetchedAtMs = System.currentTimeMillis()
            SmartNavigationCache.markScreenRefreshed("MUSIC")
            _uiState.update { state ->
                val liveTrackPlays = buildMap {
                    putAll(state.trackPlays)
                    liveSongs.forEach { song ->
                        put(MusicPlaybackUtils.trackPlayKey(song.id, "music"), song.stats.plays)
                    }
                }
                val liveCreatorPlays = MusicPlaybackUtils.computeCreatorTotalPlays(
                    songs = liveSongs,
                    uploaderId = state.currentUser.id,
                    trackPlays = liveTrackPlays
                )
                state.copy(
                    songs = liveSongs,
                    trackPlays = liveTrackPlays,
                    myTotalPlays = liveCreatorPlays,
                    isSongsLoading = false
                )
            }
        }
    }

    fun publishSingleSong(
        context: Context,
        title: String,
        artist: String,
        genre: String,
        album: String,
        coverUri: Uri,
        audioUri: Uri,
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            onComplete?.invoke(false, "Authentication required")
            return
        }
        val appContext = context.applicationContext
        uploadScope.launch {
            VideoUploadKeepAliveService.startOrUpdate(appContext, "Uploading song audio...", 15)
            try {
                _uiState.update { it.copy(songUploadProgress = 15, songUploadStatus = "Uploading audio...") }
                val audioUrl = MediaUploadHelper.uploadAudioFile(appContext, audioUri)
                if (audioUrl.isNullOrBlank()) {
                    _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                    onComplete?.invoke(false, "Audio upload failed")
                    return@launch
                }

                _uiState.update { it.copy(songUploadProgress = 50, songUploadStatus = "Compressing artwork...") }
                val coverUrl = SongsApiService.uploadCompressedCover(context, coverUri)
                    ?: SongsApiService.DEFAULT_MUSIC_COVER

                _uiState.update { it.copy(songUploadProgress = 80, songUploadStatus = "Publishing track...") }
                val token = UserSessionManager.getAuthToken(context)
                val created = SongsApiService.createSong(
                    uploaderId = _uiState.value.currentUser.id,
                    title = title.trim().ifBlank { "Untitled Single" },
                    artistName = artist.trim().ifBlank { _uiState.value.currentUser.name },
                    albumName = album.trim().ifBlank { "Single" },
                    coverImageUrl = coverUrl,
                    audioUrl = audioUrl,
                    genre = genre.trim().ifBlank { "Afrobeats" },
                    token = token
                )

                if (created != null) {
                    _uiState.update { state ->
                        state.copy(
                            songs = listOf(created) + state.songs.filter { it.id != created.id },
                            songUploadProgress = 100,
                            songUploadStatus = "Song published successfully!"
                        )
                    }
                    refreshLiveSongs(force = true)
                    delay(1000)
                    _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                    onComplete?.invoke(true, null)
                } else {
                    _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                    onComplete?.invoke(false, "Failed to register song")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                onComplete?.invoke(false, e.localizedMessage ?: "Upload error")
            } finally {
                withContext(NonCancellable) {
                    VideoUploadKeepAliveService.stop(appContext)
                }
            }
        }
    }

    fun publishAlbum(
        context: Context,
        albumTitle: String,
        artist: String,
        genre: String,
        sharedCoverUri: Uri,
        tracks: List<AlbumTrackInput>,
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            onComplete?.invoke(false, "Authentication required")
            return
        }
        if (tracks.isEmpty()) {
            onComplete?.invoke(false, "At least one track is required")
            return
        }
        val appContext = context.applicationContext
        uploadScope.launch {
            VideoUploadKeepAliveService.startOrUpdate(appContext, "Uploading album...", 10)
            try {
                _uiState.update { it.copy(songUploadProgress = 10, songUploadStatus = "Compressing album cover...") }
                val albumCoverUrl = SongsApiService.uploadCompressedCover(appContext, sharedCoverUri)
                    ?: SongsApiService.DEFAULT_MUSIC_COVER

                val token = UserSessionManager.getAuthToken(context)
                var successCount = 0

                for ((index, track) in tracks.withIndex()) {
                    val stepProgress = 15 + ((index.toFloat() / tracks.size.toFloat()) * 75).toInt()
                    _uiState.update {
                        it.copy(
                            songUploadProgress = stepProgress,
                            songUploadStatus = "Uploading track ${index + 1}/${tracks.size}: ${track.title}..."
                        )
                    }

                    val audioUrl = MediaUploadHelper.uploadAudioFile(context, track.audioUri)
                    if (audioUrl.isNullOrBlank()) continue

                    val trackCoverUrl = if (track.coverUri != null) {
                        SongsApiService.uploadCompressedCover(context, track.coverUri) ?: albumCoverUrl
                    } else albumCoverUrl

                    val created = SongsApiService.createSong(
                        uploaderId = _uiState.value.currentUser.id,
                        title = track.title.trim().ifBlank { "Track ${index + 1}" },
                        artistName = (track.artist ?: artist).trim().ifBlank { _uiState.value.currentUser.name },
                        albumName = albumTitle.trim().ifBlank { "Album" },
                        coverImageUrl = trackCoverUrl,
                        audioUrl = audioUrl,
                        genre = genre.trim().ifBlank { "Afrobeats" },
                        token = token
                    )
                    if (created != null) successCount++
                }

                _uiState.update {
                    it.copy(
                        songUploadProgress = 100,
                        songUploadStatus = "Album published with $successCount tracks!"
                    )
                }
                refreshLiveSongs(force = true)
                delay(1200)
                _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                onComplete?.invoke(successCount > 0, if (successCount > 0) null else "No tracks uploaded")
            } catch (e: Exception) {
                _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
                onComplete?.invoke(false, e.localizedMessage ?: "Album upload failed")
            } finally {
                withContext(NonCancellable) {
                    VideoUploadKeepAliveService.stop(appContext)
                }
            }
        }
    }

    fun uploadSong(
        title: String,
        artist: String,
        genre: String,
        album: String,
        coverUrl: String,
        audioUrl: String,
        duration: String = "3:15"
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(songUploadProgress = 30, songUploadStatus = "Publishing track...") }
            val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
            val created = SongsApiService.createSong(
                uploaderId = _uiState.value.currentUser.id,
                title = title.trim().ifBlank { "Untitled Track" },
                artistName = artist.trim().ifBlank { _uiState.value.currentUser.name },
                albumName = album.trim().ifBlank { "Single" },
                coverImageUrl = coverUrl.ifBlank { SongsApiService.DEFAULT_MUSIC_COVER },
                audioUrl = audioUrl,
                genre = genre.trim().ifBlank { "Afrobeats" },
                token = token
            )
            if (created != null) {
                _uiState.update { state ->
                    state.copy(
                        songs = listOf(created) + state.songs.filter { it.id != created.id },
                        songUploadProgress = 100,
                        songUploadStatus = "Track published!"
                    )
                }
                refreshLiveSongs(force = true)
            } else {
                _uiState.update { it.copy(songUploadProgress = 100, songUploadStatus = "Failed to publish") }
            }
            delay(1200)
            _uiState.update { it.copy(songUploadProgress = null, songUploadStatus = null) }
        }
    }

    fun deleteUploadedSong(songId: String) {
        val snapshot = _uiState.value
        val uid = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
        _uiState.update { state ->
            val updated = state.songs.filter { it.id != songId }
            state.copy(
                songs = updated,
                posts = state.posts.filterNot { it.song?.id == songId },
                currentAudioTrack = if (state.currentAudioTrack?.id == songId) null else state.currentAudioTrack
            )
        }
        viewModelScope.launch {
            val result = SongsApiService.deleteSongWithResult(songId, uid, token)
            if (!result.success) {
                _uiState.update { state ->
                    state.copy(
                        songs = snapshot.songs,
                        posts = snapshot.posts,
                        currentAudioTrack = snapshot.currentAudioTrack
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete song",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // ==========================================
    // GROUPS & COMMUNITY METHODS
    // ==========================================

    // ==========================================
    // GROUPS & COMMUNITY METHODS (LIVE API)
    // ==========================================

    fun refreshGroups() {
        launchSafe {
            if (_uiState.value.groups.isEmpty()) {
                _uiState.update { it.copy(isGroupsLoading = true) }
            }
            val viewerId = _uiState.value.currentUser.id
            val liveGroups = GroupsApiService.fetchGroups(viewerId)
            val rawSuggestions = GroupsApiService.fetchGroupSuggestions(viewerId)
            val joinedIds = liveGroups.filter { g ->
                g.isMember || (viewerId > 0L && (g.adminId == viewerId || g.members.contains(viewerId)))
            }.map { it.id }.toSet()
            val suggestions = rawSuggestions.filter { g ->
                g.id !in joinedIds &&
                    !g.isMember &&
                    (viewerId <= 0L || (g.adminId != viewerId && !g.members.contains(viewerId)))
            }
            val invites = GroupsApiService.fetchGroupInvites(viewerId)
            SmartNavigationCache.markScreenRefreshed("GROUPS")
            _uiState.update { state ->
                state.copy(
                    groups = liveGroups,
                    groupSuggestions = suggestions,
                    groupInvites = invites,
                    isGroupsLoading = false
                )
            }
            val currentActiveId = _uiState.value.activeGroupId
            if (currentActiveId != null) {
                loadGroupData(currentActiveId)
            }
        }
    }

    fun loadGroupData(groupId: Long) {
        val viewerId = _uiState.value.currentUser.id
        viewModelScope.launch {
            // 1. Group Details & member IDs
            val (updatedGroup, memberIds) = GroupsApiService.fetchGroupDetails(groupId, viewerId)
            if (updatedGroup != null) {
                val fullGroup = if (memberIds.isNotEmpty()) updatedGroup.copy(members = memberIds) else updatedGroup
                _uiState.update { state ->
                    val existing = state.groups.map { if (it.id == groupId) fullGroup else it }
                    val finalGroups = if (existing.none { it.id == groupId }) listOf(fullGroup) + existing else existing
                    state.copy(groups = finalGroups)
                }
            }
            // 2. Posts
            _uiState.update { it.copy(isGroupPostsLoading = true) }
            val posts = GroupsApiService.fetchGroupPosts(groupId, viewerId)
            _uiState.update { state ->
                val otherPosts = state.groupPosts.filter { it.groupId != groupId }
                state.copy(groupPosts = posts + otherPosts, isGroupPostsLoading = false)
            }
            // 3. Members
            val members = GroupsApiService.fetchGroupMembers(groupId)
            _uiState.update { state ->
                state.copy(groupMembers = state.groupMembers + (groupId to members))
            }
            // 4. Events
            val events = GroupsApiService.fetchGroupEvents(groupId, viewerId)
            _uiState.update { state ->
                state.copy(groupEvents = state.groupEvents + (groupId to events))
            }
        }
    }

    fun setActiveGroupId(groupId: Long?) {
        _uiState.update { it.copy(activeGroupId = groupId) }
        if (groupId != null) {
            loadGroupData(groupId)
        }
    }

    fun createGroup(
        name: String,
        description: String,
        type: String, // "public" or "private"
        category: String, // "general", "recruitment", "buy_sell"
        profileImage: String,
        coverImage: String
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        viewModelScope.launch {
            val created = GroupsApiService.createGroup(
                name = name.ifBlank { "New Community" },
                description = description,
                type = type,
                category = category,
                profileImage = profileImage,
                coverImage = coverImage,
                adminId = _uiState.value.currentUser.id
            )
            if (created != null) {
                _uiState.update { state ->
                    state.copy(
                        groups = listOf(created) + state.groups,
                        groupSuggestions = state.groupSuggestions.filter { it.id != created.id },
                        activeGroupId = created.id
                    )
                }
                loadGroupData(created.id)
            } else {
                val newId = System.currentTimeMillis()
                val fallbackGroup = Group(
                    id = newId,
                    adminId = _uiState.value.currentUser.id,
                    name = name.ifBlank { "New Community" },
                    description = description,
                    isPrivate = type == "private",
                    category = category,
                    coverImageUrl = coverImage.ifBlank { "https://images.unsplash.com/photo-1522071820081-009f0129c71c?auto=format&fit=crop&w=1500&q=80" },
                    profileImageUrl = profileImage.ifBlank { "https://ui-avatars.com/api/?name=${name}&background=random" },
                    membersCount = 1,
                    isMember = true,
                    memberPostingAllowed = true,
                    members = listOf(_uiState.value.currentUser.id)
                )
                _uiState.update { state ->
                    state.copy(
                        groups = listOf(fallbackGroup) + state.groups,
                        groupSuggestions = state.groupSuggestions.filter { it.id != newId },
                        activeGroupId = newId
                    )
                }
            }
        }
    }

    fun joinGroup(groupId: Long) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            val updatedGroups = state.groups.map { group ->
                if (group.id == groupId) {
                    val newMembers = if (group.members.contains(currentUserId)) group.members else group.members + currentUserId
                    group.copy(
                        isMember = true,
                        members = newMembers,
                        membersCount = newMembers.size.coerceAtLeast(group.membersCount + 1)
                    )
                } else group
            }
            state.copy(
                groups = updatedGroups,
                groupSuggestions = state.groupSuggestions.filter { it.id != groupId }
            )
        }
        viewModelScope.launch {
            GroupsApiService.joinGroup(groupId, currentUserId)
            loadGroupData(groupId)
        }
    }

    fun leaveGroup(groupId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            val updatedGroups = state.groups.map { group ->
                if (group.id == groupId) {
                    val newMembers = group.members.filter { it != currentUserId }
                    group.copy(
                        isMember = false,
                        members = newMembers,
                        membersCount = (group.membersCount - 1).coerceAtLeast(0)
                    )
                } else group
            }
            state.copy(groups = updatedGroups)
        }
        viewModelScope.launch {
            GroupsApiService.leaveOrRemoveMember(groupId, currentUserId, currentUserId)
            loadGroupData(groupId)
        }
    }

    fun deleteGroup(groupId: Long) {
        _uiState.update { state ->
            state.copy(
                groups = state.groups.filter { it.id != groupId },
                groupPosts = state.groupPosts.filter { it.groupId != groupId },
                activeGroupId = if (state.activeGroupId == groupId) null else state.activeGroupId
            )
        }
        viewModelScope.launch {
            GroupsApiService.deleteGroup(groupId)
        }
    }

    fun updateGroupSettings(groupId: Long, name: String, description: String, memberPostingAllowed: Boolean) {
        _uiState.update { state ->
            val updated = state.groups.map { g ->
                if (g.id == groupId) {
                    g.copy(
                        name = name.ifBlank { g.name },
                        description = description,
                        memberPostingAllowed = memberPostingAllowed
                    )
                } else g
            }
            state.copy(groups = updated)
        }
        viewModelScope.launch {
            GroupsApiService.updateGroup(
                groupId = groupId,
                name = name,
                description = description,
                memberPostingAllowed = memberPostingAllowed
            )
        }
    }

    fun updateGroupImage(groupId: Long, isCover: Boolean, imageUrl: String) {
        _uiState.update { state ->
            val updated = state.groups.map { g ->
                if (g.id == groupId) {
                    if (isCover) g.copy(coverImageUrl = imageUrl) else g.copy(profileImageUrl = imageUrl)
                } else g
            }
            state.copy(groups = updated)
        }
        viewModelScope.launch {
            GroupsApiService.updateGroup(
                groupId = groupId,
                coverImage = if (isCover) imageUrl else null,
                profileImage = if (!isCover) imageUrl else null
            )
        }
    }

    fun postToGroup(
        context: Context?,
        groupId: Long,
        content: String,
        imageUrls: List<String> = emptyList(),
        price: Double? = null,
        currency: String = "USD",
        condition: String? = null,
        location: String? = null,
        status: String = "available",
        jobTitle: String? = null,
        company: String? = null,
        jobType: String? = null,
        salary: String? = null,
        applicationType: String? = null,
        applicationValue: String? = null
    ) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }

        val meId = _uiState.value.currentUser.id
        val targetGroup = _uiState.value.groups.find { it.id == groupId }
        val groupName = targetGroup?.name?.let { "\"$it\"" } ?: "group"
        val previewUrl = imageUrls.firstOrNull()

        // 1. Initial State: 15% - "Posting to <groupName>…"
        _uiState.update { state ->
            state.copy(
                postUploadState = PostUploadState(
                    isUploading = true,
                    progress = 15f,
                    title = "Posting to $groupName…",
                    secondaryStatus = if (imageUrls.isNotEmpty()) {
                        if (imageUrls.size > 1) "Optimizing ${imageUrls.size} photos..." else "Preparing media attachment..."
                    } else {
                        "Publishing post to group..."
                    },
                    previewUrl = previewUrl,
                    isSuccess = false
                )
            )
        }

        viewModelScope.launch {
            try {
                val finalMediaUrls = mutableListOf<String>()
                val finalMediaTypes = mutableListOf<String>()
                val finalMediaMeta = mutableListOf<Map<String, String>>()

                if (imageUrls.isNotEmpty()) {
                    var completedFiles = 0
                    for (item in imageUrls) {
                        if (item.contains("video", ignoreCase = true) || item.endsWith(".mp4", ignoreCase = true) || item.endsWith(".mov", ignoreCase = true)) {
                            throw IllegalStateException("Video uploads are disabled in groups. Only photos can be posted.")
                        }

                        val targetContext = context ?: getApplication<Application>().applicationContext
                        if (item.startsWith("content://") || item.startsWith("file://")) {
                            val uri = Uri.parse(item)
                            val bundleResult = MediaUploadHelper.buildImageBundleAndUpload(targetContext, uri)
                            if (bundleResult == null || bundleResult.feedUrl.isBlank()) {
                                throw IllegalStateException("Failed to upload photo to group")
                            }
                            val feed = bundleResult.feedUrl
                            val thumb = bundleResult.thumbUrl.ifBlank { feed }
                            finalMediaUrls.add(feed)
                            finalMediaTypes.add("image")
                            finalMediaMeta.add(
                                mapOf(
                                    "thumb" to thumb,
                                    "feed" to feed,
                                    "full" to feed, // group only compress to feed image
                                    "type" to "image"
                                )
                            )
                        } else if (item.startsWith("http://") || item.startsWith("https://")) {
                            finalMediaUrls.add(item)
                            finalMediaTypes.add("image")
                            finalMediaMeta.add(
                                mapOf(
                                    "thumb" to item,
                                    "feed" to item,
                                    "full" to item,
                                    "type" to "image"
                                )
                            )
                        }

                        completedFiles++
                        val pct = Math.min(85f, 20f + ((completedFiles.toFloat() / imageUrls.size) * 65f))
                        _uiState.update { state ->
                            state.copy(
                                postUploadState = state.postUploadState?.copy(
                                    progress = pct,
                                    secondaryStatus = if (imageUrls.size > 1) {
                                        "Uploaded photo $completedFiles of ${imageUrls.size}..."
                                    } else {
                                        "Photo uploaded. Publishing post..."
                                    }
                                )
                            )
                        }
                    }
                }

                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            progress = 90f,
                            secondaryStatus = "Publishing post to group..."
                        )
                    )
                }

                val createdPost = GroupsApiService.createGroupPost(
                    groupId = groupId,
                    userId = meId,
                    content = content,
                    mediaUrls = finalMediaUrls,
                    mediaTypes = finalMediaTypes,
                    mediaMeta = finalMediaMeta,
                    price = price,
                    currency = currency,
                    condition = condition,
                    location = location,
                    status = status,
                    jobTitle = jobTitle,
                    company = company,
                    jobType = jobType,
                    salary = salary,
                    applicationType = applicationType,
                    applicationValue = applicationValue
                )

                if (createdPost != null) {
                    _uiState.update { state ->
                        state.copy(
                            groupPosts = listOf(createdPost) + state.groupPosts,
                            postUploadState = state.postUploadState?.copy(
                                isUploading = false,
                                isSuccess = true,
                                progress = 100f,
                                title = "Group post published!",
                                secondaryStatus = "Your post is now visible in the group."
                            )
                        )
                    }
                } else {
                    val newPost = GroupPost(
                        id = System.currentTimeMillis(),
                        groupId = groupId,
                        author = _uiState.value.currentUser,
                        content = content,
                        imageUrls = finalMediaUrls,
                        createdAt = "Just now",
                        likesCount = 0,
                        commentsCount = 0,
                        sharesCount = 0,
                        isLiked = false,
                        price = price,
                        currency = currency,
                        condition = condition,
                        location = location,
                        status = status,
                        jobTitle = jobTitle,
                        company = company,
                        jobType = jobType,
                        salary = salary,
                        applicationType = applicationType,
                        applicationValue = applicationValue
                    )
                    _uiState.update { state ->
                        state.copy(
                            groupPosts = listOf(newPost) + state.groupPosts,
                            postUploadState = state.postUploadState?.copy(
                                isUploading = false,
                                isSuccess = true,
                                progress = 100f,
                                title = "Group post published!",
                                secondaryStatus = "Your post is now visible in the group."
                            )
                        )
                    }
                }

                val resolvedGroupMentionIds = SocialEntityParser.resolveMentionedUserIds(
                    text = content,
                    knownUsers = getAllKnownUsers(),
                    excludeUserId = meId
                )
                if (resolvedGroupMentionIds.isNotEmpty()) {
                    NotificationsApiService.sendMentionNotifications(
                        actorId = meId,
                        mentionedUserIds = resolvedGroupMentionIds,
                        entityType = "group_post",
                        entityId = createdPost?.id ?: groupId,
                        groupId = groupId,
                        previewText = content
                    )
                }
                refreshActiveHashtagIfNeeded()

                delay(2800)
                _uiState.update { it.copy(postUploadState = null) }
            } catch (e: Exception) {
                e.printStackTrace()
                val errorMsg = e.message ?: "Could not publish group post."
                _uiState.update { state ->
                    state.copy(
                        postUploadState = state.postUploadState?.copy(
                            isUploading = false,
                            isSuccess = false,
                            progress = 0f,
                            title = "Upload failed",
                            secondaryStatus = errorMsg
                        )
                    )
                }
                delay(4000)
                _uiState.update { it.copy(postUploadState = null) }
            }
        }
    }

    fun postToGroup(
        groupId: Long,
        content: String,
        imageUrls: List<String> = emptyList(),
        price: Double? = null,
        currency: String = "USD",
        condition: String? = null,
        location: String? = null,
        status: String = "available",
        jobTitle: String? = null,
        company: String? = null,
        jobType: String? = null,
        salary: String? = null,
        applicationType: String? = null,
        applicationValue: String? = null
    ) {
        postToGroup(
            context = getApplication<Application>().applicationContext,
            groupId = groupId,
            content = content,
            imageUrls = imageUrls,
            price = price,
            currency = currency,
            condition = condition,
            location = location,
            status = status,
            jobTitle = jobTitle,
            company = company,
            jobType = jobType,
            salary = salary,
            applicationType = applicationType,
            applicationValue = applicationValue
        )
    }

    fun toggleLikeGroupPost(postId: Long, reaction: String = "like") {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val currentUserId = _uiState.value.currentUser.id
        val groupPost = _uiState.value.groupPosts.find { it.id == postId } ?: return
        val wasLiked = groupPost.isLiked
        val finalReactionToSend = if (wasLiked) "unlike" else reaction

        _uiState.update { state ->
            val updated = state.groupPosts.map { post ->
                if (post.id == postId) {
                    val newCount = if (wasLiked) (post.likesCount - 1).coerceAtLeast(0) else post.likesCount + 1
                    post.copy(
                        isLiked = !wasLiked,
                        likesCount = newCount,
                        myReaction = if (wasLiked) null else reaction
                    )
                } else post
            }
            state.copy(groupPosts = updated)
        }
        viewModelScope.launch {
            val group = _uiState.value.groups.find { it.id == groupPost.groupId } ?: _uiState.value.groups.find { it.id == _uiState.value.activeGroupId }
            val postObj = groupPost.toPost(group)
            val liveResult = FeedInteractionApiService.reactToFeedItem(
                post = postObj,
                userId = currentUserId,
                reactionType = finalReactionToSend
            )
            _uiState.update { state ->
                val finalMyReaction = liveResult.myReaction
                val finalCount = liveResult.reactionsCount
                val finalLiked = finalMyReaction != null
                state.copy(
                    groupPosts = state.groupPosts.map { gp ->
                        if (gp.id == postId) {
                            gp.copy(
                                isLiked = finalLiked,
                                myReaction = finalMyReaction,
                                likesCount = finalCount,
                                sharesCount = liveResult.sharesCount ?: gp.sharesCount,
                                commentsCount = liveResult.commentsCount ?: gp.commentsCount
                            )
                        } else gp
                    }
                )
            }
        }
    }

    fun addGroupPostComment(postId: Long, text: String) {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        if (text.isBlank()) return
        val currentUserId = _uiState.value.currentUser.id
        val groupPost = _uiState.value.groupPosts.find { it.id == postId }
        val newComment = Comment(
            id = System.currentTimeMillis(),
            author = _uiState.value.currentUser,
            text = text,
            timestamp = "Just now",
            likesCount = 0,
            isLiked = false
        )
        _uiState.update { state ->
            val updated = state.groupPosts.map { post ->
                if (post.id == postId) {
                    post.copy(
                        comments = post.comments + newComment,
                        commentsCount = post.commentsCount + 1
                    )
                } else post
            }
            state.copy(groupPosts = updated)
        }
        viewModelScope.launch {
            val group = _uiState.value.groups.find { it.id == groupPost?.groupId } ?: _uiState.value.groups.find { it.id == _uiState.value.activeGroupId }
            val postObj = groupPost?.toPost(group) ?: Post(
                id = postId,
                author = _uiState.value.currentUser,
                content = "",
                timestamp = "",
                postType = "group_post",
                groupId = groupPost?.groupId
            )
            val result = FeedInteractionApiService.addComment(
                post = postObj,
                userId = currentUserId,
                text = text
            )
            val createdComment = result?.comment
            if (createdComment != null) {
                val fullCreatedComment = createdComment.copy(
                    author = createdComment.author.copy(
                        name = createdComment.author.name.ifBlank { _uiState.value.currentUser.name },
                        profileImageUrl = createdComment.author.profileImageUrl.ifBlank { _uiState.value.currentUser.profileImageUrl },
                        isVerified = createdComment.author.isVerified || _uiState.value.currentUser.isVerified
                    )
                )
                _uiState.update { state ->
                    val updated = state.groupPosts.map { post ->
                        if (post.id == postId) {
                            post.copy(
                                comments = post.comments.filter { it.id != newComment.id } + fullCreatedComment
                            )
                        } else post
                    }
                    state.copy(groupPosts = updated)
                }
            }
        }
    }

    /**
     * Local-only update after a verified PUT /api/group-posts?post_id=<id>
     */
    fun applyUpdatedGroupPost(updated: GroupPost) {
        val group = _uiState.value.groups.find { it.id == updated.groupId }
        val asFeedPost = updated.toPost(group)
        _uiState.update { state ->
            state.copy(
                groupPosts = state.groupPosts.map { if (it.id == updated.id) updated else it },
                posts = state.posts.map { if (it.id == updated.id && it.postType == "group_post") asFeedPost else it },
                hashtagPosts = state.hashtagPosts.map { if (it.id == updated.id && it.postType == "group_post") asFeedPost else it },
                selectedPostForComments = if (state.selectedPostForComments?.id == updated.id && state.selectedPostForComments.postType == "group_post") asFeedPost else state.selectedPostForComments
            )
        }
        refreshActiveHashtagIfNeeded()
    }

    /**
     * Local-only removal after a verified DELETE /api/group-posts?post_id=<id>&user_id=<uid>
     */
    fun removeDeletedGroupPostLocally(postId: Long) {
        SmartNavigationCache.invalidatePost(postId)
        _uiState.update { state ->
            state.copy(
                groupPosts = state.groupPosts.filterNot { it.id == postId },
                posts = state.posts.filterNot { it.id == postId && it.postType == "group_post" },
                hashtagPosts = state.hashtagPosts.filterNot { it.id == postId && it.postType == "group_post" },
                selectedPostForComments = if (state.selectedPostForComments?.id == postId && state.selectedPostForComments.postType == "group_post") null else state.selectedPostForComments
            )
        }
        refreshActiveHashtagIfNeeded()
    }

    fun deleteGroupPost(postId: Long) {
        val snapshot = _uiState.value
        val currentUserId = snapshot.currentUser.id
        val token = UserSessionManager.getAuthToken(getApplication<Application>().applicationContext)
        removeDeletedGroupPostLocally(postId)
        viewModelScope.launch {
            val result = GroupsApiService.deleteGroupPostWithResult(postId, currentUserId, token)
            if (result.success) {
                Toast.makeText(getApplication(), "Group post deleted", Toast.LENGTH_SHORT).show()
            } else {
                _uiState.update { state ->
                    state.copy(
                        groupPosts = snapshot.groupPosts,
                        posts = snapshot.posts,
                        hashtagPosts = snapshot.hashtagPosts,
                        selectedPostForComments = snapshot.selectedPostForComments
                    )
                }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete group post",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun shareGroupPost(postId: Long, destination: String = "feed", message: String = "") {
        if (_uiState.value.isGuest || !_uiState.value.isLoggedIn) {
            openAuth("login")
            return
        }
        val groupPost = _uiState.value.groupPosts.find { it.id == postId }
        _uiState.update { state ->
            val updated = state.groupPosts.map { post ->
                if (post.id == postId) post.copy(sharesCount = post.sharesCount + 1) else post
            }
            state.copy(groupPosts = updated)
        }
        if (groupPost != null) {
            viewModelScope.launch {
                val group = _uiState.value.groups.find { it.id == groupPost.groupId } ?: _uiState.value.groups.find { it.id == _uiState.value.activeGroupId }
                val postObj = groupPost.toPost(group)
                val liveResult = FeedInteractionApiService.shareItem(
                    post = postObj,
                    userId = _uiState.value.currentUser.id,
                    destination = destination,
                    message = message
                )
                _uiState.update { state ->
                    state.copy(
                        groupPosts = state.groupPosts.map { gp ->
                            if (gp.id == postId) gp.copy(sharesCount = liveResult.sharesCount) else gp
                        }
                    )
                }
            }
        }
    }

    fun inviteUserToGroup(groupId: Long, userId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        viewModelScope.launch {
            GroupsApiService.sendGroupInvite(groupId, currentUserId, listOf(userId))
        }
    }

    fun acceptGroupInvite(inviteId: Long, groupId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        joinGroup(groupId)
        _uiState.update { state ->
            state.copy(groupInvites = state.groupInvites.filter { it.id != inviteId })
        }
        viewModelScope.launch {
            GroupsApiService.respondGroupInvite(inviteId, groupId, currentUserId, "accepted")
        }
    }

    fun declineGroupInvite(inviteId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            state.copy(groupInvites = state.groupInvites.filter { it.id != inviteId })
        }
        viewModelScope.launch {
            GroupsApiService.respondGroupInvite(inviteId, 0L, currentUserId, "declined")
        }
    }

    fun toggleMemberPosting(groupId: Long, userId: Long, disabled: Boolean) {
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            val currentGroupDisabled = state.groupPostingDisabledOverrides[groupId] ?: emptySet()
            val newGroupDisabled = if (disabled) currentGroupDisabled + userId else currentGroupDisabled - userId
            state.copy(
                groupPostingDisabledOverrides = state.groupPostingDisabledOverrides + (groupId to newGroupDisabled)
            )
        }
        viewModelScope.launch {
            val payload = JSONObject().apply {
                put("group_id", groupId)
                put("user_id", userId)
                put("disabled", disabled)
                put("actor_id", currentUserId)
            }
            GroupsApiService.patchMemberAction("toggle-posting", payload)
            val members = GroupsApiService.fetchGroupMembers(groupId)
            _uiState.update { it.copy(groupMembers = it.groupMembers + (groupId to members)) }
        }
    }

    fun setMemberRole(groupId: Long, userId: Long, role: String) {
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            val currentGroupRoles = state.groupMembersOverrides[groupId] ?: emptyMap()
            state.copy(
                groupMembersOverrides = state.groupMembersOverrides + (groupId to (currentGroupRoles + (userId to role)))
            )
        }
        viewModelScope.launch {
            val action = when (role) {
                "admin" -> "make-admin"
                "moderator" -> "make-moderator"
                else -> "remove-admin"
            }
            val payload = JSONObject().apply {
                put("group_id", groupId)
                put("user_id", userId)
                put("actor_id", currentUserId)
            }
            GroupsApiService.patchMemberAction(action, payload)
            val members = GroupsApiService.fetchGroupMembers(groupId)
            _uiState.update { it.copy(groupMembers = it.groupMembers + (groupId to members)) }
        }
    }

    fun removeGroupMember(groupId: Long, userId: Long) {
        val currentUserId = _uiState.value.currentUser.id
        _uiState.update { state ->
            val updatedGroups = state.groups.map { group ->
                if (group.id == groupId) {
                    val newMembers = group.members.filter { it != userId }
                    group.copy(
                        members = newMembers,
                        membersCount = (group.membersCount - 1).coerceAtLeast(0)
                    )
                } else group
            }
            state.copy(groups = updatedGroups)
        }
        viewModelScope.launch {
            GroupsApiService.leaveOrRemoveMember(groupId, userId, currentUserId)
            val members = GroupsApiService.fetchGroupMembers(groupId)
            _uiState.update { it.copy(groupMembers = it.groupMembers + (groupId to members)) }
        }
    }

    // ==========================================
    // ADS MANAGER ACTIONS
    // ==========================================

    fun pauseAdCampaign(id: Long) {
        val currentUserId = _uiState.value.currentUser.id
        if (currentUserId <= 0L || _uiState.value.isGuest) return
        val previous = _uiState.value.adCampaigns
        _uiState.update { state ->
            val updated = state.adCampaigns.map {
                if (it.id == id) it.copy(status = "paused") else it
            }
            state.copy(adCampaigns = updated)
        }
        launchSafe {
            val result = AdsApiService.pauseOrResumeCampaign(id, "pause", currentUserId)
            if (result.success) {
                fetchMyAds()
                refreshFeedAds()
            } else {
                _uiState.update { it.copy(adCampaigns = previous) }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to pause campaign",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun resumeAdCampaign(id: Long) {
        val currentUserId = _uiState.value.currentUser.id
        if (currentUserId <= 0L || _uiState.value.isGuest) return
        val previous = _uiState.value.adCampaigns
        _uiState.update { state ->
            val updated = state.adCampaigns.map {
                if (it.id == id) it.copy(status = "active") else it
            }
            state.copy(adCampaigns = updated)
        }
        launchSafe {
            val result = AdsApiService.pauseOrResumeCampaign(id, "resume", currentUserId)
            if (result.success) {
                fetchMyAds()
                refreshFeedAds()
            } else {
                _uiState.update { it.copy(adCampaigns = previous) }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to resume campaign",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun deleteAdCampaign(id: Long) {
        val currentUserId = _uiState.value.currentUser.id
        if (currentUserId <= 0L || _uiState.value.isGuest) return
        val previous = _uiState.value.adCampaigns
        _uiState.update { state ->
            val updated = state.adCampaigns.filter { it.id != id }
            state.copy(adCampaigns = updated)
        }
        launchSafe {
            val result = AdsApiService.deleteCampaign(id, currentUserId)
            if (result.success) {
                fetchMyAds()
                refreshFeedAds()
            } else {
                _uiState.update { it.copy(adCampaigns = previous) }
                Toast.makeText(
                    getApplication(),
                    result.error ?: "Failed to delete campaign",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun createAdCampaign(
        postId: Long?,
        name: String,
        type: String,
        mediaUrl: String?,
        mediaUrls: List<String>,
        description: String,
        link: String?,
        phone: String?,
        email: String?,
        cta: String,
        location: String,
        budget: Int,
        days: Int,
        onResult: ((Boolean, String?) -> Unit)? = null
    ) {
        val currentUserId = _uiState.value.currentUser.id
        if (currentUserId <= 0L || _uiState.value.isGuest) {
            Toast.makeText(getApplication(), "Sign in to promote posts", Toast.LENGTH_SHORT).show()
            onResult?.invoke(false, "Sign in to promote posts")
            return
        }
        if (postId == null || postId <= 0L) {
            Toast.makeText(getApplication(), "Please select a post to boost", Toast.LENGTH_SHORT).show()
            onResult?.invoke(false, "Please select a post to boost")
            return
        }
        launchSafe {
            val result = AdsApiService.createCampaign(
                userId = currentUserId,
                postId = postId,
                name = name,
                link = link,
                phone = phone,
                email = email,
                cta = cta,
                location = location,
                budget = budget,
                days = days.coerceAtLeast(1)
            )
            if (result.success) {
                result.campaign?.let { created ->
                    _uiState.update { state ->
                        state.copy(
                            adCampaigns = listOf(created) + state.adCampaigns.filter { it.id != created.id },
                            activeAdCampaignToBoostPost = null
                        )
                    }
                } ?: _uiState.update { it.copy(activeAdCampaignToBoostPost = null) }
                fetchMyAds()
                refreshFeedAds()
                onResult?.invoke(true, result.message ?: "Campaign created successfully")
            } else {
                val msg = result.error ?: "Failed to create campaign"
                Toast.makeText(getApplication(), msg, Toast.LENGTH_SHORT).show()
                onResult?.invoke(false, msg)
            }
        }
    }

    /**
     * Records a deduplicated ad impression via POST /api/ads/impression (also increments views on backend).
     */
    fun trackAdImpression(adId: Long, surface: String = "feed") {
        if (adId <= 0L) return
        if (!com.unera.social.ui.components.AdSessionTracker.shouldRecordImpression(surface, adId)) return
        val uid = if (_uiState.value.isGuest) null else _uiState.value.currentUser.id.takeIf { it > 0L }
        launchSafe {
            AdsApiService.recordImpression(adId, uid)
        }
    }

    /**
     * Records a deliberate ad view via POST /api/ads/view (ONLY for video playback or media inspection,
     * never simultaneously with impression on card mount).
     */
    fun trackAdView(adId: Long, surface: String = "video") {
        if (adId <= 0L) return
        if (!com.unera.social.ui.components.AdSessionTracker.shouldRecordView(surface, adId)) return
        val uid = if (_uiState.value.isGuest) null else _uiState.value.currentUser.id.takeIf { it > 0L }
        launchSafe {
            AdsApiService.recordView(adId, uid)
        }
    }

    /**
     * Records an ad click via POST /api/ads/click whenever a user taps a CTA or sponsored media.
     */
    fun trackAdClick(adId: Long) {
        if (adId <= 0L) return
        val uid = if (_uiState.value.isGuest) null else _uiState.value.currentUser.id.takeIf { it > 0L }
        launchSafe {
            AdsApiService.recordClick(adId, uid)
        }
    }

    fun setAdCampaignToBoostPost(post: Post?) {
        _uiState.update { it.copy(activeAdCampaignToBoostPost = post) }
    }

    fun pushMore(post: Post) {
        _uiState.update {
            it.copy(
                activeAdCampaignToBoostPost = post,
                currentScreen = Screen.ADS_MANAGER
            )
        }
        fetchMyAds()
    }

    // ==========================================
    // AUTHENTICATION ACTIONS
    // ==========================================

    fun openAuth(mode: String = "login") {
        _uiState.update {
            it.copy(
                showAuthModal = true,
                authMode = mode,
                selectedStory = null,
                selectedPostForComments = null
            )
        }
    }

    fun closeAuth() {
        _uiState.update { it.copy(showAuthModal = false) }
    }

    fun setAuthMode(mode: String) {
        _uiState.update { it.copy(authMode = mode) }
    }

    fun continueAsGuest() {
        navigationController.cancelActive()
        navBackStack.clear()
        _uiState.update {
            it.copy(
                currentUser = MockData.currentUser,
                isGuest = true,
                isLoggedIn = false,
                showAuthModal = false,
                showMenuOverlay = false,
                showNotificationsOverlay = false,
                showSearchDialog = false,
                activeConversationId = null,
                selectedUserProfile = null,
                selectedPostForComments = null,
                selectedProductForDetail = null,
                canNavigateBack = false,
                isReturningBack = false,
                currentScreen = Screen.FEED
            )
        }
        FeedDiskCache.markAllFeedsDirty()
        refreshFeed(forceRefresh = true)
        refreshStories()
        refreshLiveProducts()
        refreshGroups()
    }

    suspend fun loginUser(email: String, pass: String): Pair<Boolean, String?> {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || pass.isBlank()) {
            return Pair(false, "Please enter both email and password.")
        }

        val result = UserApiService.loginUser(trimmedEmail, pass)
        return if (result.isSuccess) {
            val authResult = result.getOrThrow()
            val liveUser = authResult.user
            val context = getApplication<Application>().applicationContext
            UserSessionManager.saveAuth(context, authResult.token, liveUser)

            _uiState.update { state ->
                val updatedUsers = if (state.users.any { it.id == liveUser.id }) {
                    state.users.map { if (it.id == liveUser.id) liveUser else it }
                } else {
                    listOf(liveUser) + state.users
                }
                state.copy(
                    currentUser = liveUser,
                    users = updatedUsers,
                    isLoggedIn = true,
                    isGuest = false,
                    showAuthModal = false,
                    currentScreen = Screen.FEED
                )
            }
            // Fetch live home feed for logged in user from /api/feeds?userId=<id>&limit=50
            loadSavedPostsForUser(liveUser.id)
            FeedDiskCache.markAllFeedsDirty()
            refreshFeed(forceRefresh = true)
            refreshStories()
            refreshLiveProducts()
            refreshGroups()
            refreshVideos()
            fetchPeopleYouMayKnow()
            startMessagingServices()
            refreshNotifications()
            startNotificationsPolling()
            launchSafe {
                FcmTokenManager.registerFcmTokenWithBackend(
                    context = context,
                    currentUserId = liveUser.id.toString(),
                    authToken = authResult.token
                )
            }
            Pair(true, null)
        } else {
            val errorMsg = result.exceptionOrNull()?.message ?: "Invalid email or password."
            Pair(false, errorMsg)
        }
    }

    suspend fun registerUser(
        username: String,
        email: String,
        pass: String,
        nationality: String,
        location: String,
        birthDate: String,
        gender: String
    ): Pair<Boolean, String?> {
        val trimmedEmail = email.trim()
        if (username.isBlank() || trimmedEmail.isBlank() || pass.length < 6) {
            return Pair(false, "Please complete all fields with a valid password (min 6 characters).")
        }

        val result = UserApiService.signupUser(
            username = username.trim(),
            email = trimmedEmail,
            pass = pass,
            nationality = nationality.ifBlank { "Tanzania" },
            location = location.ifBlank { "Dar es Salaam" },
            birthDate = birthDate,
            gender = gender.ifBlank { "Female" }
        )

        return if (result.isSuccess) {
            val authResult = result.getOrThrow()
            val liveUser = authResult.user
            val context = getApplication<Application>().applicationContext
            UserSessionManager.saveAuth(context, authResult.token, liveUser)

            _uiState.update { state ->
                val updatedUsers = if (state.users.any { it.id == liveUser.id }) {
                    state.users.map { if (it.id == liveUser.id) liveUser else it }
                } else {
                    listOf(liveUser) + state.users
                }
                state.copy(
                    currentUser = liveUser,
                    users = updatedUsers,
                    isLoggedIn = true,
                    isGuest = false,
                    showAuthModal = false,
                    currentScreen = Screen.FEED
                )
            }
            loadSavedPostsForUser(liveUser.id)
            refreshFeed()
            refreshStories()
            refreshLiveProducts()
            refreshGroups()
            refreshVideos()
            fetchPeopleYouMayKnow()
            startMessagingServices()
            refreshNotifications()
            startNotificationsPolling()
            launchSafe {
                FcmTokenManager.registerFcmTokenWithBackend(
                    context = context,
                    currentUserId = liveUser.id.toString(),
                    authToken = authResult.token
                )
            }
            Pair(true, null)
        } else {
            val errorMsg = result.exceptionOrNull()?.message ?: "Signup failed. Please try again."
            Pair(false, errorMsg)
        }
    }

    suspend fun requestPasswordReset(email: String): com.unera.social.data.PasswordResetResponse {
        return UserApiService.requestPasswordReset(email)
    }

    suspend fun validatePasswordResetToken(rawToken: String): com.unera.social.data.ResetTokenValidationResponse {
        return UserApiService.validatePasswordResetToken(rawToken)
    }

    suspend fun submitPasswordReset(
        rawToken: String,
        password: String,
        confirmPassword: String
    ): com.unera.social.data.PasswordResetResponse {
        return UserApiService.submitPasswordReset(rawToken, password, confirmPassword)
    }

    fun logoutUser() {
        stopMessagingServices()
        stopNotificationsPolling()
        navigationController.cancelActive()
        navBackStack.clear()
        SmartNavigationCache.clearUserScopedCaches()
        val context = getApplication<Application>().applicationContext
        UserSessionManager.clearUser(context)
        _uiState.update { state ->
            state.copy(
                currentUser = MockData.currentUser, // Reset to Guest user (id = 0L)
                isLoggedIn = false,
                isGuest = true,
                showAuthModal = true,
                authMode = "login",
                conversations = emptyList(),
                activeConversationId = null,
                notifications = emptyList(),
                userProfilePosts = emptyMap(),
                selectedUserProfile = null,
                canNavigateBack = false,
                isReturningBack = false,
                chatDrafts = emptyMap(),
                chatProductDrafts = emptyMap(),
                discoverProfiles = emptyList(),
                isDiscoverProfilesLoading = false,
                isLoadingMoreDiscoverProfiles = false,
                hasMoreDiscoverProfiles = true,
                discoverProfilesOffset = 0,
                birthdayFollowerUsers = emptyList(),
                isBirthdaysLoading = false
            )
        }
        loadSavedPostsForUser(0L)
        refreshFeed()
        refreshGroups()
    }

    fun setLightMode(enabled: Boolean) {
        val context = getApplication<Application>().applicationContext
        ThemePreferences.setLightMode(context, enabled)
        _uiState.update { it.copy(isLightMode = enabled) }
    }

    // =========================================================================
    // SOCIAL MENTIONS (@username) & HASHTAGS (#topic) SYSTEM
    // =========================================================================

    fun getAllKnownUsers(state: FeatheredUiState = _uiState.value): List<User> {
        val combined = LinkedHashMap<Long, User>()
        fun addUser(u: User?) {
            if (u != null && u.id > 0L) {
                val existing = combined[u.id]
                if (existing == null) {
                    combined[u.id] = u
                } else {
                    val existingValid = isValidDisplayName(existing.name)
                    val candidateValid = isValidDisplayName(u.name)
                    val shouldReplace = (!existingValid && candidateValid) ||
                        (existing.profileImageUrl.isBlank() && u.profileImageUrl.isNotBlank() && (!existingValid || candidateValid))
                    if (shouldReplace) {
                        combined[u.id] = existing.copy(
                            name = if (candidateValid) u.name else existing.name,
                            username = u.username.ifBlank { existing.username },
                            profileImageUrl = u.profileImageUrl.ifBlank { existing.profileImageUrl },
                            isVerified = existing.isVerified || u.isVerified,
                            role = existing.role.ifBlank { u.role }
                        )
                    }
                }
            }
        }
        addUser(state.currentUser)
        state.users.forEach(::addUser)
        state.discoverProfiles.forEach(::addUser)
        state.peopleYouMayKnow.forEach(::addUser)
        state.followingUsers.forEach(::addUser)
        state.posts.forEach { p ->
            addUser(p.author)
            p.sharedPost?.let { addUser(it.author) }
            p.comments.forEach { c ->
                addUser(c.author)
                c.replies.forEach { r -> addUser(r.author) }
            }
        }
        state.userProfilePosts.values.forEach { list ->
            list.forEach { p ->
                addUser(p.author)
                p.sharedPost?.let { addUser(it.author) }
            }
        }
        state.stories.forEach { addUser(it.author) }
        state.events.forEach { addUser(it.organizer) }
        state.products.forEach { addUser(it.seller) }
        state.groupPosts.forEach { gp -> addUser(gp.author) }
        return combined.values.toList()
    }

    /**
     * Enriches hashtag posts with known users and fetches any still-unresolved post owner
     * profiles by userId so hashtag feeds always display the real post owner's name.
     */
    private suspend fun resolveHashtagPostAuthors(
        posts: List<Post>,
        state: FeatheredUiState
    ): List<Post> {
        if (posts.isEmpty()) return posts
        val initialUsers = getAllKnownUsers(state)
        val firstPass = enrichPostsWithAuthors(posts, initialUsers)

        val missingIds = LinkedHashSet<Long>()
        firstPass.forEach { post ->
            val uid = if (post.userId > 0L) post.userId else post.author.id
            if (uid > 0L && !isValidDisplayName(post.author.name)) {
                missingIds.add(uid)
            }
            post.sharedPost?.let { sp ->
                val spUid = if (sp.userId > 0L) sp.userId else sp.author.id
                if (spUid > 0L && !isValidDisplayName(sp.author.name)) {
                    missingIds.add(spUid)
                }
            }
        }
        if (missingIds.isEmpty()) return firstPass

        val fetchedUsers = coroutineScope {
            missingIds.take(15).map { uid ->
                async(Dispatchers.IO) {
                    SmartNavigationCache.getProfile(uid)?.data?.takeIf { isValidDisplayName(it.name) }
                        ?: try {
                            UserApiService.fetchUserById(uid)?.takeIf { isValidDisplayName(it.name) }
                        } catch (_: Exception) {
                            null
                        }
                        ?: try {
                            VideosApiService.fetchUser(uid)?.takeIf { isValidDisplayName(it.name) }
                        } catch (_: Exception) {
                            null
                        }
                }
            }.awaitAll().filterNotNull()
        }

        if (fetchedUsers.isEmpty()) return firstPass

        fetchedUsers.forEach { SmartNavigationCache.cacheProfile(it) }
        _uiState.update { s ->
            val fetchedById = fetchedUsers.associateBy { it.id }
            val updatedExisting = s.users.map { existing -> fetchedById[existing.id] ?: existing }
            val existingIds = updatedExisting.map { it.id }.toSet()
            val brandNew = fetchedUsers.filter { it.id !in existingIds }
            s.copy(users = updatedExisting + brandNew)
        }

        return enrichPostsWithAuthors(firstPass, initialUsers + fetchedUsers)
    }

    private fun mergeHashtagPostsPreservingAuthors(
        localPosts: List<Post>,
        remotePosts: List<Post>,
        sort: String
    ): List<Post> {
        val localByKey = localPosts.associateBy { "${it.postType}:${it.id}" }
        val mergedRemote = remotePosts.map { remote ->
            val local = localByKey["${remote.postType}:${remote.id}"]
            if (local != null && !isValidDisplayName(remote.author.name) && isValidDisplayName(local.author.name)) {
                remote.copy(
                    author = local.author,
                    userId = if (local.userId > 0L) local.userId else remote.userId
                )
            } else if (local != null && remote.author.profileImageUrl.isBlank() && local.author.profileImageUrl.isNotBlank()) {
                remote.copy(author = remote.author.copy(profileImageUrl = local.author.profileImageUrl))
            } else {
                remote
            }
        }
        return (mergedRemote + localPosts)
            .distinctBy { "${it.postType}:${it.id}" }
            .let { list ->
                if (sort.equals("popular", ignoreCase = true)) {
                    list.sortedByDescending { it.likesCount + it.commentsCount * 2 + it.sharesCount * 2 }
                } else {
                    list.sortedByDescending { it.id }
                }
            }
    }

    suspend fun searchUsersForMention(query: String): List<User> {
        val remote = UserApiService.searchUsers(query = query, limit = 12)
        if (remote.isNotEmpty()) {
            _uiState.update { state ->
                val merged = (state.users + remote).distinctBy { it.id }
                state.copy(users = merged)
            }
        }
        return remote
    }

    fun openMentionedUserProfile(rawUsername: String, explicitUserId: Long? = null) {
        // Dismiss any active discussions dialog immediately so profile opens cleanly on tap
        if (_uiState.value.selectedPostForComments != null) {
            _uiState.update { it.copy(selectedPostForComments = null) }
        }
        val known = getAllKnownUsers()
        if (explicitUserId != null && explicitUserId > 0L) {
            val matched = known.firstOrNull { it.id == explicitUserId }
            if (matched != null) {
                openUserProfile(matched)
            } else {
                openUserProfileById(explicitUserId)
            }
            return
        }

        val localMatch = SocialEntityParser.findUserByMentionHandle(rawUsername, known)
        if (localMatch != null) {
            openUserProfile(localMatch)
            return
        }

        // Resolve real registered user from the live database if not in local cache yet
        viewModelScope.launch {
            val results = searchUsersForMention(rawUsername)
            val resolved = SocialEntityParser.findUserByMentionHandle(rawUsername, results)
                ?: results.firstOrNull()
            if (resolved != null) {
                openUserProfile(resolved)
            } else {
                Toast.makeText(
                    getApplication(),
                    "No profile found for @${rawUsername.removePrefix("@")}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun buildLocalHashtagMatches(
        canonicalTag: String,
        sort: String,
        state: FeatheredUiState = _uiState.value
    ): Pair<List<Post>, List<HashtagDiscussionItem>> {
        val currentUserId = state.currentUser.id
        val groupPostsMap = state.groupPosts.groupBy { it.groupId }

        val accessibleFeedPosts = state.posts.filter { post ->
            SocialEntityParser.isPostPubliclyAccessible(
                post = post,
                currentUserId = currentUserId,
                groups = state.groups
            ) && (
                SocialEntityParser.containsHashtag(post.content, canonicalTag) ||
                    SocialEntityParser.containsHashtag(post.sharedPost?.content, canonicalTag)
                )
        }

        val accessibleGroupPosts = state.groupPosts.mapNotNull { gp ->
            val group = state.groups.firstOrNull { it.id == gp.groupId } ?: return@mapNotNull null
            if (group.isPrivate && !group.isMember) return@mapNotNull null
            if (!SocialEntityParser.containsHashtag(gp.content, canonicalTag)) return@mapNotNull null
            SocialEntityParser.groupPostToFeedPost(gp, group)
        }

        val mergedPosts = (accessibleFeedPosts + accessibleGroupPosts)
            .distinctBy { "${it.postType}:${it.id}" }

        val sortedPosts = if (sort.equals("popular", ignoreCase = true)) {
            mergedPosts.sortedByDescending { it.likesCount + it.commentsCount * 2 + it.sharesCount * 2 }
        } else {
            mergedPosts.sortedByDescending { it.id }
        }

        val discussions = SocialEntityParser.findDiscussionsForHashtag(
            canonicalTag = canonicalTag,
            posts = state.posts,
            groupPostsByGroup = groupPostsMap,
            groups = state.groups,
            currentUserId = currentUserId
        ).let { list ->
            if (sort.equals("popular", ignoreCase = true)) {
                list.sortedByDescending { it.comment.likesCount }
            } else {
                list.sortedByDescending { it.comment.id }
            }
        }

        return sortedPosts to discussions
    }

    fun openHashtag(rawTag: String) {
        val cleanDisplay = rawTag.trim().removePrefix("#").trim()
        val canonical = SocialEntityParser.normalizeHashtag(cleanDisplay)
        if (canonical.isBlank()) return

        val currentState = _uiState.value
        val existingSummary = SocialEntityParser.buildHashtagSummaries(
            posts = currentState.posts,
            groupPostsByGroup = currentState.groupPosts.groupBy { it.groupId },
            groups = currentState.groups,
            currentUserId = currentState.currentUser.id,
            queryFilter = canonical
        ).firstOrNull { it.canonicalTag == canonical }

        val displayTag = existingSummary?.displayTag ?: cleanDisplay
        val sort = "latest"
        val (localPosts, localDiscussions) = buildLocalHashtagMatches(canonical, sort, currentState)

        // Close any open overlays (comments sheet, search overlay, menu) and navigate cleanly
        _uiState.update { state ->
            state.copy(
                selectedPostForComments = null,
                showSearchDialog = false,
                showMenuOverlay = false,
                showNotificationsOverlay = false,
                activeHashtag = canonical,
                activeHashtagDisplay = displayTag,
                hashtagSort = sort,
                hashtagPosts = localPosts.take(10),
                hashtagDiscussions = localDiscussions,
                isHashtagLoading = true,
                isLoadingMoreHashtagPosts = false,
                hasMoreHashtagPosts = true,
                hashtagPostsOffset = 0,
                hashtagError = null
            )
        }
        setScreen(Screen.HASHTAG)

        // Fetch first page (10 posts) from live database
        viewModelScope.launch {
            try {
                val remotePage = PostsApiService.fetchPostsByHashtag(
                    rawTag = canonical,
                    userId = _uiState.value.currentUser.id.takeIf { it > 0L },
                    limit = 10,
                    offset = 0,
                    sort = sort
                )
                val latestState = _uiState.value
                if (latestState.activeHashtag != canonical) return@launch

                val accessibleRemote = remotePage.filter { post ->
                    SocialEntityParser.isPostPubliclyAccessible(
                        post = post,
                        currentUserId = latestState.currentUser.id,
                        groups = latestState.groups
                    )
                }
                val enrichedRemote = resolveHashtagPostAuthors(accessibleRemote, latestState)
                val refreshedState = _uiState.value
                if (refreshedState.activeHashtag != canonical) return@launch
                val (freshLocalRaw, freshDiscussions) = buildLocalHashtagMatches(canonical, sort, refreshedState)
                val freshLocal = enrichPostsWithAuthors(freshLocalRaw, getAllKnownUsers(refreshedState))
                val combined = mergeHashtagPostsPreservingAuthors(freshLocal, enrichedRemote, sort)

                _uiState.update { s ->
                    if (s.activeHashtag != canonical) s
                    else s.copy(
                        hashtagPosts = combined,
                        hashtagDiscussions = freshDiscussions,
                        isHashtagLoading = false,
                        hasMoreHashtagPosts = remotePage.size >= 10,
                        hashtagPostsOffset = remotePage.size,
                        hashtagError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update { s ->
                    if (s.activeHashtag != canonical) s
                    else s.copy(
                        isHashtagLoading = false,
                        hashtagError = if (s.hashtagPosts.isEmpty()) "Could not load #$displayTag right now. Tap Retry to try again." else null
                    )
                }
            }
        }
    }

    fun setHashtagSort(sort: String) {
        val canonical = _uiState.value.activeHashtag
        if (canonical.isBlank()) return
        val normalizedSort = if (sort.equals("popular", ignoreCase = true)) "popular" else "latest"
        if (_uiState.value.hashtagSort == normalizedSort) return

        val (localPosts, localDiscussions) = buildLocalHashtagMatches(canonical, normalizedSort)
        val mergedImmediate = (_uiState.value.hashtagPosts + localPosts)
            .distinctBy { "${it.postType}:${it.id}" }
            .let { list ->
                if (normalizedSort == "popular") {
                    list.sortedByDescending { it.likesCount + it.commentsCount * 2 + it.sharesCount * 2 }
                } else {
                    list.sortedByDescending { it.id }
                }
            }

        _uiState.update { s ->
            s.copy(
                hashtagSort = normalizedSort,
                hashtagPosts = mergedImmediate,
                hashtagDiscussions = localDiscussions,
                isHashtagLoading = mergedImmediate.isEmpty(),
                hasMoreHashtagPosts = true,
                hashtagPostsOffset = 0,
                hashtagError = null
            )
        }

        viewModelScope.launch {
            try {
                val remotePage = PostsApiService.fetchPostsByHashtag(
                    rawTag = canonical,
                    userId = _uiState.value.currentUser.id.takeIf { it > 0L },
                    limit = 10,
                    offset = 0,
                    sort = normalizedSort
                )
                val latestState = _uiState.value
                if (latestState.activeHashtag != canonical || latestState.hashtagSort != normalizedSort) return@launch
                val accessibleRemote = remotePage.filter { post ->
                    SocialEntityParser.isPostPubliclyAccessible(post, latestState.currentUser.id, latestState.groups)
                }
                val enrichedRemote = resolveHashtagPostAuthors(accessibleRemote, latestState)
                val refreshedState = _uiState.value
                if (refreshedState.activeHashtag != canonical || refreshedState.hashtagSort != normalizedSort) return@launch
                val (freshLocalRaw, freshDiscussions) = buildLocalHashtagMatches(canonical, normalizedSort, refreshedState)
                val freshLocal = enrichPostsWithAuthors(freshLocalRaw, getAllKnownUsers(refreshedState))
                val combined = mergeHashtagPostsPreservingAuthors(freshLocal, enrichedRemote, normalizedSort)
                _uiState.update { s ->
                    s.copy(
                        hashtagPosts = combined,
                        hashtagDiscussions = freshDiscussions,
                        isHashtagLoading = false,
                        hasMoreHashtagPosts = remotePage.size >= 10,
                        hashtagPostsOffset = remotePage.size
                    )
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isHashtagLoading = false) }
            }
        }
    }

    fun loadMoreHashtagPosts() {
        val state = _uiState.value
        val canonical = state.activeHashtag
        if (canonical.isBlank() || state.isHashtagLoading || state.isLoadingMoreHashtagPosts || !state.hasMoreHashtagPosts) return

        val nextOffset = state.hashtagPostsOffset
        val sort = state.hashtagSort
        _uiState.update { it.copy(isLoadingMoreHashtagPosts = true) }

        viewModelScope.launch {
            try {
                val nextPage = PostsApiService.fetchPostsByHashtag(
                    rawTag = canonical,
                    userId = _uiState.value.currentUser.id.takeIf { it > 0L },
                    limit = 10,
                    offset = nextOffset,
                    sort = sort
                )
                val latestState = _uiState.value
                if (latestState.activeHashtag != canonical) return@launch

                val accessible = nextPage.filter { post ->
                    SocialEntityParser.isPostPubliclyAccessible(post, latestState.currentUser.id, latestState.groups)
                }
                val enrichedAccessible = resolveHashtagPostAuthors(accessible, latestState)
                val refreshedState = _uiState.value
                if (refreshedState.activeHashtag != canonical) return@launch
                val existingKeys = refreshedState.hashtagPosts.map { "${it.postType}:${it.id}" }.toSet()
                val trulyNew = enrichedAccessible.filter { "${it.postType}:${it.id}" !in existingKeys }

                _uiState.update { s ->
                    s.copy(
                        hashtagPosts = s.hashtagPosts + trulyNew,
                        isLoadingMoreHashtagPosts = false,
                        hasMoreHashtagPosts = nextPage.size >= 10 && trulyNew.isNotEmpty(),
                        hashtagPostsOffset = nextOffset + nextPage.size
                    )
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingMoreHashtagPosts = false, hasMoreHashtagPosts = false) }
            }
        }
    }

    fun refreshActiveHashtagIfNeeded() {
        val state = _uiState.value
        val canonical = state.activeHashtag
        if (canonical.isBlank()) return
        val (localPosts, localDiscussions) = buildLocalHashtagMatches(canonical, state.hashtagSort, state)
        val merged = (localPosts + state.hashtagPosts.filter { existing ->
            // Remove posts that were deleted or hidden from state.posts if they were regular feed posts
            existing.postType == "group_post" || state.posts.any { it.id == existing.id }
        }).distinctBy { "${it.postType}:${it.id}" }.let { list ->
            if (state.hashtagSort == "popular") {
                list.sortedByDescending { it.likesCount + it.commentsCount * 2 + it.sharesCount * 2 }
            } else {
                list.sortedByDescending { it.id }
            }
        }
        _uiState.update { s ->
            if (s.activeHashtag != canonical) s
            else s.copy(
                hashtagPosts = merged,
                hashtagDiscussions = localDiscussions
            )
        }
    }
}
