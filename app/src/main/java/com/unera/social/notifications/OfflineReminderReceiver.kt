package com.unera.social.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives locally scheduled AlarmManager broadcasts and triggers offline-only reminders.
 * Never performs any network request.
 */
class OfflineReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != OfflineLocalNotificationManager.ACTION_SHOW_OFFLINE_REMINDER) return
        OfflineLocalNotificationManager.handleScheduledReminderBroadcast(context, intent)
    }
}
