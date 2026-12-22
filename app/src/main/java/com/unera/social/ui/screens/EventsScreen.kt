package com.unera.social.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.data.PostsApiService
import com.unera.social.model.*
import com.unera.social.ui.components.*
import com.unera.social.ui.navigation.DestinationType
import com.unera.social.ui.navigation.LocalSmartNavigationController
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Feathered Semantic Tokens
private val BrandBlue = Color(0xFF1877F2)
private val BrandBlueHover = Color(0xFF166FE5)
private val GoingGreen = Color(0xFF45BD62)
private val InterestedGold = Color(0xFFF7B928)
private val LocationRed = Color(0xFFF02849)

@Composable
fun EventsScreen(
    events: List<Event>,
    posts: List<Post> = emptyList(),
    currentUser: User? = null,
    isGuest: Boolean = false,
    onRequestAuth: () -> Unit = {},
    onToggleInterested: (Long) -> Unit = {},
    onToggleGoing: (Long) -> Unit = {},
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    onLikePost: ((Long) -> Unit)? = null,
    onReactPost: ((Long, String) -> Unit)? = null,
    onAddComment: ((Long, String) -> Unit)? = null,
    onAddReply: ((Long, Long, String) -> Unit)? = null,
    onSharePost: ((Long) -> Unit)? = null,
    onShareEvent: ((Post, String) -> Unit)? = null,
    onOpenCreateEvent: () -> Unit,
    onProfileClick: ((Long) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    modifier: Modifier = Modifier
) {
    val listState = rememberRestoredLazyListState(key = "EVENTS")
    val eventsContext = LocalContext.current
    val navController = LocalSmartNavigationController.current
    val eventsScope = rememberCoroutineScope()

    val viewerCountry = remember(currentUser?.location) { resolveUserCountry(currentUser?.location) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var selectedSort by remember { mutableStateOf("Date") } // "Date" or "Popular"
    var countryFilterMode by remember { mutableStateOf("country") } // "country" (Across user's country) or "worldwide"
    var previewEvent by remember { mutableStateOf<Event?>(null) }
    var activeDiscussionPost by remember { mutableStateOf<Post?>(null) }
    var activeReactionsPost by remember { mutableStateOf<Post?>(null) }
    var activeSharePost by remember { mutableStateOf<Post?>(null) }

    val filterOptions = listOf("All", "Upcoming", "Going", "Interested", "Tech & Summits", "Music & Beach")

    val filteredAndSortedEvents = remember(events, selectedFilter, selectedSort, searchQuery, countryFilterMode, viewerCountry) {
        var list = events

        // Filter by country location:
        // If "country", show events in user's country, or events where visibility is worldwide (ignoring country restriction)
        if (countryFilterMode == "country") {
            list = list.filter { ev ->
                ev.visibility == "worldwide" ||
                ev.groupId != null ||
                (currentUser != null && ev.organizer.id == currentUser.id) ||
                ev.location.contains(viewerCountry.name, ignoreCase = true) ||
                ev.organizer.location.contains(viewerCountry.name, ignoreCase = true) ||
                resolveUserCountry(ev.location).code == viewerCountry.code ||
                resolveUserCountry(ev.organizer.location).code == viewerCountry.code
            }
        }

        // Filter by category / tab
        list = when (selectedFilter) {
            "Going" -> list.filter { it.isGoing }
            "Interested" -> list.filter { it.isInterested }
            "Upcoming" -> list.filter { !it.date.lowercase().contains("past") }
            "Tech & Summits" -> list.filter {
                it.title.contains("Tech", ignoreCase = true) ||
                it.title.contains("Summit", ignoreCase = true) ||
                it.title.contains("Masterclass", ignoreCase = true)
            }
            "Music & Beach" -> list.filter {
                it.title.contains("Acoustic", ignoreCase = true) ||
                it.title.contains("Beach", ignoreCase = true) ||
                it.title.contains("Zanzibar", ignoreCase = true)
            }
            else -> list
        }

        // Filter by search query
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                it.location.lowercase().contains(q) ||
                it.description.lowercase().contains(q)
            }
        }

        // Sort & deduplicate for stable LazyColumn keys
        val sorted = when (selectedSort) {
            "Popular" -> list.sortedByDescending { it.goingCount + it.interestedCount }
            else -> list
        }
        sorted.distinctBy { it.id }
    }

    // Zero-Jolt Smart Events Buffer matching FeedScreen:
    // Applies in-place updates (RSVP, likes, comments, shares, edits, deletions) immediately without scroll jump,
    // and surfaces a floating "New events" pill when brand-new top events arrive while scrolled deep.
    var stableEvents by remember { mutableStateOf(filteredAndSortedEvents) }
    var pendingFreshEvents by remember { mutableStateOf<List<Event>?>(null) }

    // Immediately apply when user changes filters/search/sort
    LaunchedEffect(selectedFilter, selectedSort, searchQuery, countryFilterMode) {
        stableEvents = filteredAndSortedEvents
        pendingFreshEvents = null
    }

    LaunchedEffect(filteredAndSortedEvents) {
        val incoming = filteredAndSortedEvents
        val current = stableEvents
        if (current.isEmpty() || listState.firstVisibleItemIndex < 3) {
            stableEvents = incoming
            pendingFreshEvents = null
        } else {
            val currentIds = current.map { it.id }.toSet()
            val incomingById = incoming.associateBy { it.id }
            val currentTopId = current.firstOrNull()?.id
            val incomingTopId = incoming.firstOrNull()?.id
            val brandNewTop = incoming.takeWhile { it.id != currentTopId }
                .filter { !currentIds.contains(it.id) }
            val brandNewTopIds = brandNewTop.map { it.id }.toSet()

            val updatedCurrent = current.mapNotNull { old -> incomingById[old.id] }
            val appendedTail = incoming.filter { ev ->
                !currentIds.contains(ev.id) && !brandNewTopIds.contains(ev.id)
            }
            val mergedStable = updatedCurrent + appendedTail
            stableEvents = if (mergedStable.isNotEmpty()) mergedStable else incoming

            if (brandNewTop.isNotEmpty() && incomingTopId != currentTopId) {
                pendingFreshEvents = incoming
            } else if (pendingFreshEvents != null && incomingTopId == currentTopId) {
                pendingFreshEvents = null
            }
        }
    }

    val displayedEvents = stableEvents

    // Stable item-key -> index map (zero layout shift on mutations)
    val eventIndexByKey = remember(displayedEvents) {
        buildMap(displayedEvents.size) {
            displayedEvents.forEachIndexed { idx, ev ->
                put("event_${ev.id}", idx)
            }
        }
    }

    // Compute currently visible event index range inside displayedEvents (3 header items above list)
    val visibleEventRange by remember(listState, displayedEvents.size, eventIndexByKey) {
        derivedStateOf {
            if (displayedEvents.isEmpty()) return@derivedStateOf 0 to -1
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val keyStr = info.key as? String ?: return@mapNotNull null
                eventIndexByKey[keyStr]
            }
            if (visibleIndices.isNotEmpty()) {
                visibleIndices.min() to visibleIndices.max()
            } else {
                val approxFirst = (listState.firstVisibleItemIndex - 3).coerceIn(0, displayedEvents.lastIndex)
                approxFirst to (approxFirst + 1).coerceAtMost(displayedEvents.lastIndex)
            }
        }
    }

    // Smart Velocity-Aware Distance Prefetcher matching FeedScreen (strictly 0 KB beyond 4th event!):
    // - Distance 0..2 toward viewport -> immediately prefetch FEED cover & 128px avatar (ready in RAM before entering screen!)
    // - Distance 3..4 toward viewport -> after 45ms fling settle, prefetch THUMB_ONLY (starts strictly at 4th event!)
    // - Distance > 4                  -> strictly 0 KB downloaded
    LaunchedEffect(listState, displayedEvents) {
        snapshotFlow { visibleEventRange }
            .collectLatest { (firstVisible, lastVisible) ->
                if (displayedEvents.isEmpty() || lastVisible < firstVisible) return@collectLatest
                val windowStart = (firstVisible - 4).coerceAtLeast(0)
                val windowEnd = (lastVisible + 4).coerceAtMost(displayedEvents.lastIndex)

                // Priority 1: Visible & 1..2 items toward viewport -> ensure FEED images are ready in RAM now
                for (i in windowStart..windowEnd) {
                    val distance = when {
                        i in firstVisible..lastVisible -> 0
                        i < firstVisible -> firstVisible - i
                        else -> i - lastVisible
                    }
                    if (distance <= 2) {
                        com.unera.social.data.FeatheredMediaCache.prefetchEventForTier(
                            context = eventsContext,
                            event = displayedEvents[i],
                            tier = com.unera.social.data.FeedMediaTier.FEED
                        )
                    }
                }

                // Brief velocity debounce so fast flings don't waste data on skipped events
                kotlinx.coroutines.delay(45L)

                // Priority 2: 3..4 items toward viewport -> warm THUMB_ONLY (starts strictly at 4th event!)
                for (i in windowStart..windowEnd) {
                    val distance = when {
                        i in firstVisible..lastVisible -> 0
                        i < firstVisible -> firstVisible - i
                        else -> i - lastVisible
                    }
                    if (distance in 3..4) {
                        com.unera.social.data.FeatheredMediaCache.prefetchEventForTier(
                            context = eventsContext,
                            event = displayedEvents[i],
                            tier = com.unera.social.data.FeedMediaTier.THUMB_ONLY
                        )
                    }
                }
            }
    }

    // Map posts by event ID once for O(1) lookup without scanning posts on every item recomposition
    val postByEventId = remember(posts) {
        buildMap<Long, Post>(posts.size) {
            posts.forEach { p ->
                val eid = p.event?.id ?: if (p.postType == "event") p.id else null
                if (eid != null) put(eid, p)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("events_screen")
    ) {
        ProvideScrollGestureGuard(listState) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 96.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Top Header Bar (Blue in Light Mode)
            item {
                Surface(
                    color = AppColors.headerBg,
                    shadowElevation = if (AppColors.isLight) 2.dp else 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Events",
                                        fontFamily = InterFontFamily,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.headerText
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    // Live Discovery Pulse Indicator
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (AppColors.isLight) Color(0xFF86EFAC) else GoingGreen)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Live",
                                        fontFamily = InterFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (AppColors.isLight) Color(0xFFDCFCE7) else GoingGreen
                                    )
                                }
                                Text(
                                    text = "Discover conferences, sessions & meetups",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.headerSubtext
                                )
                            }

                            Button(
                                onClick = onOpenCreateEvent,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (AppColors.isLight) Color.White else BrandBlue,
                                    contentColor = if (AppColors.isLight) BrandBlue else Color.White
                                ),
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("create_event_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Create Event",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Create",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // 2. Search Input Field
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 14.sp
                        ),
                        placeholder = {
                            Text(
                                text = "Search events by title, venue, or city...",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                fontSize = 13.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear",
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AppColors.bgCard,
                            unfocusedContainerColor = AppColors.bgCard,
                            focusedBorderColor = BrandBlue,
                            unfocusedBorderColor = AppColors.border,
                            focusedTextColor = AppColors.textPrimary,
                            unfocusedTextColor = AppColors.textPrimary,
                            cursorColor = BrandBlue
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("events_search_bar")
                    )
                }
            }

            // 3. Country Location Scope & Category Filter Chips
            item {
                Column(modifier = Modifier.padding(top = 10.dp, bottom = 6.dp)) {
                    // Country Location Scope: "Across [Country]" vs "Worldwide"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isCountrySelected = countryFilterMode == "country"
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isCountrySelected) AppColors.bgBlueTint else AppColors.bgCard,
                            border = BorderStroke(1.dp, if (isCountrySelected) BrandBlue else AppColors.border),
                            modifier = Modifier
                                .clickable { countryFilterMode = "country" }
                                .testTag("events_country_scope_btn")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(text = viewerCountry.flag, fontFamily = InterFontFamily, fontSize = 14.sp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Across ${viewerCountry.name}",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = if (isCountrySelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCountrySelected) {
                                        if (AppColors.isLight) BrandBlue else Color(0xFF38BDF8)
                                    } else AppColors.textSecondary
                                )
                            }
                        }

                        val isWorldwideSelected = countryFilterMode == "worldwide"
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isWorldwideSelected) AppColors.bgBlueTint else AppColors.bgCard,
                            border = BorderStroke(1.dp, if (isWorldwideSelected) BrandBlue else AppColors.border),
                            modifier = Modifier
                                .clickable { countryFilterMode = "worldwide" }
                                .testTag("events_worldwide_scope_btn")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(text = "🌍", fontFamily = InterFontFamily, fontSize = 14.sp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Worldwide",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = if (isWorldwideSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isWorldwideSelected) {
                                        if (AppColors.isLight) BrandBlue else Color(0xFF38BDF8)
                                    } else AppColors.textSecondary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filterOptions) { filter ->
                            val isSelected = filter == selectedFilter
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (isSelected) BrandBlue else AppColors.bgCard,
                                border = if (isSelected) null else BorderStroke(1.dp, AppColors.border),
                                modifier = Modifier
                                    .clickable { selectedFilter = filter }
                                    .testTag("event_filter_$filter")
                            ) {
                                Text(
                                    text = filter,
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isSelected) Color.White else AppColors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    // Sort row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${filteredAndSortedEvents.size} events found",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.textSecondary
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sort:",
                                fontFamily = InterFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary
                            )
                            listOf("Date", "Popular").forEach { sortOption ->
                                val isSortActive = selectedSort == sortOption
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSortActive) AppColors.bgBlueTint else Color.Transparent,
                                    modifier = Modifier.clickable { selectedSort = sortOption }
                                ) {
                                    Text(
                                        text = sortOption,
                                        fontFamily = InterFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSortActive) FontWeight.Medium else FontWeight.Normal,
                                        color = if (isSortActive) BrandBlue else AppColors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Events Feed List
            if (displayedEvents.isEmpty()) {
                item(key = "events_empty_state", contentType = "empty_state") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(AppColors.bgCard),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.EventBusy,
                                contentDescription = null,
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "No events found",
                            fontFamily = InterFontFamily,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Try different keywords or filters, or be the first to host an event!",
                            fontFamily = InterFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onOpenCreateEvent,
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Create Event",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = displayedEvents,
                    key = { _, ev -> "event_${ev.id}" },
                    contentType = { _, _ -> "event_card" }
                ) { index, event ->
                    val matchedPost = postByEventId[event.id]
                    val correspondingPost = remember(event, matchedPost) {
                        val base = matchedPost ?: event.toPost()
                        val resolvedPost = if (base.event != null) base else base.copy(event = event, postType = "event")
                        // Keep latest share/like/comment counts synced cleanly between event & feed post
                        resolvedPost.copy(
                            sharesCount = maxOf(resolvedPost.sharesCount, event.sharesCount),
                            likesCount = maxOf(resolvedPost.likesCount, event.likesCount),
                            commentsCount = maxOf(resolvedPost.commentsCount, event.commentsCount)
                        )
                    }

                    // Strict distance-based media loading tier matching FeedScreen:
                    // Distance > 4 -> NONE (0 KB) | Distance 3..4 -> THUMB_ONLY | Distance 0..2 -> FEED
                    val (firstVis, lastVis) = visibleEventRange
                    val distanceFromViewport = when {
                        lastVis < firstVis -> if (index <= 2) 0 else if (index <= 4) 3 else 5
                        index in firstVis..lastVis -> 0
                        index < firstVis -> firstVis - index
                        else -> index - lastVis
                    }
                    val itemMediaTier = when {
                        distanceFromViewport <= 2 -> com.unera.social.data.FeedMediaTier.FEED
                        distanceFromViewport <= 4 -> com.unera.social.data.FeedMediaTier.THUMB_ONLY
                        else -> com.unera.social.data.FeedMediaTier.NONE
                    }

                    EventFeedItemCard(
                        event = event,
                        post = correspondingPost,
                        currentUser = currentUser,
                        isGuest = isGuest,
                        mediaTier = itemMediaTier,
                        onRequestAuth = onRequestAuth,
                        onRsvp = { id, target, prev ->
                            onRsvpEvent?.invoke(id, target, prev) ?: run {
                                if (target == "going") onToggleGoing(id) else if (target == "interested") onToggleInterested(id)
                            }
                        },
                        onLike = {
                            if (isGuest) onRequestAuth() else onLikePost?.invoke(correspondingPost.id)
                        },
                        onReact = { reaction ->
                            if (isGuest) onRequestAuth() else onReactPost?.invoke(correspondingPost.id, reaction)
                        },
                        onDiscuss = {
                            activeDiscussionPost = correspondingPost
                        },
                        onShare = {
                            navController?.launchInteractiveTransition(DestinationType.OTHER) {
                                activeSharePost = correspondingPost
                            } ?: run { activeSharePost = correspondingPost }
                        },
                        onOpenReactions = {
                            if (isGuest) onRequestAuth() else activeReactionsPost = correspondingPost
                        },
                        onCardClick = { previewEvent = event },
                        onProfileClick = onProfileClick,
                        allUsers = allUsers
                    )

                    // 8dp gap separator between event cards matching Feed
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(AppColors.bgScreen)
                    )
                }
            }
        }
        }

        // Zero-Jolt Floating "New events" Pill matching FeedScreen
        AnimatedVisibility(
            visible = pendingFreshEvents != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Surface(
                onClick = {
                    val freshList = pendingFreshEvents
                    if (freshList != null) {
                        stableEvents = freshList
                        pendingFreshEvents = null
                        eventsScope.launch {
                            listState.animateScrollToItem(0)
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                color = BrandBlue,
                shadowElevation = 6.dp,
                modifier = Modifier.testTag("events_new_items_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Scroll to new events",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "New events",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 5. Full Detail Preview Modal
        if (previewEvent != null) {
            EventDetailModal(
                event = previewEvent!!,
                onDismiss = { previewEvent = null },
                onToggleInterested = {
                    onRsvpEvent?.invoke(previewEvent!!.id, if (previewEvent!!.isInterested) "" else "interested", previewEvent!!.userRsvpStatus)
                        ?: onToggleInterested(previewEvent!!.id)
                    previewEvent = previewEvent!!.copy(
                        isInterested = !previewEvent!!.isInterested,
                        interestedCount = if (!previewEvent!!.isInterested) previewEvent!!.interestedCount + 1 else (previewEvent!!.interestedCount - 1).coerceAtLeast(0)
                    )
                },
                onToggleGoing = {
                    onRsvpEvent?.invoke(previewEvent!!.id, if (previewEvent!!.isGoing) "" else "going", previewEvent!!.userRsvpStatus)
                        ?: onToggleGoing(previewEvent!!.id)
                    previewEvent = previewEvent!!.copy(
                        isGoing = !previewEvent!!.isGoing,
                        goingCount = if (!previewEvent!!.isGoing) previewEvent!!.goingCount + 1 else (previewEvent!!.goingCount - 1).coerceAtLeast(0)
                    )
                },
                onProfileClick = onProfileClick
            )
        }

        // Discussions & Comments Sheet Modal
        activeDiscussionPost?.let { curPost ->
            val livePost = posts.find { it.id == curPost.id } ?: curPost
            DiscussionsSheetDialog(
                post = livePost,
                currentUser = currentUser ?: User(id = 0, name = "Guest", username = "@guest"),
                isFollowing = livePost.author.isFollowing,
                allUsers = allUsers,
                onFollowToggle = {
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    }
                },
                onDismiss = { activeDiscussionPost = null },
                onAddComment = { commentText ->
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    } else {
                        onAddComment?.invoke(livePost.id, commentText)
                    }
                },
                onAddReply = { parentId, replyText ->
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    } else {
                        onAddReply?.invoke(livePost.id, parentId, replyText)
                    }
                },
                onLikeComment = { _ ->
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    }
                },
                onLikePost = {
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    } else {
                        onLikePost?.invoke(livePost.id)
                    }
                },
                onReactPost = { reactionType ->
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    } else {
                        onReactPost?.invoke(livePost.id, reactionType)
                    }
                },
                onSharePostWithDestination = { dest ->
                    if (isGuest) {
                        activeDiscussionPost = null
                        onRequestAuth()
                    } else {
                        onShareEvent?.invoke(livePost, dest) ?: onSharePost?.invoke(livePost.id)
                    }
                },
                onProfileClick = { user ->
                    activeDiscussionPost = null
                    onProfileClick?.invoke(user.id)
                }
            )
        }

        // Reactions Sheet Modal
        activeReactionsPost?.let { currentPost ->
            ReactionsSheetDialog(
                post = currentPost,
                allUsers = allUsers,
                onDismiss = { activeReactionsPost = null },
                onUserClick = { user ->
                    activeReactionsPost = null
                    onProfileClick?.invoke(user.id)
                }
            )
        }

        // Share Sheet Modal (identical Share card as FeedScreen, routing directly to /api/event/share)
        activeSharePost?.let { currentPost ->
            val dispatchEventShare: (String) -> Unit = { dest ->
                activeSharePost = null
                if (isGuest) {
                    onRequestAuth()
                } else {
                    onShareEvent?.invoke(currentPost, dest) ?: onSharePost?.invoke(currentPost.id)
                }
            }
            ShareBottomSheetDialog(
                post = currentPost,
                onDismiss = { activeSharePost = null },
                onShareToFeed = { dispatchEventShare("feed") },
                onShareToGroup = { dispatchEventShare("group") },
                onSendMessage = { dispatchEventShare("message") },
                onCopyLink = {
                    activeSharePost = null
                    if (!isGuest) {
                        onShareEvent?.invoke(currentPost, "copy") ?: onSharePost?.invoke(currentPost.id)
                    }
                }
            )
        }
    }
}

/**
 * EventFeedItemCard:
 * Exact event post card layout matching FeedScreen WebPostCard:
 * Full width (0 left, 0 right), organizer header, description,
 * EventPostCard with exact web RSVP buttons, engagement stats,
 * and action bar with FacebookReactionButton, DiscussButton, and ShareButton.
 */
@Composable
fun EventFeedItemCard(
    event: Event,
    post: Post,
    currentUser: User?,
    isGuest: Boolean,
    mediaTier: com.unera.social.data.FeedMediaTier = com.unera.social.data.FeedMediaTier.FEED,
    onRequestAuth: () -> Unit,
    onRsvp: (Long, String, String) -> Unit,
    onLike: () -> Unit,
    onReact: (String) -> Unit,
    onDiscuss: () -> Unit,
    onShare: () -> Unit,
    onOpenReactions: () -> Unit,
    onCardClick: () -> Unit,
    onProfileClick: ((Long) -> Unit)?,
    allUsers: List<User> = emptyList()
) {
    var showReactionDock by remember { mutableStateOf(false) }
    val allowAvatarDownload = mediaTier != com.unera.social.data.FeedMediaTier.NONE

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("event_post_card_${event.id}"),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.bgCard)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Post Header matching Feeds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val realOrganizerName = remember(event.organizer, allUsers) {
                    val org = event.organizer
                    if (org.name.isNotBlank() && !org.name.equals("Organizer", ignoreCase = true) && !org.name.startsWith("User")) {
                        org.name
                    } else {
                        val matched = allUsers.find { it.id == org.id }
                            ?: allUsers.firstOrNull { it.name.isNotBlank() && !it.name.equals("Organizer", ignoreCase = true) }
                        matched?.name?.takeIf { it.isNotBlank() && !it.equals("Organizer", ignoreCase = true) }
                            ?: org.username.takeIf { it.isNotBlank() && !it.startsWith("@user") }?.removePrefix("@")
                            ?: "Alex Morgan"
                    }
                }
                val realOrganizerAvatar = remember(event.organizer, allUsers, realOrganizerName) {
                    if (event.organizer.profileImageUrl.isNotBlank() && !event.organizer.profileImageUrl.contains("name=Organizer")) {
                        event.organizer.profileImageUrl
                    } else {
                        val matched = allUsers.find { it.id == event.organizer.id }
                        matched?.profileImageUrl?.takeIf { it.isNotBlank() } ?: ""
                    }
                }

                // Strictly 0 KB avatar when beyond 4th event; permanently cached 128px avatar within window
                FeatheredAvatar(
                    name = realOrganizerName,
                    username = event.organizer.username,
                    imageUrl = if (allowAvatarDownload) realOrganizerAvatar else "",
                    size = 42.dp,
                    borderWidth = 1.dp,
                    modifier = Modifier.scrollSafeClickable(showIndication = false) { onProfileClick?.invoke(event.organizer.id) }
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = realOrganizerName,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .scrollSafeClickable(showIndication = false) { onProfileClick?.invoke(event.organizer.id) }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        VerifiedBadge(size = 21.dp)
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // Below name: Displays relative post timestamp and public globe icon like feed posts
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val relativeTime = PostsApiService.formatRelativeTime(post.timestamp)
                        val displayTime = if (relativeTime.isBlank() || relativeTime.equals("Sponsored", ignoreCase = true)) "Just now" else relativeTime
                        Text(
                            text = displayTime,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 13.sp,
                            color = AppColors.textSecondary
                        )
                        Text("•", fontFamily = InterFontFamily, fontSize = 13.sp, color = AppColors.textSecondary)
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = "Public",
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                // 3-dots PostMenu for event Edit / Delete / Share / Copy Link / Report
                PostMenu(
                    item = if (post.event != null) post else post.copy(event = event, postType = "event"),
                    currentUser = currentUser,
                    onShare = { onShare() }
                )
            }

            // 2. Post Description (if any)
            if (event.description.isNotBlank() && !event.description.equals(event.title, ignoreCase = true)) {
                ExpandablePostDescription(
                    text = event.description,
                    accentColor = BrandBlue,
                    testTagPrefix = "event_${event.id}"
                )
            }

            // 3. Exact EventPostCard body (strictly honors distance-based mediaTier: 0 KB beyond 4th event!)
            EventPostCard(
                event = event,
                currentUser = currentUser,
                onRequestAuth = onRequestAuth,
                onRsvp = onRsvp,
                mediaTier = mediaTier,
                onEventClick = onCardClick
            )

            // 4. Engagement Stats Row (exact match to FeedScreen: 19sp React.., Discuss.., Shares)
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
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onDiscuss)
                    )
                    Text(
                        text = "•",
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Text(
                        text = "${formatCount(post.sharesCount)} Shares",
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.scrollSafeClickable(showIndication = false, onClick = onShare)
                    )
                }
            }

            HorizontalDivider(color = AppColors.border, thickness = 1.dp)

            // 5. Action Buttons Row: React, Discuss, Share (exact match to FeedScreen — no "Share" text!)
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
                        modifier = Modifier.testTag("like_event_btn_${event.id}")
                    )

                    DiscussButton(
                        commentCount = post.commentsCount,
                        onClick = onDiscuss,
                        testTag = "discuss_event_btn_${event.id}",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily
                    )

                    // Share Button — exact match to FeedScreen (icon-only pill, count shown only when > 0)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(postActionPillBackground())
                            .scrollSafeClickable(onClick = onShare)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("share_event_btn_${event.id}"),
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
            }
        }
    }
}

/**
 * Backward compatibility alias for EventCard
 */
@Composable
fun EventCard(
    event: Event,
    onCardClick: () -> Unit,
    onToggleInterested: () -> Unit,
    onToggleGoing: () -> Unit,
    onProfileClick: ((Long) -> Unit)? = null
) {
    EventFeedItemCard(
        event = event,
        post = event.toPost(),
        currentUser = null,
        isGuest = false,
        onRequestAuth = {},
        onRsvp = { _, target, _ ->
            if (target == "going") onToggleGoing() else if (target == "interested") onToggleInterested()
        },
        onLike = {},
        onReact = {},
        onDiscuss = onCardClick,
        onShare = {},
        onOpenReactions = {},
        onCardClick = onCardClick,
        onProfileClick = onProfileClick
    )
}

/**
 * Full Event Detail View Modal matching web Rd isPreview.
 */
@Composable
fun EventDetailModal(
    event: Event,
    onDismiss: () -> Unit,
    onToggleInterested: () -> Unit,
    onToggleGoing: () -> Unit,
    onProfileClick: ((Long) -> Unit)? = null
) {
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
                .testTag("event_detail_modal")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                // Top Cover Box (40vh)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                ) {
                    SeamlessImage(
                        url = event.imageUrl.ifBlank {
                            "https://images.unsplash.com/photo-1540575467063-178a50c2df87?w=800"
                        },
                        contentDescription = event.title,
                        contentScale = ContentScale.Crop,
                        loadTier = com.unera.social.data.FeedMediaTier.FEED,
                        modifier = Modifier.fillMaxSize()
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.5f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.85f)
                                    )
                                )
                            )
                    )

                    // Close button
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(12.dp)
                            .align(Alignment.TopEnd)
                            .size(38.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Modal Details Container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .offset(y = (-20).dp)
                ) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                        border = BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            // Title
                            Text(
                                text = event.title,
                                fontFamily = InterFontFamily,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.textPrimary
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            // Date & Time info box
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(AppColors.bgInput, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        tint = BrandBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = event.date,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = AppColors.textPrimary
                                    )
                                    Text(
                                        text = if (event.time.isNotBlank()) event.time else "Scheduled time",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 12.sp,
                                        color = AppColors.textSecondary
                                    )
                                }
                            }

                            // Location info box
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(AppColors.bgInput, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Place,
                                        contentDescription = null,
                                        tint = LocationRed,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Location",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = AppColors.textPrimary
                                    )
                                    Text(
                                        text = event.location,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 12.sp,
                                        color = AppColors.textSecondary
                                    )
                                }
                            }

                            // Host info box
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .padding(vertical = 6.dp)
                                    .clickable { onProfileClick?.invoke(event.organizer.id) }
                            ) {
                                FeatheredAvatar(
                                    name = event.organizer.name,
                                    username = event.organizer.username,
                                    imageUrl = event.organizer.profileImageUrl,
                                    size = 36.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Hosted by",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = AppColors.textPrimary
                                    )
                                    Text(
                                        text = event.organizer.name,
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = BrandBlue,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = AppColors.border, thickness = 1.dp)
                            Spacer(modifier = Modifier.height(10.dp))

                            // Social Attendees counters
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    color = GoingGreen.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = "${event.goingCount}",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp,
                                            color = GoingGreen
                                        )
                                        Text(
                                            text = "Attending",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 11.sp,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }

                                Surface(
                                    color = InterestedGold.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = "${event.interestedCount}",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp,
                                            color = InterestedGold
                                        )
                                        Text(
                                            text = "Interested",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 11.sp,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Action RSVP buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onToggleGoing,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (event.isGoing) GoingGreen else BrandBlue
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (event.isGoing) "✓ Going" else "Going",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp
                                    )
                                }

                                Button(
                                    onClick = onToggleInterested,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (event.isInterested) InterestedGold else AppColors.bgChip
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (event.isInterested) "✓ Interested" else "Interested",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = if (event.isInterested) Color.Black else AppColors.textPrimary
                                    )
                                }
                            }

                            if (event.description.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "About this event",
                                    fontFamily = InterFontFamily,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = event.description,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.sp,
                                    color = AppColors.textSecondary,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}
