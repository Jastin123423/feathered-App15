package com.unera.social.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restores locally scheduled offline reminders after device restart or app update.
 * Completely offline — zero network or API calls.
 */
class OfflineNotificationBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        if (!supported) return

        OfflineLocalNotificationManager.restoreSchedulesAfterReboot(context)
    }
}
