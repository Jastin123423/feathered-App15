package com.unera.social.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineLocalNotificationTest {

    @Test
    fun exactTitlesAndMessagesMatchSpecification() {
        assertEquals("FEATHERED", OfflineLocalNotificationType.WELCOME.title)
        assertEquals(
            "Hello! Welcome back to FEATHERED. Discover what's happening today.",
            OfflineLocalNotificationType.WELCOME.message
        )

        assertEquals("FEATHERED", OfflineLocalNotificationType.NEW_POSTS.title)
        assertEquals(
            "You have new posts to look at! Open FEATHERED and discover what's happening.",
            OfflineLocalNotificationType.NEW_POSTS.message
        )

        assertEquals("FEATHERED", OfflineLocalNotificationType.NOTIFICATIONS.title)
        assertEquals(
            "You have notifications to look at! Open FEATHERED and catch up.",
            OfflineLocalNotificationType.NOTIFICATIONS.message
        )

        assertEquals("FEATHERED", OfflineLocalNotificationType.MESSAGES.title)
        assertEquals(
            "You may have messages waiting for your reply. Open FEATHERED and catch up!",
            OfflineLocalNotificationType.MESSAGES.message
        )

        assertEquals("FEATHERED", OfflineLocalNotificationType.FRIEND_DISCOVERY.title)
        assertEquals(
            "You have new friend suggestions! Connect with people and grow your network.",
            OfflineLocalNotificationType.FRIEND_DISCOVERY.message
        )
    }

    @Test
    fun notificationIdsKeysAndRequestCodesAreUniqueAndIsolated() {
        val entries = OfflineLocalNotificationType.entries
        assertEquals(5, entries.size)
        assertEquals(5, entries.map { it.notificationId }.toSet().size)
        assertEquals(5, entries.map { it.requestCode }.toSet().size)
        assertEquals(5, entries.map { it.key }.toSet().size)

        // Ensure IDs live in the isolated 9101..9199 range away from existing FCM/call/upload IDs
        entries.forEach { type ->
            assertTrue(type.notificationId in 9101..9199)
            assertEquals(type, OfflineLocalNotificationType.fromKey(type.key))
        }
        assertNull(OfflineLocalNotificationType.fromKey(null))
        assertNull(OfflineLocalNotificationType.fromKey("unknown_key"))

        // Scheduled reminders must exclude WELCOME (which triggers on app open only)
        assertEquals(4, OfflineLocalNotificationType.SCHEDULED_REMINDERS.size)
        assertFalse(OfflineLocalNotificationType.SCHEDULED_REMINDERS.contains(OfflineLocalNotificationType.WELCOME))
    }

    @Test
    fun welcomeNotificationTriggersAtMostOncePerCalendarDay() {
        // First open of the day
        assertTrue(
            OfflineLocalNotificationManager.canDeliverWelcomeNotification(
                isEnabled = true,
                lastShownDay = null,
                todayDay = "2026-12-26"
            )
        )

        // Second open on the exact same day -> blocked
        assertFalse(
            OfflineLocalNotificationManager.canDeliverWelcomeNotification(
                isEnabled = true,
                lastShownDay = "2026-12-26",
                todayDay = "2026-12-26"
            )
        )

        // Next calendar day -> allowed again
        assertTrue(
            OfflineLocalNotificationManager.canDeliverWelcomeNotification(
                isEnabled = true,
                lastShownDay = "2026-12-26",
                todayDay = "2026-12-27"
            )
        )

        // Disabled by user -> blocked even on a new day
        assertFalse(
            OfflineLocalNotificationManager.canDeliverWelcomeNotification(
                isEnabled = false,
                lastShownDay = null,
                todayDay = "2026-12-27"
            )
        )
    }

    @Test
    fun scheduledReminderPreventsDuplicatesAndBackToBackBursts() {
        val hourMs = 60L * 60L * 1000L
        val baseNow = 1_760_000_000_000L

        // First-ever trigger -> allowed
        assertTrue(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isEnabled = true,
                lastShownForTypeMs = 0L,
                lastShownAnyScheduledMs = 0L,
                nowMs = baseNow
            )
        )

        // Same reminder triggered again within its minCooldownMs -> blocked
        assertFalse(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isEnabled = true,
                lastShownForTypeMs = baseNow - (2L * hourMs),
                lastShownAnyScheduledMs = baseNow - (2L * hourMs),
                nowMs = baseNow
            )
        )

        // Different reminder triggered too soon after another reminder (< 90 min global guard) -> blocked
        assertFalse(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.MESSAGES,
                isEnabled = true,
                lastShownForTypeMs = 0L,
                lastShownAnyScheduledMs = baseNow - (30L * 60L * 1000L),
                nowMs = baseNow
            )
        )

        // Different reminder after global spacing guard (>= 90 min) -> allowed
        assertTrue(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.MESSAGES,
                isEnabled = true,
                lastShownForTypeMs = 0L,
                lastShownAnyScheduledMs = baseNow - (2L * hourMs),
                nowMs = baseNow
            )
        )

        // Same reminder after cooldown + global spacing -> allowed
        assertTrue(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isEnabled = true,
                lastShownForTypeMs = baseNow - (12L * hourMs),
                lastShownAnyScheduledMs = baseNow - (12L * hourMs),
                nowMs = baseNow
            )
        )

        // Disabled reminder -> always blocked
        assertFalse(
            OfflineLocalNotificationManager.canDeliverScheduledReminder(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isEnabled = false,
                lastShownForTypeMs = 0L,
                lastShownAnyScheduledMs = 0L,
                nowMs = baseNow
            )
        )
    }

    @Test
    fun suppressesRemindersWhileUserIsActivelyUsingRelevantFeature() {
        // Actively viewing feed/stories/reels -> suppress NEW_POSTS only
        assertTrue(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isAppInForeground = true,
                currentActiveFeature = "feed"
            )
        )
        assertTrue(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.NEW_POSTS,
                isAppInForeground = true,
                currentActiveFeature = "reels"
            )
        )
        assertFalse(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.MESSAGES,
                isAppInForeground = true,
                currentActiveFeature = "feed"
            )
        )

        // Actively viewing notifications -> suppress NOTIFICATIONS
        assertTrue(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.NOTIFICATIONS,
                isAppInForeground = true,
                currentActiveFeature = "notifications"
            )
        )

        // Actively viewing messages -> suppress MESSAGES
        assertTrue(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.MESSAGES,
                isAppInForeground = true,
                currentActiveFeature = "messages"
            )
        )

        // Actively viewing discover people -> suppress FRIEND_DISCOVERY
        assertTrue(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.FRIEND_DISCOVERY,
                isAppInForeground = true,
                currentActiveFeature = "discover_people"
            )
        )

        // App in background -> never suppress scheduled reminders
        assertFalse(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.MESSAGES,
                isAppInForeground = false,
                currentActiveFeature = "messages"
            )
        )

        // WELCOME is never suppressed by active screen
        assertFalse(
            OfflineLocalNotificationManager.shouldSuppressBecauseActive(
                type = OfflineLocalNotificationType.WELCOME,
                isAppInForeground = true,
                currentActiveFeature = "feed"
            )
        )
    }
}
