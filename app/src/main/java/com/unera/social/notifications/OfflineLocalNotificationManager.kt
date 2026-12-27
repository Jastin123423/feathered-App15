package com.unera.social.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.unera.social.MainActivity
import com.unera.social.R
import com.unera.social.data.AppForegroundState

/**
 * OfflineLocalNotificationManager
 *
 * Pure native Android local notification engine for FEATHERED.
 * - Uses only Android NotificationManager, NotificationCompat, AlarmManager, and SharedPreferences.
 * - Zero network requests, zero API calls, zero Firebase usage, zero database dependencies.
 * - Works completely offline (including Airplane Mode and without an active logged-in session).
 * - Preserves all existing FEATHERED push/call/upload notification channels and IDs untouched.
 */
object OfflineLocalNotificationManager {

    private const val TAG = "FeatheredOfflineNotif"

    const val WELCOME_CHANNEL_ID = "feathered_offline_welcome_v1"
    const val REMINDERS_CHANNEL_ID = "feathered_offline_reminders_v1"

    const val ACTION_SHOW_OFFLINE_REMINDER = "com.unera.social.action.SHOW_OFFLINE_REMINDER"
    const val EXTRA_REMINDER_TYPE = "offline_reminder_type"
    const val EXTRA_NAV_TARGET = "offline_reminder_target"
    const val EXTRA_IS_AWAY_REMINDER = "offline_is_away_reminder"
    private const val AWAY_REMINDER_REQUEST_CODE = 9299

    // Brand blue matching FEATHERED's existing notification branding
    private const val FEATHERED_BRAND_BLUE = 0xFF1877F2.toInt()

    // In-memory active feature tracker so reminders never interrupt active feature use
    @Volatile
    private var activeFeature: String? = null

    fun setActiveFeature(feature: String?) {
        activeFeature = feature
    }

    fun getActiveFeature(): String? = activeFeature

    /**
     * Pure eligibility evaluation helper (also directly unit-testable).
     */
    internal fun shouldSuppressBecauseActive(
        type: OfflineLocalNotificationType,
        isAppInForeground: Boolean,
        currentActiveFeature: String?
    ): Boolean {
        if (type == OfflineLocalNotificationType.WELCOME) return false
        if (!isAppInForeground) return false
        return when (type) {
            OfflineLocalNotificationType.NEW_POSTS ->
                currentActiveFeature == "feed" || currentActiveFeature == "story_feed" || currentActiveFeature == "reels"
            OfflineLocalNotificationType.NOTIFICATIONS ->
                currentActiveFeature == "notifications"
            OfflineLocalNotificationType.MESSAGES ->
                currentActiveFeature == "messages"
            OfflineLocalNotificationType.FRIEND_DISCOVERY ->
                currentActiveFeature == "discover_people"
            OfflineLocalNotificationType.WELCOME -> false
        }
    }

    /**
     * Pure duplicate & frequency guard for scheduled reminders (also unit-testable).
     */
    internal fun canDeliverScheduledReminder(
        type: OfflineLocalNotificationType,
        isEnabled: Boolean,
        lastShownForTypeMs: Long,
        lastShownAnyScheduledMs: Long,
        nowMs: Long
    ): Boolean {
        if (!isEnabled) return false
        if (lastShownForTypeMs > 0L && (nowMs - lastShownForTypeMs) < type.minCooldownMs) {
            return false
        }
        if (lastShownAnyScheduledMs > 0L &&
            (nowMs - lastShownAnyScheduledMs) < OfflineNotificationPrefs.MIN_GLOBAL_REMINDER_SPACING_MS
        ) {
            return false
        }
        return true
    }

    /**
     * Pure daily eligibility check for the Welcome notification.
     */
    internal fun canDeliverWelcomeNotification(
        isEnabled: Boolean,
        lastShownDay: String?,
        todayDay: String
    ): Boolean {
        if (!isEnabled) return false
        return lastShownDay != todayDay
    }

    /**
     * Pure eligibility check for the 30-minute away-from-app reminder.
     * Fires only when the user is NOT in the app, reminders are enabled, and cooldown has elapsed.
     */
    internal fun canDeliverAwayReminder(
        isMasterEnabled: Boolean,
        isAppInForeground: Boolean,
        lastAwayShownMs: Long,
        nowMs: Long
    ): Boolean {
        if (!isMasterEnabled) return false
        if (isAppInForeground) return false
        if (lastAwayShownMs > 0L &&
            (nowMs - lastAwayShownMs) < OfflineNotificationPrefs.MIN_AWAY_REMINDER_COOLDOWN_MS
        ) {
            return false
        }
        return true
    }

    /**
     * Picks the next enabled "open the app" reminder type using a clean rotation
     * (starting with NEW_POSTS: "New posts are waiting for you! Open feathered to engage with new posts.").
     */
    internal fun selectNextAwayReminderType(
        rotationIndex: Int,
        enabledTypes: Set<OfflineLocalNotificationType>
    ): OfflineLocalNotificationType? {
        val candidates = OfflineLocalNotificationType.SCHEDULED_REMINDERS
        if (candidates.isEmpty() || enabledTypes.isEmpty()) return null
        val start = ((rotationIndex % candidates.size) + candidates.size) % candidates.size
        for (offset in candidates.indices) {
            val candidate = candidates[(start + offset) % candidates.size]
            if (candidate in enabledTypes) return candidate
        }
        return null
    }

    /**
     * Creates dedicated local notification channels on Android 8.0+ (API 26+).
     * Completely separate from existing FCM, Call, and Upload channels.
     */
    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        if (nm.getNotificationChannel(WELCOME_CHANNEL_ID) == null) {
            val welcomeChannel = NotificationChannel(
                WELCOME_CHANNEL_ID,
                "Welcome Back",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Daily offline welcome greeting when you open FEATHERED"
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(welcomeChannel)
        }

        if (nm.getNotificationChannel(REMINDERS_CHANNEL_ID) == null) {
            val remindersChannel = NotificationChannel(
                REMINDERS_CHANNEL_ID,
                "Offline Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Local reminders to check posts, notifications, messages, and friend suggestions"
                enableVibration(true)
                setShowBadge(true)
            }
            nm.createNotificationChannel(remindersChannel)
        }
    }

    /**
     * Checks Android 13+ POST_NOTIFICATIONS runtime permission and system notification toggle.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(appCtx).areNotificationsEnabled()
    }

    /**
     * Called when the application opens (on MainActivity start/resume).
     * - Ensures channels exist.
     * - Shows the once-daily Welcome notification if eligible.
     * - Ensures enabled offline reminders are scheduled (without resetting existing valid alarms).
     */
    fun onAppOpened(context: Context) {
        val appCtx = context.applicationContext
        ensureNotificationChannels(appCtx)
        // User is back inside feathered: cancel any pending 30-minute away reminder
        cancelAwayReminder(appCtx)
        triggerWelcomeIfEligible(appCtx)
        syncAllReminderSchedules(appCtx, forceReschedule = false)
    }

    /**
     * Called when the user leaves the app (goes to background / closes app).
     * Schedules an "open feathered" engagement reminder to appear 30 minutes later
     * if the user has not returned to the app.
     */
    fun onAppBackgrounded(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appCtx = context.applicationContext
        if (!OfflineNotificationPrefs.isMasterEnabled(appCtx)) {
            cancelAwayReminder(appCtx)
            return
        }
        val hasAnyEnabled = OfflineLocalNotificationType.SCHEDULED_REMINDERS.any {
            OfflineNotificationPrefs.isTypeEnabled(appCtx, it)
        }
        if (!hasAnyEnabled) {
            cancelAwayReminder(appCtx)
            return
        }
        scheduleAwayReminder(
            context = appCtx,
            triggerAtMs = nowMs + OfflineNotificationPrefs.AWAY_REMINDER_DELAY_MS
        )
    }

    fun scheduleAwayReminder(context: Context, triggerAtMs: Long) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        OfflineNotificationPrefs.setAwayReminderNextTriggerMs(appCtx, triggerAtMs)
        val pendingIntent = buildAwayReminderPendingIntent(appCtx)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "AlarmManager away reminder restricted: ${e.message}")
        }
    }

    fun cancelAwayReminder(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pendingIntent = buildAwayReminderPendingIntent(appCtx)
        alarmManager?.cancel(pendingIntent)
        pendingIntent.cancel()
        OfflineNotificationPrefs.clearAwayReminderNextTrigger(appCtx)
    }

    /**
     * Called when the user grants POST_NOTIFICATIONS on Android 13+.
     */
    fun onNotificationPermissionGranted(context: Context) {
        val appCtx = context.applicationContext
        ensureNotificationChannels(appCtx)
        triggerWelcomeIfEligible(appCtx)
        syncAllReminderSchedules(appCtx, forceReschedule = false)
    }

    /**
     * Displays the Welcome notification at most ONCE per calendar day when the user opens the app.
     */
    @Synchronized
    fun triggerWelcomeIfEligible(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val appCtx = context.applicationContext
        val enabled = OfflineNotificationPrefs.isTypeEnabled(appCtx, OfflineLocalNotificationType.WELCOME)
        val today = OfflineNotificationPrefs.todayKey(nowMs)
        val lastDay = OfflineNotificationPrefs.getWelcomeLastShownDay(appCtx)

        if (!canDeliverWelcomeNotification(enabled, lastDay, today)) {
            return false
        }
        if (!hasNotificationPermission(appCtx)) {
            return false
        }

        // Persist today's date BEFORE posting to guarantee strict once-daily deduplication
        OfflineNotificationPrefs.markWelcomeShownToday(appCtx, nowMs)
        return postLocalNotification(appCtx, OfflineLocalNotificationType.WELCOME)
    }

    /**
     * Synchronizes all 4 scheduled offline reminders with AlarmManager based on current user preferences.
     * - Enabled reminders get scheduled (reusing their persisted future trigger if still valid unless forceReschedule=true).
     * - Disabled reminders are cancelled immediately and their active status-bar notifications are cleared.
     */
    fun syncAllReminderSchedules(context: Context, forceReschedule: Boolean = false) {
        val appCtx = context.applicationContext
        ensureNotificationChannels(appCtx)
        val masterEnabled = OfflineNotificationPrefs.isMasterEnabled(appCtx)

        if (!masterEnabled) {
            cancelAllReminders(appCtx)
            return
        }

        OfflineLocalNotificationType.SCHEDULED_REMINDERS.forEach { type ->
            if (OfflineNotificationPrefs.isTypeEnabled(appCtx, type)) {
                scheduleReminder(appCtx, type, forceReschedule = forceReschedule)
            } else {
                cancelReminder(appCtx, type)
            }
        }
    }

    /**
     * Called when the user toggles the master switch in Notification Preferences.
     */
    fun setMasterEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        OfflineNotificationPrefs.setMasterEnabled(appCtx, enabled)
        if (enabled) {
            ensureNotificationChannels(appCtx)
            syncAllReminderSchedules(appCtx, forceReschedule = false)
        } else {
            cancelAllReminders(appCtx)
        }
    }

    /**
     * Called when the user toggles an individual offline reminder in Notification Preferences.
     */
    fun setReminderTypeEnabled(context: Context, type: OfflineLocalNotificationType, enabled: Boolean) {
        val appCtx = context.applicationContext
        OfflineNotificationPrefs.setTypeEnabled(appCtx, type, enabled)
        if (type == OfflineLocalNotificationType.WELCOME) {
            if (!enabled) {
                cancelDisplayedNotification(appCtx, type)
            }
            return
        }
        if (enabled && OfflineNotificationPrefs.isMasterEnabled(appCtx)) {
            scheduleReminder(appCtx, type, forceReschedule = false)
        } else {
            cancelReminder(appCtx, type)
        }
    }

    /**
     * Schedules a single offline reminder using native AlarmManager (no exact-alarm permission needed).
     * Uses persisted trigger time when still in the future so opening the app repeatedly never resets timers.
     */
    fun scheduleReminder(
        context: Context,
        type: OfflineLocalNotificationType,
        forceReschedule: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (type == OfflineLocalNotificationType.WELCOME) return
        val appCtx = context.applicationContext
        if (!OfflineNotificationPrefs.isTypeEnabled(appCtx, type)) {
            cancelReminder(appCtx, type)
            return
        }

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val existingNext = OfflineNotificationPrefs.getNextTriggerMs(appCtx, type)
        val triggerAtMs = if (!forceReschedule && existingNext > nowMs + 60_000L) {
            existingNext
        } else {
            val lastShown = OfflineNotificationPrefs.getLastShownMs(appCtx, type)
            val delay = if (lastShown > 0L) type.intervalMs else type.initialDelayMs
            nowMs + delay
        }

        OfflineNotificationPrefs.setNextTriggerMs(appCtx, type, triggerAtMs)
        val pendingIntent = buildReminderBroadcastPendingIntent(appCtx, type)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "AlarmManager scheduling restricted for ${type.key}: ${e.message}")
        }
    }

    fun cancelReminder(context: Context, type: OfflineLocalNotificationType) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pendingIntent = buildReminderBroadcastPendingIntent(appCtx, type)
        alarmManager?.cancel(pendingIntent)
        pendingIntent.cancel()
        OfflineNotificationPrefs.clearNextTrigger(appCtx, type)
        cancelDisplayedNotification(appCtx, type)
    }

    fun cancelAllReminders(context: Context) {
        val appCtx = context.applicationContext
        cancelAwayReminder(appCtx)
        OfflineLocalNotificationType.SCHEDULED_REMINDERS.forEach { cancelReminder(appCtx, it) }
        cancelDisplayedNotification(appCtx, OfflineLocalNotificationType.WELCOME)
    }

    fun cancelDisplayedNotification(context: Context, type: OfflineLocalNotificationType) {
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(type.notificationId)
    }

    /**
     * Handles an incoming scheduled AlarmManager broadcast completely offline:
     * 1. Checks user preference + duplicate cooldown + active-feature suppression.
     * 2. Displays the local notification if eligible.
     * 3. Schedules the next future occurrence (never creates loops or network calls).
     */
    fun handleScheduledReminderBroadcast(
        context: Context,
        intent: Intent?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val appCtx = context.applicationContext

        // 1. Handle the 30-minute away-from-app "open feathered" reminder
        if (intent?.getBooleanExtra(EXTRA_IS_AWAY_REMINDER, false) == true) {
            val masterEnabled = OfflineNotificationPrefs.isMasterEnabled(appCtx)
            val isInApp = AppForegroundState.isForeground.value
            val lastAwayShown = OfflineNotificationPrefs.getAwayReminderLastShownMs(appCtx)
            if (!canDeliverAwayReminder(masterEnabled, isInApp, lastAwayShown, nowMs)) {
                OfflineNotificationPrefs.clearAwayReminderNextTrigger(appCtx)
                return false
            }
            val enabledSet = OfflineLocalNotificationType.SCHEDULED_REMINDERS
                .filter { OfflineNotificationPrefs.isTypeEnabled(appCtx, it) }
                .toSet()
            val selectedType = selectNextAwayReminderType(
                rotationIndex = OfflineNotificationPrefs.getAwayRotationIndex(appCtx),
                enabledTypes = enabledSet
            ) ?: return false

            if (!hasNotificationPermission(appCtx)) {
                OfflineNotificationPrefs.clearAwayReminderNextTrigger(appCtx)
                return false
            }
            OfflineNotificationPrefs.markAwayReminderShown(appCtx, selectedType, nowMs)
            return postLocalNotification(appCtx, selectedType)
        }

        // 2. Handle regular staggered periodic reminders (only when user is NOT in the app)
        val typeKey = intent?.getStringExtra(EXTRA_REMINDER_TYPE)
        val type = OfflineLocalNotificationType.fromKey(typeKey) ?: return false
        if (type == OfflineLocalNotificationType.WELCOME) return false

        val enabled = OfflineNotificationPrefs.isTypeEnabled(appCtx, type)
        if (!enabled) {
            cancelReminder(appCtx, type)
            return false
        }

        val lastForType = OfflineNotificationPrefs.getLastShownMs(appCtx, type)
        val lastAny = OfflineNotificationPrefs.getLastAnyScheduledReminderMs(appCtx)
        val isInApp = AppForegroundState.isForeground.value
        val suppressedByActiveUse = isInApp || shouldSuppressBecauseActive(
            type = type,
            isAppInForeground = isInApp,
            currentActiveFeature = activeFeature
        )

        val eligible = !suppressedByActiveUse && canDeliverScheduledReminder(
            type = type,
            isEnabled = enabled,
            lastShownForTypeMs = lastForType,
            lastShownAnyScheduledMs = lastAny,
            nowMs = nowMs
        )

        var delivered = false
        if (eligible && hasNotificationPermission(appCtx)) {
            OfflineNotificationPrefs.markReminderShown(appCtx, type, nowMs)
            delivered = postLocalNotification(appCtx, type)
        }

        // Always schedule the next interval (or defer by 30m if user was actively in the app)
        val nextDelay = if (delivered) {
            type.intervalMs
        } else {
            OfflineNotificationPrefs.AWAY_REMINDER_DELAY_MS
        }
        val nextTrigger = nowMs + nextDelay
        OfflineNotificationPrefs.setNextTriggerMs(appCtx, type, nextTrigger)
        scheduleReminder(appCtx, type, forceReschedule = false, nowMs = nowMs)

        return delivered
    }

    /**
     * Restores all enabled offline reminders after device reboot or app package replacement.
     * Reuses persisted trigger timestamps if still in the future, or schedules a clean staggered future slot.
     */
    fun restoreSchedulesAfterReboot(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appCtx = context.applicationContext
        ensureNotificationChannels(appCtx)
        if (!OfflineNotificationPrefs.isMasterEnabled(appCtx)) return

        val savedAwayTrigger = OfflineNotificationPrefs.getAwayReminderNextTriggerMs(appCtx)
        if (savedAwayTrigger > nowMs + 60_000L) {
            scheduleAwayReminder(appCtx, savedAwayTrigger)
        }

        OfflineLocalNotificationType.SCHEDULED_REMINDERS.forEach { type ->
            if (OfflineNotificationPrefs.isTypeEnabled(appCtx, type)) {
                val savedTrigger = OfflineNotificationPrefs.getNextTriggerMs(appCtx, type)
                if (savedTrigger > nowMs + 60_000L) {
                    scheduleReminder(appCtx, type, forceReschedule = false, nowMs = nowMs)
                } else {
                    // Missed while powered off: reschedule cleanly with staggered offset so reboot never causes a notification flood
                    scheduleReminder(appCtx, type, forceReschedule = true, nowMs = nowMs)
                }
            }
        }
    }

    /**
     * Posts a branded FEATHERED local notification using the existing app icon and logo.
     */
    internal fun postLocalNotification(
        context: Context,
        type: OfflineLocalNotificationType
    ): Boolean {
        val appCtx = context.applicationContext
        ensureNotificationChannels(appCtx)
        if (!hasNotificationPermission(appCtx)) return false

        val channelId = if (type == OfflineLocalNotificationType.WELCOME) {
            WELCOME_CHANNEL_ID
        } else {
            REMINDERS_CHANNEL_ID
        }

        val tapIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TARGET, type.targetFeature)
            putExtra(EXTRA_REMINDER_TYPE, type.key)
        }

        val contentPendingIntent = PendingIntent.getActivity(
            appCtx,
            type.notificationId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = runCatching {
            BitmapFactory.decodeResource(appCtx.resources, R.drawable.app_icon)
                ?: BitmapFactory.decodeResource(appCtx.resources, R.drawable.ic_feathered_splash_logo)
        }.getOrNull()

        val builder = NotificationCompat.Builder(appCtx, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setColor(FEATHERED_BRAND_BLUE)
            .setContentTitle(type.title)
            .setContentText(type.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(type.message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)

        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        return try {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false
            // Using fixed deterministic notificationId per type guarantees zero duplicate stacked alerts
            nm.notify(type.notificationId, builder.build())
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission rejected when posting ${type.key}: ${e.message}")
            false
        }
    }

    private fun buildReminderBroadcastPendingIntent(
        context: Context,
        type: OfflineLocalNotificationType
    ): PendingIntent {
        val intent = Intent(context, OfflineReminderReceiver::class.java).apply {
            action = ACTION_SHOW_OFFLINE_REMINDER
            putExtra(EXTRA_REMINDER_TYPE, type.key)
        }
        return PendingIntent.getBroadcast(
            context,
            type.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildAwayReminderPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, OfflineReminderReceiver::class.java).apply {
            action = ACTION_SHOW_OFFLINE_REMINDER
            putExtra(EXTRA_IS_AWAY_REMINDER, true)
        }
        return PendingIntent.getBroadcast(
            context,
            AWAY_REMINDER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun extractNavTargetFromIntent(intent: Intent?): String? {
        return intent?.getStringExtra(EXTRA_NAV_TARGET)?.takeIf { it.isNotBlank() }
    }

    fun clearNavTargetExtras(intent: Intent?) {
        intent?.removeExtra(EXTRA_NAV_TARGET)
        intent?.removeExtra(EXTRA_REMINDER_TYPE)
    }
}
