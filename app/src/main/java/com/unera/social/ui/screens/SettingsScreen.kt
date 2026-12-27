package com.unera.social.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unera.social.model.User
import com.unera.social.notifications.OfflineLocalNotificationManager
import com.unera.social.notifications.OfflineLocalNotificationType
import com.unera.social.notifications.OfflineNotificationPrefs
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.FeatheredIcons
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Theme-reactive color tokens
private val WebBgDark: Color @Composable @ReadOnlyComposable get() = AppColors.bgScreen
private val WebCardDark: Color @Composable @ReadOnlyComposable get() = AppColors.bgCard
private val WebInputDark: Color @Composable @ReadOnlyComposable get() = AppColors.bgInput
private val WebBorderDark: Color @Composable @ReadOnlyComposable get() = AppColors.border
private val WebTextPrimary: Color @Composable @ReadOnlyComposable get() = AppColors.textPrimary
private val WebTextSecondary: Color @Composable @ReadOnlyComposable get() = AppColors.textSecondary
private val WebPrimaryBlue = Color(0xFF1877F2)
private val WebGreen = Color(0xFF45BD62)
private val WebAmber = Color(0xFFF7B928)
private val WebRed = Color(0xFFDC3545)
private val WebRedHover = Color(0xFFDC2626)
private val WebRedAccent = Color(0xFFF3425F)
private val WebPurple = Color(0xFFB250B3)
private val WebBlueAccent = Color(0xFF0055FF)
private val WebNotificationRed = Color(0xFFE41E3F)

private enum class SettingsSubPage {
    CHANGE_PASSWORD,
    EDIT_PROFILE,
    DELETE_ACCOUNT,
    EMAIL,
    TWO_FACTOR,
    PRIVACY,
    NOTIFICATIONS,
    BLOCKED
}

data class SettingsSectionItem(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val desc: String,
    val color: Color,
    val action: String? = null,
    val isDestructive: Boolean = false
)

private val ACCOUNT_CENTER_SECTIONS = listOf(
    SettingsSectionItem(
        id = "password",
        icon = Icons.Default.Lock,
        title = "Password & Security",
        desc = "Change your password and protect your account",
        color = WebPrimaryBlue
    ),
    SettingsSectionItem(
        id = "email",
        icon = Icons.Default.Email,
        title = "Email Address",
        desc = "Manage your email preferences",
        color = WebGreen
    ),
    SettingsSectionItem(
        id = "two-factor",
        icon = Icons.Default.Security,
        title = "Two-Factor Authentication",
        desc = "Add an extra layer of security to your account",
        color = WebAmber
    )
)

private val PROFILE_DETAILS_SECTIONS = listOf(
    SettingsSectionItem(
        id = "personal-info",
        icon = Icons.Default.Badge,
        title = "Personal Information",
        desc = "Edit your name, bio, and basic details",
        color = WebPrimaryBlue,
        action = "edit-profile"
    ),
    SettingsSectionItem(
        id = "work-education",
        icon = Icons.Default.Work,
        title = "Work & Education",
        desc = "Update your work and education history",
        color = WebGreen,
        action = "edit-profile"
    ),
    SettingsSectionItem(
        id = "contact",
        icon = Icons.Default.ContactPhone,
        title = "Contact Info",
        desc = "Manage your contact information",
        color = WebRedAccent,
        action = "edit-profile"
    ),
    SettingsSectionItem(
        id = "location",
        icon = Icons.Default.LocationOn,
        title = "Location",
        desc = "Set your current city and hometown",
        color = WebAmber,
        action = "edit-profile"
    ),
    SettingsSectionItem(
        id = "website",
        icon = Icons.Default.Language,
        title = "Website & Social Links",
        desc = "Add links to your website and social profiles",
        color = WebBlueAccent,
        action = "edit-profile"
    )
)

private val OTHER_SECTIONS = listOf(
    SettingsSectionItem(
        id = "privacy-settings",
        icon = Icons.Default.AdminPanelSettings,
        title = "Privacy Settings",
        desc = "Control who can see your profile and posts",
        color = WebPurple
    ),
    SettingsSectionItem(
        id = "notifications",
        icon = Icons.Default.Notifications,
        title = "Notification Preferences",
        desc = "Manage how you receive notifications",
        color = WebNotificationRed
    ),
    SettingsSectionItem(
        id = "blocked",
        icon = Icons.Default.Block,
        title = "Blocked Users",
        desc = "View and manage blocked accounts",
        color = WebRedAccent
    ),
    SettingsSectionItem(
        id = "help-support",
        icon = Icons.Default.HelpOutline,
        title = "Help & Support",
        desc = "Guides, FAQs, and contact support",
        color = WebPrimaryBlue
    ),
    SettingsSectionItem(
        id = "terms-of-service",
        icon = Icons.Default.Description,
        title = "Terms of Service",
        desc = "Read our terms, conditions, and legal policies",
        color = WebBlueAccent
    ),
    SettingsSectionItem(
        id = "delete-account",
        icon = Icons.Default.DeleteOutline,
        title = "Delete Account",
        desc = "Permanently delete your account and all data",
        color = WebRed,
        action = "delete-account",
        isDestructive = true
    )
)

/**
 * SettingsScreen - Full-screen flat Facebook-style Settings & Privacy hub.
 * Every settings item opens as a full-screen flat page with no popup dialogs or card containers.
 */
@Composable
fun SettingsScreen(
    currentUser: User?,
    isGuest: Boolean = false,
    isLightMode: Boolean = AppColors.isLight,
    onToggleLightMode: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    onLogout: () -> Unit,
    onUpdateUserDetails: (name: String, bio: String, work: String, education: String, location: String, website: String, gender: String, birthday: String) -> Unit,
    onChangePassword: (currentPassword: String, newPassword: String) -> Boolean,
    onDeleteAccount: () -> Unit,
    onOpenHelpSupport: (() -> Unit)? = null,
    onOpenTerms: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var activeSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }

    if (currentUser == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(WebBgDark)
                .testTag("settings_screen_unauthenticated"),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = WebAmber,
                    modifier = Modifier.size(52.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Please log in to access settings",
                    color = WebTextSecondary,
                    fontSize = 18.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        return
    }

    // Render any active settings sub-page as a full-screen flat Facebook-style page
    when (activeSubPage) {
        SettingsSubPage.CHANGE_PASSWORD -> {
            ChangePasswordModalDialog(
                onClose = { activeSubPage = null },
                onSubmit = onChangePassword,
                modifier = modifier
            )
            return
        }
        SettingsSubPage.EDIT_PROFILE -> {
            EditProfileDetailsModalDialog(
                user = currentUser,
                onClose = { activeSubPage = null },
                onSave = onUpdateUserDetails,
                modifier = modifier
            )
            return
        }
        SettingsSubPage.DELETE_ACCOUNT -> {
            DeleteAccountModalDialog(
                onClose = { activeSubPage = null },
                onConfirm = {
                    activeSubPage = null
                    onDeleteAccount()
                    onClose()
                },
                userEmail = currentUser.email,
                modifier = modifier
            )
            return
        }
        SettingsSubPage.EMAIL -> {
            EmailAddressModalDialog(
                currentEmail = currentUser.email,
                onClose = { activeSubPage = null },
                modifier = modifier
            )
            return
        }
        SettingsSubPage.TWO_FACTOR -> {
            TwoFactorModalDialog(
                onClose = { activeSubPage = null },
                modifier = modifier
            )
            return
        }
        SettingsSubPage.PRIVACY -> {
            PrivacySettingsModalDialog(
                onClose = { activeSubPage = null },
                modifier = modifier
            )
            return
        }
        SettingsSubPage.NOTIFICATIONS -> {
            NotificationPreferencesModalDialog(
                onClose = { activeSubPage = null },
                modifier = modifier
            )
            return
        }
        SettingsSubPage.BLOCKED -> {
            BlockedUsersModalDialog(
                onClose = { activeSubPage = null },
                modifier = modifier
            )
            return
        }
        null -> Unit
    }

    BackHandler { onClose() }

    val colors = AppColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgScreen)
            .testTag("settings_screen")
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 80.dp)
        ) {
            // Top Bar (Blue header in Light Mode, dark flat bar in Dark Mode)
            item(key = "top_bar") {
                SettingsTopBar(
                    title = "Settings & privacy",
                    onBack = onClose,
                    backTestTag = "settings_back_button"
                )
            }

            // Flat Profile Header Row (Facebook Style)
            item(key = "profile_header") {
                Column(modifier = Modifier.fillMaxWidth().background(colors.bgCard)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { activeSubPage = SettingsSubPage.EDIT_PROFILE }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FeatheredAvatar(
                            name = currentUser.name,
                            imageUrl = currentUser.profileImageUrl,
                            username = currentUser.username,
                            size = 56.dp
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentUser.name,
                                fontSize = 18.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = WebTextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Personal details, password, and preferences",
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = WebTextSecondary
                            )
                        }

                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Edit Profile",
                            tint = WebTextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
            }

            // Section 1: Account Center (Flat Facebook style)
            item(key = "account_center_header") {
                SettingsSectionHeader(
                    title = "Account Center",
                    subtitle = "Manage your password and account security"
                )
            }

            items(ACCOUNT_CENTER_SECTIONS.size) { index ->
                val section = ACCOUNT_CENTER_SECTIONS[index]
                SettingsItemRow(
                    item = section,
                    onClick = {
                        when (section.id) {
                            "password" -> activeSubPage = SettingsSubPage.CHANGE_PASSWORD
                            "email" -> activeSubPage = SettingsSubPage.EMAIL
                            "two-factor" -> activeSubPage = SettingsSubPage.TWO_FACTOR
                        }
                    }
                )
                if (index < ACCOUNT_CENTER_SECTIONS.size - 1) {
                    SettingsRowInsetDivider()
                }
            }

            item(key = "divider_account") {
                Box(modifier = Modifier.fillMaxWidth().background(colors.bgCard).height(8.dp))
                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
            }

            // Section 2: Profile Details (Flat Facebook style)
            item(key = "profile_details_header") {
                SettingsSectionHeader(
                    title = "Profile Details",
                    subtitle = "Edit your name, bio, work, education, and details"
                )
            }

            item(key = "quick_edit_profile") {
                Column(modifier = Modifier.fillMaxWidth().background(colors.bgCard)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { activeSubPage = SettingsSubPage.EDIT_PROFILE }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_quick_edit_all_btn"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(WebGreen.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = WebGreen,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Edit All Profile Details",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = WebTextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Update your full profile information in one place",
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = WebTextSecondary
                            )
                        }

                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = WebPrimaryBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    SettingsRowInsetDivider()
                }
            }

            items(PROFILE_DETAILS_SECTIONS.size) { index ->
                val section = PROFILE_DETAILS_SECTIONS[index]
                SettingsItemRow(
                    item = section,
                    onClick = { activeSubPage = SettingsSubPage.EDIT_PROFILE }
                )
                if (index < PROFILE_DETAILS_SECTIONS.size - 1) {
                    SettingsRowInsetDivider()
                }
            }

            item(key = "divider_profile") {
                Box(modifier = Modifier.fillMaxWidth().background(colors.bgCard).height(8.dp))
                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
            }

            // Appearance / Light Mode Flat Row (no card container)
            item(key = "appearance_light_mode_section") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgCard)
                ) {
                    SettingsSectionHeader(
                        title = "Appearance",
                        subtitle = "Personalize your theme across Feathered"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleLightMode(!isLightMode) }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_light_mode_card"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isLightMode) colors.primaryBlue
                                    else colors.primaryBlue.copy(alpha = 0.18f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isLightMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (isLightMode) "Light Mode Enabled" else "Dark Mode Enabled",
                                tint = if (isLightMode) Color.White else colors.primaryBlue,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Light Mode",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = if (isLightMode) "ON" else "OFF",
                                    fontSize = 11.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isLightMode) colors.primaryBlue else colors.textSecondary
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (isLightMode) {
                                    "Crisp white & blue theme active"
                                } else {
                                    "Switch to white surfaces, blue header & black text"
                                },
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = colors.textSecondary,
                                lineHeight = 17.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Switch(
                            checked = isLightMode,
                            onCheckedChange = onToggleLightMode,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.primaryBlue,
                                checkedBorderColor = colors.primaryBlue,
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedTrackColor = colors.bgInput,
                                uncheckedBorderColor = colors.borderStrong
                            ),
                            modifier = Modifier.testTag("settings_light_mode_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                }
                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
            }

            // Section 3: More Settings (Flat Facebook style)
            item(key = "more_settings_header") {
                SettingsSectionHeader(
                    title = "More Settings",
                    subtitle = "Privacy, notifications, and account management"
                )
            }

            items(OTHER_SECTIONS.size) { index ->
                val section = OTHER_SECTIONS[index]
                SettingsItemRow(
                    item = section,
                    onClick = {
                        when (section.id) {
                            "privacy-settings" -> activeSubPage = SettingsSubPage.PRIVACY
                            "notifications" -> activeSubPage = SettingsSubPage.NOTIFICATIONS
                            "blocked" -> activeSubPage = SettingsSubPage.BLOCKED
                            "help-support" -> onOpenHelpSupport?.invoke()
                            "terms-of-service" -> onOpenTerms?.invoke()
                            "delete-account" -> activeSubPage = SettingsSubPage.DELETE_ACCOUNT
                        }
                    }
                )
                if (index < OTHER_SECTIONS.size - 1) {
                    SettingsRowInsetDivider()
                }
            }

            item(key = "divider_more") {
                Box(modifier = Modifier.fillMaxWidth().background(colors.bgCard).height(8.dp))
                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
            }

            // Footer & Logout (Flat Facebook style)
            item(key = "footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgCard)
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!isGuest && currentUser.id > 0L) {
                        Button(
                            onClick = onLogout,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.dangerBg,
                                contentColor = colors.dangerText
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_logout_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Log Out",
                                tint = colors.dangerText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Log Out",
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.dangerText
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                    }
                    Text(
                        text = "Feathered © 2025",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = WebTextSecondary
                    )
                }
            }
        }
    }
}

// ============================================================
// SHARED FLAT FACEBOOK-STYLE BUILDING BLOCKS
// ============================================================

@Composable
private fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String? = null
) {
    val colors = AppColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (colors.isLight) {
                    Brush.horizontalGradient(listOf(colors.headerBg, colors.headerBgEnd))
                } else {
                    Brush.horizontalGradient(listOf(colors.bgScreen, colors.bgScreen))
                }
            )
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = if (backTestTag != null) Modifier.testTag(backTestTag) else Modifier
            ) {
                Icon(
                    imageVector = FeatheredIcons.BackChevron,
                    contentDescription = "Back",
                    tint = if (colors.isLight) colors.headerIconTint else colors.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Text(
                text = title,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = if (colors.isLight) colors.headerText else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(
            color = if (colors.isLight) colors.headerDivider else colors.border,
            thickness = 1.dp
        )
    }
}

@Composable
private fun SettingsFlatSubPageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    pageTestTag: String? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AppColors
    BackHandler { onBack() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCard)
            .then(if (pageTestTag != null) Modifier.testTag(pageTestTag) else Modifier)
            .imePadding()
    ) {
        SettingsTopBar(
            title = title,
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            content()
        }

        if (bottomBar != null) {
            HorizontalDivider(color = colors.border, thickness = 1.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgCard)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                bottomBar()
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    subtitle: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            fontSize = 17.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = WebTextPrimary
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                color = WebTextSecondary
            )
        }
    }
}

@Composable
private fun SettingsRowInsetDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
    ) {
        HorizontalDivider(
            color = WebBorderDark.copy(alpha = 0.6f),
            thickness = 1.dp,
            modifier = Modifier.padding(start = 72.dp)
        )
    }
}

@Composable
private fun FlatStatusBanner(
    icon: ImageVector,
    iconTint: Color,
    backgroundColor: Color,
    textColor: Color,
    message: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(backgroundColor)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                color = textColor,
                fontSize = 13.5.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                lineHeight = 19.sp
            )
        }
        HorizontalDivider(color = WebBorderDark.copy(alpha = 0.5f), thickness = 1.dp)
    }
}

@Composable
private fun FlatToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitleColor: Color = WebTextSecondary,
    modifier: Modifier = Modifier
) {
    val colors = AppColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.bgCard)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = WebTextPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                color = subtitleColor,
                lineHeight = 18.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = WebPrimaryBlue,
                checkedBorderColor = WebPrimaryBlue,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.bgInput,
                uncheckedBorderColor = colors.borderStrong
            )
        )
    }
}

@Composable
private fun SettingsItemRow(
    item: SettingsSectionItem,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.bgCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("settings_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(item.color.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = item.color,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = if (item.isDestructive) AppColors.dangerText else WebTextPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.desc,
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                color = WebTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = if (item.isDestructive) Color(0xFFEF4444) else WebTextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

// ============================================================
// CHANGE PASSWORD FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun ChangePasswordModalDialog(
    onClose: () -> Unit,
    onSubmit: (currentPassword: String, newPassword: String) -> Boolean,
    modifier: Modifier = Modifier
) {
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showCurrent by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var success by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    SettingsFlatSubPageScaffold(
        title = "Change Password",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "change_password_modal",
        bottomBar = {
            Button(
                onClick = {
                    error = ""
                    success = ""
                    if (currentPassword.trim().isEmpty()) {
                        error = "Current password is required"
                        return@Button
                    }
                    if (newPassword.trim().isEmpty()) {
                        error = "New password is required"
                        return@Button
                    }
                    if (newPassword.length < 6) {
                        error = "Password must be at least 6 characters"
                        return@Button
                    }
                    if (newPassword != confirmPassword) {
                        error = "Passwords do not match"
                        return@Button
                    }
                    if (currentPassword == newPassword) {
                        error = "New password must be different from current password"
                        return@Button
                    }

                    loading = true
                    coroutineScope.launch {
                        delay(400)
                        val ok = onSubmit(currentPassword, newPassword)
                        loading = false
                        if (ok) {
                            success = "Password changed successfully!"
                            delay(1500)
                            onClose()
                        } else {
                            error = "Failed to change password"
                        }
                    }
                },
                enabled = !loading,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WebPrimaryBlue,
                    disabledContainerColor = WebPrimaryBlue.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_password_button")
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Changing Password...",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "Save Changes",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = Color.White
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Your password must be at least 6 characters long and different from your current password.",
                color = WebTextSecondary,
                fontSize = 13.5.sp,
                fontFamily = InterFontFamily,
                lineHeight = 19.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )
            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            if (error.isNotBlank()) {
                FlatStatusBanner(
                    icon = Icons.Default.Error,
                    iconTint = Color(0xFFEF4444),
                    backgroundColor = Color(0xFF7F1D1D).copy(alpha = if (AppColors.isLight) 0.10f else 0.28f),
                    textColor = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5),
                    message = error
                )
            }

            if (success.isNotBlank()) {
                FlatStatusBanner(
                    icon = Icons.Default.CheckCircle,
                    iconTint = WebGreen,
                    backgroundColor = WebGreen.copy(alpha = if (AppColors.isLight) 0.12f else 0.22f),
                    textColor = if (AppColors.isLight) Color(0xFF065F46) else Color(0xFF6EE7B7),
                    message = success
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Current Password
                Column {
                    Text(
                        text = "Current Password",
                        color = WebTextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = { currentPassword = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Enter current password", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily)
                        },
                        singleLine = true,
                        visualTransformation = if (showCurrent) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showCurrent = !showCurrent }) {
                                Icon(
                                    imageVector = if (showCurrent) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility",
                                    tint = WebTextSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = WebPrimaryBlue,
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("current_password_input")
                    )
                }

                // New Password
                Column {
                    Text(
                        text = "New Password",
                        color = WebTextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Enter new password", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily)
                        },
                        singleLine = true,
                        visualTransformation = if (showNew) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showNew = !showNew }) {
                                Icon(
                                    imageVector = if (showNew) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility",
                                    tint = WebTextSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = WebPrimaryBlue,
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_password_input")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Minimum 6 characters",
                        color = WebTextSecondary,
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily
                    )
                }

                // Confirm New Password
                Column {
                    Text(
                        text = "Confirm New Password",
                        color = WebTextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Re-enter new password", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily)
                        },
                        singleLine = true,
                        visualTransformation = if (showConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showConfirm = !showConfirm }) {
                                Icon(
                                    imageVector = if (showConfirm) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility",
                                    tint = WebTextSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = WebPrimaryBlue,
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_password_input")
                    )
                }
            }
        }
    }
}

// ============================================================
// DELETE ACCOUNT FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun DeleteAccountModalDialog(
    onClose: () -> Unit,
    onConfirm: () -> Unit,
    userEmail: String? = null,
    modifier: Modifier = Modifier
) {
    var step by remember { mutableStateOf("confirm") } // "confirm" or "password"
    var confirmText by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val handleBack: () -> Unit = {
        if (step == "password" && !loading) {
            error = ""
            step = "confirm"
        } else if (!loading) {
            onClose()
        }
    }

    SettingsFlatSubPageScaffold(
        title = "Delete Account",
        onBack = handleBack,
        modifier = modifier,
        pageTestTag = "delete_account_modal",
        bottomBar = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onClose,
                    enabled = !loading,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.bgInput,
                        contentColor = WebTextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(
                        text = "Cancel",
                        color = WebTextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }

                Button(
                    onClick = {
                        error = ""
                        if (step == "confirm") {
                            if (confirmText.trim() != "DELETE") {
                                error = "Please type \"DELETE\" to confirm"
                                return@Button
                            }
                            step = "password"
                        } else {
                            if (password.trim().isEmpty()) {
                                error = "Please enter your password to confirm deletion"
                                return@Button
                            }
                            loading = true
                            coroutineScope.launch {
                                delay(800)
                                loading = false
                                onConfirm()
                            }
                        }
                    },
                    enabled = !loading,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WebRedHover,
                        disabledContainerColor = WebRedHover.copy(alpha = 0.50f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("delete_account_confirm_btn")
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Deleting...",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = if (step == "confirm") "Continue" else "Delete Account",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            if (step == "confirm") {
                // Full-width flat warning strip (no card/border container)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF7F1D1D).copy(alpha = if (AppColors.isLight) 0.08f else 0.22f))
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "This action is permanent and irreversible",
                            color = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFF87171),
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Deleting your account will permanently remove:",
                        color = WebTextSecondary,
                        fontSize = 13.5.sp,
                        fontFamily = InterFontFamily
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val items = listOf(
                        "All your posts, comments, and reactions",
                        "Your stories and reels",
                        "Your messages and conversations",
                        "Your groups and marketplace listings",
                        "All your personal data"
                    )
                    items.forEach { bullet ->
                        Text(
                            text = "• $bullet",
                            color = WebTextSecondary,
                            fontSize = 13.5.sp,
                            fontFamily = InterFontFamily,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }

                HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

                if (error.isNotBlank()) {
                    FlatStatusBanner(
                        icon = Icons.Default.Error,
                        iconTint = Color(0xFFEF4444),
                        backgroundColor = Color(0xFF7F1D1D).copy(alpha = if (AppColors.isLight) 0.10f else 0.28f),
                        textColor = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5),
                        message = error
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp)
                ) {
                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = "Account: $userEmail",
                            color = WebTextSecondary,
                            fontFamily = InterFontFamily,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    Row {
                        Text(
                            text = "Type ",
                            color = WebTextPrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "DELETE",
                            color = Color(0xFFEF4444),
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = " to confirm",
                            color = WebTextPrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { confirmText = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Type DELETE here", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = Color(0xFFEF4444),
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_confirm_text_input")
                    )
                }
            } else {
                // Step 2: Final Password Verification
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF7F1D1D).copy(alpha = if (AppColors.isLight) 0.08f else 0.22f))
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Final Step: Confirm with Password",
                            color = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFF87171),
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Please enter your password to permanently delete your account.",
                        color = WebTextSecondary,
                        fontSize = 13.5.sp,
                        fontFamily = InterFontFamily
                    )
                }

                HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

                if (error.isNotBlank()) {
                    FlatStatusBanner(
                        icon = Icons.Default.Error,
                        iconTint = Color(0xFFEF4444),
                        backgroundColor = Color(0xFF7F1D1D).copy(alpha = if (AppColors.isLight) 0.10f else 0.28f),
                        textColor = if (AppColors.isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5),
                        message = error
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = "Your Password",
                        color = WebTextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Enter your password", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily)
                        },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility",
                                    tint = WebTextSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = Color(0xFFEF4444),
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_password_input")
                    )
                }
            }
        }
    }
}

// ============================================================
// EDIT PROFILE DETAILS FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun EditProfileDetailsModalDialog(
    user: User,
    onClose: () -> Unit,
    onSave: (name: String, bio: String, work: String, education: String, location: String, website: String, gender: String, birthday: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var name by remember { mutableStateOf(user.name) }
    var bio by remember { mutableStateOf(user.bio) }
    var work by remember { mutableStateOf(user.work) }
    var education by remember { mutableStateOf(user.education) }
    var location by remember { mutableStateOf(user.location) }
    var website by remember { mutableStateOf(user.website) }
    var gender by remember { mutableStateOf(user.gender.ifBlank { "Male" }) }
    var birthday by remember { mutableStateOf(user.birthDate ?: "1998-10-11") }
    var error by remember { mutableStateOf("") }
    val colors = AppColors

    SettingsFlatSubPageScaffold(
        title = "Edit Profile Details",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "edit_profile_details_modal",
        bottomBar = {
            Button(
                onClick = {
                    if (name.trim().isEmpty()) {
                        error = "Name is required"
                        return@Button
                    }
                    onSave(
                        name.trim(),
                        bio.trim(),
                        work.trim(),
                        education.trim(),
                        location.trim(),
                        website.trim(),
                        gender.trim(),
                        birthday.trim()
                    )
                    onClose()
                },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_profile_details_button")
            ) {
                Text(
                    text = "Save Details",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = Color.White
                )
            }
        }
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (error.isNotBlank()) {
                item(key = "error") {
                    FlatStatusBanner(
                        icon = Icons.Default.Error,
                        iconTint = Color(0xFFEF4444),
                        backgroundColor = Color(0xFF7F1D1D).copy(alpha = if (colors.isLight) 0.10f else 0.28f),
                        textColor = if (colors.isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5),
                        message = error
                    )
                }
            }

            item(key = "basic_info_header") {
                SettingsSectionHeader(
                    title = "Basic Info",
                    subtitle = "Your public name and bio on Feathered"
                )
            }

            // Full Name
            item(key = "full_name") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = WebTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Full Name",
                            fontFamily = InterFontFamily,
                            color = WebTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Your full name", fontFamily = InterFontFamily, color = colors.textMuted, fontSize = 14.sp)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = WebPrimaryBlue,
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_name_input")
                    )
                }
            }

            // Bio
            item(key = "bio") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = WebTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Bio",
                            fontFamily = InterFontFamily,
                            color = WebTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { if (it.length <= 500) bio = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = {
                            Text("Tell people about yourself...", fontFamily = InterFontFamily, color = colors.textMuted, fontSize = 14.sp)
                        },
                        minLines = 3,
                        maxLines = 4,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WebInputDark,
                            unfocusedContainerColor = WebInputDark,
                            focusedTextColor = WebTextPrimary,
                            unfocusedTextColor = WebTextPrimary,
                            focusedBorderColor = WebPrimaryBlue,
                            unfocusedBorderColor = WebBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_bio_input")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${bio.length}/500 characters",
                        fontFamily = InterFontFamily,
                        color = WebTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            item(key = "additional_divider") {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)
                SettingsSectionHeader(
                    title = "Additional Details",
                    subtitle = "Work, education, location, links, and personal info"
                )
            }

            // Work
            item(key = "work") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WebEditField(
                        label = "Work",
                        value = work,
                        onValueChange = { work = it },
                        icon = Icons.Default.Work,
                        placeholder = "Where do you work?",
                        tag = "edit_work_input"
                    )
                }
            }

            // Education
            item(key = "education") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WebEditField(
                        label = "Education",
                        value = education,
                        onValueChange = { education = it },
                        icon = Icons.Default.School,
                        placeholder = "Where did you study?",
                        tag = "edit_education_input"
                    )
                }
            }

            // Current City
            item(key = "location") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WebEditField(
                        label = "Current City",
                        value = location,
                        onValueChange = { location = it },
                        icon = Icons.Default.LocationOn,
                        placeholder = "Your current city",
                        tag = "edit_location_input"
                    )
                }
            }

            // Website
            item(key = "website") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WebEditField(
                        label = "Website",
                        value = website,
                        onValueChange = { website = it },
                        icon = Icons.Default.Language,
                        placeholder = "https://your-website.com",
                        tag = "edit_website_input"
                    )
                }
            }

            // Gender
            item(key = "gender") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Wc,
                            contentDescription = null,
                            tint = WebTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Gender",
                            fontFamily = InterFontFamily,
                            color = WebTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Male", "Female", "Other").forEach { option ->
                            val isSelected = gender.equals(option, ignoreCase = true)
                            Button(
                                onClick = { gender = option },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSelected) WebPrimaryBlue else WebInputDark,
                                    contentColor = if (isSelected) Color.White else WebTextPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("gender_option_${option.lowercase()}")
                            ) {
                                Text(
                                    text = option,
                                    fontFamily = InterFontFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Birthday
            item(key = "birthday") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WebEditField(
                        label = "Birthday",
                        value = birthday,
                        onValueChange = { birthday = it },
                        icon = Icons.Default.Cake,
                        placeholder = "YYYY-MM-DD",
                        tag = "edit_birthday_input"
                    )
                }
            }
        }
    }
}

@Composable
private fun WebEditField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
    placeholder: String,
    tag: String
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = WebTextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                fontFamily = InterFontFamily,
                color = WebTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
            placeholder = {
                Text(placeholder, fontFamily = InterFontFamily, color = AppColors.textMuted, fontSize = 14.sp)
            },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = WebInputDark,
                unfocusedContainerColor = WebInputDark,
                focusedTextColor = WebTextPrimary,
                unfocusedTextColor = WebTextPrimary,
                focusedBorderColor = WebPrimaryBlue,
                unfocusedBorderColor = WebBorderDark
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
        )
    }
}

// ============================================================
// EMAIL ADDRESS FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun EmailAddressModalDialog(
    currentEmail: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var email by remember { mutableStateOf(currentEmail) }
    var message by remember { mutableStateOf("") }

    SettingsFlatSubPageScaffold(
        title = "Email Address",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "email_address_page",
        bottomBar = {
            Button(
                onClick = {
                    message = "Confirmation link sent to $email"
                },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Send Verification Link",
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            FlatStatusBanner(
                icon = Icons.Default.Verified,
                iconTint = WebGreen,
                backgroundColor = WebGreen.copy(alpha = if (AppColors.isLight) 0.10f else 0.16f),
                textColor = if (AppColors.isLight) Color(0xFF065F46) else Color(0xFFA7F3D0),
                message = "Your primary email is verified and protected."
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Registered Email",
                    fontFamily = InterFontFamily,
                    color = WebTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = WebInputDark,
                        unfocusedContainerColor = WebInputDark,
                        focusedTextColor = WebTextPrimary,
                        unfocusedTextColor = WebTextPrimary,
                        focusedBorderColor = WebPrimaryBlue,
                        unfocusedBorderColor = WebBorderDark
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "We use this email for login alerts, password recovery, and account security notifications.",
                    fontFamily = InterFontFamily,
                    color = WebTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                if (message.isNotBlank()) {
                    Text(
                        text = message,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = WebGreen,
                        fontSize = 13.5.sp
                    )
                }
            }
        }
    }
}

// ============================================================
// TWO-FACTOR AUTHENTICATION FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun TwoFactorModalDialog(
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isEnabled by remember { mutableStateOf(true) }

    SettingsFlatSubPageScaffold(
        title = "Two-Factor Authentication",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "two_factor_page",
        bottomBar = {
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Done",
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingsSectionHeader(
                title = "Security Protection",
                subtitle = "Protect your account with an extra verification step"
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            FlatToggleRow(
                title = "Two-Factor Authentication",
                subtitle = if (isEnabled) "Active via Authenticator App" else "Disabled (Not recommended)",
                checked = isEnabled,
                onCheckedChange = { isEnabled = it },
                subtitleColor = if (isEnabled) WebGreen else Color(0xFFEF4444)
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            Text(
                text = "Two-factor authentication adds an extra layer of protection when logging in from an unrecognized device or browser.",
                fontFamily = InterFontFamily,
                color = WebTextSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
            )
        }
    }
}

// ============================================================
// PRIVACY SETTINGS FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun PrivacySettingsModalDialog(
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var postAudience by remember { mutableStateOf("Public") }
    var allowTagging by remember { mutableStateOf(true) }
    var showActiveStatus by remember { mutableStateOf(true) }
    val colors = AppColors

    SettingsFlatSubPageScaffold(
        title = "Privacy Settings",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "privacy_settings_page",
        bottomBar = {
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Save Preferences",
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingsSectionHeader(
                title = "Default Post Audience",
                subtitle = "Choose who can see your future posts by default"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Public", "Followers", "Only Me").forEach { opt ->
                    val isSel = postAudience == opt
                    Button(
                        onClick = { postAudience = opt },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSel) WebPrimaryBlue else WebInputDark,
                            contentColor = if (isSel) Color.White else WebTextPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(
                            text = opt,
                            fontFamily = InterFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = colors.sectionDivider, thickness = 8.dp)

            SettingsSectionHeader(
                title = "Activity & Tagging",
                subtitle = "Manage how others interact with your profile"
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            FlatToggleRow(
                title = "Allow Photo Tagging",
                subtitle = "Let people tag you in photos and posts",
                checked = allowTagging,
                onCheckedChange = { allowTagging = it }
            )

            HorizontalDivider(
                color = WebBorderDark.copy(alpha = 0.6f),
                thickness = 1.dp,
                modifier = Modifier.padding(start = 16.dp)
            )

            FlatToggleRow(
                title = "Active Status",
                subtitle = "Show when you are currently online",
                checked = showActiveStatus,
                onCheckedChange = { showActiveStatus = it }
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)
        }
    }
}

// ============================================================
// NOTIFICATION PREFERENCES FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun NotificationPreferencesModalDialog(
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pushNotifs by remember { mutableStateOf(true) }
    var likesNotifs by remember { mutableStateOf(true) }
    var commentsNotifs by remember { mutableStateOf(true) }
    var messagesNotifs by remember { mutableStateOf(true) }

    // Offline local notification preferences (stored purely in local SharedPreferences)
    var offlineMasterEnabled by remember {
        mutableStateOf(OfflineNotificationPrefs.isMasterEnabled(context))
    }
    var welcomeEnabled by remember {
        mutableStateOf(
            OfflineNotificationPrefs.isTypeIndividuallyEnabled(
                context,
                OfflineLocalNotificationType.WELCOME
            )
        )
    }
    var newPostsReminderEnabled by remember {
        mutableStateOf(
            OfflineNotificationPrefs.isTypeIndividuallyEnabled(
                context,
                OfflineLocalNotificationType.NEW_POSTS
            )
        )
    }
    var notificationsReminderEnabled by remember {
        mutableStateOf(
            OfflineNotificationPrefs.isTypeIndividuallyEnabled(
                context,
                OfflineLocalNotificationType.NOTIFICATIONS
            )
        )
    }
    var messagesReminderEnabled by remember {
        mutableStateOf(
            OfflineNotificationPrefs.isTypeIndividuallyEnabled(
                context,
                OfflineLocalNotificationType.MESSAGES
            )
        )
    }
    var friendDiscoveryReminderEnabled by remember {
        mutableStateOf(
            OfflineNotificationPrefs.isTypeIndividuallyEnabled(
                context,
                OfflineLocalNotificationType.FRIEND_DISCOVERY
            )
        )
    }

    SettingsFlatSubPageScaffold(
        title = "Notification Preferences",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "notification_preferences_page",
        bottomBar = {
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Done",
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingsSectionHeader(
                title = "What Notifications You Receive",
                subtitle = "Choose how Feathered keeps you updated"
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            FlatToggleRow(
                title = "Push Notifications",
                subtitle = "Receive alerts directly on this device",
                checked = pushNotifs,
                onCheckedChange = { pushNotifs = it }
            )
            HorizontalDivider(
                color = WebBorderDark.copy(alpha = 0.6f),
                thickness = 1.dp,
                modifier = Modifier.padding(start = 16.dp)
            )

            FlatToggleRow(
                title = "Likes & Reactions",
                subtitle = "When someone likes your posts or comments",
                checked = likesNotifs,
                onCheckedChange = { likesNotifs = it }
            )
            HorizontalDivider(
                color = WebBorderDark.copy(alpha = 0.6f),
                thickness = 1.dp,
                modifier = Modifier.padding(start = 16.dp)
            )

            FlatToggleRow(
                title = "Comments",
                subtitle = "When someone comments on your posts",
                checked = commentsNotifs,
                onCheckedChange = { commentsNotifs = it }
            )
            HorizontalDivider(
                color = WebBorderDark.copy(alpha = 0.6f),
                thickness = 1.dp,
                modifier = Modifier.padding(start = 16.dp)
            )

            FlatToggleRow(
                title = "Messages",
                subtitle = "When you receive direct chats",
                checked = messagesNotifs,
                onCheckedChange = { messagesNotifs = it }
            )
            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            Spacer(modifier = Modifier.height(12.dp))

            SettingsSectionHeader(
                title = "Offline Local Reminders",
                subtitle = "On-device reminders that work even without internet"
            )

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            FlatToggleRow(
                title = "Offline Reminders",
                subtitle = "Enable daily welcome and local check-in reminders",
                checked = offlineMasterEnabled,
                onCheckedChange = { enabled ->
                    offlineMasterEnabled = enabled
                    OfflineLocalNotificationManager.setMasterEnabled(context, enabled)
                },
                modifier = Modifier.testTag("offline_reminders_master_toggle")
            )

            if (offlineMasterEnabled) {
                HorizontalDivider(
                    color = WebBorderDark.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 16.dp)
                )

                FlatToggleRow(
                    title = "Daily Welcome",
                    subtitle = "Welcome greeting once per day when opening FEATHERED",
                    checked = welcomeEnabled,
                    onCheckedChange = { enabled ->
                        welcomeEnabled = enabled
                        OfflineLocalNotificationManager.setReminderTypeEnabled(
                            context,
                            OfflineLocalNotificationType.WELCOME,
                            enabled
                        )
                    },
                    modifier = Modifier.testTag("offline_reminder_welcome_toggle")
                )
                HorizontalDivider(
                    color = WebBorderDark.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 16.dp)
                )

                FlatToggleRow(
                    title = "New Posts Reminder",
                    subtitle = "Periodic reminder to discover what's happening",
                    checked = newPostsReminderEnabled,
                    onCheckedChange = { enabled ->
                        newPostsReminderEnabled = enabled
                        OfflineLocalNotificationManager.setReminderTypeEnabled(
                            context,
                            OfflineLocalNotificationType.NEW_POSTS,
                            enabled
                        )
                    },
                    modifier = Modifier.testTag("offline_reminder_new_posts_toggle")
                )
                HorizontalDivider(
                    color = WebBorderDark.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 16.dp)
                )

                FlatToggleRow(
                    title = "Notifications Reminder",
                    subtitle = "Periodic reminder to check your notifications",
                    checked = notificationsReminderEnabled,
                    onCheckedChange = { enabled ->
                        notificationsReminderEnabled = enabled
                        OfflineLocalNotificationManager.setReminderTypeEnabled(
                            context,
                            OfflineLocalNotificationType.NOTIFICATIONS,
                            enabled
                        )
                    },
                    modifier = Modifier.testTag("offline_reminder_notifications_toggle")
                )
                HorizontalDivider(
                    color = WebBorderDark.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 16.dp)
                )

                FlatToggleRow(
                    title = "Message Reminder",
                    subtitle = "Periodic reminder to catch up on replies",
                    checked = messagesReminderEnabled,
                    onCheckedChange = { enabled ->
                        messagesReminderEnabled = enabled
                        OfflineLocalNotificationManager.setReminderTypeEnabled(
                            context,
                            OfflineLocalNotificationType.MESSAGES,
                            enabled
                        )
                    },
                    modifier = Modifier.testTag("offline_reminder_messages_toggle")
                )
                HorizontalDivider(
                    color = WebBorderDark.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 16.dp)
                )

                FlatToggleRow(
                    title = "Friend Discovery Reminder",
                    subtitle = "Daily reminder to connect with new people",
                    checked = friendDiscoveryReminderEnabled,
                    onCheckedChange = { enabled ->
                        friendDiscoveryReminderEnabled = enabled
                        OfflineLocalNotificationManager.setReminderTypeEnabled(
                            context,
                            OfflineLocalNotificationType.FRIEND_DISCOVERY,
                            enabled
                        )
                    },
                    modifier = Modifier.testTag("offline_reminder_friend_discovery_toggle")
                )
            }

            HorizontalDivider(color = WebBorderDark.copy(alpha = 0.6f), thickness = 1.dp)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// ============================================================
// BLOCKED USERS FULL-SCREEN FLAT PAGE
// ============================================================
@Composable
fun BlockedUsersModalDialog(
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsFlatSubPageScaffold(
        title = "Blocked Users",
        onBack = onClose,
        modifier = modifier,
        pageTestTag = "blocked_users_page",
        bottomBar = {
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WebPrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Done",
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(WebRedAccent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Block,
                    contentDescription = null,
                    tint = WebRedAccent,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No Blocked Accounts",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                color = WebTextPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "You haven't blocked anyone yet. Blocked accounts won't be able to view your profile, stories, or send you messages.",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                color = WebTextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
        }
    }
}
