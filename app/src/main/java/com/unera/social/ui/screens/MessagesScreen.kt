package com.unera.social.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.rememberLazyListState
import com.unera.social.data.ChatTimestampFormatter
import com.unera.social.model.ChatAttachment
import com.unera.social.model.ChatMessage
import com.unera.social.model.Conversation
import com.unera.social.model.Product
import com.unera.social.model.User
import com.unera.social.ui.components.ChatMessageUtils
import com.unera.social.ui.components.ChatWindow
import com.unera.social.ui.components.FeatheredAvatar
import com.unera.social.ui.components.VerifiedBadge
import com.unera.social.ui.components.rememberRestoredLazyListState
import com.unera.social.ui.navigation.CoordinatedDestinationReveal
import com.unera.social.ui.navigation.DestinationType
import com.unera.social.ui.theme.*

/**
 * MessagesScreen - Android counterpart of ChatsList.tsx + Chat.tsx
 *
 * Implements:
 * - Real API synchronization via MessagesApiService and MessagesCache
 * - Active Now horizontal tray featuring followed online contacts (GET /api/messages/following)
 * - Compose / New Message modal with follower search to start instant chats
 * - Rich conversation items with avatar, online badge, delivery preview, and unread counts
 * - Full ChatWindow integration with real sending, file uploads, voice notes, and calls
 */
@Composable
fun MessagesScreen(
    conversations: List<Conversation>,
    followingUsers: List<User> = emptyList(),
    activeConversationId: String?,
    currentUser: User,
    isConversationsLoading: Boolean = false,
    recipientOnline: Boolean = false,
    recipientLastSeen: String? = null,
    chatDrafts: Map<String, String> = emptyMap(),
    chatProductDrafts: Map<String, Product> = emptyMap(),
    onUpdateDraft: ((String, String) -> Unit)? = null,
    onClearDraft: ((String) -> Unit)? = null,
    onClearProductDraft: ((String) -> Unit)? = null,
    onOpenConversation: (String) -> Unit,
    onCloseConversation: () -> Unit,
    onSendMessage: (String, String, Long?, List<ChatAttachment>) -> Unit,
    onSendFile: ((String, Uri, String) -> Unit)? = null,
    onSendVoiceNote: ((String, ByteArray, Int) -> Unit)? = null,
    onEditMessage: ((String, String, String) -> Unit)? = null,
    onDeleteMessage: ((String, String, Boolean) -> Unit)? = null,
    onStartCall: ((User, String) -> Unit)? = null,
    onStartNewChat: ((User) -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onViewProduct: ((Long) -> Unit)? = null,
    onDownloadAttachment: ((ChatAttachment) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showNewChatDialog by remember { mutableStateOf(false) }

    // If an active conversation is open, render ChatWindow
    if (activeConversationId != null) {
        val activeConv = ChatMessageUtils.findConversationByIdOrParticipant(
            conversations,
            activeConversationId
        ) ?: Conversation(
            id = activeConversationId,
            participant = User(id = 0L, name = "Chat", username = "@chat", profileImageUrl = ""),
            lastMessage = "",
            lastTimestamp = "Just now"
        )

        val revealKey = if (activeConv.participant.id > 0L) "peer_${activeConv.participant.id}" else activeConversationId
        CoordinatedDestinationReveal(
            destinationType = DestinationType.MESSAGES,
            key = revealKey
        ) {
            ChatWindow(
                conversation = activeConv,
                currentUser = currentUser,
                isRecipientOnline = recipientOnline || activeConv.participant.isOnline,
                recipientLastSeen = recipientLastSeen,
                draftText = chatDrafts[activeConv.id] ?: chatDrafts[activeConversationId].orEmpty(),
                draftProduct = chatProductDrafts[activeConv.id] ?: chatProductDrafts[activeConversationId],
                onDraftChange = { onUpdateDraft?.invoke(activeConv.id, it) },
                onClearDraft = {
                    onClearDraft?.invoke(activeConv.id)
                    if (activeConv.id != activeConversationId) {
                        onClearDraft?.invoke(activeConversationId)
                    }
                },
                onClearProductDraft = {
                    onClearProductDraft?.invoke(activeConv.id)
                    if (activeConv.id != activeConversationId) {
                        onClearProductDraft?.invoke(activeConversationId)
                    }
                },
                onBack = onCloseConversation,
                onSendMessage = { text, replyToId ->
                    onSendMessage(activeConv.id, text, replyToId, emptyList())
                },
                onSendAttachment = { att, text ->
                    onSendMessage(activeConv.id, text, null, listOf(att))
                },
                onSendFile = { uri, text ->
                    onSendFile?.invoke(activeConv.id, uri, text)
                },
                onSendVoiceNote = { bytes, durationSec ->
                    onSendVoiceNote?.invoke(activeConv.id, bytes, durationSec)
                },
                onEditMessage = { msgId, text ->
                    onEditMessage?.invoke(activeConv.id, msgId, text)
                },
                onDeleteMessage = { msgId, deleteForEveryone ->
                    onDeleteMessage?.invoke(activeConv.id, msgId, deleteForEveryone)
                },
                onStartCall = { user, mode ->
                    onStartCall?.invoke(user, mode)
                },
                onViewProduct = onViewProduct,
                onDownloadAttachment = onDownloadAttachment,
                modifier = modifier
            )
        }
        return
    }

    // ==========================================
    // CONVERSATIONS LIST VIEW (ChatsList.tsx)
    // ==========================================
    var query by remember { mutableStateOf("") }
    val distinctConversations = remember(conversations) {
        conversations.distinctBy {
            if (it.participant.id > 0L) it.participant.id else it.participant.name.trim().lowercase()
        }
    }
    val filteredConversations = remember(distinctConversations, query) {
        if (query.isBlank()) {
            distinctConversations
        } else {
            distinctConversations.filter {
                it.participant.name.contains(query, ignoreCase = true) ||
                it.participant.username.contains(query, ignoreCase = true) ||
                it.lastMessage.contains(query, ignoreCase = true)
            }
        }
    }

    // Followed users available for Active Now (limit to at most 8 users)
    val activeNowUsers = remember(followingUsers) {
        followingUsers.filter { it.id != currentUser.id }.take(8)
    }

    // Pagination: initial 10 chats, then infinite scroll loading the next 10
    var visibleChatCount by remember { mutableIntStateOf(10) }
    val conversationsListState = rememberRestoredLazyListState(key = "MESSAGES_LIST")

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = filteredConversations.size
            val lastVisible = conversationsListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= visibleChatCount - 1 && visibleChatCount < total
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            visibleChatCount = (visibleChatCount + 10).coerceAtMost(filteredConversations.size)
        }
    }

    val paginatedConversations = remember(filteredConversations, visibleChatCount) {
        filteredConversations.take(visibleChatCount)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (AppColors.isLight) AppColors.bgSurface else Color(0xFF0F172A))
            .testTag("messages_screen")
    ) {
        // 1. Top Header: Title + Action Buttons
        Surface(
            color = if (AppColors.isLight) AppColors.headerBg else Color(0xFF0F172A),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Chats",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily,
                        color = if (AppColors.isLight) AppColors.headerText else Color.White
                    )
                    if (isConversationsLoading) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = if (AppColors.isLight) Color.White else Carrot500,
                            strokeWidth = 2.dp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onRefresh != null) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) AppColors.headerIconBg else Color(0xFF1E293B))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh",
                                tint = if (AppColors.isLight) Color.White else Color(0xFF94A3B8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Compose / New Chat button
                    IconButton(
                        onClick = { showNewChatDialog = true },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (AppColors.isLight) Color.White else Carrot500)
                            .testTag("new_chat_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "New Message",
                            tint = if (AppColors.isLight) AppColors.primaryBlue else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (AppColors.isLight) {
            Spacer(modifier = Modifier.height(10.dp))
        }

        // 2. Search Conversations Bar
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            textStyle = LocalTextStyle.current.copy(
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal,
                color = AppColors.textPrimary
            ),
            placeholder = { Text("Search messages and friends…", color = AppColors.textMuted, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = AppColors.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = {
                if (query.isNotBlank()) {
                    IconButton(onClick = { query = "" }) {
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
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppColors.bgInput,
                unfocusedContainerColor = AppColors.bgInput,
                focusedBorderColor = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                unfocusedBorderColor = AppColors.border,
                focusedTextColor = AppColors.textPrimary,
                unfocusedTextColor = AppColors.textPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("messages_search_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 3. Active Now Horizontal Tray (GET /api/messages/following)
        if (activeNowUsers.isNotEmpty()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "ACTIVE NOW",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = InterFontFamily,
                    color = AppColors.textSecondary,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(activeNowUsers, key = { "active_${it.id}" }) { user ->
                        ActiveNowItem(
                            user = user,
                            onClick = {
                                onStartNewChat?.invoke(user) ?: onOpenConversation("conv_${user.id}")
                            }
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    thickness = 0.5.dp,
                    color = AppColors.border
                )
            }
        }

        // 4. Conversations List
        if (filteredConversations.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(AppColors.bgChip),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Chat,
                            contentDescription = null,
                            tint = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (query.isNotBlank()) "No messages matching \"$query\"" else "No messages yet",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Connect and start chatting with friends and creators.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { showNewChatDialog = true },
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start a Chat", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                    }
                }
            }
        } else {
            LazyColumn(
                state = conversationsListState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("conversations_list")
            ) {
                items(paginatedConversations, key = { it.id }) { conv ->
                    ConversationItem(
                        conversation = conv,
                        onClick = { onOpenConversation(conv.id) }
                    )
                }

                if (visibleChatCount < filteredConversations.size) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
        }
    }

    // ==========================================
    // 5. NEW CHAT / USER PICKER MODAL
    // ==========================================
    if (showNewChatDialog) {
        NewChatPickerModal(
            followingUsers = followingUsers,
            onSelectUser = { user ->
                showNewChatDialog = false
                onStartNewChat?.invoke(user) ?: onOpenConversation("conv_${user.id}")
            },
            onDismiss = { showNewChatDialog = false }
        )
    }
}

/**
 * Active Now Avatar Circle in the top tray
 */
@Composable
fun ActiveNowItem(
    user: User,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .width(58.dp)
            .testTag("active_now_user_${user.id}")
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            FeatheredAvatar(
                name = user.name,
                username = user.username,
                imageUrl = user.profileImageUrl,
                size = 50.dp,
                borderColor = if (user.isOnline) Color(0xFF10B981) else AppColors.avatarBorder,
                borderWidth = 2.dp
            )
            if (user.isOnline) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981))
                        .border(2.dp, if (AppColors.isLight) AppColors.bgSurface else Color(0xFF0F172A), CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = user.name.split(" ").firstOrNull() ?: user.name,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = InterFontFamily,
            color = AppColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Single Conversation Item Row
 */
@Composable
fun ConversationItem(
    conversation: Conversation,
    onClick: () -> Unit
) {
    val accentColor = if (AppColors.isLight) AppColors.primaryBlue else Carrot500
    val rowSurfaceBg = if (AppColors.isLight) AppColors.bgSurface else Color(0xFF0F172A)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("conversation_item_${conversation.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(54.dp)) {
            FeatheredAvatar(
                name = conversation.participant.name,
                username = conversation.participant.username,
                imageUrl = conversation.participant.profileImageUrl,
                size = 54.dp,
                borderColor = AppColors.avatarBorder,
                borderWidth = 1.dp
            )
            if (conversation.participant.isOnline) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981))
                        .border(2.dp, rowSurfaceBg, CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = conversation.participant.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (conversation.participant.isVerified) {
                        VerifiedBadge(size = 16.dp)
                    }
                }
                Text(
                    text = ChatTimestampFormatter.format(conversation.lastTimestamp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    fontFamily = InterFontFamily,
                    color = if (conversation.unreadCount > 0) accentColor else AppColors.textSecondary
                )
            }

            val latestMessageText = remember(conversation.lastMessage, conversation.messages) {
                val raw = conversation.lastMessage.trim()
                val cleanedRaw = if (ChatMessageUtils.isCallPreviewText(raw)) {
                    ChatMessageUtils.sanitizeCallMessageText(raw)
                } else raw
                val lastRawMsg = conversation.messages.lastOrNull()
                val isHiddenCallerMissedPreview = lastRawMsg != null &&
                    !ChatMessageUtils.shouldDisplayChatMessage(lastRawMsg) &&
                    ChatMessageUtils.isMissedCallPreviewText(cleanedRaw)
                val sanitized = if (
                    cleanedRaw.equals("Started a conversation", ignoreCase = true) ||
                    cleanedRaw.equals("Started conversation", ignoreCase = true) ||
                    isHiddenCallerMissedPreview
                ) "" else cleanedRaw

                sanitized.ifBlank {
                    val lastMsg = conversation.messages.lastOrNull {
                        ChatMessageUtils.shouldDisplayChatMessage(it)
                    }
                    when {
                        lastMsg == null -> ""
                        lastMsg.isCallMessage -> ChatMessageUtils.sanitizeCallMessageText(lastMsg.text)
                            .ifBlank { if (lastMsg.isMissedCall) "Missed ${lastMsg.callType} call" else "${lastMsg.callType.replaceFirstChar { it.uppercase() }} call" }
                        lastMsg.text.isNotBlank() -> lastMsg.text.trim()
                        lastMsg.attachments.isNotEmpty() -> {
                            val att = lastMsg.attachments.first()
                            when {
                                att.fileType.contains("audio", ignoreCase = true) || att.mimeType.startsWith("audio/") -> "🎤 Voice message"
                                att.fileType.contains("image", ignoreCase = true) || att.mimeType.startsWith("image/") -> "📷 Photo"
                                att.fileType.contains("video", ignoreCase = true) || att.mimeType.startsWith("video/") -> "🎥 Video"
                                else -> "📎 ${att.filename}"
                            }
                        }
                        else -> ""
                    }
                }
            }

            if (latestMessageText.isNotBlank() || conversation.unreadCount > 0) {
                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (latestMessageText.isNotBlank()) {
                        val isCallPreview = ChatMessageUtils.isCallPreviewText(latestMessageText)
                        val isMissedPreview = ChatMessageUtils.isMissedCallPreviewText(latestMessageText)
                        val isVideoPreview = latestMessageText.contains("video", ignoreCase = true)
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isCallPreview) {
                                Icon(
                                    imageVector = when {
                                        isMissedPreview && isVideoPreview -> Icons.Default.VideocamOff
                                        isMissedPreview -> Icons.Default.PhoneMissed
                                        isVideoPreview -> Icons.Default.Videocam
                                        else -> Icons.Default.Call
                                    },
                                    contentDescription = null,
                                    tint = if (isMissedPreview) Color(0xFFEF4444) else AppColors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = latestMessageText,
                                fontSize = 14.sp,
                                color = when {
                                    isMissedPreview -> Color(0xFFEF4444)
                                    conversation.unreadCount > 0 -> AppColors.textPrimary
                                    else -> AppColors.textSecondary
                                },
                                fontWeight = if (conversation.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                                fontFamily = InterFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    if (conversation.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Badge(
                            containerColor = accentColor,
                            contentColor = Color.White
                        ) {
                            Text(
                                text = conversation.unreadCount.toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * New Chat Picker Modal
 */
@Composable
fun NewChatPickerModal(
    followingUsers: List<User>,
    onSelectUser: (User) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredUsers = remember(followingUsers, searchQuery) {
        if (searchQuery.isBlank()) followingUsers else {
            followingUsers.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                it.username.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B),
            border = BorderStroke(1.dp, AppColors.borderStrong),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "New Message",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = AppColors.textSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textPrimary
                    ),
                    placeholder = { Text("Search friends…", color = AppColors.textMuted, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = AppColors.textMuted, modifier = Modifier.size(18.dp))
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.bgInput,
                        unfocusedContainerColor = AppColors.bgInput,
                        focusedBorderColor = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                        unfocusedBorderColor = AppColors.borderStrong,
                        focusedTextColor = AppColors.textPrimary,
                        unfocusedTextColor = AppColors.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (filteredUsers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No friends found",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = InterFontFamily,
                            color = AppColors.textSecondary
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredUsers, key = { "picker_${it.id}" }) { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectUser(user) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(42.dp)) {
                                    FeatheredAvatar(
                                        name = user.name,
                                        username = user.username,
                                        imageUrl = user.profileImageUrl,
                                        size = 40.dp,
                                        fontSize = 15.sp
                                    )
                                    if (user.isOnline) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF10B981))
                                                .border(1.5.dp, if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B), CircleShape)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = user.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        fontFamily = InterFontFamily,
                                        color = AppColors.textPrimary
                                    )
                                    Text(
                                        text = user.username,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Normal,
                                        fontFamily = InterFontFamily,
                                        color = AppColors.textSecondary
                                    )
                                }

                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Message",
                                    tint = if (AppColors.isLight) AppColors.primaryBlue else Carrot500,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
