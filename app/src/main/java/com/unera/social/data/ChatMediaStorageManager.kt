package com.unera.social.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * ChatMediaStorageManager
 *
 * Manages WhatsApp-style offline-first local chat media in app-private storage (`filesDir/chat_media/`):
 * - Receiver side: 0 KB fetched automatically! `getLocalFile(...)` returns null until user explicitly
 *   triggers `downloadAttachment(...)`. Once downloaded, every future render/playback reads from local disk.
 * - Sender side: picked files and recorded voice notes are saved locally immediately via
 *   `saveUriToLocal(...)` / `saveBytesToLocal(...)`, and mapped to the uploaded remote URL via
 *   `registerLocalFile(...)` so sender plays/views from their own local phone storage with no download cover.
 */
object ChatMediaStorageManager {

    private const val PREFS_NAME = "feathered_chat_media_index"
    private const val KEY_PREFIX = "url_path_"
    private const val MEDIA_DIR_NAME = "chat_media"

    private val _localFilesVersion = MutableStateFlow(0)
    val localFilesVersion: StateFlow<Int> = _localFilesVersion.asStateFlow()

    // remoteUrl -> progress (0f..1f), or -1f when total size unknown
    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    private val _downloadErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloadErrors: StateFlow<Map<String, String>> = _downloadErrors.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()

    private fun normalizeUrl(url: String?): String = url?.trim().orEmpty()

    private fun mediaDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, MEDIA_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun urlKey(remoteUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(remoteUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$KEY_PREFIX${digest.take(40)}"
    }

    private fun sanitizeExtension(filenameHint: String, mimeType: String, remoteUrl: String = ""): String {
        val fromName = filenameHint.substringAfterLast('.', "").lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }.take(8)
        if (fromName.isNotBlank()) return fromName

        val fromUrl = remoteUrl.substringBefore('?').substringBefore('#')
            .substringAfterLast('/', "").substringAfterLast('.', "").lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }.take(8)
        if (fromUrl.isNotBlank()) return fromUrl

        val fromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType.lowercase(Locale.US))
        if (!fromMime.isNullOrBlank()) return fromMime

        return when {
            mimeType.startsWith("image/png") -> "png"
            mimeType.startsWith("image/webp") -> "webp"
            mimeType.startsWith("image/gif") -> "gif"
            mimeType.startsWith("image/") -> "jpg"
            mimeType.startsWith("video/") -> "mp4"
            mimeType.contains("ogg") -> "ogg"
            mimeType.startsWith("audio/") -> "m4a"
            else -> "bin"
        }
    }

    /**
     * Returns the local phone File for a chat attachment if already present locally, or null if not downloaded yet.
     */
    fun getLocalFile(context: Context, remoteUrl: String?, explicitLocalPath: String? = null): File? {
        if (!explicitLocalPath.isNullOrBlank()) {
            val f = File(explicitLocalPath)
            if (f.exists() && f.length() > 0L) return f
        }
        val normalized = normalizeUrl(remoteUrl)
        if (normalized.isBlank() || normalized == "null") return null

        // Direct local file:// path
        if (normalized.startsWith("file://")) {
            val f = File(Uri.parse(normalized).path ?: "")
            if (f.exists() && f.length() > 0L) return f
        }

        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedPath = prefs.getString(urlKey(normalized), null)
        if (!storedPath.isNullOrBlank()) {
            val f = File(storedPath)
            if (f.exists() && f.length() > 0L) {
                return f
            } else {
                prefs.edit().remove(urlKey(normalized)).apply()
            }
        }
        return null
    }

    fun isDownloaded(context: Context, remoteUrl: String?, explicitLocalPath: String? = null): Boolean {
        return getLocalFile(context, remoteUrl, explicitLocalPath) != null
    }

    fun registerLocalFile(context: Context, remoteUrl: String, localFile: File) {
        val normalized = normalizeUrl(remoteUrl)
        if (normalized.isBlank() || !localFile.exists() || localFile.length() <= 0L) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(urlKey(normalized), localFile.absolutePath).apply()
        _localFilesVersion.update { it + 1 }
    }

    /**
     * Copies a picked Uri into app-private chat_media storage immediately for the sender.
     */
    suspend fun saveUriToLocal(
        context: Context,
        uri: Uri,
        filenameHint: String,
        mimeType: String
    ): File? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val ext = sanitizeExtension(filenameHint, mimeType)
        val outFile = File(mediaDir(appCtx), "sent_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.$ext")
        try {
            appCtx.contentResolver.openInputStream(uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(outFile), 65536).use { output ->
                    val buf = ByteArray(65536)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        currentCoroutineContext().ensureActive()
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            } ?: return@withContext null

            if (outFile.exists() && outFile.length() > 0L) {
                _localFilesVersion.update { it + 1 }
                outFile
            } else {
                try { outFile.delete() } catch (_: Exception) {}
                null
            }
        } catch (ce: CancellationException) {
            try { outFile.delete() } catch (_: Exception) {}
            throw ce
        } catch (_: Exception) {
            try { outFile.delete() } catch (_: Exception) {}
            null
        }
    }

    /**
     * Persists in-memory bytes (e.g. recorded voice note) into app-private chat_media storage immediately for the sender.
     */
    suspend fun saveBytesToLocal(
        context: Context,
        bytes: ByteArray,
        filenameHint: String,
        mimeType: String
    ): File? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext null
        val appCtx = context.applicationContext
        val ext = sanitizeExtension(filenameHint, mimeType)
        val outFile = File(mediaDir(appCtx), "sent_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.$ext")
        try {
            BufferedOutputStream(FileOutputStream(outFile), 65536).use { output ->
                output.write(bytes)
                output.flush()
            }
            if (outFile.exists() && outFile.length() > 0L) {
                _localFilesVersion.update { it + 1 }
                outFile
            } else {
                try { outFile.delete() } catch (_: Exception) {}
                null
            }
        } catch (_: Exception) {
            try { outFile.delete() } catch (_: Exception) {}
            null
        }
    }

    /**
     * Explicit user-triggered download for receiver media.
     * Returns cached local File immediately if already downloaded (0 network bytes fetched).
     */
    suspend fun downloadAttachment(
        context: Context,
        remoteUrl: String,
        filenameHint: String,
        mimeType: String,
        expectedSizeBytes: Long? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(remoteUrl)
        if (normalized.isBlank() || normalized == "null") {
            return@withContext Result.failure(IllegalArgumentException("Invalid attachment URL"))
        }

        val existing = getLocalFile(context, normalized)
        if (existing != null) {
            return@withContext Result.success(existing)
        }

        if (_activeDownloads.value.containsKey(normalized)) {
            return@withContext Result.failure(IllegalStateException("Download already in progress"))
        }

        val appCtx = context.applicationContext
        val ext = sanitizeExtension(filenameHint, mimeType, normalized)
        val hashPrefix = urlKey(normalized).removePrefix(KEY_PREFIX)
        val finalFile = File(mediaDir(appCtx), "rx_${hashPrefix}.$ext")
        val partFile = File(mediaDir(appCtx), "rx_${hashPrefix}.$ext.part")

        var conn: HttpURLConnection? = null
        var input: InputStream? = null

        try {
            coroutineScope {
                activeJobs[normalized] = coroutineContext[Job]!!
                _downloadErrors.update { it - normalized }
                _activeDownloads.update { it + (normalized to -1f) }

                val urlObj = URL(normalized)
                conn = (urlObj.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 60_000
                    readTimeout = 900_000
                    useCaches = false
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) Feathered/1.0")
                }

                val code = conn!!.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }

                val serverLength = if (conn!!.contentLengthLong > 0L) conn!!.contentLengthLong else (expectedSizeBytes ?: -1L)
                input = conn!!.inputStream

                if (partFile.exists()) partFile.delete()
                BufferedOutputStream(FileOutputStream(partFile), 65536).use { out ->
                    val buffer = ByteArray(65536)
                    var read: Int
                    var downloaded = 0L
                    var lastReportTime = 0L
                    var lastPct = -1f

                    while (input!!.read(buffer).also { read = it } != -1) {
                        currentCoroutineContext().ensureActive()
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (serverLength > 0L) {
                            val pct = (downloaded.toFloat() / serverLength.toFloat()).coerceIn(0f, 1f)
                            val now = System.currentTimeMillis()
                            if (pct >= 1f || pct - lastPct >= 0.02f || now - lastReportTime >= 150L) {
                                lastPct = pct
                                lastReportTime = now
                                _activeDownloads.update { it + (normalized to pct) }
                            }
                        }
                    }
                    out.flush()
                }

                if (!partFile.exists() || partFile.length() <= 0L) {
                    throw IllegalStateException("Downloaded file is empty")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                registerLocalFile(appCtx, normalized, finalFile)
            }
            Result.success(finalFile)
        } catch (ce: CancellationException) {
            try { partFile.delete() } catch (_: Exception) {}
            Result.failure(ce)
        } catch (t: Throwable) {
            try { partFile.delete() } catch (_: Exception) {}
            _downloadErrors.update { it + (normalized to (t.message ?: "Download failed")) }
            Result.failure(t)
        } finally {
            activeJobs.remove(normalized)
            _activeDownloads.update { it - normalized }
            try { input?.close() } catch (_: Exception) {}
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    fun cancelDownload(remoteUrl: String) {
        val normalized = normalizeUrl(remoteUrl)
        activeJobs.remove(normalized)?.cancel()
        _activeDownloads.update { it - normalized }
    }

    fun formatFileSize(sizeBytes: Long?): String {
        if (sizeBytes == null || sizeBytes <= 0L) return ""
        val kb = sizeBytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$sizeBytes B"
        }
    }

    fun openLocalFileExternally(context: Context, file: File, mimeTypeHint: String = ""): Boolean {
        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val ext = file.extension.lowercase(Locale.US)
            val resolvedMime = mimeTypeHint.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "*/*"
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, resolvedMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(viewIntent, "Open with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}
