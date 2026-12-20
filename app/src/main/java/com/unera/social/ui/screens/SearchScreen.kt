package com.unera.social.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.unera.social.model.*
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.FeatheredIcons
import com.unera.social.ui.components.GalleryViewerDialog
import com.unera.social.ui.components.ReactionsSheetDialog
import com.unera.social.ui.components.ShareBottomSheetDialog
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import org.json.JSONArray
import org.json.JSONObject

private const val STORAGE_KEY = "unera_recent_searches_cache"
private const val PREFS_KEY_ITEMS = "items"

/**
 * RecentSearchItem - Model representing a recent search entry.
 */
data class RecentSearchItem(
    val id: String,
    val query: String,
    val type: String, // "query", "user", "group", "reel"
    val targetId: Long? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val avatar: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * SharedPreferences storage helper for caching recent searches.
 */
private object RecentSearchCache {
    fun load(context: Context): List<RecentSearchItem> {
        val prefs = context.getSharedPreferences(STORAGE_KEY, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREFS_KEY_ITEMS, null) ?: return emptyList()
        return try {
            val jsonArray = JSONArray(raw)
            val list = mutableListOf<RecentSearchItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    RecentSearchItem(
                        id = obj.optString("id", "${System.currentTimeMillis()}-$i"),
                        query = obj.optString("query", ""),
                        type = obj.optString("type", "query"),
                        targetId = if (obj.has("targetId") && !obj.isNull("targetId")) obj.optLong("targetId") else null,
                        title = if (obj.has("title") && !obj.isNull("title")) obj.optString("title") else null,
                        subtitle = if (obj.has("subtitle") && !obj.isNull("subtitle")) obj.optString("subtitle") else null,
                        avatar = if (obj.has("avatar") && !obj.isNull("avatar")) obj.optString("avatar") else null,
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, items: List<RecentSearchItem>) {
        try {
            val prefs = context.getSharedPreferences(STORAGE_KEY, Context.MODE_PRIVATE)
            val jsonArray = JSONArray()
            for (item in items) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("query", item.query)
                    put("type", item.type)
                    if (item.targetId != null) put("targetId", item.targetId)
                    if (item.title != null) put("title", item.title)
                    if (item.subtitle != null) put("subtitle", item.subtitle)
                    if (item.avatar != null) put("avatar", item.avatar)
                    put("timestamp", item.timestamp)
                }
                jsonArray.put(obj)
            }
            prefs.edit().putString(PREFS_KEY_ITEMS, jsonArray.toString()).apply()
        } catch (_: Exception) {
            // Silently ignore cache write failures
        }
    }
}

private val SUGGESTED_TOPICS = listOf(
    "Trending Reels",
    "Photography",
    "Music & Sounds",
    "Technology",
    "Art & Design",
    "Sports",
    "Food & Cooking"
)

/**
 * SearchScreen - Professional full-screen search experience:
 * - Clean pill search bar with back chevron on left, inline clear (X), and bold search button on right
 * - Results strictly prioritized: People (Users) -> Groups -> Full FeedScreen PostCards -> Videos & MarketPoint
 * - Full post interactivity (reactions, comments, shares, saves, gallery preview, follow, push more, report)
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    users: List<User> = emptyList(),
    posts: List<Post> = emptyList(),
    groupPosts: List<GroupPost> = emptyList(),
    reels: List<Reel> = emptyList(),
    groups: List<Group> = emptyList(),
    marketplaceItems: List<Product> = emptyList(),
    currentUser: User,
    isGuest: Boolean = false,
    onRequestAuth: () -> Unit = {},
    onProfileClick: (Long) -> Unit,
    onHashtagClick: ((String) -> Unit)? = null,
    onOpenGroup: ((Long) -> Unit)? = null,
    onFollow: ((Long) -> Unit)? = null,
    followingIds: Set<Long> = emptySet(),
    onVideoClick: ((Reel) -> Unit)? = null,
    onPostClick: ((Post) -> Unit)? = null,
    onViewProduct: ((Long) -> Unit)? = null,
    // Full FeedScreen PostCard interaction callbacks
    onLikePost: ((Long) -> Unit)? = null,
    onReactPost: ((Long, String) -> Unit)? = null,
    onCommentPost: ((Post) -> Unit)? = null,
    onSharePost: ((Long) -> Unit)? = null,
    onSavePost: ((Long) -> Unit)? = null,
    onOpenProduct: ((Product) -> Unit)? = null,
    onOpenEvent: ((Event) -> Unit)? = null,
    onPlayMusic: ((Song) -> Unit)? = null,
    onOpenVideoPost: ((Post) -> Unit)? = null,
    onStoryClick: ((Story) -> Unit)? = null,
    onDeletePost: ((Long) -> Unit)? = null,
    onEditPost: ((Long, String) -> Unit)? = null,
    onHidePost: ((Long) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    pushedPosts: Map<Long, Boolean> = emptyMap(),
    onLikeComment: ((Long, Long) -> Unit)? = null,
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val socialActions = com.unera.social.ui.components.LocalSocialTextActions.current
    val resolvedOnHashtagClick: (String) -> Unit = onHashtagClick ?: socialActions.onHashtagClick
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var query by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf("all") }
    var recentSearches by remember { mutableStateOf<List<RecentSearchItem>>(emptyList()) }

    // PostCard modal states matching FeedScreen
    var galleryImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var galleryIndex by remember { mutableIntStateOf(0) }
    var activePostForGallery by remember { mutableStateOf<Post?>(null) }
    var reactionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var shareSheetPost by remember { mutableStateOf<Post?>(null) }

    LaunchedEffect(Unit) {
        recentSearches = RecentSearchCache.load(context)
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    val saveRecentSearches: (List<RecentSearchItem>) -> Unit = { updatedList ->
        recentSearches = updatedList
        RecentSearchCache.save(context, updatedList)
    }

    val recordSearch: (String, String, Long?, String?, String?, String?) -> Unit =
        { searchQuery, type, targetId, title, subtitle, avatar ->
            val q = searchQuery.trim()
            if (q.isNotEmpty()) {
                val newItem = RecentSearchItem(
                    id = "$type-${targetId ?: q.lowercase()}-${System.currentTimeMillis()}",
                    query = q,
                    type = type,
                    targetId = targetId,
                    title = title,
                    subtitle = subtitle,
                    avatar = avatar,
                    timestamp = System.currentTimeMillis()
                )
                val filtered = recentSearches.filter { item ->
                    !(item.query.equals(q, ignoreCase = true) && item.type == type) &&
                        !(targetId != null && item.targetId == targetId)
                }
                saveRecentSearches(listOf(newItem) + filtered.take(19))
            }
        }

    val submitSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            recordSearch(trimmed, "query", null, null, null, null)
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    val removeRecentSearch: (String) -> Unit = { id ->
        saveRecentSearches(recentSearches.filter { it.id != id })
    }

    val clearAllRecent: () -> Unit = {
        saveRecentSearches(emptyList())
    }

    val rawTrimmed = query.trim()
    val trimmedQuery = rawTrimmed.lowercase()
    val isHashtagQuery = rawTrimmed.startsWith("#")
    val isMentionQuery = rawTrimmed.startsWith("@")
    val cleanEntityNeedle = remember(rawTrimmed) {
        rawTrimmed.removePrefix("#").removePrefix("@").trim().lowercase()
    }
    val normalizedHashtagNeedle = remember(rawTrimmed) {
        com.unera.social.data.SocialEntityParser.normalizeHashtag(rawTrimmed)
    }

    // Debounced live user search for @username and people discovery
    var remoteSearchedUsers by remember { mutableStateOf<List<User>>(emptyList()) }
    LaunchedEffect(cleanEntityNeedle, isHashtagQuery) {
        if (cleanEntityNeedle.length >= 2 && !isHashtagQuery) {
            kotlinx.coroutines.delay(250L)
            try {
                remoteSearchedUsers = socialActions.searchUsersForMention(cleanEntityNeedle)
            } catch (_: Exception) {}
        } else {
            remoteSearchedUsers = emptyList()
        }
    }

    val searchableUsers = remember(users, remoteSearchedUsers) {
        (users + remoteSearchedUsers).distinctBy { it.id }
    }

    val filteredUsers = remember(searchableUsers, trimmedQuery, cleanEntityNeedle, isHashtagQuery, isMentionQuery) {
        if (trimmedQuery.isBlank() || isHashtagQuery) emptyList()
        else {
            val needle = if (isMentionQuery) cleanEntityNeedle else trimmedQuery
            if (needle.isBlank()) searchableUsers.take(10)
            else searchableUsers.filter { u ->
                val handle = com.unera.social.data.SocialEntityParser.resolveMentionHandle(u).lowercase()
                u.username.lowercase().removePrefix("@").contains(needle) ||
                    handle.contains(needle) ||
                    u.name.lowercase().contains(needle) ||
                    (!isMentionQuery && (u.bio.lowercase().contains(needle) || u.location.lowercase().contains(needle)))
            }.sortedWith(
                compareByDescending<User> {
                    val h = com.unera.social.data.SocialEntityParser.resolveMentionHandle(it).lowercase()
                    h == needle || it.username.lowercase().removePrefix("@") == needle
                }.thenByDescending {
                    val h = com.unera.social.data.SocialEntityParser.resolveMentionHandle(it).lowercase()
                    h.startsWith(needle) || it.name.lowercase().startsWith(needle)
                }
            )
        }
    }

    val filteredGroups = remember(groups, trimmedQuery, isHashtagQuery, isMentionQuery) {
        if (trimmedQuery.isBlank() || isHashtagQuery || isMentionQuery) emptyList()
        else groups.filter { g ->
            g.name.lowercase().contains(trimmedQuery) ||
                g.description.lowercase().contains(trimmedQuery) ||
                g.category.lowercase().contains(trimmedQuery)
        }
    }

    val groupPostsByGroup = remember(groupPosts) { groupPosts.groupBy { it.groupId } }

    // Dynamic real hashtags aggregated from real public posts, accessible group posts, and discussions
    val allRealHashtags = remember(posts, groupPostsByGroup, groups, currentUser.id) {
        com.unera.social.data.SocialEntityParser.buildHashtagSummaries(
            posts = posts,
            groupPostsByGroup = groupPostsByGroup,
            groups = groups,
            currentUserId = currentUser.id
        )
    }

    val filteredHashtags = remember(allRealHashtags, trimmedQuery, cleanEntityNeedle, isHashtagQuery, isMentionQuery) {
        if (trimmedQuery.isBlank() || isMentionQuery) emptyList()
        else {
            val needle = cleanEntityNeedle
            if (needle.isBlank() && isHashtagQuery) {
                allRealHashtags.take(10)
            } else {
                allRealHashtags.filter { it.canonicalTag.contains(needle) }
            }
        }
    }

    // If user explicitly types a valid #hashtag (e.g. #GPT) not yet in cached feed, still offer direct topic exploration
    val directExploreHashtag = remember(isHashtagQuery, normalizedHashtagNeedle, filteredHashtags, rawTrimmed) {
        if (isHashtagQuery && normalizedHashtagNeedle.isNotBlank() && filteredHashtags.none { it.canonicalTag == normalizedHashtagNeedle }) {
            com.unera.social.data.HashtagSummary(
                canonicalTag = normalizedHashtagNeedle,
                displayTag = rawTrimmed.removePrefix("#").trim(),
                postsCount = 0,
                discussionsCount = 0,
                totalEngagement = 0
            )
        } else null
    }

    val filteredPosts = remember(posts, groupPosts, groups, currentUser.id, trimmedQuery, cleanEntityNeedle, isHashtagQuery, isMentionQuery, normalizedHashtagNeedle) {
        if (trimmedQuery.isBlank()) emptyList()
        else {
            val accessibleFeed = posts.filter { p ->
                com.unera.social.data.SocialEntityParser.isPostPubliclyAccessible(
                    post = p,
                    currentUserId = currentUser.id,
                    groups = groups
                )
            }
            val accessibleGroupFeed = groupPosts.mapNotNull { gp ->
                val group = groups.firstOrNull { it.id == gp.groupId } ?: return@mapNotNull null
                if (group.isPrivate && !group.isMember) return@mapNotNull null
                com.unera.social.data.SocialEntityParser.groupPostToFeedPost(gp, group)
            }
            val pool = (accessibleFeed + accessibleGroupFeed).distinctBy { "${it.postType}:${it.id}" }

            pool.filter { p ->
                when {
                    isHashtagQuery -> {
                        if (normalizedHashtagNeedle.isNotBlank()) {
                            com.unera.social.data.SocialEntityParser.containsHashtag(p.content, normalizedHashtagNeedle) ||
                                com.unera.social.data.SocialEntityParser.containsHashtag(p.sharedPost?.content, normalizedHashtagNeedle)
                        } else {
                            p.content.lowercase().contains("#")
                        }
                    }
                    isMentionQuery -> {
                        val needle = cleanEntityNeedle
                        if (needle.isBlank()) false
                        else {
                            com.unera.social.data.SocialEntityParser.extractMentionUsernames(p.content).any { it.contains(needle) } ||
                                p.author.username.lowercase().removePrefix("@").contains(needle) ||
                                p.author.name.lowercase().contains(needle)
                        }
                    }
                    else -> {
                        p.content.lowercase().contains(trimmedQuery) ||
                            p.author.name.lowercase().contains(trimmedQuery) ||
                            p.author.username.lowercase().contains(trimmedQuery) ||
                            (p.groupName?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.jobTitle?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.company?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.product?.title?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.event?.title?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.song?.title?.lowercase()?.contains(trimmedQuery) == true) ||
                            (p.sharedPost?.content?.lowercase()?.contains(trimmedQuery) == true)
                    }
                }
            }
        }
    }

    val filteredReels = remember(reels, trimmedQuery, isHashtagQuery, isMentionQuery) {
        if (trimmedQuery.isBlank() || isHashtagQuery || isMentionQuery) emptyList()
        else reels.filter { r ->
            r.caption.lowercase().contains(trimmedQuery) ||
                r.musicTitle.lowercase().contains(trimmedQuery) ||
                r.author.name.lowercase().contains(trimmedQuery)
        }
    }

    val filteredProducts = remember(marketplaceItems, trimmedQuery, isHashtagQuery, isMentionQuery) {
        if (trimmedQuery.isBlank() || isHashtagQuery || isMentionQuery) emptyList()
        else marketplaceItems.filter { p ->
            p.title.lowercase().contains(trimmedQuery) ||
                p.description.lowercase().contains(trimmedQuery) ||
                p.category.lowercase().contains(trimmedQuery)
        }
    }

    val allMatchedHashtags = remember(filteredHashtags, directExploreHashtag) {
        if (directExploreHashtag != null) listOf(directExploreHashtag) + filteredHashtags else filteredHashtags
    }

    val totalResults = allMatchedHashtags.size +
        filteredUsers.size +
        filteredGroups.size +
        filteredPosts.size +
        filteredReels.size +
        filteredProducts.size

    val handleSelectHashtag: (com.unera.social.data.HashtagSummary) -> Unit = { summary ->
        val label = "#${summary.displayTag}"
        recordSearch(
            label,
            "hashtag",
            null,
            label,
            if (summary.totalCount > 0) "${summary.totalCount} ${if (summary.totalCount == 1) "post" else "posts"}" else "Explore hashtag",
            null
        )
        keyboardController?.hide()
        focusManager.clearFocus()
        resolvedOnHashtagClick(summary.displayTag)
    }

    val handleSelectUser: (User) -> Unit = { user ->
        recordSearch(
            user.name.ifBlank { user.username },
            "user",
            user.id,
            user.name.ifBlank { user.username },
            if (user.username.startsWith("@")) user.username else "@${user.username}",
            user.profileImageUrl
        )
        onProfileClick(user.id)
    }

    val handleSelectGroup: (Group) -> Unit = { group ->
        recordSearch(
            group.name,
            "group",
            group.id,
            group.name,
            "${group.membersCount} members",
            group.profileImageUrl.ifBlank { group.coverImageUrl }
        )
        onOpenGroup?.invoke(group.id)
    }

    val handleSelectReel: (Reel) -> Unit = { reel ->
        recordSearch(
            reel.caption.ifBlank { "Video Reel" },
            "reel",
            reel.id,
            reel.caption.ifBlank { "Video Reel" },
            reel.author.name,
            reel.thumbnailUrl
        )
        onVideoClick?.invoke(reel)
    }

    val handleRecentClick: (RecentSearchItem) -> Unit = { item ->
        when (item.type) {
            "hashtag" -> {
                keyboardController?.hide()
                focusManager.clearFocus()
                resolvedOnHashtagClick(item.query.removePrefix("#"))
            }
            "user" -> {
                if (item.targetId != null) onProfileClick(item.targetId)
                else query = item.query
            }
            "group" -> {
                if (item.targetId != null) onOpenGroup?.invoke(item.targetId)
                else query = item.query
            }
            "reel" -> {
                val found = reels.find { it.id == item.targetId }
                if (found != null) onVideoClick?.invoke(found)
                else query = item.query
            }
            else -> {
                query = item.query
                keyboardController?.hide()
                focusManager.clearFocus()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("search_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. PROFESSIONAL TOP SEARCH BAR (Back Chevron | Rounded Pill Input with inline X | Search Icon)
            Surface(
                color = AppColors.bgSurface,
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
                            .height(60.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left: Bold Back Chevron (48dp touch target)
                        IconButton(
                            onClick = {
                                keyboardController?.hide()
                                onBack()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("search_back_button")
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Center: Smooth Pill Input Container with inline Clear (X)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(AppColors.bgInput)
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Search people, #hashtags, @users, posts...",
                                        color = AppColors.textMuted,
                                        fontSize = 15.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = {
                                        query = it
                                        if (it.isBlank()) activeTab = "all"
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .testTag("search_input_field"),
                                    textStyle = TextStyle(
                                        color = AppColors.textPrimary,
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    singleLine = true,
                                    cursorBrush = SolidColor(AppColors.primaryBlue),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { submitSearch() }
                                    )
                                )
                            }

                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        query = ""
                                        activeTab = "all"
                                        try {
                                            focusRequester.requestFocus()
                                        } catch (_: Exception) {}
                                    },
                                    modifier = Modifier.testTag("search_clear_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear search",
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Right: Bold Search Icon Button (48dp touch target)
                        IconButton(
                            onClick = { submitSearch() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("search_submit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    // 2. FILTER TABS (Ordered: All -> People -> Groups -> Posts -> Videos -> MarketPoint)
                    if (trimmedQuery.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_filter_tabs")
                        ) {
                            item {
                                SearchFilterTab(
                                    label = "All",
                                    isSelected = activeTab == "all",
                                    onClick = { activeTab = "all" }
                                )
                            }
                            if (allMatchedHashtags.isNotEmpty() || isHashtagQuery) {
                                item {
                                    SearchFilterTab(
                                        label = "Hashtags (${allMatchedHashtags.size})",
                                        isSelected = activeTab == "hashtags",
                                        onClick = { activeTab = "hashtags" }
                                    )
                                }
                            }
                            item {
                                SearchFilterTab(
                                    label = "People (${filteredUsers.size})",
                                    isSelected = activeTab == "people",
                                    onClick = { activeTab = "people" }
                                )
                            }
                            item {
                                SearchFilterTab(
                                    label = "Groups (${filteredGroups.size})",
                                    isSelected = activeTab == "groups",
                                    onClick = { activeTab = "groups" }
                                )
                            }
                            item {
                                SearchFilterTab(
                                    label = "Posts (${filteredPosts.size})",
                                    isSelected = activeTab == "posts",
                                    onClick = { activeTab = "posts" }
                                )
                            }
                            if (filteredReels.isNotEmpty()) {
                                item {
                                    SearchFilterTab(
                                        label = "Videos (${filteredReels.size})",
                                        isSelected = activeTab == "videos",
                                        onClick = { activeTab = "videos" }
                                    )
                                }
                            }
                            if (filteredProducts.isNotEmpty()) {
                                item {
                                    SearchFilterTab(
                                        label = "MarketPoint (${filteredProducts.size})",
                                        isSelected = activeTab == "marketplace",
                                        onClick = { activeTab = "marketplace" }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = AppColors.border, thickness = 1.dp)
                }
            }

            // 3. MAIN RESULTS / RECENT SEARCHES LIST (Full-bleed so PostCards match FeedScreen 1:1)
            LazyColumn(
                contentPadding = PaddingValues(bottom = 32.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("search_results_list")
            ) {
                // ========================================================
                // STATE A: EMPTY QUERY -> RECENT SEARCHES & TOPICS
                // ========================================================
                if (trimmedQuery.isEmpty()) {
                    item(key = "recent_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCard)
                                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent",
                                fontSize = 18.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.textPrimary
                            )

                            if (recentSearches.isNotEmpty()) {
                                TextButton(
                                    onClick = { clearAllRecent() },
                                    modifier = Modifier.testTag("search_clear_all_recent")
                                ) {
                                    Text(
                                        text = "Clear all",
                                        fontSize = 14.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.primaryBlue
                                    )
                                }
                            }
                        }
                    }

                    if (recentSearches.isNotEmpty()) {
                        items(recentSearches, key = { "recent_${it.id}" }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .clickable { handleRecentClick(item) }
                                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!item.avatar.isNullOrBlank()) {
                                    FeatheredAvatar(
                                        imageUrl = item.avatar,
                                        name = item.title ?: item.query,
                                        size = 44.dp
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(AppColors.bgInput),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val icon = when (item.type) {
                                            "hashtag" -> Icons.Default.Tag
                                            "user" -> Icons.Default.Person
                                            "group" -> Icons.Default.Groups
                                            "reel" -> Icons.Default.PlayArrow
                                            else -> Icons.Default.History
                                        }
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (item.type == "hashtag") AppColors.primaryBlue else AppColors.textSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title ?: item.query,
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.subtitle ?: "Recent search",
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { removeRecentSearch(item.id) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove recent search",
                                        tint = AppColors.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "recent_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .padding(vertical = 32.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.bgInput),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Search Feathered",
                                    fontSize = 17.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Find people, groups, and posts across the community.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    // Live Trending Hashtags from real community posts (only shown if real hashtags exist)
                    if (allRealHashtags.isNotEmpty()) {
                        item(key = "live_trending_hashtags") {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .padding(vertical = 12.dp)
                            ) {
                                Text(
                                    text = "Trending Hashtags",
                                    fontSize = 16.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                                allRealHashtags.take(6).forEach { tagSummary ->
                                    SearchHashtagRow(
                                        summary = tagSummary,
                                        onClick = { handleSelectHashtag(tagSummary) }
                                    )
                                }
                            }
                        }
                    }

                    item(key = "suggested_topics") {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCard)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = "Suggested topics",
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.textPrimary,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )

                            OptInFlowRowWrapper(
                                topics = SUGGESTED_TOPICS,
                                onTopicClick = { topic ->
                                    query = topic
                                    recordSearch(topic, "query", null, null, null, null)
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                }
                            )
                        }
                    }
                }

                // ========================================================
                // STATE B: QUERY ENTERED -> USERS -> GROUPS -> FULL POSTS
                // ========================================================
                if (trimmedQuery.isNotEmpty()) {
                    if (totalResults == 0) {
                        item(key = "no_results") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .padding(vertical = 48.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "No results found for \"${query.trim()}\"",
                                    fontSize = 17.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.textPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Try searching with a different name, group, or keyword.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    // --------------------------------------------------------
                    // 0. HASHTAGS (Prioritized at top when searching #hashtag or matching topics)
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "hashtags") && allMatchedHashtags.isNotEmpty()) {
                        val displayHashtags = if (activeTab == "hashtags") allMatchedHashtags else allMatchedHashtags.take(4)

                        item(key = "section_hashtags_header") {
                            SearchSectionHeader(
                                title = "Hashtags",
                                count = allMatchedHashtags.size,
                                showSeeAll = activeTab == "all" && allMatchedHashtags.size > 4,
                                onSeeAll = { activeTab = "hashtags" }
                            )
                        }

                        items(displayHashtags, key = { "search_hashtag_${it.canonicalTag}" }) { tagSummary ->
                            SearchHashtagRow(
                                summary = tagSummary,
                                onClick = { handleSelectHashtag(tagSummary) }
                            )
                        }

                        item(key = "section_hashtags_divider") {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(AppColors.bgScreen)
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 1. FIRST: PEOPLE (USERS)
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "people") && filteredUsers.isNotEmpty()) {
                        val displayUsers = if (activeTab == "people") filteredUsers else filteredUsers.take(5)

                        item(key = "section_people_header") {
                            SearchSectionHeader(
                                title = "People",
                                count = filteredUsers.size,
                                showSeeAll = activeTab == "all" && filteredUsers.size > 5,
                                onSeeAll = { activeTab = "people" }
                            )
                        }

                        items(displayUsers, key = { "search_user_${it.id}" }) { user ->
                            val isFollowed = followingIds.contains(user.id) || user.isFollowing
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .clickable { handleSelectUser(user) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("search_user_row_${user.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FeatheredAvatar(
                                    imageUrl = user.profileImageUrl,
                                    name = user.name,
                                    size = 52.dp
                                )

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = user.name,
                                            fontSize = 17.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (user.isVerified) {
                                            VerifiedBadge(size = 16.dp)
                                        }
                                    }

                                    val handleText = if (user.username.startsWith("@")) user.username else "@${user.username}"
                                    val subline = user.location.takeIf { it.isNotBlank() }
                                        ?.let { "$handleText • $it" }
                                        ?: handleText
                                    Text(
                                        text = subline,
                                        fontSize = 14.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (currentUser.id != user.id && onFollow != null) {
                                    Button(
                                        onClick = { onFollow(user.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isFollowed) AppColors.bgChip else AppColors.primaryBlue,
                                            contentColor = if (isFollowed) AppColors.textPrimary else Color.White
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .widthIn(min = 96.dp)
                                            .height(40.dp)
                                            .testTag("search_follow_user_${user.id}")
                                    ) {
                                        Text(
                                            text = if (isFollowed) "Following" else "Follow",
                                            fontSize = 14.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "section_people_spacer") {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(AppColors.bgScreen)
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 2. SECOND: GROUPS
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "groups") && filteredGroups.isNotEmpty()) {
                        val displayGroups = if (activeTab == "groups") filteredGroups else filteredGroups.take(5)

                        item(key = "section_groups_header") {
                            SearchSectionHeader(
                                title = "Groups",
                                count = filteredGroups.size,
                                showSeeAll = activeTab == "all" && filteredGroups.size > 5,
                                onSeeAll = { activeTab = "groups" }
                            )
                        }

                        items(displayGroups, key = { "search_group_${it.id}" }) { group ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .clickable { handleSelectGroup(group) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("search_group_row_${group.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val groupImg = group.profileImageUrl.ifBlank { group.coverImageUrl }
                                if (groupImg.isNotBlank()) {
                                    AsyncImage(
                                        model = groupImg,
                                        contentDescription = group.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(0.75.dp, AppColors.border, RoundedCornerShape(12.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(AppColors.bgBlueTint),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Groups,
                                            contentDescription = group.name,
                                            tint = AppColors.primaryBlue,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                ) {
                                    Text(
                                        text = group.name,
                                        fontSize = 17.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${if (group.isPrivate) "Private" else "Public"} • ${group.membersCount} members",
                                        fontSize = 14.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = { handleSelectGroup(group) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (AppColors.isLight) AppColors.bgBlueTint else AppColors.bgChip,
                                        contentColor = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .height(40.dp)
                                ) {
                                    Text(
                                        text = if (group.isMember) "Open" else "View",
                                        fontSize = 14.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        item(key = "section_groups_spacer") {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(AppColors.bgScreen)
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 3. THIRD: POSTS — FULL FEEDSCREEN POSTCARD 1:1
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "posts") && filteredPosts.isNotEmpty()) {
                        item(key = "section_posts_header") {
                            SearchSectionHeader(
                                title = "Posts",
                                count = filteredPosts.size,
                                showSeeAll = false,
                                onSeeAll = {}
                            )
                            HorizontalDivider(color = AppColors.border, thickness = 0.75.dp)
                        }

                        items(filteredPosts, key = { "search_post_${it.id}" }) { post ->
                            val isAuthorFollowed = followingIds.contains(post.author.id) || post.author.isFollowing
                            Column(modifier = Modifier.fillMaxWidth()) {
                                WebPostCard(
                                    post = post,
                                    currentUser = currentUser,
                                    isFollowing = isAuthorFollowed,
                                    onFollowToggle = {
                                        if (isGuest) onRequestAuth() else onFollow?.invoke(post.author.id)
                                    },
                                    onLike = {
                                        if (isGuest) onRequestAuth() else onLikePost?.invoke(post.id)
                                    },
                                    onReact = { reaction ->
                                        if (isGuest) onRequestAuth() else onReactPost?.invoke(post.id, reaction)
                                    },
                                    onComment = {
                                        if (onCommentPost != null) onCommentPost(post) else onPostClick?.invoke(post)
                                    },
                                    onShare = {
                                        shareSheetPost = post
                                    },
                                    onSave = {
                                        if (isGuest) onRequestAuth() else onSavePost?.invoke(post.id)
                                    },
                                    onUserClick = {
                                        onProfileClick(post.author.id)
                                    },
                                    onAuthorClick = { author ->
                                        onProfileClick(author.id)
                                    },
                                    onOpenGallery = { imgs, idx ->
                                        galleryImages = imgs
                                        galleryIndex = idx
                                        activePostForGallery = post
                                    },
                                    onOpenReactions = {
                                        reactionsSheetPost = post
                                    },
                                    onOpenProduct = { product ->
                                        if (onOpenProduct != null) onOpenProduct(product)
                                        else onViewProduct?.invoke(product.id)
                                    },
                                    onOpenEvent = { event ->
                                        onOpenEvent?.invoke(event)
                                    },
                                    onOpenGroup = { groupId ->
                                        onOpenGroup?.invoke(groupId)
                                    },
                                    onPlayMusic = { song ->
                                        onPlayMusic?.invoke(song)
                                    },
                                    onOpenVideo = { videoPost ->
                                        onOpenVideoPost?.invoke(videoPost)
                                    },
                                    onStoryClick = { story ->
                                        onStoryClick?.invoke(story)
                                    },
                                    onDeletePost = { postId ->
                                        onDeletePost?.invoke(postId)
                                    },
                                    onEditPost = { postId, newText ->
                                        onEditPost?.invoke(postId, newText)
                                    },
                                    onHidePost = { postId ->
                                        onHidePost?.invoke(postId)
                                    },
                                    onReportPost = onReportPost,
                                    onPushMore = onPushMore,
                                    pushedPosts = pushedPosts,
                                    allUsers = users,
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
                        }
                    }

                    // --------------------------------------------------------
                    // 4. VIDEOS & REELS (Shown after Posts in All or in Videos tab)
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "videos") && filteredReels.isNotEmpty()) {
                        val displayReels = if (activeTab == "videos") filteredReels else filteredReels.take(6)

                        item(key = "section_videos_header") {
                            SearchSectionHeader(
                                title = "Videos & Reels",
                                count = filteredReels.size,
                                showSeeAll = activeTab == "all" && filteredReels.size > 6,
                                onSeeAll = { activeTab = "videos" }
                            )
                        }

                        item(key = "section_videos_grid") {
                            val chunkedReels = displayReels.chunked(2)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                chunkedReels.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEach { reel ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(9f / 16f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.Black)
                                                    .clickable { handleSelectReel(reel) }
                                            ) {
                                                AsyncImage(
                                                    model = reel.thumbnailUrl,
                                                    contentDescription = reel.caption,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )

                                                Box(
                                                    modifier = Modifier
                                                        .padding(6.dp)
                                                        .size(26.dp)
                                                        .align(Alignment.TopEnd)
                                                        .clip(CircleShape)
                                                        .background(Color.Black.copy(alpha = 0.55f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.PlayArrow,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }

                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(90.dp)
                                                        .align(Alignment.BottomCenter)
                                                        .background(
                                                            Brush.verticalGradient(
                                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                                                            )
                                                        )
                                                )

                                                Column(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(8.dp)
                                                ) {
                                                    Text(
                                                        text = reel.caption.ifBlank { "Video Reel" },
                                                        fontSize = 12.sp,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.Medium,
                                                        color = Color.White,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = reel.author.name,
                                                        fontSize = 11.sp,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFFCBD5E1),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }

                                        if (rowItems.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(AppColors.bgScreen)
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 5. MARKETPOINT RESULTS
                    // --------------------------------------------------------
                    if ((activeTab == "all" || activeTab == "marketplace") && filteredProducts.isNotEmpty()) {
                        val displayProducts = if (activeTab == "marketplace") filteredProducts else filteredProducts.take(4)

                        item(key = "section_market_header") {
                            SearchSectionHeader(
                                title = "MarketPoint",
                                count = filteredProducts.size,
                                showSeeAll = activeTab == "all" && filteredProducts.size > 4,
                                onSeeAll = { activeTab = "marketplace" }
                            )
                        }

                        items(displayProducts, key = { "search_product_${it.id}" }) { product ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .clickable {
                                        recordSearch(
                                            product.title,
                                            "query",
                                            product.id,
                                            product.title,
                                            "${product.currency} ${product.price.toLong()}",
                                            product.imageUrl
                                        )
                                        if (onOpenProduct != null) onOpenProduct(product)
                                        else onViewProduct?.invoke(product.id)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = product.imageUrl,
                                    contentDescription = product.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(0.75.dp, AppColors.border, RoundedCornerShape(10.dp))
                                )

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                ) {
                                    Text(
                                        text = product.title,
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${product.currency} %,d".format(product.price.toLong()),
                                        fontSize = 14.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.primaryBlue
                                    )
                                    if (product.location.isNotBlank()) {
                                        Text(
                                            text = product.location,
                                            fontSize = 12.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal,
                                            color = AppColors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        if (onOpenProduct != null) onOpenProduct(product)
                                        else onViewProduct?.invoke(product.id)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (AppColors.isLight) AppColors.bgBlueTint else AppColors.bgChip,
                                        contentColor = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .height(40.dp)
                                ) {
                                    Text(
                                        text = "View",
                                        fontSize = 14.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-Screen Gallery Viewer Modal (matches FeedScreen 1:1)
        if (galleryImages.isNotEmpty() && activePostForGallery != null) {
            val liveGalleryPost = posts.find { it.id == activePostForGallery!!.id } ?: activePostForGallery!!
            GalleryViewerDialog(
                images = galleryImages,
                initialIndex = galleryIndex,
                post = liveGalleryPost,
                onDismiss = {
                    galleryImages = emptyList()
                    activePostForGallery = null
                },
                onLike = {
                    if (isGuest) onRequestAuth() else onLikePost?.invoke(liveGalleryPost.id)
                },
                onReact = { reaction ->
                    if (isGuest) onRequestAuth() else onReactPost?.invoke(liveGalleryPost.id, reaction)
                },
                onComment = {
                    galleryImages = emptyList()
                    activePostForGallery = null
                    if (onCommentPost != null) onCommentPost(liveGalleryPost) else onPostClick?.invoke(liveGalleryPost)
                },
                onShare = {
                    galleryImages = emptyList()
                    activePostForGallery = null
                    shareSheetPost = liveGalleryPost
                },
                onSave = {
                    if (isGuest) onRequestAuth() else onSavePost?.invoke(liveGalleryPost.id)
                },
                onReportPost = { postId, reason ->
                    onReportPost?.invoke(postId, reason)
                }
            )
        }

        // Reactions Sheet Modal
        reactionsSheetPost?.let { selectedPost ->
            val livePost = posts.find { it.id == selectedPost.id } ?: selectedPost
            ReactionsSheetDialog(
                post = livePost,
                allUsers = users,
                onDismiss = { reactionsSheetPost = null },
                onUserClick = { clickedUser ->
                    reactionsSheetPost = null
                    onProfileClick(clickedUser.id)
                }
            )
        }

        // Share Bottom Sheet Modal
        shareSheetPost?.let { selectedPost ->
            ShareBottomSheetDialog(
                post = selectedPost,
                onDismiss = { shareSheetPost = null },
                onShareToFeed = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(selectedPost.id)
                },
                onShareToGroup = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(selectedPost.id)
                },
                onSendMessage = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(selectedPost.id)
                },
                onCopyLink = {
                    shareSheetPost = null
                    if (isGuest) onRequestAuth() else onSharePost?.invoke(selectedPost.id)
                }
            )
        }
    }
}

@Composable
private fun SearchSectionHeader(
    title: String,
    count: Int,
    showSeeAll: Boolean,
    onSeeAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                color = AppColors.textPrimary
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.bgInput)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = count.toString(),
                    fontSize = 12.5.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textSecondary
                )
            }
        }

        if (showSeeAll) {
            TextButton(onClick = onSeeAll) {
                Text(
                    text = "See all",
                    fontSize = 14.5.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.primaryBlue
                )
            }
        }
    }
}

/**
 * Shaded pill filter tab matching Feathered's modern design language.
 */
@Composable
private fun SearchFilterTab(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val unselectedShade = if (AppColors.isLight) {
        Color(0xFF0F172A).copy(alpha = 0.065f)
    } else {
        Color.White.copy(alpha = 0.09f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .background(if (isSelected) AppColors.primaryBlue else unselectedShade)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontFamily = InterFontFamily,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            color = if (isSelected) Color.White else AppColors.textPrimary
        )
    }
}

/**
 * Suggested topic pills layout
 */
@Composable
private fun OptInFlowRowWrapper(
    topics: List<String>,
    onTopicClick: (String) -> Unit
) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        topics.forEach { tag ->
            Surface(
                onClick = { onTopicClick(tag) },
                shape = RoundedCornerShape(20.dp),
                color = AppColors.bgInput,
                border = BorderStroke(0.75.dp, AppColors.border.copy(alpha = 0.6f)),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tag,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchHashtagRow(
    summary: com.unera.social.data.HashtagSummary,
    onClick: () -> Unit
) {
    val countLabel = when {
        summary.postsCount > 0 && summary.discussionsCount > 0 ->
            "${summary.postsCount} ${if (summary.postsCount == 1) "post" else "posts"} · ${summary.discussionsCount} ${if (summary.discussionsCount == 1) "discussion" else "discussions"}"
        summary.postsCount > 0 ->
            "${summary.postsCount} ${if (summary.postsCount == 1) "post" else "posts"}"
        summary.discussionsCount > 0 ->
            "${summary.discussionsCount} ${if (summary.discussionsCount == 1) "discussion" else "discussions"}"
        else -> "Explore #${summary.displayTag} posts"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("search_hashtag_row_${summary.canonicalTag}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(AppColors.primaryBlue.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Tag,
                contentDescription = null,
                tint = AppColors.primaryBlue,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "#${summary.displayTag}",
                fontSize = 16.5.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                color = AppColors.primaryBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = countLabel,
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                color = AppColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = "Open hashtag",
            tint = AppColors.textMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

