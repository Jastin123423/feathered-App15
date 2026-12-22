package com.unera.social.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.data.EventsApiService
import com.unera.social.data.GroupsApiService
import com.unera.social.data.MarketplaceApiService
import com.unera.social.data.PostsApiService
import com.unera.social.data.SongsApiService
import com.unera.social.data.StoriesApiService
import com.unera.social.data.UserSessionManager
import com.unera.social.model.Post
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Root-provided callbacks invoked AFTER PostMenu has already verified a backend PATCH or DELETE,
 * allowing every screen (Feed, Profile, Video, Search, Hashtag, Events, Saved) to sync state
 * cleanly without triggering duplicate network calls.
 */
val LocalOnPostUpdated = compositionLocalOf<((Post) -> Unit)?> { null }
val LocalOnPostDeletedLocally = compositionLocalOf<((Post) -> Unit)?> { null }

/**
 * PostMenu - Exact 1:1 counterpart of web PostMenu.tsx
 *
 * Implements:
 * - Ellipsis horizontal trigger button (fa-ellipsis-h / MoreHoriz)
 * - Contextual menu with align option
 * - Contextual labels (Product, Song, Story, Event, Post)
 * - Typed Edit Modal (Posts/Videos, Events, Products) wired to real PATCH APIs
 * - Full-Page Delete Screen (#delete-post-fullpage-panel) wired to real DELETE APIs with error handling
 * - Copy Link with inline 'Link Copied!' green check feedback
 * - Report Post & Share Post integrations
 */
@Composable
fun PostMenu(
    item: Post,
    currentUser: User? = null,
    onShare: ((Post) -> Unit)? = null,
    onDeleteSuccess: ((Long) -> Unit)? = null,
    onDeleteConfirmed: ((Long) -> Unit)? = null,
    onEditSuccess: ((Post) -> Unit)? = null,
    onPostUpdated: ((Post) -> Unit)? = null,
    onHidePost: ((Long) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null,
    onPushMore: ((Post) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val localOnPostUpdated = LocalOnPostUpdated.current
    val localOnPostDeletedLocally = LocalOnPostDeletedLocally.current

    var open by remember { mutableStateOf(false) }
    var isEditModalOpen by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var copiedLink by remember { mutableStateOf(false) }

    val itemId = item.id
    val currentUserId: Long? = remember(currentUser?.id) {
        currentUser?.id?.takeIf { it > 0L }
            ?: UserSessionManager.getUserId(context).takeIf { it > 0L }
    }
    val itemOwnerId = remember(item) {
        item.event?.organizer?.id?.takeIf { it > 0L }
            ?: item.product?.seller?.id?.takeIf { it > 0L }
            ?: item.song?.uploaderId?.takeIf { it > 0L }
            ?: item.story?.author?.id?.takeIf { it > 0L }
            ?: item.userId.takeIf { it > 0L }
            ?: item.author.id
    }

    val isOwner = currentUserId != null && currentUserId > 0L && currentUserId == itemOwnerId

    val isEvent = item.postType == "event" || item.event != null
    val isSong = item.postType == "music" || item.song != null
    val isProduct = item.postType == "product" || item.product != null
    val isStory = item.postType == "story" || item.story != null
    val isGroupPost = item.postType == "group_post"

    val canEdit = isOwner && !isSong && !isStory

    val itemTypeName = when {
        isProduct -> "Product"
        isSong -> "Song"
        isStory -> "Story"
        isEvent -> "Event"
        isGroupPost -> "Group Post"
        else -> "Post"
    }

    val itemTypeCategory = when {
        isProduct -> "MarketPoint Item"
        isEvent -> "Event"
        isSong -> "Song / Audio"
        isStory -> "Story"
        isGroupPost -> "Group Post"
        else -> "Feed Post"
    }

    val itemTitle = item.product?.title ?: item.event?.title ?: item.song?.title ?: item.sponsoredHeadline

    fun executeRealDelete() {
        val uid = currentUserId ?: 0L
        if (uid <= 0L) {
            deleteError = "Please sign in to delete this ${itemTypeName.lowercase()}."
            return
        }
        deleteError = null
        isDeleting = true
        val token = UserSessionManager.getAuthToken(context)
        coroutineScope.launch {
            val result = when {
                isProduct -> {
                    val pid = item.product?.id ?: item.id
                    MarketplaceApiService.deleteProductWithResult(pid, uid, token)
                }
                isEvent -> {
                    val eid = item.event?.id ?: item.id
                    EventsApiService.deleteEvent(eid, uid, token)
                }
                isSong -> {
                    val sid = item.song?.id ?: item.id.toString()
                    SongsApiService.deleteSongWithResult(sid, uid, token)
                }
                isStory -> {
                    val storyId = item.story?.id ?: item.id
                    StoriesApiService.deleteStoryWithResult(storyId, uid, token)
                }
                isGroupPost -> {
                    GroupsApiService.deleteGroupPostWithResult(item.id, uid, token)
                }
                else -> {
                    PostsApiService.deletePost(item.id, uid, token)
                }
            }
            isDeleting = false
            if (result.success) {
                showDeleteConfirm = false
                deleteError = null
                when {
                    localOnPostDeletedLocally != null -> localOnPostDeletedLocally.invoke(item)
                    onDeleteConfirmed != null -> onDeleteConfirmed.invoke(itemId)
                    else -> onDeleteSuccess?.invoke(itemId)
                }
                Toast.makeText(context, "$itemTypeName deleted successfully", Toast.LENGTH_SHORT).show()
            } else {
                val msg = result.error ?: "Failed to delete $itemTypeName"
                deleteError = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(modifier = modifier) {
        // Three dot button (horizontal ellipsis matching web fa-ellipsis-h)
        IconButton(
            onClick = { open = !open },
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .testTag("post_menu_trigger_$itemId")
        ) {
            Icon(
                imageVector = Icons.Default.MoreHoriz,
                contentDescription = "Post actions",
                tint = AppColors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        // Web dropdown popup
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier
                .width(200.dp)
                .background(AppColors.bgCard)
                .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
        ) {
            // Edit (Post Owner Only, not allowed for Songs/Stories)
            if (canEdit) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = AppColors.primaryBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Edit $itemTypeName",
                                color = AppColors.textPrimary,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    },
                    onClick = {
                        open = false
                        isEditModalOpen = true
                    },
                    modifier = Modifier.testTag("menu_edit_post_$itemId")
                )
            }

            // Boost Post / Create Ad (Push More)
            if (isOwner && !isStory && !isSong && onPushMore != null) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Campaign,
                                contentDescription = null,
                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Boost Post (Ad)",
                                color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onPushMore(item)
                    },
                    modifier = Modifier.testTag("menu_boost_post_$itemId")
                )
            }

            // Delete (Post Owner Only)
            if (isOwner) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = null,
                                tint = Color(0xFFFB7185), // rose-400
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Delete $itemTypeName",
                                color = Color(0xFFFB7185), // rose-400
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    },
                    onClick = {
                        open = false
                        deleteError = null
                        showDeleteConfirm = true
                    },
                    modifier = Modifier.testTag("menu_delete_$itemId")
                )
            }

            // Divider if owner
            if (isOwner) {
                HorizontalDivider(
                    color = AppColors.border,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            // Share (Available to everyone)
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Share",
                            color = AppColors.textPrimary,
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium
                        )
                    }
                },
                onClick = {
                    open = false
                    onShare?.invoke(item)
                },
                modifier = Modifier.testTag("menu_share_$itemId")
            )

            // Copy Link (Canonical shareable URL: https://featheredsocial.site/post/{id})
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (copiedLink) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color(0xFF34D399), // emerald-400
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Link Copied!",
                                color = Color(0xFF34D399),
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Copy Link",
                                color = AppColors.textPrimary,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                },
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Post Link", "https://featheredsocial.site/post/$itemId")
                    clipboard.setPrimaryClip(clip)
                    copiedLink = true
                    Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                    coroutineScope.launch {
                        delay(1200)
                        copiedLink = false
                        open = false
                    }
                },
                modifier = Modifier.testTag("menu_copy_link_$itemId")
            )

            // Report Post (Non-Owner Only)
            if (!isOwner) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24), // amber-400
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Report Post",
                                color = Color(0xFFFBBF24),
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onReportPost?.invoke(itemId, "Inappropriate content")
                        Toast.makeText(context, "Thank you. This report has been submitted to moderators.", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.testTag("menu_report_$itemId")
                )
            }
        }
    }

    // ==========================================
    // Full-Page Delete Screen (#delete-post-fullpage-panel)
    // ==========================================
    if (showDeleteConfirm) {
        Dialog(
            onDismissRequest = {
                if (!isDeleting) {
                    showDeleteConfirm = false
                    deleteError = null
                }
            },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.bgScreen)
                    .testTag("delete-post-fullpage-panel")
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Top Navigation Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(AppColors.headerBg)
                            .border(BorderStroke(1.dp, AppColors.headerDivider))
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Cancel button
                        TextButton(
                            onClick = {
                                if (!isDeleting) {
                                    showDeleteConfirm = false
                                    deleteError = null
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (AppColors.isLight) Color.White else Color(0xFF94A3B8)
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("delete-post-back-btn")
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Cancel",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Cancel",
                                fontSize = 15.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Title
                        Text(
                            text = "Delete $itemTypeName",
                            color = AppColors.headerText,
                            fontSize = 17.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Top Delete button
                        Button(
                            onClick = { executeRealDelete() },
                            enabled = !isDeleting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFE11D48), // rose-600
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("delete-post-header-btn")
                        ) {
                            if (isDeleting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Deleting...",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Delete",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Scrollable Main Content
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))

                        // Large Trash Icon Badge
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xFFF43F5E).copy(alpha = 0.10f))
                                .border(1.dp, Color(0xFFF43F5E).copy(alpha = 0.20f), RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = null,
                                tint = Color(0xFFF43F5E),
                                modifier = Modifier.size(40.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        // Headline
                        Text(
                            text = "Permanently Delete this $itemTypeName?",
                            fontSize = 24.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Description
                        Text(
                            text = "Are you sure you want to permanently delete this ${itemTypeName.lowercase()}? This action is immediate and cannot be undone. All associated comments, reactions, and media will be wiped.",
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textSecondary,
                            lineHeight = 22.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        if (!deleteError.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFFFB7185).copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, Color(0xFFFB7185).copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 560.dp)
                                    .padding(bottom = 16.dp)
                                    .testTag("delete_error_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color(0xFFE11D48),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = deleteError.orEmpty(),
                                        color = AppColors.textPrimary,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily
                                    )
                                }
                            }
                        }

                        // Item Preview Card
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = AppColors.bgCard,
                            border = BorderStroke(1.dp, AppColors.border)
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                // Author Header
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val authorImg = item.author.profileImageUrl.ifBlank {
                                        currentUser?.profileImageUrl ?: "https://ui-avatars.com/api/?name=${item.author.name}&background=1877F2&color=fff"
                                    }
                                    AsyncImage(
                                        model = authorImg,
                                        contentDescription = item.author.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, AppColors.avatarBorder, CircleShape)
                                    )

                                    Column {
                                        Text(
                                            text = item.author.name.ifBlank { currentUser?.name ?: "User" },
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = AppColors.textPrimary
                                        )
                                        Text(
                                            text = itemTypeCategory,
                                            fontSize = 11.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }

                                // Title if present
                                if (!itemTitle.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = itemTitle,
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AppColors.textPrimary
                                    )
                                }

                                // Body Content
                                if (item.content.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = item.content,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        color = AppColors.textBody,
                                        lineHeight = 18.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Media Preview
                                val media = item.mediaUrl ?: item.mediaUrls.firstOrNull()
                                if (!media.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(200.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.Black.copy(alpha = 0.4f))
                                            .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                                    ) {
                                        AsyncImage(
                                            model = media,
                                            contentDescription = "Preview",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        // Bottom Actions: Cancel and Keep & Delete Permanently
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Button(
                                onClick = { if (!isDeleting) showDeleteConfirm = false },
                                enabled = !isDeleting,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.bgChip,
                                    contentColor = AppColors.textBody
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text(
                                    "Cancel and Keep",
                                    fontSize = 15.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            Button(
                                onClick = { executeRealDelete() },
                                enabled = !isDeleting,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFE11D48), // rose-600
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("confirm_delete_post_btn")
                            ) {
                                if (isDeleting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "Deleting...",
                                        fontSize = 14.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "Delete Permanently",
                                        fontSize = 14.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            }
        }
    }

    // ==========================================
    // Edit Post / Event / Product Modal
    // ==========================================
    if (isEditModalOpen) {
        EditPostModal(
            post = item,
            currentUser = currentUser,
            onClose = { isEditModalOpen = false },
            onSaveSuccess = { updatedPost: Post ->
                isEditModalOpen = false
                when {
                    localOnPostUpdated != null -> localOnPostUpdated.invoke(updatedPost)
                    onPostUpdated != null -> onPostUpdated.invoke(updatedPost)
                    else -> onEditSuccess?.invoke(updatedPost)
                }
            }
        )
    }
}

