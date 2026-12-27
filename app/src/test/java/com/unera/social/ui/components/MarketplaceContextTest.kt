package com.unera.social.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketplaceContextTest {

    @Test
    fun getProductData_withLongAndInt_doesNotRecurseAndReturnsExpectedProduct() {
        val expected = MarketplaceProductData(
            price = 250000.0,
            location = "Dar es Salaam",
            currency = "TZS",
            title = "Samsung Galaxy A54",
            imageUrl = "https://example.com/phone.jpg"
        )
        val context = MarketplaceContext(
            getProductData = { id -> if (id == 42L) expected else null }
        )

        assertEquals(expected, context.getProductData(42L))
        assertEquals(expected, context.getProductData(42))
        assertNull(context.getProductData(99L))
        assertNull(context.getProductData(99))
    }

    @Test
    fun onViewProduct_withLongAndInt_doesNotRecurseAndInvokesCallback() {
        val seenIds = mutableListOf<Long>()
        val context = MarketplaceContext(
            onViewProduct = { id -> seenIds.add(id) }
        )

        context.onViewProduct(42L)
        context.onViewProduct(7)

        assertEquals(listOf(42L, 7L), seenIds)
    }

    @Test
    fun productTagHelpers_extractIdAndStripTagCleanly() {
        val defaultMessage = "Hello, I am interested in \"MacBook Air\". Is it still available? [product:128]"

        assertEquals(128L, ChatMessageUtils.extractProductId(defaultMessage))
        assertEquals(
            "Hello, I am interested in \"MacBook Air\". Is it still available?",
            ChatMessageUtils.stripProductTag(defaultMessage)
        )
        assertNull(ChatMessageUtils.extractProductId("Plain chat message"))
        assertEquals("Plain chat message", ChatMessageUtils.stripProductTag("Plain chat message"))
    }

    @Test
    fun callPreviewDetection_doesNotMisclassifyProductMessageMentioningCall() {
        val msg = "Please call me if this phone is still available [product:42]"
        assertFalse(ChatMessageUtils.isCallPreviewText(msg))
        assertTrue(ChatMessageUtils.isCallPreviewText("Missed voice call"))
        assertTrue(ChatMessageUtils.isCallPreviewText("📞 Video call"))
    }
}
