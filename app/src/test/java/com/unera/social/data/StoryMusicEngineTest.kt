package com.unera.social.data

import androidx.media3.common.C
import com.unera.social.model.Story
import com.unera.social.model.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryMusicEngineTest {

    @Test
    fun resolveStoryMusicStartMs_defaultsTo20SecondsWhenUnsetOrZero() {
        assertEquals(20_000L, StoryMusicEngine.resolveStoryMusicStartMs(0))
        assertEquals(20_000L, StoryMusicEngine.resolveStoryMusicStartMs(-5))
        assertEquals(20_000L, StoryMusicEngine.resolveStoryMusicStartMs(20))
    }

    @Test
    fun resolveStoryMusicStartMs_respectsExplicitPositiveOffset() {
        assertEquals(35_000L, StoryMusicEngine.resolveStoryMusicStartMs(35, trackDurationMs = 180_000L))
    }

    @Test
    fun resolveStoryMusicStartMs_fallsBackToZeroForShortClipsUnder20Seconds() {
        assertEquals(0L, StoryMusicEngine.resolveStoryMusicStartMs(20, trackDurationMs = 12_000L))
        assertEquals(0L, StoryMusicEngine.resolveStoryMusicStartMs(0, trackDurationMs = 20_500L))
        assertEquals(20_000L, StoryMusicEngine.resolveStoryMusicStartMs(0, trackDurationMs = 25_000L))
        assertEquals(20_000L, StoryMusicEngine.resolveStoryMusicStartMs(0, trackDurationMs = C.TIME_UNSET))
    }

    @Test
    fun resolveStoryMusicUrl_normalizesAbsoluteRelativeAndLocalUris() {
        assertEquals("", StoryMusicEngine.resolveStoryMusicUrl(null))
        assertEquals("", StoryMusicEngine.resolveStoryMusicUrl("   "))
        assertEquals(
            "https://cdn.example.com/song.mp3",
            StoryMusicEngine.resolveStoryMusicUrl("https://cdn.example.com/song.mp3")
        )
        assertEquals(
            "content://media/external/audio/123",
            StoryMusicEngine.resolveStoryMusicUrl("content://media/external/audio/123")
        )
        assertEquals(
            "https://featheredsocial.site/uploads/track.mp3",
            StoryMusicEngine.resolveStoryMusicUrl("/uploads/track.mp3")
        )
        assertEquals(
            "https://featheredsocial.site/uploads/track.mp3",
            StoryMusicEngine.resolveStoryMusicUrl("uploads/track.mp3")
        )
    }

    @Test
    fun findNextStoryForPreload_prefersNextStoryOfSameAuthorThenNextInTray() {
        val alice = User(id = 1L, name = "Alice", username = "alice")
        val bob = User(id = 2L, name = "Bob", username = "bob")
        val s1 = Story(id = 10L, author = alice, musicUrl = "https://cdn.example.com/1.mp3")
        val s2 = Story(id = 11L, author = bob, musicUrl = "https://cdn.example.com/2.mp3")
        val s3 = Story(id = 12L, author = alice, musicUrl = "https://cdn.example.com/3.mp3")

        val all = listOf(s1, s2, s3)
        // Next story of same author (Alice) is s3
        assertEquals(12L, StoryMusicEngine.findNextStoryForPreload(s1, all)?.id)
        // After Alice's last story (s3), nothing comes after s3 in tray
        assertNull(StoryMusicEngine.findNextStoryForPreload(s3, all))
        // After Bob's only story (s2), next in tray is s3
        assertEquals(12L, StoryMusicEngine.findNextStoryForPreload(s2, all)?.id)
    }
}
