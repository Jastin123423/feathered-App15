package com.unera.social.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.unera.social.data.PostsApiService
import com.unera.social.model.AdCampaign
import com.unera.social.model.Event
import com.unera.social.model.Post
import com.unera.social.model.Product
import com.unera.social.model.Song
import com.unera.social.model.SponsoredFeedAd
import com.unera.social.model.Story
import com.unera.social.model.User
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.GalleryViewerDialog
import com.unera.social.ui.components.ReactionsSheetDialog
import com.unera.social.ui.components.ShareBottomSheetDialog
import com.unera.social.ui.components.TextPostBackgroundView
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import java.util.Calendar

// ============================================================
// 1. SUGGESTED PROFILES PAGE (Discover People)
// Matches web SuggestedProfilesPage in MenuPages.tsx
// ============================================================
data class SuggestedUserItem(
    val user: User,
    val score: Int,
    val reason: String
)

@Composable
fun SuggestedProfilesPage(
    currentUser: User,
    users: List<User>,
    isLoading: Boolean = false,
    isLoadingMore: Boolean = false,
    hasMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    onFollow: (Long) -> Unit,
    onProfileClick: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    val availableUsers = remember(users, currentUser) {
        users.filter { u ->
            u.id != currentUser.id && !u.isFollowing
        }.map { u ->
            val reason = if (
                u.location.isNotBlank() &&
                currentUser.location.isNotBlank() &&
                u.location.equals(currentUser.location, ignoreCase = true)
            ) {
                "Near you in ${u.location.split(",").firstOrNull()?.trim() ?: u.location}"
            } else {
                "Suggested for you"
            }
            SuggestedUserItem(user = u, score = 0, reason = reason)
        }
    }

    // Automatically top up more new people when following users shrinks the visible list
    LaunchedEffect(availableUsers.size, hasMore, isLoadingMore, isLoading) {
        if (hasMore && !isLoadingMore && !isLoading && availableUsers.size < 6) {
            onLoadMore()
        }
    }

    // Show initial 10 profiles, then request 10 more infinitely as the user scrolls to the bottom
    LaunchedEffect(listState, availableUsers.size, hasMore, isLoadingMore, isLoading) {
        if (!hasMore || isLoadingMore || isLoading || availableUsers.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val hasScrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
            totalItems > 0 && hasScrolled && lastVisibleIndex >= totalItems - 1
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                onLoadMore()
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgSurface)
            .testTag("suggested_profiles_page")
    ) {
        // Keep existing Feathered header
        Surface(
            color = AppColors.headerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("discover_people_back_btn")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.headerIconBg)
                            ) {
                                Icon(
                                    imageVector = FeatheredIcons.BackChevron,
                                    contentDescription = "Back",
                                    tint = AppColors.headerIconTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Discover People",
                        fontSize = 24.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.headerText
                    )
                }
                HorizontalDivider(color = AppColors.headerDivider)
            }
        }

        when {
            isLoading && availableUsers.isEmpty() -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    CircularProgressIndicator(
                        color = AppColors.primaryBlue,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            availableUsers.isNotEmpty() -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("discover_people_list")
                ) {
                    items(availableUsers, key = { it.user.id }) { item ->
                        val user = item.user
                        val isFollowed = user.isFollowing

                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .clickable { onProfileClick(user.id) }
                                .padding(horizontal = 16.dp, vertical = 11.dp)
                                .testTag("discover_profile_row_${user.id}")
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
                                    imageUrl = user.profileImageUrl,
                                    name = user.name,
                                    size = 56.dp,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Name in front of avatar, with suggested subtitle directly below name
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
                                        text = user.name,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 19.sp,
                                        lineHeight = 24.sp,
                                        color = AppColors.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (user.isVerified) {
                                        VerifiedBadge(size = 16.dp)
                                    }
                                }

                                Spacer(modifier = Modifier.height(2.dp))

                                Text(
                                    text = item.reason,
                                    fontSize = 15.sp,
                                    lineHeight = 19.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Follow button positioned in front of the name on the right
                            Button(
                                onClick = { onFollow(user.id) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isFollowed) AppColors.bgChip else AppColors.primaryBlue,
                                    contentColor = if (isFollowed) AppColors.textPrimary else Color.White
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
                                    .testTag("follow_user_${user.id}")
                            ) {
                                Text(
                                    text = if (isFollowed) "Following" else "Follow",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (isLoadingMore) {
                        item(key = "discover_profiles_loading_more") {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = AppColors.primaryBlue,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp)
                ) {
                    Text(
                        text = "No new suggestions at the moment.",
                        color = AppColors.textSecondary,
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

// ============================================================
// 2. BIRTHDAYS PAGE
// Matches web BirthdaysPage in MenuPages.tsx
// ============================================================
private fun parseBirthMonthDay(dateStr: String?): Pair<Int, Int>? {
    if (dateStr.isNullOrBlank()) return null
    val cleaned = dateStr.trim().substringBefore("T").substringBefore(" ")
    val parts = cleaned.split("-", "/")
    return when {
        parts.size >= 3 -> {
            val m = parts[1].toIntOrNull()
            val d = parts[2].toIntOrNull()
            if (m != null && d != null && m in 1..12 && d in 1..31) m to d else null
        }
        parts.size == 2 -> {
            val m = parts[0].toIntOrNull()
            val d = parts[1].toIntOrNull()
            if (m != null && d != null && m in 1..12 && d in 1..31) m to d else null
        }
        else -> null
    }
}

@Composable
fun BirthdaysPage(
    currentUser: User,
    users: List<User>,
    isLoading: Boolean = false,
    onLoadBirthdays: (() -> Unit)? = null,
    onMessage: (User, Boolean) -> Unit,
    onProfileClick: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(currentUser.id) {
        onLoadBirthdays?.invoke()
    }

    val todayCal = remember { Calendar.getInstance() }
    val todayMonth = todayCal.get(Calendar.MONTH) + 1 // 1-12
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH) // 1-31

    val tomorrowCal = remember {
        (Calendar.getInstance()).apply { add(Calendar.DAY_OF_YEAR, 1) }
    }
    val tomorrowMonth = tomorrowCal.get(Calendar.MONTH) + 1 // 1-12
    val tomorrowDay = tomorrowCal.get(Calendar.DAY_OF_MONTH) // 1-31
    val tomorrowLabel = remember {
        val monthNames = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
        )
        val mName = monthNames.getOrElse(tomorrowMonth - 1) { "" }
        "Tomorrow • $mName $tomorrowDay"
    }

    val todayStars = remember(users, currentUser.id, todayMonth, todayDay) {
        users.filter { u ->
            u.id != currentUser.id && parseBirthMonthDay(u.birthDate) == (todayMonth to todayDay)
        }.distinctBy { it.id }
    }

    // Only followers whose birthday is exactly 1 day away (tomorrow)
    val upcomingBirthdays = remember(users, currentUser.id, tomorrowMonth, tomorrowDay) {
        users.filter { u ->
            u.id != currentUser.id && parseBirthMonthDay(u.birthDate) == (tomorrowMonth to tomorrowDay)
        }.distinctBy { it.id }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("birthdays_page")
    ) {
        // Header matching web: flex items-center gap-4 mb-8
        Surface(
            color = AppColors.headerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("birthdays_back_btn")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.headerIconBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = FeatheredIcons.BackChevron,
                                    contentDescription = "Back",
                                    tint = AppColors.headerIconTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .rotate(-3f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFFFF0080), Color(0xFF7928CA))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cake,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "Birthdays",
                            fontSize = 26.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.headerText,
                            lineHeight = 30.sp
                        )
                        Text(
                            text = "Celebrate special moments with your followers.",
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.headerSubtext
                        )
                    }
                }
                HorizontalDivider(color = AppColors.headerDivider)
            }
        }

        if (isLoading && users.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AppColors.primaryBlue)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Loading followers' birthdays...",
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary
                    )
                }
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Section 1: Today's Stars
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Today's Stars",
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textPrimary
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF3425F)
                    ) {
                        Text(
                            text = "LIVE",
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (todayStars.isNotEmpty()) {
                items(todayStars, key = { "today_${it.id}" }) { star ->
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = AppColors.bgCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.sweepGradient(
                                            listOf(
                                                Color(0xFF1877F2),
                                                Color(0xFFF3425F),
                                                Color(0xFFFAB400),
                                                Color(0xFF1877F2)
                                            )
                                        )
                                    )
                                    .padding(4.dp)
                                    .clickable { onProfileClick(star.id) }
                            ) {
                                AsyncImage(
                                    model = star.profileImageUrl,
                                    contentDescription = star.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                        .border(3.dp, AppColors.bgCard, CircleShape)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = star.name,
                                fontSize = 20.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.textPrimary,
                                modifier = Modifier.clickable { onProfileClick(star.id) }
                            )

                            if (star.location.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = null,
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = star.location,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(14.dp))
                            }

                            Button(
                                onClick = { onMessage(star, true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.primaryBlue,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wish_birthday_${star.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ChatBubble,
                                    contentDescription = "Send birthday message",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Send Birthday Wish 🎉",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = AppColors.bgCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarToday,
                                contentDescription = null,
                                tint = AppColors.textSecondary.copy(alpha = 0.5f),
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "No Birthdays Today",
                                fontSize = 18.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "None of your followers have a birthday today. Check followers celebrating tomorrow below.",
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Section 2: Upcoming Birthdays (Strictly followers whose birthday is 1 day away / tomorrow)
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text(
                        text = "Upcoming Birthdays",
                        fontSize = 18.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.bgBlueTint
                    ) {
                        Text(
                            text = "TOMORROW",
                            fontSize = 10.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.primaryBlue,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (upcomingBirthdays.isNotEmpty()) {
                items(upcomingBirthdays, key = { "upcoming_${it.id}" }) { u ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = AppColors.bgCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onProfileClick(u.id) }
                            ) {
                                AsyncImage(
                                    model = u.profileImageUrl,
                                    contentDescription = u.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, AppColors.primaryBlue.copy(alpha = 0.3f), CircleShape)
                                )

                                Column {
                                    Text(
                                        text = u.name,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = AppColors.textPrimary
                                    )
                                    Text(
                                        text = tomorrowLabel,
                                        fontSize = 12.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textSecondary
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onMessage(u, false) },
                                modifier = Modifier.testTag("upcoming_birthday_message_${u.id}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.bgBlueTint),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChatBubble,
                                        contentDescription = "Send birthday wish to ${u.name}",
                                        tint = AppColors.primaryBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = AppColors.bgCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Text(
                                text = "No Upcoming Birthdays Tomorrow",
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Followers celebrating their birthday tomorrow will appear here.",
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================
// 3. SAVED POSTS PAGE
// Note: SavedPostsPage is implemented with full 1:1 parity in
// com.unera.social.ui.screens.SavedPostsPage.kt
// ============================================================

// ============================================================
// 4. MEMORIES PAGE
// Matches web MemoriesPage in MenuPages.tsx — sorted old to new with FeedScreen WebPostCard parity
// ============================================================
private fun postEpochMillisForMemories(post: Post): Long {
    val now = System.currentTimeMillis()
    val rawCandidates = listOfNotNull(post.createdAt, post.timestamp)
    for (raw in rawCandidates) {
        val parsed = PostsApiService.parseDateToEpochMillis(raw)
        if (parsed != null && parsed > 0L) return parsed
        val trimmed = raw.trim().lowercase()
        if (trimmed == "just now") return now
        val match = Regex(
            """^(\d+)\s*(m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|month|months|y|yr|yrs|year|years)\b"""
        ).find(trimmed)
        if (match != null) {
            val amount = match.groupValues[1].toLongOrNull() ?: 0L
            val unit = match.groupValues[2]
            val deltaMillis = when {
                unit.startsWith("m") && !unit.startsWith("mo") -> amount * 60_000L
                unit.startsWith("h") -> amount * 3_600_000L
                unit.startsWith("d") -> amount * 86_400_000L
                unit.startsWith("w") -> amount * 7L * 86_400_000L
                unit.startsWith("mo") -> amount * 30L * 86_400_000L
                unit.startsWith("y") -> amount * 365L * 86_400_000L
                else -> 0L
            }
            if (deltaMillis > 0L) return now - deltaMillis
        }
    }
    return Long.MAX_VALUE
}

@Composable
fun MemoriesPage(
    currentUser: User,
    posts: List<Post>,
    onLikePost: (Long) -> Unit,
    onCommentPost: (Post) -> Unit,
    allUsers: List<User> = emptyList(),
    onReactPost: ((Long, String) -> Unit)? = null,
    onSharePost: ((Long) -> Unit)? = null,
    onSavePost: ((Long) -> Unit)? = null,
    onFollowUser: ((Long) -> Unit)? = null,
    onUserClick: ((User) -> Unit)? = null,
    onOpenProduct: ((Product) -> Unit)? = null,
    onOpenEvent: ((Event) -> Unit)? = null,
    onOpenGroup: ((Long) -> Unit)? = null,
    onPlayMusic: ((Song) -> Unit)? = null,
    onOpenVideo: ((Post) -> Unit)? = null,
    onDeletePost: ((Long) -> Unit)? = null,
    onEditPost: ((Long, String) -> Unit)? = null,
    onHidePost: ((Long) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onLikeComment: ((Long, Long) -> Unit)? = null,
    onRsvpEvent: ((Long, String, String) -> Unit)? = null,
    onRequestAuth: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val memoryPosts = remember(posts, currentUser.id) {
        posts
            .filter { it.author.id == currentUser.id }
            .distinctBy { it.id }
            .sortedWith(compareBy<Post>({ postEpochMillisForMemories(it) }, { it.id }))
    }

    val listState = rememberLazyListState()
    var galleryState by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var activePostForGallery by remember { mutableStateOf<Post?>(null) }
    var reactionsSheetPost by remember { mutableStateOf<Post?>(null) }
    var shareSheetPost by remember { mutableStateOf<Post?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("memories_page")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = AppColors.headerBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 700.dp)
                            .align(Alignment.CenterHorizontally)
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (onBack != null) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.headerIconBg)
                                    .testTag("memories_back_btn")
                            ) {
                                Icon(
                                    imageVector = FeatheredIcons.BackChevron,
                                    contentDescription = "Back",
                                    tint = AppColors.headerIconTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) AppColors.headerIconBg else Color(0xFF818CF8).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = if (AppColors.isLight) Color.White else Color(0xFF818CF8),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "Memories",
                                fontSize = 20.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.headerText
                            )
                            Text(
                                text = "${memoryPosts.size} ${if (memoryPosts.size == 1) "post" else "posts"} • Oldest to newest",
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.headerSubtext
                            )
                        }
                    }
                    HorizontalDivider(color = AppColors.headerDivider)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 700.dp)
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth()
            ) {
                if (memoryPosts.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = AppColors.bgCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccessTime,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary.copy(alpha = 0.5f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = "No Memories Found",
                                    fontSize = 18.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "When you share posts and moments, your memories will appear here.",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 40.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(memoryPosts, key = { "memory_${it.id}" }) { post ->
                            val itemKey = "memory_${post.id}"
                            val isItemVisible by remember(listState, itemKey) {
                                derivedStateOf {
                                    listState.layoutInfo.visibleItemsInfo.any { it.key == itemKey }
                                }
                            }
                            val liveFollowing = allUsers.find { it.id == post.author.id }?.isFollowing
                                ?: post.author.isFollowing

                            WebPostCard(
                                post = post,
                                currentUser = currentUser,
                                isFollowing = liveFollowing,
                                isVisible = isItemVisible,
                                onFollowToggle = { onFollowUser?.invoke(post.author.id) },
                                onLike = { onLikePost(post.id) },
                                onReact = { reaction ->
                                    onReactPost?.invoke(post.id, reaction) ?: onLikePost(post.id)
                                },
                                onComment = { onCommentPost(post) },
                                onShare = { shareSheetPost = post },
                                onSave = { onSavePost?.invoke(post.id) },
                                onUserClick = { onUserClick?.invoke(post.author) },
                                onAuthorClick = { user -> onUserClick?.invoke(user) },
                                onOpenGallery = { imgs, idx ->
                                    activePostForGallery = post
                                    galleryState = Pair(imgs, idx)
                                },
                                onOpenReactions = { reactionsSheetPost = post },
                                onOpenProduct = { onOpenProduct?.invoke(it) },
                                onOpenEvent = { onOpenEvent?.invoke(it) },
                                onOpenGroup = { onOpenGroup?.invoke(it) },
                                onPlayMusic = { onPlayMusic?.invoke(it) },
                                onOpenVideo = { onOpenVideo?.invoke(it) },
                                onDeletePost = { onDeletePost?.invoke(it) },
                                onEditPost = { id, text -> onEditPost?.invoke(id, text) },
                                onHidePost = { onHidePost?.invoke(it) },
                                onReportPost = onReportPost,
                                allUsers = allUsers,
                                onLikeComment = onLikeComment,
                                onRequestAuth = { onRequestAuth?.invoke() },
                                onRsvpEvent = onRsvpEvent,
                                modifier = Modifier.testTag("memory_post_item_${post.id}")
                            )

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
        }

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
                    onReact = { reaction ->
                        onReactPost?.invoke(currentPost.id, reaction) ?: onLikePost(currentPost.id)
                    },
                    onComment = {
                        galleryState = null
                        onCommentPost(currentPost)
                    },
                    onShare = {
                        galleryState = null
                        shareSheetPost = currentPost
                    },
                    onSave = { onSavePost?.invoke(currentPost.id) },
                    onReportPost = { postId, reason -> onReportPost?.invoke(postId, reason) }
                )
            }
        }

        reactionsSheetPost?.let { currentPost ->
            ReactionsSheetDialog(
                post = currentPost,
                allUsers = allUsers,
                onDismiss = { reactionsSheetPost = null },
                onUserClick = { user ->
                    reactionsSheetPost = null
                    onUserClick?.invoke(user)
                }
            )
        }

        shareSheetPost?.let { currentPost ->
            ShareBottomSheetDialog(
                post = currentPost,
                onDismiss = { shareSheetPost = null },
                onShareToFeed = {
                    shareSheetPost = null
                    onSharePost?.invoke(currentPost.id)
                },
                onShareToGroup = {
                    shareSheetPost = null
                    onSharePost?.invoke(currentPost.id)
                },
                onSendMessage = {
                    shareSheetPost = null
                    onSharePost?.invoke(currentPost.id)
                },
                onCopyLink = {
                    shareSheetPost = null
                    onSharePost?.invoke(currentPost.id)
                }
            )
        }
    }
}

// ============================================================
// 5. STORY FEED PAGE
// Matches web StoryFeedPage in MenuPages.tsx
// ============================================================
@Composable
fun StoryFeedPage(
    currentUser: User,
    stories: List<Story>,
    ads: List<SponsoredFeedAd> = emptyList(),
    onBack: (() -> Unit)? = null,
    onAddStoryClick: (() -> Unit)? = null,
    onStoryClick: ((Story) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var storyFeedAds by remember(ads) { mutableStateOf(ads) }
    LaunchedEffect(ads) {
        if (ads.isEmpty()) {
            val fetched = com.unera.social.data.AdsApiService.fetchFeedAds()
            if (fetched.isNotEmpty()) storyFeedAds = fetched
        } else {
            storyFeedAds = ads
        }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("story_feed_page")
    ) {
        Surface(
            color = AppColors.headerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (onBack != null) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.headerIconBg)
                                    .testTag("story_feed_back_btn")
                            ) {
                                Icon(
                                    imageVector = FeatheredIcons.BackChevron,
                                    contentDescription = "Back",
                                    tint = AppColors.headerIconTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) AppColors.headerIconBg else Color(0xFF34D399).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = null,
                                tint = if (AppColors.isLight) Color.White else Color(0xFF34D399),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Text(
                            text = "Story Feed",
                            fontSize = 20.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.headerText
                        )
                    }

                    if (onAddStoryClick != null) {
                        Button(
                            onClick = onAddStoryClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                                contentColor = if (AppColors.isLight) AppColors.primaryBlue else Color.White
                            ),
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("story_feed_add_story_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Add Story",
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = if (AppColors.isLight) AppColors.primaryBlue else Color.White
                            )
                        }
                    }
                }
                HorizontalDivider(color = AppColors.headerDivider)
            }
        }

        if (stories.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(AppColors.bgBlueTint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = AppColors.primaryBlue,
                            modifier = Modifier.size(40.dp)
                        )
                    }

                    Text(
                        text = "No Stories Yet",
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textPrimary
                    )

                    Text(
                        text = "Share a photo, video (up to 90s), or text story with your friends and followers!",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textSecondary,
                        textAlign = TextAlign.Center
                    )

                    if (onAddStoryClick != null) {
                        Button(
                            onClick = onAddStoryClick,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryBlue),
                            shape = RoundedCornerShape(24.dp),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create Story", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        }
                    }
                }
            }
        } else {
            val storyFeedCtx = androidx.compose.ui.platform.LocalContext.current
            val storyFeedState = androidx.compose.foundation.lazy.rememberLazyListState()
            val groupedStories = remember(stories) {
                groupStoriesByAuthor(stories)
            }
            var visibleBatchCount by remember { mutableStateOf(6) }
            val displayedStoryGroups = remember(groupedStories, visibleBatchCount) {
                groupedStories.take(visibleBatchCount.coerceAtLeast(6))
            }
            val storyFeedIndexByKey = remember(displayedStoryGroups) {
                buildMap(displayedStoryGroups.size) {
                    displayedStoryGroups.forEachIndexed { idx, grp -> put("sfeed_${grp.authorKey}", idx) }
                }
            }
            val visibleFeedStoryRange by remember(storyFeedState, displayedStoryGroups.size, storyFeedIndexByKey) {
                derivedStateOf {
                    if (displayedStoryGroups.isEmpty()) return@derivedStateOf 0 to -1
                    val indices = storyFeedState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                        val k = info.key as? String ?: return@mapNotNull null
                        storyFeedIndexByKey[k]
                    }
                    if (indices.isNotEmpty()) indices.min() to indices.max()
                    else {
                        val approx = storyFeedState.firstVisibleItemIndex.coerceIn(0, displayedStoryGroups.lastIndex)
                        approx to (approx + 1).coerceAtMost(displayedStoryGroups.lastIndex)
                    }
                }
            }

            // 6-by-6 Infinite Scroll
            LaunchedEffect(visibleFeedStoryRange, groupedStories.size, visibleBatchCount) {
                val (_, lastVis) = visibleFeedStoryRange
                if (lastVis >= 0 && lastVis >= displayedStoryGroups.lastIndex - 1 && visibleBatchCount < groupedStories.size) {
                    visibleBatchCount = (visibleBatchCount + 6).coerceAtMost(groupedStories.size)
                }
            }

            // Windowed prefetcher: visible+2 -> FEED, next 6 -> THUMB_ONLY, beyond -> strictly 0 KB
            LaunchedEffect(storyFeedState, groupedStories, visibleBatchCount) {
                snapshotFlow { visibleFeedStoryRange }
                    .collectLatest { (firstVis, lastVis) ->
                        if (groupedStories.isEmpty() || lastVis < firstVis) return@collectLatest
                        val feedStart = (firstVis - 1).coerceAtLeast(0)
                        val feedEnd = (lastVis + 2).coerceAtMost(groupedStories.lastIndex)
                        for (i in feedStart..feedEnd) {
                            com.unera.social.data.FeatheredMediaCache.prefetchStoryForTier(
                                context = storyFeedCtx,
                                story = groupedStories[i].coverStory,
                                tier = com.unera.social.data.FeedMediaTier.FEED
                            )
                        }
                        kotlinx.coroutines.delay(45L)
                        val thumbStart = (feedEnd + 1).coerceAtLeast(0)
                        val thumbEnd = (lastVis + 6).coerceAtMost(groupedStories.lastIndex)
                        if (thumbStart <= thumbEnd) {
                            for (i in thumbStart..thumbEnd) {
                                com.unera.social.data.FeatheredMediaCache.prefetchStoryForTier(
                                    context = storyFeedCtx,
                                    story = groupedStories[i].coverStory,
                                    tier = com.unera.social.data.FeedMediaTier.THUMB_ONLY
                                )
                            }
                        }
                    }
            }

            val mixedStoryFeedItems = remember(displayedStoryGroups, storyFeedAds) {
                com.unera.social.ui.components.AdMixer.mixOrganicAndSponsored(
                    organic = displayedStoryGroups,
                    ads = storyFeedAds,
                    minSpacing = 4,
                    maxSpacing = 7,
                    initialOffset = 2,
                    adKeySelector = { it.id }
                )
            }

            LazyColumn(
                state = storyFeedState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = mixedStoryFeedItems,
                    key = { idx, item ->
                        when (item) {
                            is com.unera.social.ui.components.AdMixer.MixedItem.Organic -> "sfeed_${item.item.authorKey}"
                            is com.unera.social.ui.components.AdMixer.MixedItem.Sponsored -> "sfeed_ad_${item.ad.id}_${item.slotIndex}_$idx"
                        }
                    },
                    contentType = { _, item ->
                        when (item) {
                            is com.unera.social.ui.components.AdMixer.MixedItem.Organic -> "story_feed_card"
                            is com.unera.social.ui.components.AdMixer.MixedItem.Sponsored -> "story_feed_ad_card"
                        }
                    }
                ) { _, mixedItem ->
                    if (mixedItem is com.unera.social.ui.components.AdMixer.MixedItem.Sponsored) {
                        val ad = mixedItem.ad
                        val adCampaign = remember(ad) {
                            AdCampaign(
                                id = ad.id,
                                advertiserId = ad.advertiserId ?: ad.brandId ?: 0L,
                                name = ad.campaignName.ifBlank { ad.sponsorName.ifBlank { ad.title.ifBlank { "Sponsored" } } },
                                type = if (ad.isVideo) "video" else "image",
                                mediaUrl = ad.imageUrl ?: ad.videoUrl ?: ad.mediaUrls.firstOrNull(),
                                mediaUrls = ad.mediaUrls,
                                mediaTypes = ad.mediaTypes,
                                description = ad.description,
                                contactType = ad.contactType,
                                cta = ad.ctaText.ifBlank { "Learn More" },
                                link = ad.ctaUrl.ifBlank { null },
                                phone = ad.phoneNumber,
                                email = ad.emailAddress,
                                location = ad.location.ifBlank { "Global" },
                                impressions = ad.impressions,
                                views = ad.views,
                                clicks = ad.clicks,
                                ctr = ad.ctr,
                                postId = ad.postId
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = AppColors.bgCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            com.unera.social.ui.components.SponsoredPostCard(
                                ad = adCampaign,
                                currentUser = currentUser
                            )
                        }
                        return@itemsIndexed
                    }

                    val organicItem = mixedItem as com.unera.social.ui.components.AdMixer.MixedItem.Organic
                    val index = organicItem.organicIndex
                    val group = organicItem.item
                    val story = group.coverStory
                    var commentText by remember { mutableStateOf("") }
                    var selectedEmoji by remember { mutableStateOf<String?>(null) }

                    val (firstVis, lastVis) = visibleFeedStoryRange
                    val distance = when {
                        lastVis < firstVis -> if (index <= 2) 0 else if (index <= 6) 4 else 10
                        index in firstVis..lastVis -> 0
                        index < firstVis -> firstVis - index
                        else -> index - lastVis
                    }
                    val cardMediaTier = when {
                        distance <= 2 -> com.unera.social.data.FeedMediaTier.FEED
                        distance <= 6 -> com.unera.social.data.FeedMediaTier.THUMB_ONLY
                        else -> com.unera.social.data.FeedMediaTier.NONE
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = AppColors.bgCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onStoryClick?.invoke(group.entryStory) }
                    ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StoryGroupAvatarRing(
                                author = group.author,
                                stories = group.stories,
                                size = 46.dp,
                                allowAvatarDownload = cardMediaTier != com.unera.social.data.FeedMediaTier.NONE
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = group.author.name,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = AppColors.textPrimary
                                )
                                Text(
                                    text = story.timestamp,
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary
                                )
                            }
                            if (group.stories.size > 1) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = AppColors.bgBlueTint
                                ) {
                                    Text(
                                        text = "${group.stories.size} stories",
                                        fontSize = 12.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.primaryBlue,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (story.type == "text" || story.mediaUrl.isBlank()) {
                            TextPostBackgroundView(
                                backgroundStyle = story.backgroundStyle,
                                content = story.textContent.ifBlank { "Sharing moments on Unera ✨" },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                isVisible = cardMediaTier != com.unera.social.data.FeedMediaTier.NONE,
                                minHeight = 0.dp,
                                defaultFontSizeSp = 20,
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)
                            )
                        } else if (com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(story.mediaUrl)) {
                            com.unera.social.ui.components.SeamlessImage(
                                urls = com.unera.social.ui.components.ImageVersions(
                                    original = story.mediaUrl,
                                    high = story.mediaUrl,
                                    medium = story.mediaUrl,
                                    low = story.thumbnailUrl
                                ),
                                contentDescription = group.author.name,
                                contentScale = ContentScale.Crop,
                                loadTier = cardMediaTier,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                        } else {
                            // Video story: strictly 0 KB video until opened!
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        androidx.compose.ui.graphics.Brush.verticalGradient(
                                            listOf(Color(0xFF1B2432), Color(0xFF0E131A))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayCircleOutline,
                                    contentDescription = "Play video story",
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier.size(56.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Quick Reaction emojis: 👍 ❤️ 🔥 😂
                        Row(
                            horizontalArrangement = Arrangement.SpaceAround,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("👍" to "Like", "❤️" to "Love", "🔥" to "Fire", "😂" to "Haha").forEach { (emoji, label) ->
                                val isSelected = selectedEmoji == emoji
                                Surface(
                                    onClick = { selectedEmoji = if (isSelected) null else emoji },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) AppColors.bgBlueTint else AppColors.bgInput,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isSelected) AppColors.primaryBlue else AppColors.border
                                    ),
                                    modifier = Modifier.padding(2.dp)
                                ) {
                                    Text(
                                        text = "$emoji $label",
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        color = if (isSelected) AppColors.primaryBlue else AppColors.textPrimary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Reply field
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = commentText,
                                onValueChange = { commentText = it },
                                textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                                placeholder = { Text("Reply to story...", fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, color = AppColors.textMuted) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(24.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AppColors.primaryBlue,
                                    unfocusedBorderColor = AppColors.border,
                                    focusedContainerColor = AppColors.bgInput,
                                    unfocusedContainerColor = AppColors.bgInput,
                                    focusedTextColor = AppColors.textPrimary,
                                    unfocusedTextColor = AppColors.textPrimary
                                )
                            )

                            IconButton(
                                onClick = { commentText = "" },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.primaryBlue)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send reply",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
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



