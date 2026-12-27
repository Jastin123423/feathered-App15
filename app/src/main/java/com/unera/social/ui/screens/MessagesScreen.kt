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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.rememberLazyListState
import com.unera.social.data.ChatTimestampFormatter
import com.unera.social.data.UserApiService
import com.unera.social.model.ChatAttachment
import com.unera.social.model.ChatMessage
import com.unera.social.model.Conversation
import com.unera.social.model.Product
import com.unera.social.model.User
import kotlinx.coroutines.delay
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
    allUsers: List<User> = emptyList(),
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
    var showNewChatPage by remember { mutableStateOf(false) }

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

    // If New Message page is open, render full-screen NewChatPage (not a floating dialog)
    if (showNewChatPage) {
        val seedUsers = remember(followingUsers, conversations, allUsers, currentUser.id) {
            (followingUsers + conversations.map { it.participant } + allUsers)
                .filter { it.id > 0L && it.id != currentUser.id }
                .distinctBy { it.id }
        }
        NewChatPage(
            initialUsers = seedUsers,
            currentUserId = currentUser.id,
            onSelectUser = { user ->
                showNewChatPage = false
                onStartNewChat?.invoke(user) ?: onOpenConversation("conv_${user.id}")
            },
            onBack = { showNewChatPage = false },
            modifier = modifier
        )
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

    // Pagination: initial 10 chats, then smooth infinite scroll loading 10 more as user scrolls
    val initialChatsPageSize = 10
    val chatsPageStep = 10
    var visibleChatCount by remember(query) { mutableIntStateOf(initialChatsPageSize) }
    val conversationsListState = rememberRestoredLazyListState(key = "MESSAGES_LIST")

    val hasMoreChats = visibleChatCount < filteredConversations.size
    val currentFilteredChatCount by rememberUpdatedState(filteredConversations.size)
    val currentHasMoreChats by rememberUpdatedState(hasMoreChats)

    val loadNextChatBatch: () -> Unit = remember {
        {
            if (currentHasMoreChats) {
                visibleChatCount = (visibleChatCount + chatsPageStep).coerceAtMost(currentFilteredChatCount)
            }
        }
    }

    LaunchedEffect(conversationsListState) {
        snapshotFlow {
            val info = conversationsListState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to info.totalItemsCount
        }.collect { (lastVisible, totalItems) ->
            if (totalItems > 0 && lastVisible >= (totalItems - 3).coerceAtLeast(0)) {
                loadNextChatBatch()
            }
        }
    }

    val chatsBottomPullNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y < -12f) {
                    loadNextChatBatch()
                }
                return Offset.Zero
            }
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
                        onClick = { showNewChatPage = true },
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
                        onClick = { showNewChatPage = true },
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
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(chatsBottomPullNestedScroll)
                    .testTag("conversations_list"),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(paginatedConversations, key = { it.id }) { conv ->
                    ConversationItem(
                        conversation = conv,
                        onClick = { onOpenConversation(conv.id) }
                    )
                }

                if (hasMoreChats) {
                    item(key = "chats_loading_footer") {
                        LaunchedEffect(paginatedConversations.size, filteredConversations.size) {
                            loadNextChatBatch()
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .testTag("chats_infinite_scroll_loader"),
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
                val cleanedRaw = when {
                    ChatMessageUtils.isCallPreviewText(raw) -> ChatMessageUtils.sanitizeCallMessageText(raw)
                    ChatMessageUtils.extractProductId(raw) != null -> ChatMessageUtils.stripProductTag(raw)
                        .ifBlank { "MarketPoint product" }
                    else -> raw
                }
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
                        lastMsg.text.isNotBlank() -> ChatMessageUtils.stripProductTag(lastMsg.text)
                            .ifBlank { "MarketPoint product" }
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
 * Full-screen New Message page opened from the pen icon on the Chat List.
 * Displays 5 users initially and loads 5 more via infinite scroll, with instant local + live user search.
 */
@Composable
fun NewChatPage(
    initialUsers: List<User>,
    currentUserId: Long,
    onSelectUser: (User) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val pageBg = if (AppColors.isLight) AppColors.bgSurface else Color(0xFF0F172A)
    val accentColor = if (AppColors.isLight) AppColors.primaryBlue else Carrot500

    var searchQuery by remember { mutableStateOf("") }
    var directoryUsers by remember { mutableStateOf<List<User>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<User>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingDirectory by remember { mutableStateOf(false) }

    // Fetch broader user directory once on entry so pagination & discovery always have real users
    LaunchedEffect(currentUserId) {
        isLoadingDirectory = true
        try {
            val fetched = UserApiService.searchUsers("", limit = 60)
                .filter { it.id > 0L && it.id != currentUserId }
            directoryUsers = fetched
        } catch (_: Exception) {
            // keep local seed users
        } finally {
            isLoadingDirectory = false
        }
    }

    // Live debounced backend search when user types
    LaunchedEffect(searchQuery, currentUserId) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(220)
        try {
            val remote = UserApiService.searchUsers(q, limit = 40)
                .filter { it.id > 0L && it.id != currentUserId }
            searchResults = remote
        } catch (_: Exception) {
            searchResults = emptyList()
        } finally {
            isSearching = false
        }
    }

    val combinedPool = remember(initialUsers, directoryUsers, currentUserId) {
        (initialUsers + directoryUsers)
            .filter { it.id > 0L && it.id != currentUserId }
            .distinctBy { it.id }
    }

    val filteredUsers = remember(combinedPool, searchResults, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            combinedPool
        } else {
            val localMatches = combinedPool.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.username.contains(q, ignoreCase = true)
            }
            (localMatches + searchResults).distinctBy { it.id }
        }
    }

    // Pagination: show 5 names initially, then load 5 more via infinite scroll
    var visibleCount by remember(searchQuery) { mutableIntStateOf(5) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var userHasScrolled by remember(searchQuery) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val displayedUsers = remember(filteredUsers, visibleCount) {
        filteredUsers.take(visibleCount)
    }
    val hasMoreUsers = visibleCount < filteredUsers.size

    fun triggerLoadNextFive() {
        if (!isLoadingMore && visibleCount < filteredUsers.size) {
            isLoadingMore = true
        }
    }

    LaunchedEffect(isLoadingMore, filteredUsers.size) {
        if (isLoadingMore) {
            delay(220)
            visibleCount = (visibleCount + 5).coerceAtMost(filteredUsers.size)
            isLoadingMore = false
        }
    }

    // Track actual scroll interaction so initial 5 items don't auto-expand before scrolling
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) userHasScrolled = true
        }
    }

    val shouldLoadMoreByScroll by remember(displayedUsers.size, hasMoreUsers, userHasScrolled) {
        derivedStateOf {
            if (!hasMoreUsers || !userHasScrolled) return@derivedStateOf false
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= (displayedUsers.size - 1).coerceAtLeast(0)
        }
    }

    LaunchedEffect(shouldLoadMoreByScroll) {
        if (shouldLoadMoreByScroll) {
            triggerLoadNextFive()
        }
    }

    // Also detect downward scroll gesture at bottom when 5 items fit within tall viewports
    val bottomPullNestedScroll = remember(hasMoreUsers, isLoadingMore) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y < -12f && hasMoreUsers && !isLoadingMore) {
                    userHasScrolled = true
                    triggerLoadNextFive()
                }
                return Offset.Zero
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(pageBg)
            .testTag("new_chat_page")
    ) {
        // 1. Full-bleed professional Top Bar
        Surface(
            color = if (AppColors.isLight) AppColors.headerBg else Color(0xFF0F172A),
            shadowElevation = if (AppColors.isLight) 2.dp else 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("new_chat_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = if (AppColors.isLight) AppColors.headerText else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "New Message",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily,
                        color = if (AppColors.isLight) AppColors.headerText else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (filteredUsers.isNotEmpty()) {
                            "Choose a person to start chatting"
                        } else {
                            "Find friends and creators"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        color = if (AppColors.isLight) Color.White.copy(alpha = 0.82f) else Color(0xFF94A3B8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 2. Search Bar
        Surface(
            color = pageBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.sp,
                    color = AppColors.textPrimary
                ),
                placeholder = {
                    Text(
                        text = "Search people by name or username…",
                        color = AppColors.textMuted,
                        fontSize = 13.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = AppColors.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accentColor
                        )
                    } else if (searchQuery.isNotBlank()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.testTag("new_chat_clear_search_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = AppColors.bgInput,
                    unfocusedContainerColor = AppColors.bgInput,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = AppColors.border,
                    focusedTextColor = AppColors.textPrimary,
                    unfocusedTextColor = AppColors.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("new_chat_search_input")
            )
        }

        // Section Label
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (searchQuery.isBlank()) "SUGGESTED PEOPLE" else "SEARCH RESULTS",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = InterFontFamily,
                letterSpacing = 0.6.sp,
                color = AppColors.textSecondary
            )
            if (filteredUsers.isNotEmpty()) {
                Text(
                    text = "Showing ${displayedUsers.size} of ${filteredUsers.size}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = InterFontFamily,
                    color = AppColors.textMuted
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = AppColors.border,
            modifier = Modifier.padding(top = 4.dp)
        )

        // 3. Paginated 5-by-5 User List with Infinite Scroll
        if (displayedUsers.isEmpty() && (isSearching || isLoadingDirectory)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = accentColor,
                    strokeWidth = 2.5.dp
                )
            }
        } else if (displayedUsers.isEmpty()) {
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
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(AppColors.bgChip),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonSearch,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) "No people found for \"$searchQuery\"" else "No users available yet",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Try searching with a different name or username.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(bottomPullNestedScroll)
                    .testTag("new_chat_users_list"),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(displayedUsers, key = { "new_chat_user_${it.id}" }) { user ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 72.dp)
                            .clickable { onSelectUser(user) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("new_chat_user_${user.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(48.dp)) {
                            FeatheredAvatar(
                                name = user.name,
                                username = user.username,
                                imageUrl = user.profileImageUrl,
                                size = 48.dp,
                                borderColor = if (user.isOnline) Color(0xFF10B981) else AppColors.avatarBorder,
                                borderWidth = if (user.isOnline) 1.5.dp else 1.dp,
                                fontSize = 16.sp
                            )
                            if (user.isOnline) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(13.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF10B981))
                                        .border(2.dp, pageBg, CircleShape)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = user.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.5.sp,
                                    fontFamily = InterFontFamily,
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (user.isVerified) {
                                    VerifiedBadge(size = 15.dp)
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = user.username,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Normal,
                                    fontFamily = InterFontFamily,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (user.isOnline) {
                                    Text(
                                        text = "• Active now",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = InterFontFamily,
                                        color = Color(0xFF10B981),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Message ${user.name}",
                                tint = accentColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = AppColors.border.copy(alpha = 0.6f),
                        modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                    )
                }

                if (hasMoreUsers || isLoadingMore) {
                    item(key = "new_chat_load_more_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoadingMore) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = accentColor,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                TextButton(
                                    onClick = {
                                        userHasScrolled = true
                                        triggerLoadNextFive()
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("new_chat_load_more_btn")
                                ) {
                                    Text(
                                        text = "Show more people",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = InterFontFamily,
                                        color = accentColor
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
