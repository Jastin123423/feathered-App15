package com.unera.social

import com.unera.social.data.FcmTokenManager
import com.unera.social.model.Notification
import com.unera.social.model.NotificationType
import com.unera.social.model.User
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class NotificationsSystemTest {

    private class FakeRegistrationStore(
        private val deviceId: String = "android_device_1"
    ) : FcmTokenManager.RegistrationStore {
        private var savedUserId: String? = null
        private var savedToken: String? = null

        override fun getRegisteredUserId(): String? = savedUserId
        override fun getRegisteredToken(): String? = savedToken
        override fun saveRegistration(userId: String, token: String) {
            savedUserId = userId
            savedToken = token
        }
        override fun getDeviceId(): String = deviceId
    }

    @Test
    fun testNotificationModelAndTypes() {
        val user = User(id = 9L, name = "Jane Doe", username = "@janedoe")
        val notif = Notification(
            id = "109",
            user = user,
            content = "followed you",
            type = NotificationType.FOLLOW,
            isRead = false,
            rawType = "follow",
            entityType = "profile",
            entityId = 1L
        )

        assertEquals("109", notif.id)
        assertEquals(9L, notif.user.id)
        assertEquals("Jane Doe", notif.user.name)
        assertEquals(NotificationType.FOLLOW, notif.type)
        assertFalse(notif.isRead)
        assertEquals(1L, notif.entityId)
    }

    @Test
    fun testUtcDateParsingLogic() {
        val dateStr = "2026-11-08 20:54:27"
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = sdf.parse(dateStr)
        assertNotNull(date)
        assertTrue(date!!.time > 0L)
    }

    @Test
    fun testRelativeTimeCalculation() {
        val now = System.currentTimeMillis()
        val tenMinutesAgo = now - 10 * 60 * 1000L
        val diffMinutes = (now - tenMinutesAgo) / (60 * 1000L)
        assertEquals(10L, diffMinutes)
    }

    @Test
    fun fcmRegistration_skipsDuplicateRegistrationForSameUserAndDevice() = runBlocking {
        val store = FakeRegistrationStore("android_test_device")
        val mutex = Mutex()
        var networkCalls = 0

        val first = FcmTokenManager.registerIfNeeded("42", "fcm_token_1", store, mutex) { deviceId ->
            assertEquals("android_test_device", deviceId)
            networkCalls++
            true
        }
        val secondOnRestart = FcmTokenManager.registerIfNeeded("42", "fcm_token_1", store, mutex) {
            networkCalls++
            true
        }
        val thirdOnReloginSameAccount = FcmTokenManager.registerIfNeeded("42", "fcm_token_1", store, mutex) {
            networkCalls++
            true
        }

        assertTrue(first)
        assertFalse(secondOnRestart)
        assertFalse(thirdOnReloginSameAccount)
        assertEquals(1, networkCalls)
    }

    @Test
    fun fcmRegistration_reregistersOnAccountSwitchOrTokenRotationAndRetriesOnFailure() = runBlocking {
        val store = FakeRegistrationStore("android_test_device")
        val mutex = Mutex()
        var networkCalls = 0
        var shouldSucceed = false

        val failedAttempt = FcmTokenManager.registerIfNeeded("42", "fcm_token_1", store, mutex) {
            networkCalls++
            shouldSucceed
        }
        assertFalse(failedAttempt)
        assertEquals(1, networkCalls)

        shouldSucceed = true
        val retryAfterFailure = FcmTokenManager.registerIfNeeded("42", "fcm_token_1", store, mutex) {
            networkCalls++
            true
        }
        val switchedAccount = FcmTokenManager.registerIfNeeded("99", "fcm_token_1", store, mutex) {
            networkCalls++
            true
        }
        val rotatedToken = FcmTokenManager.registerIfNeeded("99", "fcm_token_2", store, mutex) {
            networkCalls++
            true
        }

        assertTrue(retryAfterFailure)
        assertTrue(switchedAccount)
        assertTrue(rotatedToken)
        assertEquals(4, networkCalls)
    }
}
