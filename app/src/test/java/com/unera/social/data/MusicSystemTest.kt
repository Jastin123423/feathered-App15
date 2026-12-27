package com.unera.social.data

import com.unera.social.model.Song
import com.unera.social.model.SongStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSystemTest {

    private fun sampleSong(
        id: String,
        uploaderId: Long = 10L,
        plays: Long = 0L,
        likes: Long = 0L,
        downloads: Long = 0L
    ): Song = Song(
        id = id,
        title = "Track $id",
        artist = "Artist $id",
        cover = "https://media.featheredsocial.site/cover_$id.webp",
        audioUrl = "https://media.featheredsocial.site/audio_$id.mp3",
        duration = "3:10",
        durationSeconds = 190,
        uploaderId = uploaderId,
        uploadDate = "2026-12-01",
        genre = "Afrobeats",
        album = "Single",
        stats = SongStats(plays = plays, likes = likes, downloads = downloads)
    )

    @Test
    fun playDeduplicator_firesOncePerLoadedTrack_ignoresPauseResume() {
        val dedup = MusicPlaybackUtils.PlaySessionDeduplicator()
        val keyA = MusicPlaybackUtils.trackPlayKey("101", "music")
        val keyB = MusicPlaybackUtils.trackPlayKey("202", "music")

        dedup.onTrackLoaded(keyA)
        assertTrue(dedup.shouldRecordPlay(keyA))
        // Pause & resume on the same loaded track must NOT double-count
        assertFalse(dedup.shouldRecordPlay(keyA))
        assertFalse(dedup.shouldRecordPlay(keyA))

        // Switching to track B resets and fires once for B
        dedup.onTrackLoaded(keyB)
        assertTrue(dedup.shouldRecordPlay(keyB))
        assertFalse(dedup.shouldRecordPlay(keyB))

        // Switching back to track A is a new track load -> fires once again
        dedup.onTrackLoaded(keyA)
        assertTrue(dedup.shouldRecordPlay(keyA))
        assertFalse(dedup.shouldRecordPlay(keyA))
    }

    @Test
    fun resolveSongPlays_usesLiveServerCount_andNeverFakesZero() {
        val song = sampleSong(id = "55", plays = 0L)
        assertEquals(0L, MusicPlaybackUtils.resolveSongPlays(song, emptyMap()))

        val updatedMap = mapOf("music:55" to 101L)
        assertEquals(101L, MusicPlaybackUtils.resolveSongPlays(song, updatedMap))
    }

    @Test
    fun computeCreatorTotalPlays_sumsOnlyCreatorLiveSongs() {
        val songs = listOf(
            sampleSong(id = "1", uploaderId = 42L, plays = 10L),
            sampleSong(id = "2", uploaderId = 42L, plays = 25L),
            sampleSong(id = "3", uploaderId = 99L, plays = 500L)
        )
        val liveMap = mapOf("music:2" to 40L)
        assertEquals(50L, MusicPlaybackUtils.computeCreatorTotalPlays(songs, 42L, liveMap))
        assertEquals(0L, MusicPlaybackUtils.computeCreatorTotalPlays(songs, 777L, liveMap))
        assertEquals(0L, MusicPlaybackUtils.computeCreatorTotalPlays(emptyList(), 42L, liveMap))
    }

    @Test
    fun audioFileResolutionAndSanitization_handlesFormatsAndUnsafeChars() {
        assertEquals("mp3" to "audio/mpeg", MusicPlaybackUtils.resolveAudioExtensionAndMime("https://cdn.site/a.mp3", null))
        assertEquals("m4a" to "audio/mp4", MusicPlaybackUtils.resolveAudioExtensionAndMime("https://cdn.site/stream", "audio/x-m4a; charset=binary"))
        assertEquals("wav" to "audio/wav", MusicPlaybackUtils.resolveAudioExtensionAndMime("https://cdn.site/track.wav?token=123", null))

        val sanitized = MusicPlaybackUtils.sanitizeAudioFileName("My: Song / Live?", "DJ *Star*", "mp3")
        assertEquals("My Song Live - DJ Star.mp3", sanitized)
    }

    @Test
    fun infiniteScrollBatching_clampsToTotalSize() {
        assertEquals(0, MusicPlaybackUtils.nextVisibleCount(15, 0, 15))
        assertEquals(30, MusicPlaybackUtils.nextVisibleCount(15, 45, 15))
        assertEquals(45, MusicPlaybackUtils.nextVisibleCount(35, 45, 15))
    }

    @Test
    fun computeBestPicks_isDeterministicAndStable() {
        val songs = listOf(
            sampleSong(id = "1", plays = 10, likes = 2),
            sampleSong(id = "2", plays = 50, likes = 20),
            sampleSong(id = "3", plays = 100, likes = 1)
        )
        val firstRun = MusicPlaybackUtils.computeBestPicks(songs, 3).map { it.id }
        val secondRun = MusicPlaybackUtils.computeBestPicks(songs, 3).map { it.id }
        assertEquals(firstRun, secondRun)
        assertEquals(listOf("2", "3", "1"), firstRun)
    }
}
