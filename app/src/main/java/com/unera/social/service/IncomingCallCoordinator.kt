package com.unera.social.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.unera.social.MainActivity
import com.unera.social.R
import com.unera.social.data.IncomingCall
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

sealed class IncomingCallSignalEvent {
    data class Incoming(val call: IncomingCall) : IncomingCallSignalEvent()
    data class Answer(val call: IncomingCall) : IncomingCallSignalEvent()
    data class Cancelled(val callId: String) : IncomingCallSignalEvent()
}

/**
 * Coordinates incoming voice/video calls across:
 * - Foreground in-app delivery (anywhere inside the app: Feed, Reels, MarketPoint, Profile, Chat, etc.)
 * - Background / other-app delivery via high-priority NotificationCompat.CallStyle + full-screen intent
 * - FCM push & HTTP polling payload parsing
 */
object IncomingCallCoordinator {

    private const val TAG = "IncomingCallCoord"

    const val CALL_CHANNEL_ID = "feathered_incoming_calls"
    const val CALL_NOTIFICATION_ID = 49110

    const val ACTION_SHOW_INCOMING_CALL = "com.unera.social.action.SHOW_INCOMING_CALL"
    const val ACTION_ANSWER_CALL = "com.unera.social.action.ANSWER_CALL"
    const val ACTION_DECLINE_CALL = "com.unera.social.action.DECLINE_CALL"

    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALLER_ID = "extra_caller_id"
    const val EXTRA_CALLER_NAME = "extra_caller_name"
    const val EXTRA_CALLER_USERNAME = "extra_caller_username"
    const val EXTRA_CALLER_AVATAR = "extra_caller_avatar"
    const val EXTRA_CALL_MODE = "extra_call_mode"
    const val EXTRA_CALL_ACTION = "extra_call_action"

    private val startedActivityCount = AtomicInteger(0)

    val isAppInForeground: Boolean
        get() = startedActivityCount.get() > 0

    fun onActivityStarted() {
        startedActivityCount.incrementAndGet()
    }

    fun onActivityStopped() {
        startedActivityCount.updateAndGet { cur -> (cur - 1).coerceAtLeast(0) }
    }

    private val _events = MutableSharedFlow<IncomingCallSignalEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<IncomingCallSignalEvent> = _events.asSharedFlow()

    fun emitIncomingCall(call: IncomingCall) {
        _events.tryEmit(IncomingCallSignalEvent.Incoming(call))
    }

    fun emitAnswerCall(call: IncomingCall) {
        _events.tryEmit(IncomingCallSignalEvent.Answer(call))
    }

    fun emitCallCancelled(callId: String) {
        _events.tryEmit(IncomingCallSignalEvent.Cancelled(callId))
    }

    private val RINGING_STATUSES = setOf(
        "ringing",
        "incoming",
        "offering",
        "calling",
        "pending",
        "initiated"
    )

    private val INCOMING_FCM_TYPES = setOf(
        "call",
        "incoming_call",
        "voice_call",
        "audio_call",
        "video_call",
        "call_invite",
        "call_offer",
        "rtc_call"
    )

    private val CANCELLATION_FCM_TYPES = setOf(
        "call_cancelled",
        "call_canceled",
        "call_ended",
        "call_missed",
        "call_declined",
        "hangup",
        "cancel_call"
    )

    private val ACCEPT_SIGNALS = setOf(
        "accept",
        "accepted",
        "answer",
        "answered",
        "connected",
        "active",
        "pickup",
        "in_call",
        "ongoing"
    )

    private val DECLINE_SIGNALS = setOf(
        "decline",
        "declined",
        "reject",
        "rejected",
        "busy"
    )

    private val TERMINAL_STATUSES = setOf(
        "hangup",
        "cancel",
        "cancelled",
        "canceled",
        "ended",
        "missed",
        "completed",
        "timeout"
    )

    fun isAcceptSignalType(type: String?): Boolean =
        type?.trim()?.lowercase() in ACCEPT_SIGNALS

    fun isDeclineSignalType(type: String?): Boolean =
        type?.trim()?.lowercase() in DECLINE_SIGNALS

    fun isTerminalSignalType(type: String?): Boolean =
        type?.trim()?.lowercase() in TERMINAL_STATUSES

    private fun cleanString(obj: JSONObject, vararg keys: String, fallback: String = ""): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.optString(key, "").trim()
            if (value.isNotBlank() && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return fallback
    }

    private fun cleanMapString(data: Map<String, String>, vararg keys: String, fallback: String = ""): String {
        for (key in keys) {
            val value = data[key]?.trim()
            if (!value.isNullOrBlank() && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return fallback
    }

    /**
     * Parses `/api/calls/incoming` responses safely regardless of envelope key (`call`, `data`, `calls`, or root).
     */
    fun parseIncomingCallFromApi(responseBody: String): IncomingCall? {
        if (responseBody.isBlank()) return null
        return try {
            val root = JSONObject(responseBody)
            val dataObj = root.optJSONObject("data")
            val callObj = root.optJSONObject("call")
                ?: dataObj?.optJSONObject("call")
                ?: root.optJSONArray("calls")?.optJSONObject(0)
                ?: dataObj?.takeIf {
                    cleanString(it, "id", "call_id", "callId").isNotBlank()
                }
                ?: root.takeIf {
                    cleanString(it, "id", "call_id", "callId").isNotBlank() &&
                        (it.has("caller_id") || it.has("callerId") || it.has("call_type") || it.has("callType"))
                }
                ?: return null

            val id = cleanString(callObj, "id", "call_id", "callId")
            val status = cleanString(callObj, "status", "state", fallback = "ringing").lowercase()
            if (id.isBlank() || status !in RINGING_STATUSES) return null

            val callerId = callObj.optLong("caller_id", callObj.optLong("callerId", 0L))
            val calleeId = callObj.optLong("callee_id", callObj.optLong("calleeId", 0L))
            val rawType = cleanString(callObj, "call_type", "callType", "mode", "media_type", fallback = "voice")
            val callType = if (rawType.equals("video", ignoreCase = true)) "video" else "voice"
            val callerName = cleanString(
                callObj,
                "caller_name",
                "callerName",
                "name",
                fallback = "User"
            )
            val callerUsername = cleanString(callObj, "caller_username", "callerUsername", "username")
            val callerAvatar = cleanString(
                callObj,
                "caller_avatar",
                "callerAvatar",
                "caller_profile_image_url",
                "callerProfileImageUrl",
                "avatar"
            ).ifBlank { null }

            IncomingCall(
                id = id,
                callerId = callerId,
                calleeId = calleeId,
                callType = callType,
                status = status,
                callerName = callerName,
                callerUsername = callerUsername,
                callerAvatar = callerAvatar
            )
        } catch (_: Exception) {
            null
        }
    }

    fun isCallCancellationFcmPayload(data: Map<String, String>): Boolean {
        val type = cleanMapString(data, "type", "notification_type", "event").lowercase()
        val status = cleanMapString(data, "status", "call_status", "state").lowercase()
        val action = cleanMapString(data, "action").lowercase()
        return type in CANCELLATION_FCM_TYPES ||
            status in TERMINAL_STATUSES ||
            status in DECLINE_SIGNALS ||
            action in setOf("cancel", "hangup", "decline", "end")
    }

    fun isIncomingCallFcmPayload(data: Map<String, String>): Boolean {
        if (isCallCancellationFcmPayload(data)) return false
        val type = cleanMapString(data, "type", "notification_type", "event").lowercase()
        if (type in INCOMING_FCM_TYPES) return true

        val hasCallId = cleanMapString(data, "call_id", "callId").isNotBlank()
        val status = cleanMapString(data, "status", "call_status", "state").lowercase()
        return hasCallId && (status.isBlank() || status in RINGING_STATUSES)
    }

    fun extractCallIdFromFcm(data: Map<String, String>): String {
        return cleanMapString(data, "call_id", "callId", "entityId", "entity_id", "id")
    }

    fun parseIncomingCallFromFcm(
        data: Map<String, String>,
        fallbackTitle: String? = null,
        fallbackBody: String? = null
    ): IncomingCall? {
        if (!isIncomingCallFcmPayload(data)) return null
        val callId = extractCallIdFromFcm(data).ifBlank {
            "fcm_call_${System.currentTimeMillis()}"
        }
        val callerId = cleanMapString(data, "caller_id", "callerId", "actorId", "actor_id", "sender_id", "senderId")
            .toLongOrNull() ?: 0L
        val calleeId = cleanMapString(data, "callee_id", "calleeId", "recipient_id", "recipientId")
            .toLongOrNull() ?: 0L
        val explicitMode = cleanMapString(data, "call_type", "callType", "mode", "media_type").lowercase()
        val fcmType = cleanMapString(data, "type", "notification_type", "event").lowercase()
        val bodyHint = fallbackBody.orEmpty().lowercase()
        val callType = when {
            explicitMode.contains("video") -> "video"
            explicitMode.contains("voice") || explicitMode.contains("audio") -> "voice"
            fcmType.contains("video") -> "video"
            fcmType.contains("voice") || fcmType.contains("audio") -> "voice"
            bodyHint.contains("video") -> "video"
            else -> "voice"
        }

        val callerName = cleanMapString(
            data,
            "caller_name",
            "callerName",
            "sender_name",
            "senderName",
            "actor_name",
            "actorName",
            "name",
            fallback = fallbackTitle?.trim()?.takeIf {
                it.isNotBlank() &&
                    !it.equals("Incoming Call", ignoreCase = true) &&
                    !it.equals("Incoming Video Call", ignoreCase = true) &&
                    !it.equals("Incoming Voice Call", ignoreCase = true)
            } ?: "Incoming Caller"
        )
        val callerUsername = cleanMapString(data, "caller_username", "callerUsername", "username")
        val callerAvatar = cleanMapString(
            data,
            "caller_avatar",
            "callerAvatar",
            "caller_profile_image_url",
            "avatar"
        ).ifBlank { null }

        return IncomingCall(
            id = callId,
            callerId = callerId,
            calleeId = calleeId,
            callType = callType,
            status = "ringing",
            callerName = callerName,
            callerUsername = callerUsername,
            callerAvatar = callerAvatar
        )
    }

    fun extractCallFromIntent(intent: Intent?): Pair<String, IncomingCall>? {
        if (intent == null) return null
        val action = intent.getStringExtra(EXTRA_CALL_ACTION)
            ?: when (intent.action) {
                ACTION_ANSWER_CALL -> ACTION_ANSWER_CALL
                ACTION_SHOW_INCOMING_CALL -> ACTION_SHOW_INCOMING_CALL
                ACTION_DECLINE_CALL -> ACTION_DECLINE_CALL
                else -> null
            }
            ?: return null

        val callId = intent.getStringExtra(EXTRA_CALL_ID)?.trim().orEmpty()
        if (callId.isBlank()) return null

        val call = IncomingCall(
            id = callId,
            callerId = intent.getLongExtra(EXTRA_CALLER_ID, 0L),
            calleeId = 0L,
            callType = intent.getStringExtra(EXTRA_CALL_MODE)?.ifBlank { "voice" } ?: "voice",
            status = "ringing",
            callerName = intent.getStringExtra(EXTRA_CALLER_NAME)?.ifBlank { "User" } ?: "User",
            callerUsername = intent.getStringExtra(EXTRA_CALLER_USERNAME).orEmpty(),
            callerAvatar = intent.getStringExtra(EXTRA_CALLER_AVATAR)?.takeIf { it.isNotBlank() }
        )
        return action to call
    }

    fun clearCallExtras(intent: Intent?) {
        intent ?: return
        intent.removeExtra(EXTRA_CALL_ACTION)
        intent.removeExtra(EXTRA_CALL_ID)
        intent.removeExtra(EXTRA_CALLER_ID)
        intent.removeExtra(EXTRA_CALLER_NAME)
        intent.removeExtra(EXTRA_CALLER_USERNAME)
        intent.removeExtra(EXTRA_CALLER_AVATAR)
        intent.removeExtra(EXTRA_CALL_MODE)
        if (intent.action == ACTION_ANSWER_CALL || intent.action == ACTION_SHOW_INCOMING_CALL) {
            intent.action = Intent.ACTION_MAIN
        }
    }
}

/**
 * Posts native high-priority incoming call heads-up + full-screen notifications
 * when the user is in another app or has the screen locked.
 */
object IncomingCallNotificationManager {

    private const val TAG = "IncomingCallNotif"

    fun ensureCallChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val existing = nm.getNotificationChannel(IncomingCallCoordinator.CALL_CHANNEL_ID)
                if (existing == null) {
                    val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                    val channel = NotificationChannel(
                        IncomingCallCoordinator.CALL_CHANNEL_ID,
                        "Incoming Calls",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Incoming audio and video calls"
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 600, 400, 600, 400)
                        setSound(ringtoneUri, audioAttrs)
                        setBypassDnd(true)
                    }
                    nm.createNotificationChannel(channel)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create incoming call channel", e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun showIncomingCallNotification(context: Context, call: IncomingCall) {
        val appContext = context.applicationContext
        ensureCallChannel(appContext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS permission not granted; cannot display call notification")
                return
            }
        }

        val showIntent = Intent(appContext, MainActivity::class.java).apply {
            action = IncomingCallCoordinator.ACTION_SHOW_INCOMING_CALL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putCallExtras(call, IncomingCallCoordinator.ACTION_SHOW_INCOMING_CALL)
        }

        val answerIntent = Intent(appContext, MainActivity::class.java).apply {
            action = IncomingCallCoordinator.ACTION_ANSWER_CALL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putCallExtras(call, IncomingCallCoordinator.ACTION_ANSWER_CALL)
        }

        val declineIntent = Intent(appContext, IncomingCallActionReceiver::class.java).apply {
            action = IncomingCallCoordinator.ACTION_DECLINE_CALL
            putCallExtras(call, IncomingCallCoordinator.ACTION_DECLINE_CALL)
        }

        val requestCodeBase = (call.id.hashCode() and 0x0FFFFFFF).coerceAtLeast(5000)

        val showPendingIntent = PendingIntent.getActivity(
            appContext,
            requestCodeBase + 1,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerPendingIntent = PendingIntent.getActivity(
            appContext,
            requestCodeBase + 2,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declinePendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeBase + 3,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder()
            .setName(call.callerName.ifBlank { "Feathered User" })
            .setImportant(true)
            .build()

        val isVideo = call.callType.equals("video", ignoreCase = true)
        val subtitle = if (isVideo) "Incoming video call" else "Incoming voice call"

        val callStyle = NotificationCompat.CallStyle.forIncomingCall(
            callerPerson,
            declinePendingIntent,
            answerPendingIntent
        ).setIsVideo(isVideo)

        val builder = NotificationCompat.Builder(appContext, IncomingCallCoordinator.CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_feather_logo)
            .setColor(0xFF1877F2.toInt())
            .setContentTitle(call.callerName.ifBlank { "Feathered User" })
            .setContentText(subtitle)
            .setStyle(callStyle)
            .addPerson(callerPerson)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(45_000L)
            .setContentIntent(showPendingIntent)
            .setFullScreenIntent(showPendingIntent, true)

        try {
            NotificationManagerCompat.from(appContext).notify(
                IncomingCallCoordinator.CALL_NOTIFICATION_ID,
                builder.build()
            )
        } catch (se: SecurityException) {
            Log.e(TAG, "Missing notification permission for incoming call", se)
        }
    }

    fun dismiss(context: Context) {
        try {
            NotificationManagerCompat.from(context.applicationContext)
                .cancel(IncomingCallCoordinator.CALL_NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private fun Intent.putCallExtras(call: IncomingCall, actionName: String) {
        putExtra(IncomingCallCoordinator.EXTRA_CALL_ID, call.id)
        putExtra(IncomingCallCoordinator.EXTRA_CALLER_ID, call.callerId)
        putExtra(IncomingCallCoordinator.EXTRA_CALLER_NAME, call.callerName)
        putExtra(IncomingCallCoordinator.EXTRA_CALLER_USERNAME, call.callerUsername)
        putExtra(IncomingCallCoordinator.EXTRA_CALLER_AVATAR, call.callerAvatar.orEmpty())
        putExtra(IncomingCallCoordinator.EXTRA_CALL_MODE, call.callType)
        putExtra(IncomingCallCoordinator.EXTRA_CALL_ACTION, actionName)
    }
}

/**
 * Plays the user's system incoming ringtone & gentle rhythmic vibration while
 * an incoming call UI is ringing inside the app.
 */
object IncomingRingtonePlayer {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var activeCallKey: String? = null

    fun start(context: Context, callKey: String = "incoming") {
        if (activeCallKey == callKey && ringtone?.isPlaying == true) return
        stop()
        activeCallKey = callKey

        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(appCtx, uri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    play()
                }
            } catch (_: Exception) {}
        }

        if (ringerMode != AudioManager.RINGER_MODE_SILENT) {
            try {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                vibrator = vib
                if (vib?.hasVibrator() == true) {
                    val pattern = longArrayOf(0, 500, 600)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(pattern, 0)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun stop() {
        activeCallKey = null
        try {
            ringtone?.stop()
        } catch (_: Exception) {}
        ringtone = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) {}
        vibrator = null
    }
}
