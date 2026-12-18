package com.unera.social.data

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.resume

object FcmTokenManager {

    private const val TAG = "FcmTokenManager"
    private const val DEVICES_ENDPOINT = "https://featheredsocial.site/api/devices"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) Feathered/1.0"
    private const val FCM_PREFS_NAME = "feathered_fcm_prefs"
    private const val KEY_REGISTERED_USER_ID = "last_registered_user_id"
    private const val KEY_REGISTERED_FCM_TOKEN = "last_registered_fcm_token"
    private const val KEY_STABLE_DEVICE_ID = "stable_device_id"

    const val NOTIFICATION_CHANNEL_ID = "feathered_social"
    private const val NOTIFICATION_CHANNEL_NAME = "Feathered Social"
    private const val NOTIFICATION_CHANNEL_DESCRIPTION = "Likes, comments, follows, messages, and group updates"

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registrationMutex = Mutex()

    internal interface RegistrationStore {
        fun getRegisteredUserId(): String?
        fun getRegisteredToken(): String?
        fun saveRegistration(userId: String, token: String)
        fun getDeviceId(): String
    }

    private class SharedPrefsRegistrationStore(context: Context) : RegistrationStore {
        private val appContext = context.applicationContext
        private val prefs = appContext.getSharedPreferences(FCM_PREFS_NAME, Context.MODE_PRIVATE)

        override fun getRegisteredUserId(): String? =
            prefs.getString(KEY_REGISTERED_USER_ID, null)?.trim()?.takeIf { it.isNotBlank() }

        override fun getRegisteredToken(): String? =
            prefs.getString(KEY_REGISTERED_FCM_TOKEN, null)?.trim()?.takeIf { it.isNotBlank() }

        override fun saveRegistration(userId: String, token: String) {
            prefs.edit()
                .putString(KEY_REGISTERED_USER_ID, userId)
                .putString(KEY_REGISTERED_FCM_TOKEN, token)
                .apply()
        }

        @SuppressLint("HardwareIds")
        override fun getDeviceId(): String {
            val cached = prefs.getString(KEY_STABLE_DEVICE_ID, null)?.trim()
            if (!cached.isNullOrBlank()) return cached

            val androidId = runCatching {
                Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull()?.trim()

            val resolved = if (
                !androidId.isNullOrBlank() &&
                androidId != "9774d56d682e549c" &&
                androidId != "0000000000000000"
            ) {
                "android_$androidId"
            } else {
                "android_${UUID.randomUUID()}"
            }

            prefs.edit().putString(KEY_STABLE_DEVICE_ID, resolved).apply()
            return resolved
        }
    }

    /**
     * Ensures the high-importance notification channel "feathered_social" exists on Android 8.0+.
     */
    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val existing = manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID)
                if (existing == null) {
                    val channel = NotificationChannel(
                        NOTIFICATION_CHANNEL_ID,
                        NOTIFICATION_CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = NOTIFICATION_CHANNEL_DESCRIPTION
                        enableLights(true)
                        enableVibration(true)
                    }
                    manager.createNotificationChannel(channel)
                    Log.d(TAG, "Created notification channel: $NOTIFICATION_CHANNEL_ID")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create notification channel", e)
            }
        }
    }

    /**
     * Awaits FirebaseMessaging.getInstance().token without blocking or crashing on failure.
     */
    suspend fun awaitFcmToken(): String? = suspendCancellableCoroutine { continuation ->
        try {
            FirebaseMessaging.getInstance().token
                .addOnCompleteListener { task ->
                    if (!continuation.isActive) return@addOnCompleteListener
                    if (task.isSuccessful) {
                        val token = task.result
                        continuation.resume(token?.takeIf { it.isNotBlank() })
                    } else {
                        Log.e(TAG, "Failed to fetch FCM token", task.exception)
                        continuation.resume(null)
                    }
                }
        } catch (t: Throwable) {
            Log.e(TAG, "Exception requesting FCM token", t)
            if (continuation.isActive) {
                continuation.resume(null)
            }
        }
    }

    internal suspend fun registerIfNeeded(
        currentUserId: String,
        fcmToken: String,
        store: RegistrationStore,
        mutex: Mutex = registrationMutex,
        sendRequest: suspend (deviceId: String) -> Boolean
    ): Boolean = mutex.withLock {
        val cleanUserId = currentUserId.trim()
        val numericId = cleanUserId.toLongOrNull() ?: 0L
        val cleanToken = fcmToken.trim()
        if (cleanUserId.isBlank() || numericId <= 0L || cleanToken.isBlank()) {
            return@withLock false
        }

        val lastUserId = store.getRegisteredUserId()
        val lastToken = store.getRegisteredToken()
        if (lastUserId == cleanUserId && lastToken == cleanToken) {
            return@withLock false
        }

        val deviceId = store.getDeviceId()
        val ok = sendRequest(deviceId)
        if (ok) {
            store.saveRegistration(cleanUserId, cleanToken)
        }
        ok
    }

    /**
     * Registers the device's FCM token with the Feathered Social backend only if the
     * (userId, fcmToken) pair is not already registered on this device.
     * Additive and silent: logs errors without throwing or blocking user flows.
     */
    suspend fun registerFcmTokenWithBackend(
        context: Context,
        currentUserId: String,
        authToken: String? = null,
        tokenOverride: String? = null
    ) = withContext(Dispatchers.IO) {
        val cleanUserId = currentUserId.trim()
        val numericId = cleanUserId.toLongOrNull() ?: 0L
        if (cleanUserId.isBlank() || numericId <= 0L) {
            Log.d(TAG, "Skipping FCM token registration: no authenticated user ID")
            return@withContext
        }

        try {
            val fcmToken = tokenOverride?.takeIf { it.isNotBlank() } ?: awaitFcmToken()
            if (fcmToken.isNullOrBlank()) {
                Log.w(TAG, "Skipping FCM backend registration: FCM token is unavailable")
                return@withContext
            }

            val store = SharedPrefsRegistrationStore(context)
            val resolvedAuthToken = authToken?.trim()?.takeIf { it.isNotBlank() }
                ?: UserSessionManager.getAuthToken(context)?.trim()?.takeIf { it.isNotBlank() }

            val registered = registerIfNeeded(
                currentUserId = cleanUserId,
                fcmToken = fcmToken,
                store = store
            ) { deviceId ->
                val payload = JSONObject().apply {
                    put("token", fcmToken.trim())
                    put("platform", "android")
                    put("device_id", deviceId)
                    put("deviceId", deviceId)
                }.toString()

                val url = URL(DEVICES_ENDPOINT)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 10000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("x-user-id", cleanUserId)
                    if (!resolvedAuthToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $resolvedAuthToken")
                    }
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload)
                    writer.flush()
                }

                val statusCode = conn.responseCode
                val responseBody = try {
                    val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
                    if (stream != null) BufferedReader(InputStreamReader(stream)).use { it.readText() } else ""
                } catch (_: Exception) {
                    ""
                }
                conn.disconnect()

                if (statusCode in 200..299) {
                    Log.i(TAG, "FCM token registered with backend for user $cleanUserId (HTTP $statusCode)")
                    true
                } else {
                    Log.e(TAG, "Failed to register FCM token for user $cleanUserId (HTTP $statusCode): $responseBody")
                    false
                }
            }

            if (!registered) {
                Log.d(TAG, "FCM token already registered or unchanged for user $cleanUserId")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error registering FCM token with backend for user $cleanUserId", t)
        }
    }

    /**
     * Fire-and-forget helper for non-suspend contexts (e.g., FirebaseMessagingService.onNewToken).
     */
    fun registerFcmTokenInBackground(
        context: Context,
        currentUserId: String,
        authToken: String? = null,
        tokenOverride: String? = null
    ) {
        val appContext = context.applicationContext
        backgroundScope.launch {
            registerFcmTokenWithBackend(appContext, currentUserId, authToken, tokenOverride)
        }
    }
}
