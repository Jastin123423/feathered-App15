package com.unera.social.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unera.social.model.User
import com.unera.social.ui.theme.InterFontFamily

// Signature "Your Space" deep navy & electric blue palette matching the design reference
private object SpaceMenuPalette {
    val BgTop = Color(0xFF060B18)
    val BgMid = Color(0xFF081022)
    val BgBottom = Color(0xFF050A15)
    val AmbientGlow = Color(0xFF1945A8)

    val AccentBlue = Color(0xFF1B74F5)
    val AccentBlueBright = Color(0xFF2B86FF)
    val AccentBlueDeep = Color(0xFF1252C8)

    val CardTop = Color(0xFF1E2E4D).copy(alpha = 0.44f)
    val CardBottom = Color(0xFF15223B).copy(alpha = 0.34f)
    val CardPressed = Color(0xFF243963).copy(alpha = 0.60f)
    val CardBorder = Color.Transparent
    val CardBorderPressed = Color(0xFF3B82F6).copy(alpha = 0.25f)

    val CompactRowBg = Color(0xFF1A2844).copy(alpha = 0.36f)
    val CompactRowBorder = Color.Transparent

    val GlassButtonBg = Color(0xFF1E2E4D).copy(alpha = 0.45f)
    val GlassButtonBorder = Color.Transparent

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSubtitle = Color(0xFF8FA3C4)
    val TextTagline = Color(0xFFB7C7E4)
    val ChevronTint = Color(0xFF8EA3C7)
    val SupportIconTint = Color(0xFF9FB2D1)

    val DividerStart = Color(0xFF294A85)
    val DividerEnd = Color(0xFF122140)

    val ProfileCardStart = Color(0xFF0A1734)
    val ProfileCardMid = Color(0xFF0F2D6B)
    val ProfileCardEnd = Color(0xFF174DB8)
    val ProfileCardBorder = Color(0xFF2B60C2)

    val ProgressTrack = Color(0xFF182A4F)
    val ProgressFillStart = Color(0xFF237BFF)
    val ProgressFillEnd = Color(0xFF42A5FF)

    val LogoutBgStart = Color(0xFF2F121B)
    val LogoutBgMid = Color(0xFF3F1622)
    val LogoutBgEnd = Color(0xFF2F121B)
    val LogoutBorder = Color(0xFF8F2436)
    val LogoutText = Color(0xFFF87171)
}

data class MenuFeatureItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentColor: Color
)

data class MenuAccountItem(
    val id: String,
    val title: String,
    val icon: ImageVector
)

private val SOCIAL_SPACE_ITEMS = listOf(
    MenuFeatureItem("profiles", "Profiles", "Discover people", Icons.Rounded.People, Color(0xFF0EA5E9)),
    MenuFeatureItem("groups", "Groups", "Your communities", Icons.Rounded.Groups, Color(0xFF7C5CFF)),
    MenuFeatureItem("saved-posts", "Saved Posts", "Your collections", Icons.Rounded.Bookmark, Color(0xFFF59E0B)),
    MenuFeatureItem("memories", "Memories", "Your moments", Icons.Rounded.History, Color(0xFF3B82F6))
)

private val DISCOVER_EXPLORE_ITEMS = listOf(
    MenuFeatureItem("marketplace", "MarketPoint", "Explore marketplace", Icons.Rounded.Storefront, Color(0xFF0EA5E9)),
    MenuFeatureItem("events", "Events", "Upcoming activities", Icons.Rounded.CalendarMonth, Color(0xFF10B981)),
    MenuFeatureItem("birthdays", "Birthdays", "Celebrate your friends", Icons.Rounded.Cake, Color(0xFFF59E0B))
)

private val ENTERTAINMENT_MEDIA_ITEMS = listOf(
    MenuFeatureItem("music", "F-Music", "Listen to music", Icons.Rounded.MusicNote, Color(0xFF0EA5E9)),
    MenuFeatureItem("reels", "Videos", "Watch videos", Icons.Rounded.PlayCircle, Color(0xFF2563EB)),
    MenuFeatureItem("story-feed", "Story Feed", "View stories", Icons.Rounded.Layers, Color(0xFF10B981)),
    MenuFeatureItem("notifications", "Notifications", "Stay updated", Icons.Rounded.Notifications, Color(0xFF2563EB))
)

private val CREATOR_BUSINESS_ITEMS = listOf(
    MenuFeatureItem("tools", "Feathered Tools", "Creative tools", Icons.Rounded.Build, Color(0xFF2563EB)),
    MenuFeatureItem("ads", "Ad Manager", "Manage ads", Icons.Rounded.TrendingUp, Color(0xFF10B981))
)

private val ACCOUNT_SUPPORT_ITEMS = listOf(
    MenuAccountItem("settings", "Settings & Privacy", Icons.Rounded.Settings),
    MenuAccountItem("privacy", "Privacy Policy", Icons.Rounded.Security),
    MenuAccountItem("help", "Help & Support", Icons.Rounded.HelpOutline),
    MenuAccountItem("terms", "Terms of Service", Icons.Rounded.Description)
)

/**
 * Computes profile completion percentage strictly from real fields on the authenticated [User].
 * Returns null for guest accounts or users without real profile data.
 */
private fun computeProfileCompletionPercent(user: User, isGuest: Boolean): Int? {
    if (isGuest || user.id <= 0L) return null
    val hasValidName = user.name.isNotBlank() && !user.name.equals("Guest", ignoreCase = true)
    val hasValidUsername = user.username.isNotBlank() && !user.username.equals("@guest", ignoreCase = true)
    val hasAvatar = user.profileImageUrl.isNotBlank() &&
        !user.profileImageUrl.equals("null", ignoreCase = true) &&
        !user.profileImageUrl.equals("undefined", ignoreCase = true)
    val hasCover = user.coverImageUrl.isNotBlank() &&
        !user.coverImageUrl.equals("null", ignoreCase = true) &&
        !user.coverImageUrl.equals("undefined", ignoreCase = true)
    val hasBio = user.bio.isNotBlank()
    val hasLocation = user.location.isNotBlank()
    val hasWork = user.work.isNotBlank()
    val hasEducation = user.education.isNotBlank()
    val hasWebsite = user.website.isNotBlank()
    val hasPersonalDetail = !user.birthDate.isNullOrBlank() || user.email.isNotBlank()

    val checks = listOf(
        hasValidName,
        hasValidUsername,
        hasAvatar,
        hasCover,
        hasBio,
        hasLocation,
        hasWork,
        hasEducation,
        hasWebsite,
        hasPersonalDetail
    )
    val completed = checks.count { it }
    return (completed * 100) / checks.size
}

@Composable
fun MenuOverlay(
    currentUser: User,
    onClose: () -> Unit,
    onNavigate: (String) -> Unit,
    onLogout: () -> Unit = {},
    isGuest: Boolean = false,
    unreadNotificationsCount: Int = 0,
    onSearch: (() -> Unit)? = null
) {
    val profileCompletion = remember(currentUser, isGuest) {
        computeProfileCompletionPercent(currentUser, isGuest)
    }

    val navigateAndClose: (String) -> Unit = { destination ->
        onNavigate(destination)
        onClose()
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            SpaceMenuPalette.BgTop,
                            SpaceMenuPalette.BgMid,
                            SpaceMenuPalette.BgBottom
                        )
                    )
                )
                .drawBehind {
                    // Subtle atmospheric blue glow behind header & hero profile card
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                SpaceMenuPalette.AmbientGlow.copy(alpha = 0.24f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.78f, size.height * 0.12f),
                            radius = size.width * 0.72f
                        ),
                        radius = size.width * 0.72f,
                        center = Offset(size.width * 0.78f, size.height * 0.12f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                SpaceMenuPalette.AccentBlueDeep.copy(alpha = 0.12f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.15f, size.height * 0.58f),
                            radius = size.width * 0.65f
                        ),
                        radius = size.width * 0.65f,
                        center = Offset(size.width * 0.15f, size.height * 0.58f)
                    )
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("menu_overlay"),
            contentAlignment = Alignment.TopCenter
        ) {
            val isCompactWidth = maxWidth < 380.dp
            val horizontalPad = if (isCompactWidth) 12.dp else 16.dp

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
            ) {
                // Header: App Grid Icon + "Your Space" + Search + Close
                MenuSpaceHeader(
                    horizontalPadding = horizontalPad,
                    onSearchClick = {
                        if (onSearch != null) {
                            onSearch()
                        } else {
                            navigateAndClose("tools")
                        }
                    },
                    onCloseClick = onClose
                )

                // Vertically scrollable menu sections
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = horizontalPad,
                        end = horizontalPad,
                        top = 8.dp,
                        bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Profile Hero Card
                    item(key = "profile_hero") {
                        MenuProfileHeroCard(
                            user = currentUser,
                            completionPercent = profileCompletion,
                            isCompactWidth = isCompactWidth,
                            onViewProfile = { navigateAndClose("profile") }
                        )
                    }

                    // 1. YOUR SOCIAL SPACE (2-column grid)
                    item(key = "header_social") {
                        MenuSectionHeader(
                            title = "Your Social Space",
                            icon = Icons.Rounded.Groups,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    item(key = "social_row_1") {
                        MenuTwoColumnRow(
                            left = SOCIAL_SPACE_ITEMS[0],
                            right = SOCIAL_SPACE_ITEMS[1],
                            isCompactWidth = isCompactWidth,
                            onItemClick = navigateAndClose
                        )
                    }

                    item(key = "social_row_2") {
                        MenuTwoColumnRow(
                            left = SOCIAL_SPACE_ITEMS[2],
                            right = SOCIAL_SPACE_ITEMS[3],
                            isCompactWidth = isCompactWidth,
                            onItemClick = navigateAndClose
                        )
                    }

                    // 2. DISCOVER & EXPLORE (Full-width horizontal rows)
                    item(key = "header_discover") {
                        MenuSectionHeader(
                            title = "Discover & Explore",
                            icon = Icons.Rounded.Explore,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    items(
                        count = DISCOVER_EXPLORE_ITEMS.size,
                        key = { idx -> "discover_${DISCOVER_EXPLORE_ITEMS[idx].id}" }
                    ) { idx ->
                        val item = DISCOVER_EXPLORE_ITEMS[idx]
                        MenuHorizontalFeatureRow(
                            item = item,
                            onClick = { navigateAndClose(item.id) }
                        )
                    }

                    // 3. ENTERTAINMENT & MEDIA (2-column grid)
                    item(key = "header_entertainment") {
                        MenuSectionHeader(
                            title = "Entertainment & Media",
                            icon = Icons.Rounded.PlayArrow,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    item(key = "entertainment_row_1") {
                        MenuTwoColumnRow(
                            left = ENTERTAINMENT_MEDIA_ITEMS[0],
                            right = ENTERTAINMENT_MEDIA_ITEMS[1],
                            isCompactWidth = isCompactWidth,
                            onItemClick = navigateAndClose
                        )
                    }

                    item(key = "entertainment_row_2") {
                        MenuTwoColumnRow(
                            left = ENTERTAINMENT_MEDIA_ITEMS[2],
                            right = ENTERTAINMENT_MEDIA_ITEMS[3],
                            rightBadgeCount = unreadNotificationsCount,
                            isCompactWidth = isCompactWidth,
                            onItemClick = navigateAndClose
                        )
                    }

                    // 4. CREATOR & BUSINESS TOOLS (2-column grid)
                    item(key = "header_creator") {
                        MenuSectionHeader(
                            title = "Creator & Business Tools",
                            icon = Icons.Rounded.Work,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    item(key = "creator_row_1") {
                        MenuTwoColumnRow(
                            left = CREATOR_BUSINESS_ITEMS[0],
                            right = CREATOR_BUSINESS_ITEMS[1],
                            isCompactWidth = isCompactWidth,
                            onItemClick = navigateAndClose
                        )
                    }

                    // 5. ACCOUNT & SUPPORT (Compact full-width rows + Red Log Out button)
                    item(key = "header_account") {
                        MenuSectionHeader(
                            title = "Account & Support",
                            icon = Icons.Rounded.VerifiedUser,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    item(key = "account_support_list") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ACCOUNT_SUPPORT_ITEMS.forEach { item ->
                                MenuCompactAccountRow(
                                    item = item,
                                    onClick = { navigateAndClose(item.id) }
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            MenuLogoutButton(
                                onClick = {
                                    onLogout()
                                    onClose()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuSpaceHeader(
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onSearchClick: () -> Unit,
    onCloseClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding - 4.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                SpaceMenuPalette.AccentBlueBright,
                                SpaceMenuPalette.AccentBlueDeep
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = "Your Space",
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }

            Text(
                text = "Your Space",
                fontSize = 23.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                color = SpaceMenuPalette.TextPrimary,
                letterSpacing = (-0.3).sp
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            HeaderCircleActionButton(
                icon = Icons.Rounded.Search,
                contentDescription = "Search",
                testTag = "menu_search_button",
                onClick = onSearchClick
            )
            HeaderCircleActionButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Close menu",
                testTag = "menu_close_button",
                onClick = onCloseClick
            )
        }
    }
}

@Composable
private fun HeaderCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(SpaceMenuPalette.GlassButtonBg)
                .border(1.dp, SpaceMenuPalette.GlassButtonBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color(0xFFE2E8F0),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MenuProfileHeroCard(
    user: User,
    completionPercent: Int?,
    isCompactWidth: Boolean,
    onViewProfile: () -> Unit
) {
    val cardShape = RoundedCornerShape(18.dp)
    val avatarSize = if (isCompactWidth) 66.dp else 74.dp

    Surface(
        onClick = onViewProfile,
        shape = cardShape,
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    SpaceMenuPalette.ProfileCardBorder.copy(alpha = 0.85f),
                    SpaceMenuPalette.AccentBlueBright.copy(alpha = 0.55f),
                    SpaceMenuPalette.ProfileCardBorder.copy(alpha = 0.45f)
                )
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("menu_profile_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            SpaceMenuPalette.ProfileCardStart,
                            SpaceMenuPalette.ProfileCardMid,
                            SpaceMenuPalette.ProfileCardEnd
                        )
                    )
                )
                .drawBehind {
                    // Curved translucent blue ribbon sweeps matching the hero card in the reference
                    val swoosh1 = Path().apply {
                        moveTo(size.width * 0.56f, 0f)
                        quadraticTo(
                            size.width * 0.68f,
                            size.height * 0.55f,
                            size.width * 0.44f,
                            size.height
                        )
                        lineTo(size.width, size.height)
                        lineTo(size.width, 0f)
                        close()
                    }
                    drawPath(
                        path = swoosh1,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF1F66E8).copy(alpha = 0.34f),
                                Color(0xFF0E3992).copy(alpha = 0.14f)
                            ),
                            start = Offset(size.width * 0.5f, 0f),
                            end = Offset(size.width, size.height)
                        )
                    )

                    val swoosh2 = Path().apply {
                        moveTo(size.width * 0.72f, 0f)
                        quadraticTo(
                            size.width * 0.84f,
                            size.height * 0.48f,
                            size.width * 0.62f,
                            size.height
                        )
                        lineTo(size.width, size.height)
                        lineTo(size.width, 0f)
                        close()
                    }
                    drawPath(
                        path = swoosh2,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF3A8BFF).copy(alpha = 0.28f),
                                Color(0xFF1553C8).copy(alpha = 0.10f)
                            ),
                            start = Offset(size.width * 0.7f, 0f),
                            end = Offset(size.width, size.height)
                        )
                    )
                }
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Avatar with crisp white border + verified badge when verified
                Box(
                    modifier = Modifier.size(avatarSize + 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    FeatheredAvatar(
                        name = user.name,
                        imageUrl = user.profileImageUrl,
                        username = user.username,
                        size = avatarSize,
                        borderColor = Color.White.copy(alpha = 0.90f),
                        borderWidth = 2.dp
                    )

                    if (user.isVerified) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = (-1).dp, y = (-1).dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(SpaceMenuPalette.AccentBlue)
                                .border(1.5.dp, SpaceMenuPalette.ProfileCardStart, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Verified account",
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = user.name,
                        fontSize = if (isCompactWidth) 18.sp else 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = SpaceMenuPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "Explore • Connect • Share",
                        fontSize = 12.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = SpaceMenuPalette.TextTagline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (completionPercent != null) {
                            val fraction = (completionPercent / 100f).coerceIn(0f, 1f)
                            BoxWithConstraints(
                                modifier = Modifier.weight(1f)
                            ) {
                                if (maxWidth >= 145.dp) {
                                    // Wide enough for inline bar + percentage text matching reference
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        ProfileProgressBar(
                                            fraction = fraction,
                                            modifier = Modifier
                                                .width(48.dp)
                                                .height(6.dp)
                                        )
                                        Text(
                                            text = "${completionPercent}% Profile Complete",
                                            fontSize = 10.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFE2ECFF),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    // Compact phones: bar above label for crisp zero-clipping legibility
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        ProfileProgressBar(
                                            fraction = fraction,
                                            modifier = Modifier
                                                .fillMaxWidth(0.88f)
                                                .height(6.dp)
                                        )
                                        Text(
                                            text = "${completionPercent}% Complete",
                                            fontSize = 10.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFE2ECFF),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }

                        // Bright Blue "View Profile" Pill Button
                        Surface(
                            onClick = onViewProfile,
                            shape = RoundedCornerShape(50),
                            color = Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                Color(0xFF69A8FF).copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("menu_view_profile_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                SpaceMenuPalette.AccentBlueBright,
                                                SpaceMenuPalette.AccentBlue
                                            )
                                        )
                                    )
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "View Profile",
                                    fontSize = 13.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(SpaceMenuPalette.ProgressTrack)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceAtLeast(0.06f))
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            SpaceMenuPalette.ProgressFillStart,
                            SpaceMenuPalette.ProgressFillEnd
                        )
                    )
                )
        )
    }
}

@Composable
private fun MenuSectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            SpaceMenuPalette.AccentBlueBright,
                            SpaceMenuPalette.AccentBlueDeep
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = title,
            fontSize = 16.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Bold,
            color = SpaceMenuPalette.TextPrimary,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.width(12.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            SpaceMenuPalette.DividerStart,
                            SpaceMenuPalette.DividerEnd.copy(alpha = 0.25f)
                        )
                    )
                )
        )
    }
}

@Composable
private fun MenuTwoColumnRow(
    left: MenuFeatureItem,
    right: MenuFeatureItem,
    isCompactWidth: Boolean,
    onItemClick: (String) -> Unit,
    leftBadgeCount: Int = 0,
    rightBadgeCount: Int = 0
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 8.dp else 10.dp)
    ) {
        MenuGridFeatureCard(
            item = left,
            badgeCount = leftBadgeCount,
            isCompactWidth = isCompactWidth,
            onClick = { onItemClick(left.id) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        MenuGridFeatureCard(
            item = right,
            badgeCount = rightBadgeCount,
            isCompactWidth = isCompactWidth,
            onClick = { onItemClick(right.id) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun MenuGridFeatureCard(
    item: MenuFeatureItem,
    badgeCount: Int,
    isCompactWidth: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isPressed) SpaceMenuPalette.CardBorderPressed else SpaceMenuPalette.CardBorder,
        label = "cardBorder"
    )
    val cardShape = RoundedCornerShape(14.dp)

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = cardShape,
        color = Color.Transparent,
        border = if (isPressed) BorderStroke(1.dp, borderColor) else null,
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = 62.dp)
            .testTag("menu_shortcut_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = if (isPressed) {
                            listOf(SpaceMenuPalette.CardPressed, SpaceMenuPalette.CardTop)
                        } else {
                            listOf(SpaceMenuPalette.CardTop, SpaceMenuPalette.CardBottom)
                        }
                    )
                )
                .padding(
                    start = if (isCompactWidth) 9.dp else 11.dp,
                    end = if (isCompactWidth) 6.dp else 9.dp,
                    top = 11.dp,
                    bottom = 11.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MenuGlowingIconContainer(
                icon = item.icon,
                accentColor = item.accentColor,
                contentDescription = item.title,
                size = if (isCompactWidth) 36.dp else 40.dp,
                iconSize = if (isCompactWidth) 19.dp else 21.dp,
                badgeCount = badgeCount
            )

            Spacer(modifier = Modifier.width(if (isCompactWidth) 8.dp else 10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    fontSize = if (isCompactWidth) 13.sp else 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = SpaceMenuPalette.TextPrimary,
                    maxLines = 2,
                    lineHeight = 16.sp,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    fontSize = if (isCompactWidth) 11.sp else 11.5.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = SpaceMenuPalette.TextSubtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = SpaceMenuPalette.ChevronTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MenuHorizontalFeatureRow(
    item: MenuFeatureItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "rowScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isPressed) SpaceMenuPalette.CardBorderPressed else SpaceMenuPalette.CardBorder,
        label = "rowBorder"
    )
    val cardShape = RoundedCornerShape(14.dp)

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = cardShape,
        color = Color.Transparent,
        border = if (isPressed) BorderStroke(1.dp, borderColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .defaultMinSize(minHeight = 60.dp)
            .testTag("menu_shortcut_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = if (isPressed) {
                            listOf(SpaceMenuPalette.CardPressed, SpaceMenuPalette.CardTop)
                        } else {
                            listOf(SpaceMenuPalette.CardTop, SpaceMenuPalette.CardBottom)
                        }
                    )
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MenuGlowingIconContainer(
                icon = item.icon,
                accentColor = item.accentColor,
                contentDescription = item.title,
                size = 40.dp,
                iconSize = 21.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    fontSize = 14.5.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = SpaceMenuPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = SpaceMenuPalette.TextSubtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = SpaceMenuPalette.ChevronTint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun MenuGlowingIconContainer(
    icon: ImageVector,
    accentColor: Color,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    badgeCount: Int = 0
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.24f),
                            accentColor.copy(alpha = 0.08f),
                            Color(0xFF0A1324)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    color = accentColor.copy(alpha = 0.26f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = accentColor,
                modifier = Modifier.size(iconSize)
            )
        }

        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFEF4444))
                    .border(1.5.dp, SpaceMenuPalette.BgMid, RoundedCornerShape(50))
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun MenuCompactAccountRow(
    item: MenuAccountItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (isPressed) SpaceMenuPalette.CardBorderPressed else SpaceMenuPalette.CompactRowBorder,
        label = "accountRowBorder"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(11.dp),
        color = if (isPressed) SpaceMenuPalette.CardPressed else SpaceMenuPalette.CompactRowBg,
        border = if (isPressed) BorderStroke(1.dp, borderColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("menu_account_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = SpaceMenuPalette.SupportIconTint,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = item.title,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = SpaceMenuPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = SpaceMenuPalette.ChevronTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MenuLogoutButton(
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "logoutScale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, SpaceMenuPalette.LogoutBorder),
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .defaultMinSize(minHeight = 48.dp)
            .testTag("menu_logout_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            SpaceMenuPalette.LogoutBgStart,
                            SpaceMenuPalette.LogoutBgMid,
                            SpaceMenuPalette.LogoutBgEnd
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Logout,
                contentDescription = "Log Out",
                tint = SpaceMenuPalette.LogoutText,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Log Out",
                fontSize = 16.5.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                color = SpaceMenuPalette.LogoutText
            )
        }
    }
}
