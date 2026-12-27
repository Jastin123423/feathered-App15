package com.unera.social.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.unera.social.model.Song
import com.unera.social.model.SongStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

/**
 * SongsApiService
 *
 * Implements live REST integration for Music matching web MusicSystem / UploadStudio:
 * 1. GET /api/songs - Fetch live songs from the backend
 * 2. POST /api/songs - Create a song record with title, artist_name, album_name, cover_image_url, audio_url, genre
 * 3. DELETE /api/songs?id={id}&user_id={id} - Delete an uploaded track
 * 4. POST /api/songs/:id/play - Record a real song play and return live plays_count
 * 5. downloadSongToDevice - Stream-download audio to device Music storage with zero storage permissions
 * 6. uploadCompressedCover - Compresses cover artwork to WebP (max 900px, quality 82) and uploads to /api/upload
 */
object SongsApiService {

    const val DEFAULT_MUSIC_COVER = "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp"
    private const val BASE_URL = "https://featheredsocial.site"
    private const val USER_AGENT = "FeatheredAndroid/1.0 (Linux; Android)"

    /**
     * Fetch all songs from GET /api/songs
     */
    suspend fun fetchSongs(): List<Song> = withContext(Dispatchers.IO) {
        val songsList = mutableListOf<Song>()
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/api/songs")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    val arr = root.optJSONArray("songs")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("results")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            parseSong(obj)?.let { songsList.add(it) }
                        }
                    }
                } else if (responseText.startsWith("[")) {
                    val arr = JSONArray(responseText)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        parseSong(obj)?.let { songsList.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        songsList
    }

    /**
     * Record a real song play at POST /api/songs/:id/play
     * Note: Backend CORS allows Content-Type and Authorization only (do NOT send x-user-id header).
     * Body: { "user_id": 42 } (or { "user_id": null } for guest listeners).
     * Returns updated live plays_count from the server, or null on failure.
     */
    suspend fun recordSongPlay(
        songId: String,
        userId: Long?,
        token: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        val cleanId = songId.trim()
        if (cleanId.isEmpty()) return@withContext null
        var conn: HttpURLConnection? = null
        try {
            val encodedId = URLEncoder.encode(cleanId, "UTF-8")
            val url = URL("$BASE_URL/api/songs/$encodedId/play")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }

            val payload = JSONObject().apply {
                if (userId != null && userId > 0L) {
                    put("user_id", userId)
                } else {
                    put("user_id", JSONObject.NULL)
                }
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
                it.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    if (root.has("plays_count") && !root.isNull("plays_count")) {
                        return@withContext root.optLong("plays_count", -1L).takeIf { it >= 0L }
                    }
                    if (root.has("plays") && !root.isNull("plays")) {
                        return@withContext root.optLong("plays", -1L).takeIf { it >= 0L }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        null
    }

    /**
     * Downloads an audio track to the device Music folder with real progress reporting.
     * Uses MediaStore.Audio.Media on API 29+ (public Music/Feathered) and app external Music dir
     * on API < 29 — requiring ZERO broad storage permissions.
     */
    suspend fun downloadSongToDevice(
        context: Context,
        audioUrl: String,
        title: String,
        artist: String,
        onProgress: (Int) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = audioUrl.trim()
        if (cleanUrl.isBlank() || cleanUrl.equals("null", ignoreCase = true) || !cleanUrl.startsWith("http", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("Audio link unavailable for this track"))
        }

        var conn: HttpURLConnection? = null
        try {
            onProgress(2)
            var currentUrl = cleanUrl
            var redirectCount = 0
            while (redirectCount < 5) {
                val nextConn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("Accept", "audio/*, */*")
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                val status = nextConn.responseCode
                if (status in 300..399) {
                    val location = nextConn.getHeaderField("Location")
                    nextConn.disconnect()
                    if (location.isNullOrBlank()) {
                        return@withContext Result.failure(IllegalStateException("Invalid download redirect"))
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirectCount++
                } else {
                    conn = nextConn
                    break
                }
            }

            val activeConn = conn ?: return@withContext Result.failure(IllegalStateException("Too many redirects"))
            if (activeConn.responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Download failed (HTTP ${activeConn.responseCode})"))
            }

            val (ext, mimeType) = MusicPlaybackUtils.resolveAudioExtensionAndMime(currentUrl, activeConn.contentType)
            val displayName = MusicPlaybackUtils.sanitizeAudioFileName(title, artist, ext)
            val totalBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                activeConn.contentLengthLong
            } else {
                activeConn.contentLength.toLong()
            }

            val buffer = ByteArray(16 * 1024)
            var downloadedBytes = 0L
            var lastReportedProgress = 2

            fun reportProgress(bytes: Long) {
                val pct = if (totalBytes > 0L) {
                    ((bytes * 97L) / totalBytes).toInt().coerceIn(2, 99)
                } else {
                    // Smooth indeterminate progression up to 92% when server omits Content-Length
                    minOf(92, 5 + (bytes / (64 * 1024L)).toInt())
                }
                if (pct > lastReportedProgress) {
                    lastReportedProgress = pct
                    onProgress(pct)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.TITLE, title.trim().ifBlank { displayName })
                    put(MediaStore.Audio.Media.ARTIST, artist.trim().ifBlank { "Unknown Artist" })
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Feathered")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }

                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Could not create music file"))

                try {
                    val outStream = resolver.openOutputStream(itemUri)
                        ?: throw IllegalStateException("Could not open output stream")
                    BufferedInputStream(activeConn.inputStream).use { input ->
                        outStream.use { output ->
                            var read = input.read(buffer)
                            while (read != -1) {
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                reportProgress(downloadedBytes)
                                read = input.read(buffer)
                            }
                            output.flush()
                        }
                    }

                    if (downloadedBytes <= 0L) {
                        resolver.delete(itemUri, null, null)
                        return@withContext Result.failure(IllegalStateException("Downloaded file was empty"))
                    }

                    val completed = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, completed, null, null)
                    onProgress(100)
                    Result.success(displayName)
                } catch (e: Exception) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    Result.failure(e)
                }
            } else {
                val musicDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, "Feathered")
                if (!musicDir.exists()) musicDir.mkdirs()
                val outFile = File(musicDir, displayName)
                try {
                    BufferedInputStream(activeConn.inputStream).use { input ->
                        FileOutputStream(outFile).use { output ->
                            var read = input.read(buffer)
                            while (read != -1) {
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                reportProgress(downloadedBytes)
                                read = input.read(buffer)
                            }
                            output.flush()
                        }
                    }
                    if (downloadedBytes <= 0L) {
                        outFile.delete()
                        return@withContext Result.failure(IllegalStateException("Downloaded file was empty"))
                    }
                    runCatching {
                        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
                    }
                    onProgress(100)
                    Result.success(displayName)
                } catch (e: Exception) {
                    runCatching { outFile.delete() }
                    Result.failure(e)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Post song to POST /api/songs
     */
    suspend fun createSong(
        uploaderId: Long,
        title: String,
        artistName: String,
        albumName: String,
        coverImageUrl: String,
        audioUrl: String,
        genre: String?,
        token: String? = null
    ): Song? = withContext(Dispatchers.IO) {
        try {
            val url = URL("$BASE_URL/api/songs")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                setRequestProperty("x-user-id", uploaderId.toString())
            }

            val payload = JSONObject().apply {
                put("uploader_id", uploaderId)
                put("title", title.trim())
                put("artist_name", artistName.trim())
                put("album_name", albumName.trim().ifBlank { "Single" })
                put("cover_image_url", coverImageUrl.trim())
                put("audio_url", audioUrl.trim())
                put("duration_seconds", JSONObject.NULL)
                if (!genre.isNullOrBlank()) {
                    put("genre", genre.trim())
                } else {
                    put("genre", JSONObject.NULL)
                }
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                conn.disconnect()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    val songObj = root.optJSONObject("data")
                        ?: root.optJSONObject("song")
                        ?: root
                    return@withContext parseSong(songObj)
                }
            } else {
                conn.disconnect()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    /**
     * Delete song at DELETE /api/songs?id={id}&user_id={userId}
     * (Uses query param ?id=, NOT path segment)
     */
    suspend fun deleteSongWithResult(
        songId: String,
        userId: Long,
        token: String? = null
    ): ApiActionResult = withContext(Dispatchers.IO) {
        if (songId.isBlank()) return@withContext ApiActionResult(false, 400, "Invalid song ID")
        if (userId <= 0L) return@withContext ApiActionResult(false, 401, "Sign in required to delete songs")
        var conn: HttpURLConnection? = null
        try {
            val encodedId = URLEncoder.encode(songId.trim(), "UTF-8")
            val url = URL("$BASE_URL/api/songs?id=$encodedId&user_id=$userId")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                setRequestProperty("x-user-id", userId.toString())
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = runCatching { BufferedReader(InputStreamReader(stream)).use { it.readText() }.trim() }.getOrDefault("")
            parseActionResult(code, body, "Failed to delete song")
        } catch (e: Exception) {
            ApiActionResult(false, 0, e.message ?: "Network error while deleting song")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun deleteSong(songId: String, userId: Long, token: String? = null): Boolean {
        return deleteSongWithResult(songId, userId, token).success
    }

    /**
     * Compress cover image (max 900px, WebP 82%) and upload to /api/upload
     */
    suspend fun uploadCompressedCover(context: Context, imageUri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val inputStream = context.contentResolver.openInputStream(imageUri) ?: return@withContext null
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream.close()
            if (originalBitmap == null) return@withContext null

            // Scale down to max 900px preserving aspect ratio (matching web calcCoverSize)
            val maxDimension = 900
            val width = originalBitmap.width
            val height = originalBitmap.height
            val scale = if (maxOf(width, height) > maxDimension) {
                maxDimension.toFloat() / maxOf(width, height).toFloat()
            } else 1.0f

            val targetWidth = maxOf(1, (width * scale).toInt())
            val targetHeight = maxOf(1, (height * scale).toInt())
            val scaledBitmap = if (scale < 1.0f) {
                Bitmap.createScaledBitmap(originalBitmap, targetWidth, targetHeight, true)
            } else {
                originalBitmap
            }

            val baos = ByteArrayOutputStream()
            // Compress as WebP at 82% quality (matching web compressCoverImage)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                scaledBitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, baos)
            } else {
                @Suppress("DEPRECATION")
                scaledBitmap.compress(Bitmap.CompressFormat.WEBP, 82, baos)
            }
            val imageBytes = baos.toByteArray()

            val token = UserSessionManager.getAuthToken(context)
            val url = URL("$BASE_URL/api/upload")
            val boundary = "Boundary-" + UUID.randomUUID().toString()

            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                useCaches = false
                connectTimeout = 30000
                readTimeout = 30000
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            val fileName = "cover_${System.currentTimeMillis()}.webp"
            val output = conn.outputStream

            val header = "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n" +
                "Content-Type: image/webp\r\n\r\n"
            output.write(header.toByteArray(Charsets.UTF_8))
            output.write(imageBytes)
            output.write("\r\n".toByteArray(Charsets.UTF_8))
            output.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            output.flush()
            output.close()

            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (text.startsWith("{")) {
                    val json = JSONObject(text)
                    val uploaded = json.optJSONObject("uploaded")
                    val origUrl = uploaded?.optJSONObject("original")?.optString("url")
                        ?: json.optString("url")
                        ?: json.optString("file_url")
                    if (origUrl.isNotBlank()) {
                        conn.disconnect()
                        return@withContext origUrl
                    }
                }
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    /**
     * Parse song row from API matching web mapSongFromApi
     */
    fun parseSong(obj: JSONObject): Song? {
        val id = if (obj.has("id")) obj.optString("id") else null
        if (id.isNullOrBlank()) return null

        val title = obj.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "Untitled"
        val artist = obj.optString("artist_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("artist").takeIf { it.isNotBlank() && it != "null" }
            ?: "Unknown Artist"

        var cover = obj.optString("cover_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("cover").takeIf { it.isNotBlank() && it != "null" }
            ?: DEFAULT_MUSIC_COVER

        if (!cover.startsWith("http") || cover.contains("ui-avatars.com")) {
            cover = DEFAULT_MUSIC_COVER
        }

        val audioUrl = obj.optString("audio_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("audioUrl").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val durationSec = if (obj.has("duration_seconds") && !obj.isNull("duration_seconds")) {
            obj.optInt("duration_seconds", 180)
        } else if (obj.has("duration") && !obj.isNull("duration")) {
            val d = obj.opt("duration")
            if (d is Number) d.toInt() else 180
        } else 180

        val durationStr = if (obj.has("duration") && obj.opt("duration") is String) {
            obj.optString("duration")
        } else {
            String.format(Locale.US, "%d:%02d", durationSec / 60, durationSec % 60)
        }

        val uploaderId = listOf(
            obj.optLong("uploader_id", 0L),
            obj.optLong("uploaderId", 0L),
            obj.optLong("user_id", 0L),
            obj.optLong("userId", 0L)
        ).firstOrNull { it > 0L } ?: 0L
        val uploadDate = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("uploadDate", "")
        val genre = obj.optString("genre").takeIf { it.isNotBlank() && it != "null" } ?: "Afrobeats"
        val album = obj.optString("album_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("album").takeIf { it.isNotBlank() && it != "null" }
            ?: "Single"

        val isVerified = obj.optBoolean("is_verified", obj.optBoolean("isVerified", false))

        val statsObj = obj.optJSONObject("stats")
        val plays = obj.optLong("plays_count", obj.optLong("plays", statsObj?.optLong("plays", 0L) ?: 0L))
        val likes = obj.optLong("likes_count", obj.optLong("likes", statsObj?.optLong("likes", 0L) ?: 0L))
        val shares = obj.optLong("shares_count", obj.optLong("shares", statsObj?.optLong("shares", 0L) ?: 0L))
        val downloads = obj.optLong("downloads_count", obj.optLong("downloads", statsObj?.optLong("downloads", 0L) ?: 0L))
        val reelsUse = obj.optLong("reels_use_count", obj.optLong("reelsUse", statsObj?.optLong("reelsUse", 0L) ?: 0L))

        return Song(
            id = id,
            title = title,
            artist = artist,
            cover = cover,
            audioUrl = audioUrl,
            duration = durationStr,
            durationSeconds = durationSec,
            uploaderId = uploaderId,
            uploadDate = uploadDate,
            genre = genre,
            album = album,
            isVerified = isVerified,
            stats = SongStats(
                plays = plays,
                likes = likes,
                shares = shares,
                downloads = downloads,
                reelsUse = reelsUse
            )
        )
    }
}
