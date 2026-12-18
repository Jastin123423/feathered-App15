package com.unera.social.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.unera.social.model.Comment
import com.unera.social.model.SongComment
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Native Jetpack Compose implementation of CommentActionModal.tsx
 * Supports Reply, Copy Text (with clipboard & animated feedback),
 * Hide/Unhide toggle, and Delete with inline confirmation.
 */
@Composable
fun CommentActionModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    comment: Any? = null,
    authorName: String = "",
    authorAvatar: String = "",
    commentText: String = "",
    isHidden: Boolean = false,
    canHide: Boolean = true,
    canDelete: Boolean = true,
    onToggleHide: ((Any?) -> Unit)? = null,
    onDelete: ((Any?) -> Unit)? = null,
    onReply: ((Any?) -> Unit)? = null
) {
    if (!isOpen || (comment == null && authorName.isBlank() && commentText.isBlank())) {
        return
    }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var copied by remember(isOpen, comment) { mutableStateOf(false) }
    var isConfirmingDelete by remember(isOpen, comment) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        // Semi-transparent backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* prevent closing when clicking card */ }
                    )
                    .testTag("comment_action_modal"),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = AppColors.bgCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Pull / Drag handle indicator
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AppColors.borderStrong)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Comment preview card
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp)),
                        color = commentBubbleBackgroundColor(),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (authorAvatar.isNotBlank()) {
                                AsyncImage(
                                    model = authorAvatar,
                                    contentDescription = authorName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.4f), CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF1877F2)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = authorName.take(1).uppercase(),
                                        color = Color.White,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = authorName.ifBlank { "User" },
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = AppColors.textPrimary
                                    )

                                    if (isHidden) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = Color(0xFFF59E0B).copy(alpha = 0.18f),
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                Color(0xFFF59E0B).copy(alpha = 0.4f)
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.VisibilityOff,
                                                    contentDescription = null,
                                                    tint = Color(0xFFF59E0B),
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Text(
                                                    text = "Hidden",
                                                    fontSize = 11.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFFF59E0B)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = commentText,
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textBody,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    AnimatedContent(
                        targetState = isConfirmingDelete,
                        transitionSpec = {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                        },
                        label = "DeleteConfirmationAnimation"
                    ) { confirming ->
                        if (confirming) {
                            // Delete Confirmation View
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFF43F5E).copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = "Warning",
                                        tint = Color(0xFFF43F5E),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }

                                Text(
                                    text = "Delete comment?",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 17.sp,
                                    color = AppColors.textPrimary
                                )

                                Text(
                                    text = "Are you sure you want to permanently delete this comment? This action cannot be undone.",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { isConfirmingDelete = false },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("comment_cancel_delete_btn"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.borderStrong),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = AppColors.textBody
                                        )
                                    ) {
                                        Text(
                                            "Cancel",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            onClose()
                                            onDelete?.invoke(comment)
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("comment_confirm_delete_btn"),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFFF43F5E),
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Delete",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        } else {
                            // Primary Action List
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // 1. Reply Action
                                if (onReply != null) {
                                    ActionRow(
                                        icon = Icons.AutoMirrored.Filled.Reply,
                                        iconTint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                        title = "Reply to ${authorName.ifBlank { "comment" }}",
                                        subtitle = "Write a response to this comment",
                                        testTag = "comment_action_reply",
                                        onClick = {
                                            onClose()
                                            onReply.invoke(comment)
                                        }
                                    )
                                }

                                // 2. Copy Text Action
                                ActionRow(
                                    icon = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                    iconTint = if (copied) Color(0xFF10B981) else AppColors.textSecondary,
                                    title = if (copied) "Copied to clipboard!" else "Copy text",
                                    subtitle = if (copied) "Text is ready to paste" else "Copy the comment text",
                                    testTag = "comment_action_copy",
                                    onClick = {
                                        if (commentText.isNotBlank()) {
                                            try {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                val clip = ClipData.newPlainText("Comment", commentText)
                                                clipboard?.setPrimaryClip(clip)
                                                copied = true
                                                coroutineScope.launch {
                                                    delay(2000)
                                                    copied = false
                                                }
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                            }
                                        }
                                    }
                                )

                                // 3. Hide / Unhide Action
                                if (canHide && onToggleHide != null) {
                                    ActionRow(
                                        icon = if (isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        iconTint = Color(0xFFF59E0B),
                                        title = if (isHidden) "Unhide comment" else "Hide comment",
                                        subtitle = if (isHidden) "Make visible to everyone" else "Hide from public discussions",
                                        testTag = "comment_action_hide",
                                        onClick = {
                                            onClose()
                                            onToggleHide.invoke(comment)
                                        }
                                    )
                                }

                                // 4. Delete Action
                                if (canDelete && onDelete != null) {
                                    ActionRow(
                                        icon = Icons.Default.Delete,
                                        iconTint = Color(0xFFF43F5E),
                                        title = "Delete comment",
                                        subtitle = "Permanently remove this comment",
                                        testTag = "comment_action_delete",
                                        titleColor = Color(0xFFF43F5E),
                                        onClick = {
                                            isConfirmingDelete = true
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                // Cancel button
                                Button(
                                    onClick = onClose,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .testTag("comment_action_close"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.bgChip,
                                        contentColor = AppColors.textBody
                                    )
                                ) {
                                    Text(
                                        text = "Cancel",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp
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

/**
 * Convenient overload for SongComment
 */
@Composable
fun CommentActionModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    songComment: SongComment?,
    canHide: Boolean = true,
    canDelete: Boolean = true,
    onToggleHide: ((Long) -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null,
    onReply: ((SongComment) -> Unit)? = null
) {
    if (songComment == null) return

    CommentActionModal(
        isOpen = isOpen,
        onClose = onClose,
        comment = songComment,
        authorName = songComment.userName,
        authorAvatar = songComment.userAvatar,
        commentText = songComment.text,
        isHidden = songComment.isHidden,
        canHide = canHide,
        canDelete = canDelete,
        onToggleHide = { onToggleHide?.invoke(songComment.id) },
        onDelete = { onDelete?.invoke(songComment.id) },
        onReply = { onReply?.invoke(songComment) }
    )
}

/**
 * Convenient overload for Post Comment
 */
@Composable
fun CommentActionModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    comment: Comment?,
    currentUserId: Long,
    isAdmin: Boolean = false,
    onToggleHide: ((Long) -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null,
    onReply: ((Comment) -> Unit)? = null
) {
    if (comment == null) return

    val canDelete = isAdmin || comment.author.id == currentUserId

    CommentActionModal(
        isOpen = isOpen,
        onClose = onClose,
        comment = comment,
        authorName = comment.author.name,
        authorAvatar = comment.author.profileImageUrl,
        commentText = comment.text,
        isHidden = comment.isHidden,
        canHide = onToggleHide != null,
        canDelete = canDelete && onDelete != null,
        onToggleHide = { onToggleHide?.invoke(comment.id) },
        onDelete = { onDelete?.invoke(comment.id) },
        onReply = { onReply?.invoke(comment) }
    )
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    testTag: String,
    titleColor: Color = AppColors.textPrimary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = AppColors.bgCardElevated,
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = titleColor
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    color = AppColors.textSecondary
                )
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = AppColors.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Soft, low-shade background color for comment and reply bubbles across Discussions/Comments views.
 */
@Composable
fun commentBubbleBackgroundColor(isHighlighted: Boolean = false): Color {
    return if (isHighlighted) {
        if (AppColors.isLight) AppColors.bgBlueTint.copy(alpha = 0.65f) else Color(0xFF1A2E4D).copy(alpha = 0.55f)
    } else {
        if (AppColors.isLight) Color(0xFF0F172A).copy(alpha = 0.035f) else Color(0xFF1E293B).copy(alpha = 0.36f)
    }
}

/**
 * In-dialog loader overlay shown briefly when opening Reply or the Comment three-dot options menu.
 */
@Composable
fun CommentActionLoaderOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.16f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("comment_action_loader"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = AppColors.bgCard,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
        ) {
            Box(
                modifier = Modifier.padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    color = AppColors.primaryBlue,
                    strokeWidth = 3.dp
                )
            }
        }
    }
}
