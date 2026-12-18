package com.unera.social.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.unera.social.data.audio.CallAudioEngine
import com.unera.social.service.IncomingRingtonePlayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.ui.theme.InterFontFamily

enum class CallMode {
    VOICE,
    VIDEO;

    companion object {
        fun fromString(value: String): CallMode =
            if (value.equals("video", ignoreCase = true)) VIDEO else VOICE
    }
}

enum class CallPhase {
    OUTGOING,
    INCOMING,
    CONNECTING,
    ACTIVE,
    ENDED;

    companion object {
        fun fromString(value: String): CallPhase = when (value.lowercase()) {
            "incoming" -> INCOMING
            "connecting" -> CONNECTING
            "active" -> ACTIVE
            "ended" -> ENDED
            "calling", "outgoing" -> OUTGOING
            else -> OUTGOING
        }
    }
}

/**
 * CallScreen - Complete native Android Jetpack Compose counterpart of CallScreen.tsx.
 *
 * Implements:
 * - Voice & Video call modes
 * - Outgoing, Incoming, Connecting, and Active call phases
 * - Full-screen background with gradient, avatar blur, and scrim
 * - Full video stream view and PIP small preview with tap-to-swap
 * - In-call controls (Mic toggle, Cam toggle, Speaker toggle, Flip camera, End call)
 * - Incoming call controls (Accept, Decline)
 * - End-to-end encryption status header and phase subtitles
 */
@Composable
fun CallScreen(
    open: Boolean,
    mode: CallMode,
    phase: CallPhase,
    peerName: String,
    peerAvatar: String? = null,
    localStreamUrl: String? = null,
    remoteStreamUrl: String? = null,
    micOn: Boolean = true,
    camOn: Boolean = true,
    speakerOn: Boolean? = null,
    onAccept: (() -> Unit)? = null,
    onDecline: (() -> Unit)? = null,
    onHangup: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleCam: () -> Unit = {},
    onToggleSpeaker: () -> Unit = {},
    onFlipCamera: (() -> Unit)? = null,
    topLabel: String = "End-to-end encrypted",
    subtitle: String? = null,
    swapped: Boolean = false,
    onSwap: (() -> Unit)? = null
) {
    if (!open) return

    // Intercept back button to hang up / decline
    BackHandler {
        if (phase == CallPhase.INCOMING && onDecline != null) {
            onDecline()
        } else {
            onHangup()
        }
    }

    val context = LocalContext.current
    val showVideo = mode == CallMode.VIDEO
    val isIncoming = phase == CallPhase.INCOMING
    val isActive = phase == CallPhase.ACTIVE
    val canSwap = showVideo

    var internalMicOn by remember(open) { mutableStateOf(micOn) }
    var internalCamOn by remember(open, mode) { mutableStateOf(camOn) }
    var internalFrontCam by remember(open, mode) { mutableStateOf(true) }
    var internalSwapped by remember(open, mode) { mutableStateOf(swapped) }
    var internalSpeakerOn by remember(open, mode) { mutableStateOf(speakerOn ?: showVideo) }

    LaunchedEffect(micOn) { internalMicOn = micOn }
    LaunchedEffect(camOn) { internalCamOn = camOn }
    LaunchedEffect(swapped) { internalSwapped = swapped }
    LaunchedEffect(speakerOn) {
        if (speakerOn != null) internalSpeakerOn = speakerOn
    }

    LaunchedEffect(open, phase, peerName, mode) {
        if (open && phase == CallPhase.INCOMING) {
            IncomingRingtonePlayer.start(context, "$peerName:${mode.name}")
        } else {
            IncomingRingtonePlayer.stop()
        }
    }

    LaunchedEffect(open, mode, phase) {
        if (open && (phase == CallPhase.ACTIVE || phase == CallPhase.OUTGOING || phase == CallPhase.CONNECTING)) {
            CallAudioEngine.startCallSession(
                context = context,
                isVideo = showVideo,
                initialSpeakerOn = internalSpeakerOn
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            IncomingRingtonePlayer.stop()
            CallAudioEngine.endCallSession()
        }
    }

    // Determine streams for full and small picture-in-picture video
    val effectiveRemoteStream = remoteStreamUrl ?: (if (showVideo && isActive) peerAvatar else null)
    val effectiveLocalStream = localStreamUrl ?: (if (showVideo && internalCamOn) "local_preview" else null)

    val fullStream = if (internalSwapped) effectiveLocalStream else effectiveRemoteStream
    val smallStream = if (internalSwapped) effectiveRemoteStream else effectiveLocalStream

    val showFullVideo = showVideo && fullStream != null && (internalSwapped || isActive)
    val showSmallVideo = showVideo && smallStream != null

    val sub = subtitle ?: when (phase) {
        CallPhase.INCOMING -> "Incoming call…"
        CallPhase.OUTGOING -> "Calling…"
        CallPhase.CONNECTING -> "Connecting…"
        CallPhase.ACTIVE -> ""
        CallPhase.ENDED -> "Call ended"
    }

    Dialog(
        onDismissRequest = {
            if (isIncoming && onDecline != null) onDecline() else onHangup()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0F14))
                .testTag("call_screen")
        ) {
            // Clean gradient background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF111827),
                                Color(0xFF1F2937),
                                Color(0xFF050505)
                            )
                        )
                    )
            )

            // Blurred backdrop avatar for depth
            if (!peerAvatar.isNullOrBlank()) {
                AsyncImage(
                    model = peerAvatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = 0.25f
                            scaleX = 1.25f
                            scaleY = 1.25f
                        }
                )
            }

            // Dark scrim overlay
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )

            // Full-screen Video Stream view
            if (showFullVideo) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(enabled = canSwap) {
                            internalSwapped = !internalSwapped
                            onSwap?.invoke()
                        }
                ) {
                    VideoStreamView(
                        streamSource = fullStream,
                        isLocal = internalSwapped,
                        isFrontCamera = internalFrontCam,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Top Status Label
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = topLabel,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.testTag("call_top_label")
                )
            }

            // Center Info Section (Avatar, Name, Subtitle)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isIncoming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .padding(bottom = 16.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("call_incoming_badge")
                    ) {
                        Icon(
                            imageVector = if (showVideo) Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (showVideo) "Incoming Video Call" else "Incoming Voice Call",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                AvatarCircle(
                    src = peerAvatar,
                    name = peerName
                )

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = peerName,
                    color = Color.White,
                    fontSize = 34.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 38.sp,
                    modifier = Modifier.testTag("call_peer_name")
                )

                if (sub.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = sub,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 19.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("call_subtitle")
                    )
                }

                if (showVideo && isActive && canSwap) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap video to swap view",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }

            // Small Floating Picture-In-Picture Video Preview
            if (showSmallVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 60.dp, end = 16.dp)
                        .width(105.dp)
                        .height(160.dp)
                        .shadow(24.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                        .clickable(enabled = canSwap) {
                            internalSwapped = !internalSwapped
                            onSwap?.invoke()
                        }
                        .testTag("call_small_video_preview")
                ) {
                    VideoStreamView(
                        streamSource = smallStream,
                        isLocal = !internalSwapped,
                        isFrontCamera = internalFrontCam,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Bottom In-Call Controls Section
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 36.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isIncoming) {
                    // Incoming Call Buttons (Decline / Accept)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallIconBtn(
                            icon = Icons.Default.CallEnd,
                            onClick = { (onDecline ?: onHangup).invoke() },
                            danger = true,
                            label = "Decline",
                            testTag = "call_decline_btn"
                        )

                        CallIconBtn(
                            icon = Icons.Default.Call,
                            onClick = { onAccept?.invoke() },
                            isSuccess = true,
                            label = "Accept",
                            testTag = "call_accept_btn"
                        )
                    }
                } else {
                    // Active / Outgoing Controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 430.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (showVideo) 14.dp else 20.dp,
                            Alignment.CenterHorizontally
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showVideo) {
                            // Camera Toggle
                            CallIconBtn(
                                icon = if (internalCamOn) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                onClick = {
                                    internalCamOn = !internalCamOn
                                    onToggleCam()
                                },
                                muted = !internalCamOn,
                                label = "Camera",
                                testTag = "call_cam_btn"
                            )

                            // Flip Camera
                            CallIconBtn(
                                icon = Icons.Default.Refresh,
                                onClick = {
                                    internalFrontCam = !internalFrontCam
                                    onFlipCamera?.invoke()
                                },
                                label = "Flip camera",
                                testTag = "call_flip_cam_btn"
                            )
                        }

                        // Speaker Toggle (available for both voice & video calls)
                        CallIconBtn(
                            icon = if (internalSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            onClick = {
                                internalSpeakerOn = !internalSpeakerOn
                                CallAudioEngine.setSpeakerphoneOn(internalSpeakerOn)
                                onToggleSpeaker()
                            },
                            muted = !internalSpeakerOn,
                            label = "Speaker",
                            testTag = "call_speaker_btn"
                        )

                        // Microphone Toggle
                        CallIconBtn(
                            icon = if (internalMicOn) Icons.Default.Mic else Icons.Default.MicOff,
                            onClick = {
                                internalMicOn = !internalMicOn
                                CallAudioEngine.setMicrophoneMuted(!internalMicOn)
                                onToggleMic()
                            },
                            muted = !internalMicOn,
                            label = "Mic",
                            testTag = "call_mic_btn"
                        )

                        // End Call Button
                        CallIconBtn(
                            icon = Icons.Default.CallEnd,
                            onClick = onHangup,
                            danger = true,
                            label = "End call",
                            testTag = "call_hangup_btn"
                        )
                    }
                }
            }
        }
    }
}

/**
 * Convenient string-based overload for CallScreen matching CallScreen.tsx
 */
@Composable
fun CallScreen(
    open: Boolean,
    mode: String,
    phase: String,
    peerName: String,
    peerAvatar: String? = null,
    localStreamUrl: String? = null,
    remoteStreamUrl: String? = null,
    micOn: Boolean = true,
    camOn: Boolean = true,
    speakerOn: Boolean? = null,
    onAccept: (() -> Unit)? = null,
    onDecline: (() -> Unit)? = null,
    onHangup: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleCam: () -> Unit = {},
    onToggleSpeaker: () -> Unit = {},
    onFlipCamera: (() -> Unit)? = null,
    topLabel: String = "End-to-end encrypted",
    subtitle: String? = null,
    swapped: Boolean = false,
    onSwap: (() -> Unit)? = null
) {
    CallScreen(
        open = open,
        mode = CallMode.fromString(mode),
        phase = CallPhase.fromString(phase),
        peerName = peerName,
        peerAvatar = peerAvatar,
        localStreamUrl = localStreamUrl,
        remoteStreamUrl = remoteStreamUrl,
        micOn = micOn,
        camOn = camOn,
        speakerOn = speakerOn,
        onAccept = onAccept,
        onDecline = onDecline,
        onHangup = onHangup,
        onToggleMic = onToggleMic,
        onToggleCam = onToggleCam,
        onToggleSpeaker = onToggleSpeaker,
        onFlipCamera = onFlipCamera,
        topLabel = topLabel,
        subtitle = subtitle,
        swapped = swapped,
        onSwap = onSwap
    )
}

/**
 * AvatarCircle - 96px circular avatar or initials fallback
 */
@Composable
private fun AvatarCircle(
    src: String?,
    name: String
) {
    val initials = remember(name) {
        val parts = (name.ifBlank { "U" }).trim().split("\\s+".toRegex()).take(2)
        parts.mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("").take(2).ifBlank { "U" }
    }

    if (!src.isNullOrBlank()) {
        AsyncImage(
            model = src,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .shadow(16.dp, CircleShape)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(96.dp)
                .shadow(16.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.15f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                color = Color.White,
                fontSize = 28.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * CallIconBtn - 56x56 round in-call action button with touch scaling and translucent backdrop
 */
@Composable
private fun CallIconBtn(
    icon: ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false,
    isSuccess: Boolean = false,
    muted: Boolean = false,
    label: String? = null,
    testTag: String = "call_btn"
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "BtnScale"
    )

    val containerColor = when {
        danger -> Color(0xFFFF3B30)
        isSuccess -> Color(0xFF34C759)
        else -> Color.Black.copy(alpha = 0.45f)
    }

    val alpha = if (muted) 0.7f else 1.0f

    Box(
        modifier = Modifier
            .size(56.dp)
            .scale(scale)
            .graphicsLayer { this.alpha = alpha }
            .shadow(12.dp, CircleShape)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.dp, Color.White.copy(alpha = if (danger || isSuccess) 0.2f else 0.15f), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * VideoStreamView - Video stream display for local camera or remote peer stream
 */
@Composable
private fun VideoStreamView(
    streamSource: String?,
    isLocal: Boolean,
    isFrontCamera: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (streamSource != null && streamSource.startsWith("http")) {
        AsyncImage(
            model = streamSource,
            contentDescription = if (isLocal) "Local video stream" else "Remote video stream",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        // High-fidelity active stream gradient backdrop
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    colors = if (isLocal) {
                        listOf(Color(0xFF0F172A), Color(0xFF1E293B), Color(0xFF0A101D))
                    } else {
                        listOf(Color(0xFF1E293B), Color(0xFF111827), Color(0xFF050B18))
                    }
                )
            ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isLocal) 36.dp else 64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1877F2).copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isLocal) Icons.Default.Person else Icons.Default.Videocam,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(if (isLocal) 20.dp else 32.dp)
                    )
                }

                if (isLocal) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isFrontCamera) "Front" else "Rear",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Live Video Connected",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
