package com.unera.social

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.unera.social.data.AppForegroundState
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.FeedDiskCache

/**
 * FeatheredApplication - Registers the global persistent Coil ImageLoader ("cache forever"),
 * initializes the persistent feed JSON disk cache, and tracks process foreground/background
 * state so heartbeats and background polling loops pause automatically when backgrounded.
 */
class FeatheredApplication : Application(), ImageLoaderFactory {

    private var startedActivityCount = 0

    override fun onCreate() {
        super.onCreate()
        FeedDiskCache.init(this)
        com.unera.social.notifications.OfflineLocalNotificationManager.ensureNotificationChannels(this)
        com.unera.social.notifications.OfflineLocalNotificationManager.syncAllReminderSchedules(this, forceReschedule = false)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) {
                startedActivityCount += 1
                if (startedActivityCount > 0) {
                    AppForegroundState.setForeground(true)
                }
            }

            override fun onActivityResumed(activity: Activity) {
                AppForegroundState.setForeground(true)
            }

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                if (startedActivityCount == 0 && !activity.isChangingConfigurations) {
                    AppForegroundState.setForeground(false)
                    com.unera.social.notifications.OfflineLocalNotificationManager.onAppBackgrounded(
                        this@FeatheredApplication
                    )
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun newImageLoader(): ImageLoader {
        return FeatheredMediaCache.getImageLoader(this)
    }
}
