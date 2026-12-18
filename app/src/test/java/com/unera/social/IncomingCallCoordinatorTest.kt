package com.unera.social

import com.unera.social.service.IncomingCallCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingCallCoordinatorTest {

    @Test
    fun fcmCallPayload_detectsVideoCallWhenTypeIsIncomingCallAndCallTypeIsVideo() {
        val videoData = mapOf(
            "type" to "incoming_call",
            "call_id" to "call_501",
            "caller_id" to "88",
            "caller_name" to "Juma",
            "call_type" to "video"
        )
        assertTrue(IncomingCallCoordinator.isIncomingCallFcmPayload(videoData))
        assertFalse(IncomingCallCoordinator.isCallCancellationFcmPayload(videoData))

        val parsed = IncomingCallCoordinator.parseIncomingCallFromFcm(videoData)
        assertNotNull(parsed)
        assertEquals("call_501", parsed?.id)
        assertEquals(88L, parsed?.callerId)
        assertEquals("Juma", parsed?.callerName)
        assertEquals("video", parsed?.callType)
    }

    @Test
    fun fcmCallPayload_detectsVoiceCallAndImplicitCallIdRingingPayload() {
        val voiceData = mapOf(
            "callId" to "call_777",
            "callerId" to "19",
            "callerName" to "Neema",
            "mode" to "audio",
            "status" to "ringing"
        )
        assertTrue(IncomingCallCoordinator.isIncomingCallFcmPayload(voiceData))
        val parsed = IncomingCallCoordinator.parseIncomingCallFromFcm(voiceData)
        assertNotNull(parsed)
        assertEquals("call_777", parsed?.id)
        assertEquals(19L, parsed?.callerId)
        assertEquals("Neema", parsed?.callerName)
        assertEquals("voice", parsed?.callType)
    }

    @Test
    fun fcmCallPayload_detectsCancellationsAndEndedStatuses() {
        val cancelByType = mapOf(
            "type" to "call_cancelled",
            "call_id" to "call_501"
        )
        assertFalse(IncomingCallCoordinator.isIncomingCallFcmPayload(cancelByType))
        assertTrue(IncomingCallCoordinator.isCallCancellationFcmPayload(cancelByType))
        assertEquals("call_501", IncomingCallCoordinator.extractCallIdFromFcm(cancelByType))

        val cancelByStatus = mapOf(
            "call_id" to "call_502",
            "status" to "missed"
        )
        assertFalse(IncomingCallCoordinator.isIncomingCallFcmPayload(cancelByStatus))
        assertTrue(IncomingCallCoordinator.isCallCancellationFcmPayload(cancelByStatus))
    }

    @Test
    fun regularSocialFcm_isNotTreatedAsIncomingCall() {
        val commentData = mapOf(
            "type" to "comment",
            "entityType" to "post",
            "entityId" to "999",
            "actorId" to "15"
        )
        assertFalse(IncomingCallCoordinator.isIncomingCallFcmPayload(commentData))
        assertFalse(IncomingCallCoordinator.isCallCancellationFcmPayload(commentData))
        assertNull(IncomingCallCoordinator.parseIncomingCallFromFcm(commentData))
    }

    @Test
    fun callSignalClassification_recognizesAcceptDeclineAndTerminalVariants() {
        listOf("accept", "Accepted", "answer", "answered", "active", "connected", "pickup", "ongoing").forEach {
            assertTrue("Expected $it to be accept signal", IncomingCallCoordinator.isAcceptSignalType(it))
            assertFalse(IncomingCallCoordinator.isDeclineSignalType(it))
            assertFalse(IncomingCallCoordinator.isTerminalSignalType(it))
        }

        listOf("decline", "declined", "reject", "rejected", "busy").forEach {
            assertTrue("Expected $it to be decline signal", IncomingCallCoordinator.isDeclineSignalType(it))
            assertFalse(IncomingCallCoordinator.isAcceptSignalType(it))
        }

        listOf("hangup", "cancel", "cancelled", "canceled", "ended", "missed", "completed", "timeout").forEach {
            assertTrue("Expected $it to be terminal signal", IncomingCallCoordinator.isTerminalSignalType(it))
            assertFalse(IncomingCallCoordinator.isAcceptSignalType(it))
        }

        assertFalse(IncomingCallCoordinator.isAcceptSignalType("ringing"))
        assertFalse(IncomingCallCoordinator.isDeclineSignalType("ringing"))
        assertFalse(IncomingCallCoordinator.isTerminalSignalType("ringing"))
    }
}
