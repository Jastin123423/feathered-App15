package com.unera.social.ui.components

import com.unera.social.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Feeling3DResolutionTest {

    @Test
    fun resolvesAllRegistered3DFeelingsFromWireValue() {
        for (option in POST_FEELING_OPTIONS) {
            val parsed = resolvePostFeeling(option.wireValue)
            assertNotNull("Expected feeling to resolve: ${option.wireValue}", parsed)
            assertEquals(option.id, parsed!!.option.id)
            assertEquals(option.label, parsed.label)
            assertTrue("Expected valid drawable res for ${option.id}", parsed.option.drawableRes != 0)
        }
    }

    @Test
    fun resolvesLegacyWireValuesAndStripsPrefixAndEmoji() {
        val excited = resolvePostFeeling("Excited 🚀")
        assertNotNull(excited)
        assertEquals("excited", excited!!.option.id)
        assertEquals("Excited", excited.label)
        assertEquals(R.drawable.feeling_3d_excited, excited.option.drawableRes)

        val prefixed = resolvePostFeeling("is feeling Loved ❤️")
        assertNotNull(prefixed)
        assertEquals("loved", prefixed!!.option.id)
        assertEquals("Loved", prefixed.label)
        assertEquals(R.drawable.reaction_love, prefixed.option.drawableRes)
        assertTrue(prefixed.option.isAnimatedGif)

        val sad = resolvePostFeeling("feeling Sad 😢")
        assertNotNull(sad)
        assertEquals("sad", sad!!.option.id)
        assertEquals("Sad", sad.label)
        assertEquals(R.drawable.reaction_sad, sad.option.drawableRes)
    }

    @Test
    fun ignoresNullBlankAndUndefinedValues() {
        assertNull(resolvePostFeeling(null))
        assertNull(resolvePostFeeling(""))
        assertNull(resolvePostFeeling("   "))
        assertNull(resolvePostFeeling("null"))
        assertNull(resolvePostFeeling("undefined"))
    }

    @Test
    fun fallsBackGracefullyForCustomFeelingLabels() {
        val custom = resolvePostFeeling("Inspired ✨")
        assertNotNull(custom)
        assertEquals("Inspired", custom!!.label)
        assertTrue(custom.option.drawableRes != 0)
    }
}
