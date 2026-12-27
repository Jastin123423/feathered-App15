package com.unera.social.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.unera.social.data.ChatMediaStorageManager
import com.unera.social.model.ChatAttachment
import com.unera.social.model.ChatMessage
import com.unera.social.model.Conversation
import com.unera.social.model.Product
import com.unera.social.model.User
import com.unera.social.data.audio.VoiceNoteManager
import com.unera.social.data.ChatTimestampFormatter
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * ChatWindow - Exact Jetpack Compose counterpart of web Chat.tsx
 *
 * Implements:
 * - Edge-to-edge status header with back button (#0084FF), avatar, active green indicator,
 *   voice call, video call, and info icons.
 * - Dynamic message list with day pills, grouping corner radii, delivery/seen double ticks,
 *   reply quote cards, MarketPoint product mention cards, call history records,
 *   voice note waveform players, image/video/document previews, and URL cards.
 * - Composer with (+) attachment menu (Photos, Videos, Audio, Docs), quick photo,
 *   stickers, GIF badge, emoji drawer, Aa text input, microphone voice recorder with live timer,
 *   and dynamic Send (paper-plane) / Like (thumbs-up) button.
 * - Long-press Action Sheet (Reply, Edit, Copy, Delete for me, Delete for everyone).
 * - Full-fidelity CallScreen for voice & video calls.
 * - Full-screen Attachment Viewer modal.
 */
@Composable
fun ChatWindow(
    conversation: Conversation,
    currentUser: User,
    isRecipientOnline: Boolean = false,
    recipientLastSeen: String? = null,
    draftText: String = "",
    draftProduct: Product? = null,
    onDraftChange: ((String) -> Unit)? = null,
    onClearDraft: (() -> Unit)? = null,
    onClearProductDraft: (() -> Unit)? = null,
    onBack: () -> Unit,
    onSendMessage: (String, Long?) -> Unit,
    onSendAttachment: ((ChatAttachment, String) -> Unit)? = null,
    onSendFile: ((Uri, String) -> Unit)? = null,
    onSendVoiceNote: ((ByteArray, Int) -> Unit)? = null,
    onEditMessage: ((String, String) -> Unit)? = null,
    onDeleteMessage: ((String, Boolean) -> Unit)? = null,
    onStartCall: ((User, String) -> Unit)? = null,
    onViewProduct: ((Long) -> Unit)? = null,
    onDownloadAttachment: ((ChatAttachment) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val localFilesVersion by ChatMediaStorageManager.localFilesVersion.collectAsState()
    val activeDownloads by ChatMediaStorageManager.activeDownloads.collectAsState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            onSendFile?.invoke(uri, "")
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            onSendFile?.invoke(uri, "")
        }
    }

    val composerKey = if (conversation.participant.id > 0L) "peer_${conversation.participant.id}" else conversation.id
    var inputText by remember(composerKey) { mutableStateOf(draftText) }
    var lastAppliedDraft by remember(composerKey) { mutableStateOf(draftText) }
    LaunchedEffect(composerKey, draftText) {
        if (draftText != lastAppliedDraft) {
            lastAppliedDraft = draftText
            if (draftText.isNotEmpty()) {
                inputText = draftText
            }
        }
    }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editTarget by remember { mutableStateOf<ChatMessage?>(null) }

    var showAttachmentMenu by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }

    val gifLoader = remember(context) {
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }

    var actionModalMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var viewingAttachment by remember { mutableStateOf<ChatAttachment?>(null) }

    // Voice recording states
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableStateOf(0) }
    var recordAmplitude by remember { mutableFloatStateOf(0.15f) }

    // Call Screen states (for local fallback)
    var callOpen by remember { mutableStateOf(false) }
    var callMode by remember { mutableStateOf("voice") } // "voice", "video"
    var callPhase by remember { mutableStateOf("calling") } // "calling", "active", "ended"
    var callSeconds by remember { mutableStateOf(0) }
    var isMicOn by remember { mutableStateOf(true) }
    var isCamOn by remember { mutableStateOf(true) }
    var isSpeakerOn by remember { mutableStateOf(true) }

    // Voice recorder timer and live amplitude metering
    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordSeconds = 0
            var tick = 0
            while (isRecording) {
                delay(100)
                tick++
                if (tick % 10 == 0) {
                    recordSeconds++
                }
                recordAmplitude = VoiceNoteManager.getMaxAmplitudeNormalized().coerceAtLeast(0.12f)
            }
        }
    }

    // Call timer
    LaunchedEffect(callOpen, callPhase) {
        if (callOpen && callPhase == "calling") {
            delay(2500)
            callPhase = "active"
            callSeconds = 0
            while (callOpen && callPhase == "active") {
                delay(1000)
                callSeconds++
            }
        }
    }

    val visibleMessages = remember(conversation.messages) {
        val seenKeys = HashSet<String>()
        conversation.messages
            .filter { ChatMessageUtils.shouldDisplayChatMessage(it) }
            .filter { msg ->
                val dedupeKey = when {
                    msg.rawId > 0L -> "raw_${msg.rawId}"
                    msg.id.isNotBlank() && msg.id != "0" -> "id_${msg.id}"
                    else -> "tmp_${msg.senderId}_${msg.createdAt}_${msg.text}"
                }
                seenKeys.add(dedupeKey)
            }
    }

    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val inputFocusRequester = remember { FocusRequester() }
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    // Auto-scroll to bottom on new message
    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty()) {
            listState.animateScrollToItem(visibleMessages.size - 1)
        }
    }

    // Keep latest messages visible above the raised typing area when the soft keyboard opens
    LaunchedEffect(isImeVisible) {
        if (isImeVisible) {
            showAttachmentMenu = false
            showEmojiPicker = false
            if (visibleMessages.isNotEmpty()) {
                listState.animateScrollToItem(visibleMessages.size - 1)
            }
        }
    }

    val participant = conversation.participant
    val effectiveRecipientOnline = isRecipientOnline || participant.isOnline

    // Live minute ticker so relative message ages ("now" -> "1m" -> "1 hour") and Last Seen stay current
    var currentTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            currentTimeMs = System.currentTimeMillis()
        }
    }

    val latestIncomingTimestamp = remember(visibleMessages) {
        visibleMessages.lastOrNull { !it.isMine }?.let { it.createdAt.ifBlank { it.timestamp } }
    }
    val headerStatusText = remember(effectiveRecipientOnline, recipientLastSeen, latestIncomingTimestamp, currentTimeMs) {
        if (effectiveRecipientOnline) {
            "Active now"
        } else {
            ChatTimestampFormatter.formatLastSeen(recipientLastSeen, currentTimeMs)
                ?: ChatTimestampFormatter.formatLastSeen(latestIncomingTimestamp, currentTimeMs)
                ?: "Offline"
        }
    }

    val headerActionTint = if (AppColors.isLight) Color.White else Color(0xFF0084FF)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (AppColors.isLight) AppColors.bgScreen else Color.Black)
            .consumeWindowInsets(WindowInsets.navigationBars)
            .imePadding()
            .testTag("chat_window_root")
    ) {
        // ==========================================
        // 1. TOP HEADER
        // ==========================================
        Surface(
            color = if (AppColors.isLight) AppColors.headerBg else Color.Black,
            border = BorderStroke(0.5.dp, if (AppColors.isLight) AppColors.headerDivider else Color(0xFF1A1A1A)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left: Back button + Avatar + Name & Online Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("chat_header_back_btn")
                    ) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back",
                            tint = headerActionTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    Box(modifier = Modifier.size(40.dp)) {
                        FeatheredAvatar(
                            name = participant.name,
                            username = participant.username,
                            imageUrl = participant.profileImageUrl,
                            size = 38.dp,
                            borderColor = if (AppColors.isLight) Color.White.copy(alpha = 0.5f) else Color(0xFF242526),
                            borderWidth = 1.dp,
                            fontSize = 14.sp
                        )
                        if (effectiveRecipientOnline) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF31A24C))
                                    .border(2.dp, if (AppColors.isLight) AppColors.headerBg else Color.Black, CircleShape)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = participant.name,
                                fontSize = 17.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (participant.isVerified) {
                                VerifiedBadge(size = 16.dp)
                            }
                        }
                        Text(
                            text = headerStatusText,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = if (effectiveRecipientOnline) FontWeight.Medium else FontWeight.Normal,
                            color = if (effectiveRecipientOnline) {
                                if (AppColors.isLight) Color(0xFFA7F3D0) else Color(0xFF31A24C)
                            } else {
                                if (AppColors.isLight) Color(0xFFE7F3FF) else Color(0xFF8E8E93)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Action Icons: Phone, Video, Info
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (onStartCall != null) {
                                onStartCall(participant, "voice")
                            } else {
                                callMode = "voice"
                                callPhase = "calling"
                                callOpen = true
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Phone,
                            contentDescription = "Voice Call",
                            tint = headerActionTint,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            if (onStartCall != null) {
                                onStartCall(participant, "video")
                            } else {
                                callMode = "video"
                                callPhase = "calling"
                                callOpen = true
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = "Video Call",
                            tint = headerActionTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            Toast.makeText(context, "${participant.name}'s Profile & Chat Details", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Chat Info",
                            tint = headerActionTint,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        // ==========================================
        // 2. REPLY / EDIT BANNER
        // ==========================================
        AnimatedVisibility(visible = replyTo != null || editTarget != null) {
            Surface(
                color = if (AppColors.isLight) AppColors.bgSurface else Color(0xFF121212),
                border = BorderStroke(0.5.dp, AppColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (editTarget != null) "EDITING MESSAGE" else "REPLYING TO",
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.primaryBlue
                        )
                        Text(
                            text = editTarget?.text ?: replyTo?.text ?: "Attachment",
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            replyTo = null
                            editTarget = null
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // ==========================================
        // 3. VOICE RECORDING BANNER
        // ==========================================
        AnimatedVisibility(visible = isRecording) {
            Surface(
                color = if (AppColors.isLight) AppColors.bgSurface else Color(0xFF121212),
                border = BorderStroke(0.5.dp, AppColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF4D4D))
                        )
                        Text(
                            text = "${recordSeconds}s",
                            color = AppColors.textPrimary,
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Animated live speech waveform bars
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(24.dp)
                        ) {
                            repeat(14) { i ->
                                val waveMod = (sin((i * 0.9).toDouble()) * 0.5 + 0.5).toFloat()
                                val barHeight = (6 + (recordAmplitude * 20f * waveMod)).roundToInt().coerceIn(4, 22)
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(barHeight.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(AppColors.primaryBlue)
                                )
                            }
                        }
                    }

                    TextButton(
                        onClick = {
                            VoiceNoteManager.cancelRecording()
                            isRecording = false
                            recordSeconds = 0
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                    ) {
                        Text(
                            "Cancel",
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // ==========================================
        // 4. MESSAGES LIST
        // ==========================================
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            itemsIndexed(
                visibleMessages,
                key = { index, msg ->
                    when {
                        msg.rawId > 0L -> "raw_${msg.rawId}"
                        msg.id.isNotBlank() && msg.id != "0" -> msg.id
                        else -> "idx_${index}_${msg.senderId}_${msg.createdAt}"
                    }
                }
            ) { index, msg ->
                val prevMsg = visibleMessages.getOrNull(index - 1)
                val nextMsg = visibleMessages.getOrNull(index + 1)
                val sameAsPrev = prevMsg?.senderId == msg.senderId
                val sameAsNext = nextMsg?.senderId == msg.senderId

                val isMine = msg.isMine
                val bottomSpacing = if (sameAsNext) 3.dp else 10.dp

                // Adaptive corner radiuses
                val bubbleShape = if (isMine) {
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = if (sameAsPrev) 6.dp else 18.dp,
                        bottomStart = 18.dp,
                        bottomEnd = if (sameAsNext) 6.dp else 18.dp
                    )
                } else {
                    RoundedCornerShape(
                        topStart = if (sameAsPrev) 6.dp else 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (sameAsNext) 6.dp else 18.dp,
                        bottomEnd = 18.dp
                    )
                }

                // Check for product mention tag e.g. "[product:2]"
                val productId = remember(msg.text) {
                    ChatMessageUtils.extractProductId(msg.text)
                }
                val cleanMessageText = remember(msg.text) {
                    ChatMessageUtils.stripProductTag(msg.text)
                }

                val visualAttachments = remember(msg.attachments) {
                    msg.attachments.filter { att ->
                        val t = resolveAttachmentType(att)
                        t == "image" || t == "gif" || t == "video"
                    }
                }
                val nonVisualAttachments = remember(msg.attachments) {
                    msg.attachments.filter { att ->
                        val t = resolveAttachmentType(att)
                        t != "image" && t != "gif" && t != "video"
                    }
                }
                val hasBubbleBody = !msg.replyToText.isNullOrBlank() ||
                    productId != null ||
                    msg.isCallMessage ||
                    cleanMessageText.isNotBlank() ||
                    nonVisualAttachments.isNotEmpty()
                val standaloneReactions = remember(msg.attachments, productId, msg.isCallMessage, msg.replyToText, cleanMessageText) {
                    if (msg.attachments.isEmpty() &&
                        productId == null &&
                        !msg.isCallMessage &&
                        msg.replyToText.isNullOrBlank()
                    ) {
                        ChatMessageUtils.extractStandaloneReactions(cleanMessageText)
                    } else emptyList()
                }
                val isStandaloneOtherEmoji = remember(standaloneReactions, msg.attachments, productId, msg.isCallMessage, msg.replyToText, cleanMessageText) {
                    standaloneReactions.isEmpty() &&
                        msg.attachments.isEmpty() &&
                        productId == null &&
                        !msg.isCallMessage &&
                        msg.replyToText.isNullOrBlank() &&
                        ChatMessageUtils.isStandaloneStandardEmojiText(cleanMessageText)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = bottomSpacing),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                ) {
                    Column(
                        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
                        modifier = Modifier
                            .widthIn(max = 300.dp)
                            .pointerInput(msg.id) {
                                detectTapGestures(
                                    onLongPress = {
                                        actionModalMsg = msg
                                    }
                                )
                            }
                    ) {
                        // Standalone 3D animated moving reaction emoji(s) (no blue bubble)
                        if (standaloneReactions.isNotEmpty() || isStandaloneOtherEmoji) {
                            if (standaloneReactions.size == 1) {
                                val single = standaloneReactions.first()
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .padding(1.dp)
                                        .testTag("chat_reaction_emoji_${msg.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(single.gifRes)
                                            .build(),
                                        imageLoader = gifLoader,
                                        contentDescription = single.label,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            } else if (standaloneReactions.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .padding(2.dp)
                                        .testTag("chat_reaction_emoji_${msg.id}")
                                ) {
                                    standaloneReactions.forEach { reaction ->
                                        Box(
                                            modifier = Modifier.size(22.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(reaction.gifRes)
                                                    .build(),
                                                imageLoader = gifLoader,
                                                contentDescription = reaction.label,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = cleanMessageText.trim(),
                                    fontSize = 22.sp,
                                    lineHeight = 26.sp,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                        .testTag("chat_standalone_emoji_${msg.id}")
                                )
                            }
                            Row(
                                modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ChatTimestampFormatter.formatMessageAge(msg.createdAt.ifBlank { msg.timestamp }, currentTimeMs),
                                    fontSize = 11.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    color = AppColors.textSecondary
                                )
                                if (isMine) {
                                    DeliveryTicksView(
                                        isSeen = msg.isSeen,
                                        isDelivered = msg.isDelivered,
                                        onBlueBubble = false
                                    )
                                }
                            }
                        } else {
                            // Visual Media (Image, GIF, Video) rendered cleanly WITHOUT any blue bubble background
                            visualAttachments.forEachIndexed { vIdx, att ->
                                val normalizedType = resolveAttachmentType(att)
                                val attIndex = msg.attachments.indexOf(att).coerceAtLeast(vIdx)
                                val localFile = remember(att.url, att.localPath, localFilesVersion) {
                                    ChatMediaStorageManager.getLocalFile(context, att.url, att.localPath)
                                }
                                val downloadProgress = activeDownloads[att.url.trim()]
                                val sizeLabel = remember(att.sizeBytes) {
                                    ChatMediaStorageManager.formatFileSize(att.sizeBytes)
                                }
                                val triggerDownload: () -> Unit = {
                                    if (downloadProgress != null) {
                                        ChatMediaStorageManager.cancelDownload(att.url)
                                    } else if (onDownloadAttachment != null) {
                                        onDownloadAttachment(att)
                                    } else {
                                        coroutineScope.launch {
                                            val res = ChatMediaStorageManager.downloadAttachment(
                                                context = context,
                                                remoteUrl = att.url,
                                                filenameHint = att.filename,
                                                mimeType = att.mimeType,
                                                expectedSizeBytes = att.sizeBytes
                                            )
                                            if (res.isFailure) {
                                                Toast.makeText(context, "Download failed. Tap to retry.", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                                val showTimestampOnMedia = !hasBubbleBody && vIdx == visualAttachments.lastIndex

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = if (vIdx < visualAttachments.lastIndex || hasBubbleBody) 4.dp else 0.dp)
                                        .testTag("chat_media_container_${msg.id}_$attIndex")
                                ) {
                                    if (!isMine && localFile == null) {
                                        ReceiverLockedMediaCard(
                                            attachment = att,
                                            normalizedType = normalizedType,
                                            sizeLabel = sizeLabel,
                                            downloadProgress = downloadProgress,
                                            onClick = triggerDownload,
                                            testTag = "chat_download_att_${msg.id}_$attIndex"
                                        )
                                    } else if (normalizedType == "video") {
                                        LocalChatVideoCard(
                                            localFile = localFile,
                                            filename = att.filename,
                                            sizeLabel = sizeLabel,
                                            onClick = { viewingAttachment = att },
                                            testTag = "chat_media_video_${msg.id}_$attIndex"
                                        )
                                    } else {
                                        val imageModel: Any? = localFile ?: if (isMine) att.url else null
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(220.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(if (AppColors.isLight) Color(0xFFE2E8F0) else Color(0xFF111827))
                                                .border(0.5.dp, AppColors.border, RoundedCornerShape(16.dp))
                                                .clickable { viewingAttachment = att }
                                                .testTag("chat_media_image_${msg.id}_$attIndex")
                                        ) {
                                            AsyncImage(
                                                model = imageModel,
                                                imageLoader = gifLoader,
                                                contentDescription = att.filename,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }

                                    if (showTimestampOnMedia) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.58f),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = ChatTimestampFormatter.formatMessageAge(msg.createdAt.ifBlank { msg.timestamp }, currentTimeMs),
                                                    fontSize = 10.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color.White
                                                )
                                                if (msg.isEdited) {
                                                    Text(
                                                        text = "(edited)",
                                                        fontSize = 9.sp,
                                                        fontFamily = InterFontFamily,
                                                        color = Color.White.copy(alpha = 0.85f)
                                                    )
                                                }
                                                if (isMine) {
                                                    DeliveryTicksView(
                                                        isSeen = msg.isSeen,
                                                        isDelivered = msg.isDelivered,
                                                        onBlueBubble = true
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (hasBubbleBody) {
                                Surface(
                                    color = if (isMine) AppColors.primaryBlue else AppColors.bgCard,
                                    shape = bubbleShape,
                                    border = if (isMine) null else BorderStroke(0.5.dp, AppColors.border),
                                    shadowElevation = if (isMine) 2.dp else if (AppColors.isLight) 1.dp else 0.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(
                                            horizontal = 12.dp,
                                            vertical = 8.dp
                                        )
                                    ) {
                                        // 1. Quoted Reply box
                                        if (!msg.replyToText.isNullOrBlank()) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        if (isMine) Color.Black.copy(alpha = 0.2f)
                                                        else if (AppColors.isLight) AppColors.bgInput
                                                        else Color.Black.copy(alpha = 0.25f)
                                                    )
                                                    .border(
                                                        BorderStroke(2.dp, if (isMine) Color.White.copy(alpha = 0.8f) else AppColors.primaryBlue),
                                                        RoundedCornerShape(8.dp)
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Column {
                                                    Text(
                                                        text = "Reply",
                                                        fontSize = 10.sp,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (isMine) Color.White.copy(alpha = 0.9f) else AppColors.primaryBlue
                                                    )
                                                    Text(
                                                        text = msg.replyToText,
                                                        fontSize = 12.sp,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.Normal,
                                                        color = if (isMine) Color.White.copy(alpha = 0.85f) else AppColors.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                        }

                                        // 2. MarketPoint Product Reference Card
                                        if (productId != null) {
                                            val marketplaceContext = LocalMarketplaceContext.current
                                            val cachedProductData = remember(productId, marketplaceContext) {
                                                marketplaceContext.getProductData.invoke(productId)
                                                    ?: com.unera.social.data.SmartNavigationCache.getProduct(productId)?.data?.let { p ->
                                                        MarketplaceProductData(
                                                            price = p.price,
                                                            location = p.location,
                                                            currency = p.currency,
                                                            title = p.title,
                                                            imageUrl = p.imageUrl
                                                        )
                                                    }
                                            }
                                            val fetchedProductData by produceState<MarketplaceProductData?>(
                                                initialValue = cachedProductData,
                                                key1 = productId,
                                                key2 = cachedProductData
                                            ) {
                                                if (cachedProductData != null) {
                                                    value = cachedProductData
                                                } else {
                                                    val fetched = com.unera.social.data.MarketplaceApiService.fetchProductById(productId)
                                                    if (fetched != null) {
                                                        com.unera.social.data.SmartNavigationCache.cacheProduct(fetched)
                                                        value = MarketplaceProductData(
                                                            price = fetched.price,
                                                            location = fetched.location,
                                                            currency = fetched.currency,
                                                            title = fetched.title,
                                                            imageUrl = fetched.imageUrl
                                                        )
                                                    }
                                                }
                                            }
                                            val productData = cachedProductData ?: fetchedProductData
                                            val thumbUrl = productData?.imageUrl
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isMine) Color.Black.copy(alpha = 0.25f) else if (AppColors.isLight) AppColors.bgBlueTint else AppColors.primaryBlue.copy(alpha = 0.15f),
                                                border = BorderStroke(1.dp, if (isMine) Color.White.copy(alpha = 0.2f) else AppColors.primaryBlue.copy(alpha = 0.3f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(bottom = 6.dp)
                                                    .clickable {
                                                        val handler = onViewProduct ?: { pid -> marketplaceContext.onViewProduct.invoke(pid) }
                                                        handler.invoke(productId)
                                                    }
                                                    .testTag("chat_product_card_$productId")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (!thumbUrl.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = thumbUrl,
                                                            contentDescription = productData?.title ?: "MarketPoint product",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .size(36.dp)
                                                                .clip(RoundedCornerShape(8.dp))
                                                        )
                                                    } else {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(36.dp)
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .background(if (AppColors.isLight) Color.White else AppColors.bgCard),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Storefront,
                                                                contentDescription = null,
                                                                tint = AppColors.primaryBlue,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = productData?.title?.takeIf { it.isNotBlank() } ?: "MarketPoint Listing",
                                                            fontSize = 12.sp,
                                                            color = if (isMine) Color.White else AppColors.textPrimary,
                                                            fontFamily = InterFontFamily,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = if (productData != null) {
                                                                val locSuffix = if (productData.location.isNotBlank()) " • ${productData.location}" else ""
                                                                "${productData.currency ?: "TZS"} ${String.format(java.util.Locale.US, "%,.0f", productData.price)}$locSuffix"
                                                            } else "Tap to view item #$productId",
                                                            fontSize = 11.sp,
                                                            fontFamily = InterFontFamily,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (isMine) {
                                                                if (productData != null) Color(0xFF86EFAC) else Color.White.copy(alpha = 0.9f)
                                                            } else {
                                                                if (productData != null) AppColors.successText else AppColors.primaryBlue
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // 3. Call Log Message Box (Professional vector icon badge, no emojis)
                                        if (msg.isCallMessage) {
                                            val cleanCallText = remember(msg.text, msg.isMissedCall, msg.callType) {
                                                ChatMessageUtils.sanitizeCallMessageText(msg.text).ifBlank {
                                                    if (msg.isMissedCall) "Missed ${msg.callType} call"
                                                    else "${msg.callType.replaceFirstChar { it.uppercase() }} call"
                                                }
                                            }
                                            val callIcon = when {
                                                msg.isMissedCall && msg.callType == "video" -> Icons.Default.VideocamOff
                                                msg.isMissedCall -> Icons.Default.PhoneMissed
                                                msg.callType == "video" -> Icons.Default.Videocam
                                                else -> Icons.Default.Call
                                            }
                                            val badgeBg = when {
                                                msg.isMissedCall && !isMine -> Color(0xFFEF4444).copy(alpha = 0.14f)
                                                isMine -> Color.White.copy(alpha = 0.18f)
                                                else -> AppColors.primaryBlue.copy(alpha = 0.12f)
                                            }
                                            val iconTint = when {
                                                msg.isMissedCall && !isMine -> Color(0xFFEF4444)
                                                isMine -> Color.White
                                                else -> AppColors.primaryBlue
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier
                                                    .padding(vertical = 3.dp)
                                                    .testTag("chat_call_log_${msg.id}")
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .clip(CircleShape)
                                                        .background(badgeBg),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = callIcon,
                                                        contentDescription = cleanCallText,
                                                        tint = iconTint,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                    Text(
                                                        text = cleanCallText,
                                                        fontSize = 14.sp,
                                                        color = if (isMine) Color.White else AppColors.textPrimary,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    if (msg.isMissedCall && !isMine) {
                                                        Text(
                                                            text = if (msg.callType == "video") "Tap to return video call" else "Tap to call back",
                                                            fontSize = 11.sp,
                                                            color = AppColors.textSecondary,
                                                            fontFamily = InterFontFamily
                                                        )
                                                    }
                                                }
                                                if (msg.isMissedCall && !isMine) {
                                                    Button(
                                                        onClick = {
                                                            if (onStartCall != null) {
                                                                onStartCall(participant, msg.callType)
                                                            } else {
                                                                callMode = msg.callType
                                                                callPhase = "calling"
                                                                callOpen = true
                                                            }
                                                        },
                                                        shape = RoundedCornerShape(14.dp),
                                                        colors = ButtonDefaults.buttonColors(
                                                            containerColor = AppColors.primaryBlue,
                                                            contentColor = Color.White
                                                        ),
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        modifier = Modifier
                                                            .height(30.dp)
                                                            .testTag("chat_call_back_btn_${msg.id}")
                                                    ) {
                                                        Icon(
                                                            imageVector = if (msg.callType == "video") Icons.Default.Videocam else Icons.Default.Call,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            "Call back",
                                                            fontSize = 11.sp,
                                                            fontFamily = InterFontFamily,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            // 4. Normal Text Message / Caption (emojis with text stay normal)
                                            if (cleanMessageText.isNotBlank()) {
                                                Text(
                                                    text = cleanMessageText,
                                                    fontSize = 14.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal,
                                                    lineHeight = 20.sp,
                                                    color = if (isMine) Color.White else AppColors.textPrimary
                                                )
                                            }
                                        }

                                        // 5. Audio / Document Attachments Preview
                                        nonVisualAttachments.forEachIndexed { nvIdx, att ->
                                            Spacer(modifier = Modifier.height(6.dp))
                                            val normalizedType = resolveAttachmentType(att)
                                            val attIndex = msg.attachments.indexOf(att).coerceAtLeast(nvIdx)
                                            val localFile = remember(att.url, att.localPath, localFilesVersion) {
                                                ChatMediaStorageManager.getLocalFile(context, att.url, att.localPath)
                                            }
                                            val downloadProgress = activeDownloads[att.url.trim()]
                                            val sizeLabel = remember(att.sizeBytes) {
                                                ChatMediaStorageManager.formatFileSize(att.sizeBytes)
                                            }
                                            val triggerDownload: () -> Unit = {
                                                if (downloadProgress != null) {
                                                    ChatMediaStorageManager.cancelDownload(att.url)
                                                } else if (onDownloadAttachment != null) {
                                                    onDownloadAttachment(att)
                                                } else {
                                                    coroutineScope.launch {
                                                        val res = ChatMediaStorageManager.downloadAttachment(
                                                            context = context,
                                                            remoteUrl = att.url,
                                                            filenameHint = att.filename,
                                                            mimeType = att.mimeType,
                                                            expectedSizeBytes = att.sizeBytes
                                                        )
                                                        if (res.isFailure) {
                                                            Toast.makeText(context, "Download failed. Tap to retry.", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            }

                                            if (!isMine && localFile == null) {
                                                ReceiverLockedMediaCard(
                                                    attachment = att,
                                                    normalizedType = normalizedType,
                                                    sizeLabel = sizeLabel,
                                                    downloadProgress = downloadProgress,
                                                    onClick = triggerDownload,
                                                    testTag = "chat_download_att_${msg.id}_$attIndex"
                                                )
                                            } else if (normalizedType == "audio") {
                                                val playbackUriString = localFile?.let { Uri.fromFile(it).toString() }
                                                    ?: if (isMine) att.url else ""
                                                VoiceNotePlayerView(
                                                    attachment = att,
                                                    isMine = isMine,
                                                    playbackUri = playbackUriString
                                                )
                                            } else {
                                                Surface(
                                                    color = if (isMine) Color.Black.copy(alpha = 0.25f) else AppColors.bgInput,
                                                    shape = RoundedCornerShape(12.dp),
                                                    border = BorderStroke(1.dp, if (isMine) Color.White.copy(alpha = 0.2f) else AppColors.border),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            if (localFile != null) {
                                                                val opened = ChatMediaStorageManager.openLocalFileExternally(context, localFile, att.mimeType)
                                                                if (!opened) viewingAttachment = att
                                                            } else {
                                                                viewingAttachment = att
                                                            }
                                                        }
                                                        .testTag("chat_media_doc_${msg.id}_$attIndex")
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .padding(10.dp)
                                                            .defaultMinSize(minHeight = 48.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Description,
                                                            contentDescription = att.filename,
                                                            tint = if (isMine) Color.White else AppColors.primaryBlue,
                                                            modifier = Modifier.size(26.dp)
                                                        )
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = att.filename,
                                                                fontSize = 13.sp,
                                                                fontFamily = InterFontFamily,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = if (isMine) Color.White else AppColors.textPrimary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            val metaText = buildString {
                                                                append(if (localFile != null) "Saved on phone" else "Document")
                                                                if (sizeLabel.isNotBlank()) append(" • $sizeLabel")
                                                            }
                                                            Text(
                                                                text = metaText,
                                                                fontSize = 11.sp,
                                                                fontFamily = InterFontFamily,
                                                                fontWeight = FontWeight.Normal,
                                                                color = if (isMine) Color.White.copy(alpha = 0.78f) else AppColors.textSecondary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // 6. Time & Delivery/Seen ticks sub-row
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.End)
                                                .padding(top = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = ChatTimestampFormatter.formatMessageAge(msg.createdAt.ifBlank { msg.timestamp }, currentTimeMs),
                                                fontSize = 11.sp,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Normal,
                                                color = if (isMine) Color.White.copy(alpha = 0.75f) else AppColors.textSecondary
                                            )
                                            if (msg.isEdited) {
                                                Text(
                                                    text = "(edited)",
                                                    fontSize = 9.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal,
                                                    color = if (isMine) Color.White.copy(alpha = 0.75f) else AppColors.textSecondary
                                                )
                                            }
                                            if (isMine) {
                                                DeliveryTicksView(isSeen = msg.isSeen, isDelivered = msg.isDelivered)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==========================================
        // 5. ATTACHMENT DRAWER
        // ==========================================
        AnimatedVisibility(visible = showAttachmentMenu) {
            Surface(
                color = AppColors.bgSurface,
                border = BorderStroke(0.5.dp, AppColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    AttachmentOption(
                        icon = Icons.Default.Image,
                        label = "Photos",
                        color = AppColors.primaryBlue,
                        onClick = {
                            showAttachmentMenu = false
                            try {
                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (e: Exception) {
                                documentPickerLauncher.launch("image/*")
                            }
                        }
                    )
                    AttachmentOption(
                        icon = Icons.Default.Videocam,
                        label = "Videos",
                        color = AppColors.primaryBlue,
                        onClick = {
                            showAttachmentMenu = false
                            try {
                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            } catch (e: Exception) {
                                documentPickerLauncher.launch("video/*")
                            }
                        }
                    )
                    AttachmentOption(
                        icon = Icons.Default.Headphones,
                        label = "Audio",
                        color = AppColors.primaryBlue,
                        onClick = {
                            showAttachmentMenu = false
                            documentPickerLauncher.launch("audio/*")
                        }
                    )
                    AttachmentOption(
                        icon = Icons.Default.Description,
                        label = "Documents",
                        color = AppColors.primaryBlue,
                        onClick = {
                            showAttachmentMenu = false
                            documentPickerLauncher.launch("*/*")
                        }
                    )
                }
            }
        }

        // ==========================================
        // 6. 3D MOVING EMOJI DRAWER (SAME AS REACT EMOJIS)
        // ==========================================
        AnimatedVisibility(visible = showEmojiPicker) {
            Surface(
                color = AppColors.bgSurface,
                border = BorderStroke(0.5.dp, AppColors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
                    .testTag("chat_3d_emoji_drawer")
            ) {
                ReactionEmojiPickerGrid(
                    gifLoader = gifLoader,
                    onSelect = { reaction ->
                        inputText += reaction.emoji
                    }
                )
            }
        }

        // ==========================================
        // 6B. MARKETPOINT PRODUCT DRAFT BAR (BEFORE MANUAL SEND)
        // ==========================================
        AnimatedVisibility(visible = draftProduct != null) {
            draftProduct?.let { product ->
                Surface(
                    color = AppColors.bgSurface,
                    border = BorderStroke(0.5.dp, AppColors.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_product_draft_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val thumb = product.imageUrl.ifBlank { product.images.firstOrNull().orEmpty() }
                        if (thumb.isNotBlank()) {
                            AsyncImage(
                                model = thumb,
                                contentDescription = product.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.bgInput),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Storefront,
                                    contentDescription = null,
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = product.title,
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${product.currency ?: "TZS"} ${String.format(java.util.Locale.US, "%,.0f", product.price)} • Tap Send when ready",
                                fontSize = 11.sp,
                                fontFamily = InterFontFamily,
                                color = AppColors.primaryBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onClearProductDraft?.invoke() },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove product",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // ==========================================
        // 7. COMPOSER BAR
        // ==========================================
        Surface(
            color = AppColors.bgSurface,
            border = BorderStroke(0.5.dp, AppColors.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Attach (+) icon
                IconButton(
                    onClick = {
                        val opening = !showAttachmentMenu
                        showAttachmentMenu = opening
                        showEmojiPicker = false
                        if (opening) {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AddCircle,
                        contentDescription = "Attach",
                        tint = AppColors.primaryBlue,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Photos button
                IconButton(
                    onClick = {
                        showAttachmentMenu = false
                        showEmojiPicker = false
                        try {
                            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        } catch (e: Exception) {
                            documentPickerLauncher.launch("image/*")
                        }
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "Photos",
                        tint = AppColors.primaryBlue,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Input Field Pill (BasicTextField prevents M3 TextField internal vertical padding clipping)
                Surface(
                    color = AppColors.bgInput,
                    shape = RoundedCornerShape(22.dp),
                    border = if (AppColors.isLight) BorderStroke(1.dp, AppColors.border) else null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp, max = 120.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        BasicTextField(
                            value = inputText,
                            onValueChange = {
                                inputText = it
                                lastAppliedDraft = it
                                onDraftChange?.invoke(it)
                            },
                            textStyle = TextStyle(
                                color = AppColors.textPrimary,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            ),
                            cursorBrush = SolidColor(AppColors.primaryBlue),
                            maxLines = 4,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(inputFocusRequester)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        showEmojiPicker = false
                                        showAttachmentMenu = false
                                    }
                                }
                                .padding(vertical = 6.dp)
                                .testTag("chat_input_text_field"),
                            decorationBox = { innerTextField ->
                                Box(
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (inputText.isEmpty()) {
                                        Text(
                                            text = if (editTarget != null) "Edit message" else "Message...",
                                            color = AppColors.textMuted,
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Normal
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )

                        // Single 3D Emoji picker toggle inside pill
                        IconButton(
                            onClick = {
                                val opening = !showEmojiPicker
                                showEmojiPicker = opening
                                showAttachmentMenu = false
                                if (opening) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("chat_emoji_picker_btn")
                        ) {
                            Icon(
                                imageVector = if (showEmojiPicker) Icons.Filled.SentimentSatisfiedAlt else Icons.Outlined.SentimentSatisfied,
                                contentDescription = "3D Emojis",
                                tint = AppColors.primaryBlue,
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        // Microphone Voice Note toggle button
                        IconButton(
                            onClick = {
                                if (isRecording) {
                                    isRecording = false
                                    val recordingResult = VoiceNoteManager.stopRecording()
                                    if (recordingResult != null) {
                                        val duration = recordingResult.durationSeconds
                                        val bytes = try { recordingResult.file.readBytes() } catch (_: Exception) { ByteArray(0) }
                                        try { recordingResult.file.delete() } catch (_: Exception) {}

                                        if (bytes.isNotEmpty()) {
                                            if (onSendVoiceNote != null) {
                                                onSendVoiceNote(bytes, duration)
                                            } else {
                                                val voiceNote = ChatAttachment(
                                                    url = "",
                                                    fileType = "audio",
                                                    filename = "voice_note_${System.currentTimeMillis()}.${if (recordingResult.mimeType == "audio/ogg") "ogg" else "m4a"}",
                                                    durationSeconds = duration
                                                )
                                                onSendAttachment?.invoke(voiceNote, "") ?: onSendMessage("🎤 Voice Note (${duration}s)", null)
                                            }
                                        }
                                    }
                                } else {
                                    val started = VoiceNoteManager.startRecording(context)
                                    if (started) {
                                        isRecording = true
                                    } else {
                                        Toast.makeText(context, "Microphone permission needed to record voice note", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = "Voice Note",
                                tint = if (isRecording) Color(0xFFEF4444) else AppColors.primaryBlue,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Send Button (Paper-plane if text entered, Thumbs-up if empty)
                if (inputText.isNotBlank() || editTarget != null || draftProduct != null) {
                    IconButton(
                        onClick = {
                            val textToSend = inputText.trim()
                            if (editTarget != null) {
                                onEditMessage?.invoke(editTarget!!.id, textToSend)
                                editTarget = null
                            } else {
                                val finalMessage = if (draftProduct != null) {
                                    com.unera.social.data.SmartNavigationCache.cacheProduct(draftProduct)
                                    val baseText = textToSend.ifBlank { "Interested in ${draftProduct.title}" }
                                    if (baseText.contains("[product:${draftProduct.id}]")) baseText
                                    else "$baseText [product:${draftProduct.id}]"
                                } else {
                                    textToSend
                                }
                                onSendMessage(finalMessage, replyTo?.id?.toLongOrNull())
                                replyTo = null
                            }
                            inputText = ""
                            lastAppliedDraft = ""
                            onClearDraft?.invoke()
                            onClearProductDraft?.invoke()
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AppColors.primaryBlue)
                            .testTag("chat_send_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            onSendMessage("👍", replyTo?.id?.toLongOrNull())
                            replyTo = null
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ThumbUp,
                            contentDescription = "Like",
                            tint = AppColors.primaryBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }

    // ==========================================
    // 8. LONG-PRESS ACTION SHEET MODAL
    // ==========================================
    if (actionModalMsg != null) {
        val targetMsg = actionModalMsg!!
        Dialog(
            onDismissRequest = { actionModalMsg = null }
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = AppColors.bgCard,
                border = BorderStroke(1.dp, AppColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AppColors.borderStrong)
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = if (targetMsg.isMine) "Your message" else "Message",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.textSecondary,
                        modifier = Modifier.align(Alignment.Start)
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Message preview box
                    Surface(
                        color = AppColors.bgInput,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AppColors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = targetMsg.text.ifBlank { "Attachment" },
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AppColors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Actions list
                    ActionSheetButton(
                        icon = Icons.Default.Reply,
                        label = "Reply",
                        onClick = {
                            replyTo = targetMsg
                            actionModalMsg = null
                        }
                    )

                    ActionSheetButton(
                        icon = Icons.Default.ContentCopy,
                        label = "Copy text",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Chat Message", targetMsg.text))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            actionModalMsg = null
                        }
                    )

                    if (targetMsg.isMine) {
                        ActionSheetButton(
                            icon = Icons.Default.Edit,
                            label = "Edit",
                            onClick = {
                                editTarget = targetMsg
                                inputText = targetMsg.text
                                actionModalMsg = null
                            }
                        )
                    }

                    ActionSheetButton(
                        icon = Icons.Default.Delete,
                        label = "Delete for me",
                        isDanger = true,
                        onClick = {
                            onDeleteMessage?.invoke(targetMsg.id, false)
                            actionModalMsg = null
                        }
                    )

                    if (targetMsg.isMine) {
                        ActionSheetButton(
                            icon = Icons.Default.DeleteSweep,
                            label = "Delete for everyone",
                            isDanger = true,
                            onClick = {
                                onDeleteMessage?.invoke(targetMsg.id, true)
                                actionModalMsg = null
                                Toast.makeText(context, "Deleted for everyone", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    OutlinedButton(
                        onClick = { actionModalMsg = null },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AppColors.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Cancel",
                            color = AppColors.textPrimary,
                            fontSize = 15.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // ==========================================
    // 9. CALL SCREEN (VOICE & VIDEO)
    // ==========================================
    // 9. CALL SCREEN (Full-Fidelity Voice & Video)
    // ==========================================
    if (callOpen) {
        CallOverlay(
            open = callOpen,
            mode = callMode,
            callId = "call_${conversation.id}_${participant.id}",
            meId = currentUser.id,
            peerId = participant.id,
            peerName = participant.name,
            peerAvatar = participant.profileImageUrl,
            initiator = true,
            onClose = {
                callOpen = false
            }
        )
    }

    // ==========================================
    // 10. ATTACHMENT VIEWER MODAL
    // ==========================================
    if (viewingAttachment != null) {
        val att = viewingAttachment!!
        val viewerLocalFile = remember(att.url, att.localPath, localFilesVersion) {
            ChatMediaStorageManager.getLocalFile(context, att.url, att.localPath)
        }
        val viewerDownloadProgress = activeDownloads[att.url.trim()]
        val viewerNormalizedType = remember(att.fileType, att.mimeType, att.filename) {
            when {
                att.fileType.equals("video", ignoreCase = true) ||
                    att.mimeType.startsWith("video/", ignoreCase = true) ||
                    att.filename.endsWith(".mp4", ignoreCase = true) ||
                    att.filename.endsWith(".mov", ignoreCase = true) ||
                    att.filename.endsWith(".mkv", ignoreCase = true) ||
                    att.filename.endsWith(".webm", ignoreCase = true) -> "video"
                att.fileType.equals("image", ignoreCase = true) ||
                    att.fileType.equals("gif", ignoreCase = true) ||
                    att.mimeType.startsWith("image/", ignoreCase = true) -> "image"
                else -> "document"
            }
        }
        Dialog(
            onDismissRequest = { viewingAttachment = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.96f))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = { viewingAttachment = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 12.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                when (viewerNormalizedType) {
                    "image" -> {
                        AsyncImage(
                            model = viewerLocalFile ?: att.url,
                            imageLoader = gifLoader,
                            contentDescription = att.filename,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    "video" -> {
                        val videoUri = viewerLocalFile?.let { Uri.fromFile(it).toString() } ?: att.url
                        val videoPlayer = remember(videoUri) {
                            ExoPlayer.Builder(context).build().apply {
                                setMediaItem(MediaItem.fromUri(videoUri))
                                prepare()
                                playWhenReady = true
                            }
                        }
                        DisposableEffect(videoPlayer) {
                            onDispose {
                                try {
                                    videoPlayer.stop()
                                    videoPlayer.release()
                                } catch (_: Exception) {}
                            }
                        }
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = videoPlayer
                                    useController = true
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.82f)
                        )
                    }
                    else -> {
                        val sizeText = ChatMediaStorageManager.formatFileSize(att.sizeBytes)
                        Surface(
                            color = Color(0xFF18191A),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color(0xFF262626)),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = att.filename,
                                    tint = Color(0xFF0084FF),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = att.filename,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (sizeText.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = sizeText,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 12.sp,
                                        fontFamily = InterFontFamily
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        if (viewerLocalFile != null) {
                                            val opened = ChatMediaStorageManager.openLocalFileExternally(context, viewerLocalFile, att.mimeType)
                                            if (!opened) {
                                                Toast.makeText(context, "Saved at ${viewerLocalFile.name}", Toast.LENGTH_SHORT).show()
                                            }
                                            viewingAttachment = null
                                        } else {
                                            onDownloadAttachment?.invoke(att) ?: coroutineScope.launch {
                                                ChatMediaStorageManager.downloadAttachment(
                                                    context = context,
                                                    remoteUrl = att.url,
                                                    filenameHint = att.filename,
                                                    mimeType = att.mimeType,
                                                    expectedSizeBytes = att.sizeBytes
                                                )
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0084FF))
                                ) {
                                    if (viewerDownloadProgress != null) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = Color.White,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Downloading...", fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                    } else {
                                        Icon(
                                            imageVector = if (viewerLocalFile != null) Icons.Default.OpenInNew else Icons.Default.Download,
                                            contentDescription = null
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (viewerLocalFile != null) "Open from Phone" else "Download File",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium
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
}

/**
 * DeliveryTicksView - Shows a single checkmark when sent/unseen, and adds the second checkmark once the receiver has seen it.
 */
@Composable
fun DeliveryTicksView(isSeen: Boolean, isDelivered: Boolean, onBlueBubble: Boolean = true) {
    val mutedTint = if (onBlueBubble) Color.White.copy(alpha = 0.75f) else AppColors.textSecondary
    val seenTint = if (onBlueBubble) Color(0xFF93C5FD) else AppColors.primaryBlue
    if (isSeen) {
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Check, contentDescription = "Seen", tint = seenTint, modifier = Modifier.size(13.dp))
            Icon(Icons.Default.Check, contentDescription = null, tint = seenTint, modifier = Modifier.size(13.dp))
        }
    } else {
        Icon(Icons.Default.Check, contentDescription = "Sent", tint = mutedTint, modifier = Modifier.size(13.dp))
    }
}

private fun resolveAttachmentType(att: ChatAttachment): String {
    return when {
        att.fileType.equals("video", ignoreCase = true) ||
            att.mimeType.startsWith("video/", ignoreCase = true) ||
            att.filename.endsWith(".mp4", ignoreCase = true) ||
            att.filename.endsWith(".mov", ignoreCase = true) ||
            att.filename.endsWith(".mkv", ignoreCase = true) ||
            att.filename.endsWith(".webm", ignoreCase = true) -> "video"
        att.fileType.equals("audio", ignoreCase = true) ||
            att.mimeType.startsWith("audio/", ignoreCase = true) ||
            att.filename.endsWith(".mp3", ignoreCase = true) ||
            att.filename.endsWith(".m4a", ignoreCase = true) ||
            att.filename.endsWith(".ogg", ignoreCase = true) ||
            att.filename.endsWith(".wav", ignoreCase = true) -> "audio"
        att.fileType.equals("gif", ignoreCase = true) ||
            att.filename.endsWith(".gif", ignoreCase = true) -> "gif"
        att.fileType.equals("image", ignoreCase = true) ||
            att.mimeType.startsWith("image/", ignoreCase = true) -> "image"
        else -> "document"
    }
}

@Composable
fun ReceiverLockedMediaCard(
    attachment: ChatAttachment,
    normalizedType: String,
    sizeLabel: String,
    downloadProgress: Float?,
    onClick: () -> Unit,
    testTag: String
) {
    val isAudioOrDoc = normalizedType == "audio" || normalizedType == "document"
    val typeTitle = when (normalizedType) {
        "video" -> "Video"
        "image" -> "Photo"
        "gif" -> "GIF"
        "audio" -> {
            val looksVoice = attachment.filename.startsWith("voice", ignoreCase = true)
            if (looksVoice) "Voice message" else attachment.filename.ifBlank { "Audio" }
        }
        else -> attachment.filename.ifBlank { "Document" }
    }
    val durationText = attachment.durationSeconds?.takeIf { it > 0 }?.let { sec ->
        String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)
    }.orEmpty()
    val subtitleParts = buildList {
        if (durationText.isNotBlank()) add(durationText)
        if (sizeLabel.isNotBlank()) add(sizeLabel)
        if (downloadProgress != null) {
            if (downloadProgress >= 0f) add("${(downloadProgress * 100).roundToInt()}%")
            else add("Downloading…")
        } else if (isEmpty()) {
            add("Tap to download")
        }
    }
    val typeIcon = when (normalizedType) {
        "video" -> Icons.Default.Videocam
        "image", "gif" -> Icons.Default.Photo
        "audio" -> if (attachment.filename.startsWith("voice", ignoreCase = true)) Icons.Default.Mic else Icons.Default.Headphones
        else -> Icons.Default.Description
    }

    if (isAudioOrDoc) {
        Surface(
            color = if (AppColors.isLight) AppColors.bgInput else Color(0xFF141E30),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, AppColors.border),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(AppColors.primaryBlue),
                    contentAlignment = Alignment.Center
                ) {
                    if (downloadProgress != null) {
                        if (downloadProgress >= 0f) {
                            CircularProgressIndicator(
                                progress = { downloadProgress.coerceIn(0.05f, 1f) },
                                modifier = Modifier.size(38.dp),
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.25f),
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel download",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Download $typeTitle",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = null,
                            tint = AppColors.primaryBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = typeTitle,
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitleParts.joinToString(" • "),
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        // Covered placeholder card for Photo, GIF, Video (0 KB remote fetch until tapped)
        val gradientColors = if (AppColors.isLight) {
            listOf(Color(0xFFDDE7F5), Color(0xFFC5D5EA))
        } else {
            listOf(Color(0xFF172236), Color(0xFF0E1625))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(gradientColors))
                .border(1.dp, AppColors.border, RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .testTag(testTag)
        ) {
            // Subtle decorative media emblem behind center download pill
            Icon(
                imageVector = typeIcon,
                contentDescription = null,
                tint = AppColors.textSecondary.copy(alpha = 0.14f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(92.dp)
            )

            // Center WhatsApp-style circular download control + size pill
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (downloadProgress != null) {
                        if (downloadProgress >= 0f) {
                            CircularProgressIndicator(
                                progress = { downloadProgress.coerceIn(0.05f, 1f) },
                                modifier = Modifier.size(44.dp),
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.25f),
                                strokeWidth = 3.dp
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(42.dp),
                                color = Color.White,
                                strokeWidth = 3.dp
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel download",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Download $typeTitle",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.62f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = buildList {
                                add(typeTitle)
                                if (sizeLabel.isNotBlank()) add(sizeLabel)
                                if (downloadProgress != null && downloadProgress >= 0f) {
                                    add("${(downloadProgress * 100).roundToInt()}%")
                                }
                            }.joinToString(" • "),
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LocalChatVideoCard(
    localFile: File?,
    filename: String,
    sizeLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    val thumbnailBitmap by produceState<Bitmap?>(initialValue = null, key1 = localFile?.absolutePath) {
        value = if (localFile != null && localFile.exists()) {
            withContext(Dispatchers.IO) {
                var retriever: MediaMetadataRetriever? = null
                try {
                    retriever = MediaMetadataRetriever().apply {
                        setDataSource(localFile.absolutePath)
                    }
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } catch (_: Exception) {
                    null
                } finally {
                    try { retriever?.release() } catch (_: Exception) {}
                }
            }
        } else null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0F172A))
            .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        if (thumbnailBitmap != null) {
            Image(
                bitmap = thumbnailBitmap!!.asImageBitmap(),
                contentDescription = filename,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(52.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f))
                .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Play video",
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                    )
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (sizeLabel.isNotBlank()) "Video • $sizeLabel" else filename.ifBlank { "Video" },
                fontSize = 11.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * VoiceNotePlayerView - Professional voice note / audio player matching WhatsApp / Messenger
 * Reads from local phone storage via [playbackUri] (never fetches receiver media automatically).
 */
@Composable
fun VoiceNotePlayerView(
    attachment: ChatAttachment,
    isMine: Boolean,
    playbackUri: String = attachment.url
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var playbackPositionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember {
        mutableLongStateOf(((attachment.durationSeconds ?: 0) * 1000L).coerceAtLeast(1000L))
    }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    val rawUrl = playbackUri.trim()
    val isValidUrl = remember(rawUrl) {
        rawUrl.isNotBlank() && rawUrl != "null" && (
            rawUrl.startsWith("http://") ||
                rawUrl.startsWith("https://") ||
                rawUrl.startsWith("content://") ||
                rawUrl.startsWith("file://")
            )
    }

    val exoPlayer = remember(rawUrl) {
        if (isValidUrl) {
            ExoPlayer.Builder(context).build().apply {
                try {
                    setMediaItem(MediaItem.fromUri(rawUrl))
                    prepare()
                } catch (_: Exception) {}
            }
        } else null
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    val dur = exoPlayer?.duration ?: -1L
                    if (dur > 0L) totalDurationMs = dur
                } else if (state == Player.STATE_ENDED) {
                    isPlaying = false
                    exoPlayer?.seekTo(0)
                    playbackPositionMs = 0L
                }
            }
        }
        exoPlayer?.addListener(listener)

        onDispose {
            try {
                exoPlayer?.removeListener(listener)
                exoPlayer?.stop()
                exoPlayer?.release()
            } catch (_: Exception) {}
        }
    }

    // Polling playback position while playing
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (isPlaying && exoPlayer != null) {
                playbackPositionMs = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                if (dur > 0L) totalDurationMs = dur
                delay(80)
            }
        }
    }

    val progressFraction = remember(playbackPositionMs, totalDurationMs) {
        if (totalDurationMs > 0L) (playbackPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    val displaySeconds = remember(playbackPositionMs, totalDurationMs, isPlaying) {
        val ms = if (isPlaying || playbackPositionMs > 0L) playbackPositionMs else totalDurationMs
        (ms / 1000L).coerceAtLeast(0L)
    }

    val timeText = remember(displaySeconds) {
        val m = displaySeconds / 60
        val s = displaySeconds % 60
        String.format("%d:%02d", m, s)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isMine) Color(0xFF0064D2) else if (AppColors.isLight) AppColors.bgInput else Color(0xFF1E293B))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Play / Pause Circle Button
        IconButton(
            onClick = {
                val player = exoPlayer
                if (player != null) {
                    if (isPlaying) {
                        player.pause()
                    } else {
                        if (player.playbackState == Player.STATE_ENDED) {
                            player.seekTo(0)
                        }
                        player.play()
                    }
                } else {
                    isPlaying = !isPlaying
                }
            },
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (!isMine && AppColors.isLight) AppColors.primaryBlue else Color.White.copy(alpha = 0.22f))
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        // Interactive scrubbable waveform bars
        Row(
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .pointerInput(totalDurationMs) {
                    detectTapGestures { offset ->
                        val pct = (offset.x / size.width).coerceIn(0f, 1f)
                        if (totalDurationMs > 0L && exoPlayer != null) {
                            val seekTo = (totalDurationMs * pct).toLong()
                            exoPlayer.seekTo(seekTo)
                            playbackPositionMs = seekTo
                        }
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val totalBars = 22
            val activeBars = (progressFraction * totalBars).roundToInt()
            repeat(totalBars) { i ->
                val base = (6 + (sin((i * 1.5).toDouble()) * 7).toInt()).coerceIn(4, 18)
                val isActive = i <= activeBars
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(base.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (isMine) {
                                if (isActive) Color.White else Color.White.copy(alpha = 0.4f)
                            } else if (AppColors.isLight) {
                                if (isActive) AppColors.primaryBlue else AppColors.borderStrong
                            } else {
                                if (isActive) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.35f)
                            }
                        )
                )
            }
        }

        // Playback Speed Toggle (1x, 1.5x, 2x)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isMine) Color.White.copy(alpha = 0.25f) else if (AppColors.isLight) AppColors.bgChip else Color(0xFF334155),
            modifier = Modifier.clickable {
                playbackSpeed = when (playbackSpeed) {
                    1.0f -> 1.5f
                    1.5f -> 2.0f
                    else -> 1.0f
                }
                exoPlayer?.setPlaybackSpeed(playbackSpeed)
            }
        ) {
            Text(
                text = "${if (playbackSpeed == 1.0f) "1" else if (playbackSpeed == 1.5f) "1.5" else "2"}x",
                fontSize = 10.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = if (isMine) Color.White else AppColors.textPrimary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Duration text (m:ss)
        Text(
            text = timeText,
            fontSize = 11.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = if (isMine) Color.White else AppColors.textPrimary
        )
    }
}

@Composable
fun AttachmentOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(24.dp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = AppColors.textSecondary,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun ReactionEmojiPickerGrid(
    gifLoader: ImageLoader,
    onSelect: (FacebookReaction) -> Unit
) {
    val context = LocalContext.current
    var pressedIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(pressedIndex) {
        if (pressedIndex != null) {
            delay(180)
            pressedIndex = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "3D Reactions",
            fontSize = 12.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.textSecondary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FACEBOOK_REACTIONS.forEachIndexed { index, reaction ->
                val isPressed = pressedIndex == index
                val bounceScale by animateFloatAsState(
                    targetValue = if (isPressed) 1.32f else 1.0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "chat_3d_emoji_scale_$index"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            pressedIndex = index
                            onSelect(reaction)
                        }
                        .padding(vertical = 8.dp)
                        .testTag("chat_3d_emoji_${reaction.type}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .scale(bounceScale),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(reaction.gifRes)
                                .build(),
                            imageLoader = gifLoader,
                            contentDescription = reaction.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = reaction.label,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun ActionSheetButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isDanger: Boolean = false,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isDanger) Color(0xFFEF4444) else AppColors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                fontSize = 14.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                color = if (isDanger) Color(0xFFEF4444) else AppColors.textPrimary
            )
        }
    }
}
