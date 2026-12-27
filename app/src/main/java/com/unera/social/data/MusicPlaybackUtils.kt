package com.unera.social.data

import com.unera.social.model.Song
import java.util.Locale

/**
 * Pure Kotlin helpers for live play-count deduplication, download filename/MIME resolution,
 * deterministic pagination slicing, and live play metric aggregation.
 * Free of android.* / org.json dependencies so JVM JUnit4 tests can verify every edge case.
 */
object MusicPlaybackUtils {

    /**
     * Deduplicates song play tracking per track load (matches web `startedKeyRef` in MusicSystem.tsx).
     * Fires once when a track transitions into real playback, ignores pause/resume on the same
     * track, and resets cleanly when the loaded track changes.
     */
    class PlaySessionDeduplicator {
        private var currentLoadedKey: String? = null
        private var reportedKey: String? = null

        fun onTrackLoaded(trackKey: String?) {
            val normalized = trackKey?.trim()?.takeIf { it.isNotEmpty() }
            if (normalized != currentLoadedKey) {
                currentLoadedKey = normalized
                reportedKey = null
            }
        }

        fun shouldRecordPlay(trackKey: String?): Boolean {
            val normalized = trackKey?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            if (normalized != currentLoadedKey) {
                currentLoadedKey = normalized
                reportedKey = null
            }
            if (reportedKey == normalized) {
                return false
            }
            reportedKey = normalized
            return true
        }

        fun reset() {
            currentLoadedKey = null
            reportedKey = null
        }
    }

    /**
     * Builds the canonical deduplication & map key for a song track.
     */
    fun trackPlayKey(songId: String, type: String = "music"): String {
        val cleanType = type.trim().lowercase(Locale.US).ifBlank { "music" }
        return "$cleanType:${songId.trim()}"
    }

    /**
     * Resolves the live play count for a song, preferring the latest server-confirmed value in
     * [trackPlays] when present. Never fabricates or inflates numbers.
     */
    fun resolveSongPlays(song: Song, trackPlays: Map<String, Long>): Long {
        val key = trackPlayKey(song.id, "music")
        val liveValue = trackPlays[key]
        return (liveValue ?: song.stats.plays).coerceAtLeast(0L)
    }

    /**
     * Computes real total plays across a creator's uploaded songs. Returns 0L when empty.
     */
    fun computeCreatorTotalPlays(
        songs: List<Song>,
        uploaderId: Long,
        trackPlays: Map<String, Long>
    ): Long {
        if (uploaderId <= 0L) return 0L
        return songs
            .asSequence()
            .filter { it.uploaderId == uploaderId }
            .sumOf { resolveSongPlays(it, trackPlays) }
    }

    /**
     * Resolves an audio file extension and MIME type from the response Content-Type or URL.
     */
    fun resolveAudioExtensionAndMime(url: String, contentType: String?): Pair<String, String> {
        val normalizedContentType = contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()

        when (normalizedContentType) {
            "audio/mpeg", "audio/mp3" -> return "mp3" to "audio/mpeg"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> return "m4a" to "audio/mp4"
            "audio/aac" -> return "aac" to "audio/aac"
            "audio/wav", "audio/x-wav", "audio/wave" -> return "wav" to "audio/wav"
            "audio/ogg", "application/ogg" -> return "ogg" to "audio/ogg"
            "audio/flac", "audio/x-flac" -> return "flac" to "audio/flac"
            "audio/webm" -> return "webm" to "audio/webm"
        }

        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return when {
            cleanPath.endsWith(".m4a") -> "m4a" to "audio/mp4"
            cleanPath.endsWith(".aac") -> "aac" to "audio/aac"
            cleanPath.endsWith(".wav") -> "wav" to "audio/wav"
            cleanPath.endsWith(".ogg") -> "ogg" to "audio/ogg"
            cleanPath.endsWith(".flac") -> "flac" to "audio/flac"
            cleanPath.endsWith(".webm") -> "webm" to "audio/webm"
            else -> "mp3" to "audio/mpeg"
        }
    }

    /**
     * Builds a safe filesystem display name like "Song Title - Artist.mp3".
     */
    fun sanitizeAudioFileName(title: String, artist: String, extension: String): String {
        val cleanTitle = title.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Feathered_Track" }
            .take(60)
        val cleanArtist = artist.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(40)
        val cleanExt = extension.trim().trimStart('.').lowercase(Locale.US).ifBlank { "mp3" }
        val base = if (cleanArtist.isNotBlank()) "$cleanTitle - $cleanArtist" else cleanTitle
        return "$base.$cleanExt"
    }

    /**
     * Deterministic balanced ranking for "Best Picks" so cards do not jump around
     * when a song's play count increments live.
     */
    fun computeBestPicks(songs: List<Song>, limit: Int = 10): List<Song> {
        if (songs.isEmpty() || limit <= 0) return emptyList()
        return songs.sortedWith(
            compareByDescending<Song> { it.stats.likes * 3L + it.stats.plays + it.stats.downloads * 2L }
                .thenByDescending { it.id }
        ).take(limit)
    }

    /**
     * Computes the next infinite-scroll visible window size without exceeding [totalSize].
     */
    fun nextVisibleCount(currentVisible: Int, totalSize: Int, pageSize: Int = 15): Int {
        if (totalSize <= 0) return 0
        val safePage = pageSize.coerceAtLeast(1)
        val safeCurrent = currentVisible.coerceAtLeast(safePage)
        return minOf(totalSize, safeCurrent + safePage)
    }
}
