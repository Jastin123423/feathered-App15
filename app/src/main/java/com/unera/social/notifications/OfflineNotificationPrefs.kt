package com.unera.social.notifications

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exact offline-only local notification definitions for FEATHERED.
 * None of these types ever perform network/API/Firebase requests.
 */
enum class OfflineLocalNotificationType(
    val key: String,
    val notificationId: Int,
    val requestCode: Int,
    val title: String,
    val message: String,
    val targetFeature: String,
    val intervalMs: Long,
    val initialDelayMs: Long,
    val minCooldownMs: Long
) {
    WELCOME(
        key = "welcome",
        notificationId = 9101,
        requestCode = 9201,
        title = "feathered",
        message = "Hello! Welcome back to feathered. Discover what's happening today.",
        targetFeature = "feed",
        intervalMs = 24L * 60L * 60L * 1000L,
        initialDelayMs = 0L,
        minCooldownMs = 20L * 60L * 60L * 1000L
    ),
    NEW_POSTS(
        key = "new_posts",
        notificationId = 9102,
        requestCode = 9202,
        title = "feathered",
        message = "New posts are waiting for you! Open feathered to engage with new posts.",
        targetFeature = "feed",
        intervalMs = 12L * 60L * 60L * 1000L, // Every 12 hours
        initialDelayMs = 4L * 60L * 60L * 1000L, // Staggered +4h
        minCooldownMs = 10L * 60L * 60L * 1000L
    ),
    NOTIFICATIONS(
        key = "notifications",
        notificationId = 9103,
        requestCode = 9203,
        title = "feathered",
        message = "You have notifications to look at! Open feathered and catch up.",
        targetFeature = "notifications",
        intervalMs = 18L * 60L * 60L * 1000L, // Every 18 hours
        initialDelayMs = 8L * 60L * 60L * 1000L, // Staggered +8h
        minCooldownMs = 15L * 60L * 60L * 1000L
    ),
    MESSAGES(
        key = "messages",
        notificationId = 9104,
        requestCode = 9204,
        title = "feathered",
        message = "You may have messages waiting for your reply. Open feathered and catch up!",
        targetFeature = "messages",
        intervalMs = 16L * 60L * 60L * 1000L, // Every 16 hours
        initialDelayMs = 12L * 60L * 60L * 1000L, // Staggered +12h
        minCooldownMs = 14L * 60L * 60L * 1000L
    ),
    FRIEND_DISCOVERY(
        key = "friend_discovery",
        notificationId = 9105,
        requestCode = 9205,
        title = "feathered",
        message = "You have new friend suggestions! Connect with people and grow your network.",
        targetFeature = "discover_people",
        intervalMs = 24L * 60L * 60L * 1000L, // Every 24 hours
        initialDelayMs = 20L * 60L * 60L * 1000L, // Staggered +20h
        minCooldownMs = 20L * 60L * 60L * 1000L
    );

    companion object {
        val SCHEDULED_REMINDERS: List<OfflineLocalNotificationType> = listOf(
            NEW_POSTS,
            NOTIFICATIONS,
            MESSAGES,
            FRIEND_DISCOVERY
        )

        fun fromKey(key: String?): OfflineLocalNotificationType? {
            if (key.isNullOrBlank()) return null
            return entries.firstOrNull { it.key == key }
        }
    }
}

/**
 * Pure local SharedPreferences storage for offline notification preferences,
 * daily welcome tracking, 30-minute away-from-app reminders, duplicate-delivery cooldowns,
 * and persisted schedules. Works 100% offline with no network or database dependency.
 */
object OfflineNotificationPrefs {

    private const val PREFS_NAME = "feathered_offline_local_notifications"
    private const val KEY_MASTER_ENABLED = "offline_reminders_master_enabled"
    private const val KEY_WELCOME_LAST_DAY = "welcome_last_shown_day"
    private const val KEY_LAST_ANY_SCHEDULED_MS = "last_any_scheduled_reminder_ms"
    private const val KEY_AWAY_NEXT_TRIGGER_MS = "away_30m_next_trigger_ms"
    private const val KEY_AWAY_LAST_SHOWN_MS = "away_30m_last_shown_ms"
    private const val KEY_AWAY_ROTATION_INDEX = "away_30m_rotation_index"
    private const val PREFIX_TYPE_ENABLED = "enabled_"
    private const val PREFIX_LAST_SHOWN_MS = "last_shown_ms_"
    private const val PREFIX_NEXT_TRIGGER_MS = "next_trigger_ms_"

    // 30-minute away-from-app trigger for reminders that ask the user to open feathered
    const val AWAY_REMINDER_DELAY_MS = 30L * 60L * 1000L
    const val MIN_AWAY_REMINDER_COOLDOWN_MS = 25L * 60L * 1000L

    // Minimum gap between any two different periodic scheduled engagement reminders (90 minutes)
    const val MIN_GLOBAL_REMINDER_SPACING_MS = 90L * 60L * 1000L

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isMasterEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_MASTER_ENABLED, true)
    }

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MASTER_ENABLED, enabled).apply()
    }

    fun isTypeEnabled(context: Context, type: OfflineLocalNotificationType): Boolean {
        if (!isMasterEnabled(context)) return false
        return prefs(context).getBoolean("$PREFIX_TYPE_ENABLED${type.key}", true)
    }

    fun isTypeIndividuallyEnabled(context: Context, type: OfflineLocalNotificationType): Boolean {
        return prefs(context).getBoolean("$PREFIX_TYPE_ENABLED${type.key}", true)
    }

    fun setTypeEnabled(context: Context, type: OfflineLocalNotificationType, enabled: Boolean) {
        prefs(context).edit().putBoolean("$PREFIX_TYPE_ENABLED${type.key}", enabled).apply()
    }

    fun todayKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(nowMs))
    }

    fun getWelcomeLastShownDay(context: Context): String? {
        return prefs(context).getString(KEY_WELCOME_LAST_DAY, null)
    }

    fun hasShownWelcomeToday(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        return getWelcomeLastShownDay(context) == todayKey(nowMs)
    }

    fun markWelcomeShownToday(context: Context, nowMs: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putString(KEY_WELCOME_LAST_DAY, todayKey(nowMs))
            .putLong("$PREFIX_LAST_SHOWN_MS${OfflineLocalNotificationType.WELCOME.key}", nowMs)
            .apply()
    }

    fun getLastShownMs(context: Context, type: OfflineLocalNotificationType): Long {
        return prefs(context).getLong("$PREFIX_LAST_SHOWN_MS${type.key}", 0L)
    }

    fun markReminderShown(context: Context, type: OfflineLocalNotificationType, nowMs: Long = System.currentTimeMillis()) {
        val editor = prefs(context).edit()
            .putLong("$PREFIX_LAST_SHOWN_MS${type.key}", nowMs)
        if (type != OfflineLocalNotificationType.WELCOME) {
            editor.putLong(KEY_LAST_ANY_SCHEDULED_MS, nowMs)
        }
        editor.apply()
    }

    fun getLastAnyScheduledReminderMs(context: Context): Long {
        return prefs(context).getLong(KEY_LAST_ANY_SCHEDULED_MS, 0L)
    }

    fun getNextTriggerMs(context: Context, type: OfflineLocalNotificationType): Long {
        return prefs(context).getLong("$PREFIX_NEXT_TRIGGER_MS${type.key}", 0L)
    }

    fun setNextTriggerMs(context: Context, type: OfflineLocalNotificationType, triggerAtMs: Long) {
        prefs(context).edit().putLong("$PREFIX_NEXT_TRIGGER_MS${type.key}", triggerAtMs).apply()
    }

    fun clearNextTrigger(context: Context, type: OfflineLocalNotificationType) {
        prefs(context).edit().remove("$PREFIX_NEXT_TRIGGER_MS${type.key}").apply()
    }

    fun getAwayReminderNextTriggerMs(context: Context): Long {
        return prefs(context).getLong(KEY_AWAY_NEXT_TRIGGER_MS, 0L)
    }

    fun setAwayReminderNextTriggerMs(context: Context, triggerAtMs: Long) {
        prefs(context).edit().putLong(KEY_AWAY_NEXT_TRIGGER_MS, triggerAtMs).apply()
    }

    fun clearAwayReminderNextTrigger(context: Context) {
        prefs(context).edit().remove(KEY_AWAY_NEXT_TRIGGER_MS).apply()
    }

    fun getAwayReminderLastShownMs(context: Context): Long {
        return prefs(context).getLong(KEY_AWAY_LAST_SHOWN_MS, 0L)
    }

    fun markAwayReminderShown(context: Context, type: OfflineLocalNotificationType, nowMs: Long = System.currentTimeMillis()) {
        val nextIndex = (getAwayRotationIndex(context) + 1) % OfflineLocalNotificationType.SCHEDULED_REMINDERS.size
        prefs(context).edit()
            .putLong(KEY_AWAY_LAST_SHOWN_MS, nowMs)
            .putLong("$PREFIX_LAST_SHOWN_MS${type.key}", nowMs)
            .putLong(KEY_LAST_ANY_SCHEDULED_MS, nowMs)
            .putInt(KEY_AWAY_ROTATION_INDEX, nextIndex)
            .remove(KEY_AWAY_NEXT_TRIGGER_MS)
            .apply()
    }

    fun getAwayRotationIndex(context: Context): Int {
        return prefs(context).getInt(KEY_AWAY_ROTATION_INDEX, 0).coerceAtLeast(0)
    }
}
