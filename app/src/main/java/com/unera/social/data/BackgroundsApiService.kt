package com.unera.social.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min

/**
 * Database-backed background record fetched from GET /api/backgrounds/animated.
 * Used by the Reality background category (both static images and animated WebP/GIF).
 */
data class RemotePostBackground(
    val id: String,
    val name: String,
    val url: String,
    val thumbnailUrl: String = "",
    val posterUrl: String = "",
    val isAnimated: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val dominantColor: String? = null,
    val textColor: String? = null,
    val overlayColor: String? = null,
    val overlayOpacity: Float = 0.25f,
    val category: String = "reality",
    val sortOrder: Int = 0
) {
    val effectiveThumbnailUrl: String
        get() = thumbnailUrl.ifBlank { posterUrl }.ifBlank { url }

    val effectivePosterUrl: String
        get() = posterUrl.ifBlank { thumbnailUrl }.ifBlank { url }

    val styleId: String
        get() = "reality:$id"

    val backgroundTypeValue: String
        get() = if (isAnimated) "animated_image" else "static_image"

    fun parsedDominantColor(): Color? = parseCssOrHexColor(dominantColor)

    fun parsedTextColor(): Color? = parseCssOrHexColor(textColor)

    fun parsedOverlayColor(): Color = parseCssOrHexColor(overlayColor) ?: Color.Black

    /**
     * Computes effective background color after applying database overlay_color + overlay_opacity
     * over dominant_color, so automatic text contrast works accurately.
     */
    fun blendedBaseColor(): Color? {
        val dom = parsedDominantColor() ?: return null
        val ov = parsedOverlayColor()
        val a = overlayOpacity.coerceIn(0f, 0.9f)
        val r = dom.red * (1f - a) + ov.red * a
        val g = dom.green * (1f - a) + ov.green * a
        val b = dom.blue * (1f - a) + ov.blue * a
        return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), 1f)
    }

    /**
     * Resolves recommended initial text color from database metadata (`text_color`)
     * or automatically computes high-contrast light/dark color from `dominant_color` + overlay.
     */
    fun resolvedDefaultTextColor(): Color {
        parsedTextColor()?.let { return it }
        val base = blendedBaseColor()
        return if (base != null && base.luminance() > 0.62f) {
            Color(0xFF0F172A)
        } else {
            Color.White
        }
    }

    /**
     * Computes subtle overlay opacity respecting database metadata while boosting contrast
     * slightly if the chosen text color is close in luminance to the dominant image color.
     */
    fun effectiveOverlayAlpha(chosenTextColor: Color): Float {
        val dbAlpha = overlayOpacity.coerceIn(0f, 0.85f)
        val dom = parsedDominantColor()
        val ov = parsedOverlayColor()
        val textIsLight = chosenTextColor.luminance() >= 0.45f
        val overlayIsDark = ov.luminance() < 0.35f

        if (dom == null) {
            return if (dbAlpha > 0f) dbAlpha else if (textIsLight) 0.24f else 0.14f
        }

        val lumDiff = kotlin.math.abs(chosenTextColor.luminance() - dom.luminance())
        return when {
            lumDiff < 0.28f && textIsLight && overlayIsDark -> max(dbAlpha, 0.36f)
            lumDiff < 0.28f && !textIsLight && !overlayIsDark -> max(dbAlpha, 0.34f)
            dbAlpha > 0f -> dbAlpha
            else -> if (textIsLight) 0.20f else 0.12f
        }
    }

    fun normalizedSubCategory(): String {
        val raw = category.trim()
        if (raw.isBlank() || raw.equals("null", ignoreCase = true)) return "All"
        return raw.replace('_', ' ')
            .replace('-', ' ')
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                if (word.equals("3d", ignoreCase = true)) "3D"
                else if (word.equals("ai", ignoreCase = true)) "AI"
                else word.replaceFirstChar { it.uppercase() }
            }
            .ifBlank { "All" }
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("url", url)
        put("thumbnail_url", thumbnailUrl)
        put("poster_url", posterUrl)
        put("is_animated", isAnimated)
        put("width", width)
        put("height", height)
        if (!dominantColor.isNullOrBlank()) put("dominant_color", dominantColor)
        if (!textColor.isNullOrBlank()) put("text_color", textColor)
        if (!overlayColor.isNullOrBlank()) put("overlay_color", overlayColor)
        put("overlay_opacity", overlayOpacity.toDouble())
        put("category", category)
        put("sort_order", sortOrder)
    }

    companion object {
        fun parseCssOrHexColor(raw: String?): Color? {
            if (raw.isNullOrBlank()) return null
            val clean = raw.trim()
            if (clean.equals("null", ignoreCase = true) || clean.equals("undefined", ignoreCase = true)) return null
            return try {
                if (clean.startsWith("#")) {
                    val hex = clean.removePrefix("#")
                    when (hex.length) {
                        3 -> {
                            val r = hex[0].toString().repeat(2).toInt(16)
                            val g = hex[1].toString().repeat(2).toInt(16)
                            val b = hex[2].toString().repeat(2).toInt(16)
                            Color(r, g, b)
                        }
                        6 -> {
                            val parsed = java.lang.Long.parseLong(hex, 16)
                            Color(0xFF000000L or parsed)
                        }
                        8 -> {
                            val parsed = java.lang.Long.parseLong(hex, 16)
                            Color(parsed)
                        }
                        else -> null
                    }
                } else if (clean.startsWith("rgb", ignoreCase = true)) {
                    val nums = Regex("""[\d.]+""").findAll(clean).mapNotNull { it.value.toFloatOrNull() }.toList()
                    if (nums.size >= 3) {
                        val r = (nums[0].toInt()).coerceIn(0, 255)
                        val g = (nums[1].toInt()).coerceIn(0, 255)
                        val b = (nums[2].toInt()).coerceIn(0, 255)
                        val a = if (nums.size >= 4) {
                            val rawA = nums[3]
                            if (rawA <= 1f) (rawA * 255f).toInt().coerceIn(0, 255) else rawA.toInt().coerceIn(0, 255)
                        } else 255
                        Color(r, g, b, a)
                    } else null
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

object BackgroundImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun isLowEndDevice(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) false
            else am.isLowRamDevice || am.memoryClass <= 128
        } catch (_: Exception) {
            false
        }
    }

    fun get(context: Context): ImageLoader {
        val current = instance
        if (current != null) return current
        return synchronized(this) {
            instance ?: buildLoader(context.applicationContext).also { instance = it }
        }
    }

    /**
     * Deterministic permanent disk-cache key.
     * - When `thumbnailUrl != url`, thumbnail and full background have distinct keys so
     *   viewing a thumbnail downloads 0 KB of the full background until clicked.
     * - When `thumbnailUrl == url`, both share the same raw-bytes disk cache entry so
     *   clicking never re-downloads the same file over the network (0 KB).
     */
    fun diskCacheKeyFor(background: RemotePostBackground, resolvedUrl: String): String {
        return "ai_bg_disk_${background.id}_${resolvedUrl.hashCode()}"
    }

    /**
     * Distinct in-memory cache key per size tier (thumbnail vs full canvas) so scaled
     * thumbnail bitmaps never degrade full-resolution canvas rendering.
     */
    fun memoryCacheKeyFor(
        background: RemotePostBackground,
        resolvedUrl: String,
        isThumbnail: Boolean
    ): String {
        val tier = if (isThumbnail) "thumb" else "full"
        return "ai_bg_mem_${tier}_${background.id}_${resolvedUrl.hashCode()}"
    }

    private fun buildLoader(appContext: Context): ImageLoader {
        val lowEnd = isLowEndDevice(appContext)
        // Store in persistent filesDir (NEVER volatile cacheDir) so once downloaded,
        // thumbnails and full AI backgrounds remain cached permanently forever (0 KB re-download).
        val permanentDir = File(appContext.filesDir, "feathered_ai_bg_permanent_cache").apply {
            if (!exists()) mkdirs()
        }
        return ImageLoader.Builder(appContext)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(if (lowEnd) 0.10 else 0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(permanentDir)
                    .maxSizeBytes(if (lowEnd) 128L * 1024L * 1024L else 256L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(160)
            .build()
    }
}

/**
 * Display slot for infinite 5-by-5 rotating AI Backgrounds lists.
 * Unique [slotKey] prevents LazyRow key collisions when looping infinitely.
 */
data class AiBgDisplaySlot(
    val slotKey: String,
    val background: RemotePostBackground
)

object BackgroundsApiService {
    private const val BASE_URL = "https://featheredsocial.site"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private const val PREFS_NAME = "feathered_backgrounds_cache"
    private const val KEY_CACHE_JSON = "animated_backgrounds_json"
    private const val KEY_ROTATION_STEP = "ai_bg_rotation_step"
    private const val KEY_SEEN_IDS = "ai_bg_seen_ids"
    private const val MAX_SEEN_IDS_HISTORY = 400

    const val AI_BG_BATCH_SIZE = 5

    private val fetchMutex = Mutex()
    private val batchMutex = Mutex()
    @Volatile
    private var cacheInitialized = false
    @Volatile
    private var hasFetchedFromNetwork = false
    @Volatile
    private var nextServerPage = 1
    @Volatile
    private var hasMoreServerPages = true

    private val _backgrounds = MutableStateFlow<List<RemotePostBackground>>(emptyList())
    val backgrounds: StateFlow<List<RemotePostBackground>> = _backgrounds.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMoreBatch = MutableStateFlow(false)
    val isLoadingMoreBatch: StateFlow<Boolean> = _isLoadingMoreBatch.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun initCache(context: Context) {
        if (cacheInitialized) return
        synchronized(this) {
            if (cacheInitialized) return
            try {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val cachedJson = prefs.getString(KEY_CACHE_JSON, null)
                if (!cachedJson.isNullOrBlank()) {
                    val parsed = parseArray(JSONArray(cachedJson))
                    if (parsed.isNotEmpty() && _backgrounds.value.isEmpty()) {
                        _backgrounds.value = parsed
                    }
                }
            } catch (_: Exception) {
            } finally {
                cacheInitialized = true
            }
        }
    }

    suspend fun ensureLoaded(context: Context) {
        initCache(context)
        if (!hasFetchedFromNetwork) {
            fetchBackgrounds(context = context, forceRefresh = false)
        }
    }

    suspend fun fetchBackgrounds(
        context: Context? = null,
        forceRefresh: Boolean = false
    ): List<RemotePostBackground> = withContext(Dispatchers.IO) {
        if (context != null) initCache(context)

        fetchMutex.withLock {
            if (!forceRefresh && hasFetchedFromNetwork && _backgrounds.value.isNotEmpty()) {
                return@withLock _backgrounds.value
            }

            _isLoading.value = true
            _errorMessage.value = null
            try {
                val ts = System.currentTimeMillis()
                var parsed = fetchAllPages(cacheBustTs = ts)
                if (parsed.isEmpty()) {
                    parsed = requestEndpoint("$BASE_URL/api/backgrounds/animated?category=reality&per_page=100&_t=$ts")
                }
                if (parsed.isEmpty()) {
                    parsed = requestEndpoint("$BASE_URL/api/backgrounds/animated?all=true&_t=$ts")
                }

                if (parsed.isNotEmpty()) {
                    hasFetchedFromNetwork = true
                    val sorted = sortBackgrounds(parsed)
                    _backgrounds.value = sorted
                    if (context != null) {
                        saveToCache(context.applicationContext, sorted)
                    }
                } else if (_backgrounds.value.isEmpty()) {
                    _errorMessage.value = "No backgrounds available right now."
                }
            } catch (e: Exception) {
                if (_backgrounds.value.isEmpty()) {
                    _errorMessage.value = e.message ?: "Unable to load backgrounds."
                }
            } finally {
                _isLoading.value = false
            }
            _backgrounds.value
        }
    }

    // -------------------------------------------------------------------------
    // 5-by-5 Infinite Rotating Pagination & Seen-Item Tracking
    // -------------------------------------------------------------------------

    /**
     * Advances and persists the rotation step by [AI_BG_BATCH_SIZE] (5) so each new session
     * or user rotation surfaces fresh AI Backgrounds first.
     */
    fun advanceRotationStep(context: Context): Int {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val next = (prefs.getInt(KEY_ROTATION_STEP, -AI_BG_BATCH_SIZE) + AI_BG_BATCH_SIZE)
                .coerceAtLeast(0) % 100_000
            prefs.edit().putInt(KEY_ROTATION_STEP, next).apply()
            next
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Reads previously seen AI background thumbnail IDs from persistent SharedPreferences.
     */
    fun getSeenThumbnailIds(context: Context): Set<String> {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_SEEN_IDS, null).orEmpty()
            if (raw.isBlank()) emptySet()
            else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    /**
     * Marks a thumbnail ID as seen ONLY after it actually renders on screen.
     * Unseen thumbnails are never recorded here.
     */
    fun markThumbnailSeen(context: Context, id: String) {
        val cleanId = id.trim()
        if (cleanId.isBlank()) return
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getString(KEY_SEEN_IDS, null)
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
            existing.remove(cleanId)
            existing.add(cleanId)
            val trimmed = if (existing.size > MAX_SEEN_IDS_HISTORY) {
                existing.takeLast(MAX_SEEN_IDS_HISTORY)
            } else {
                existing
            }
            prefs.edit().putString(KEY_SEEN_IDS, trimmed.joinToString(",")).apply()
        } catch (_: Exception) {
        }
    }

    /**
     * Pure deterministic rotation:
     * 1. Fresh/unseen backgrounds always come FIRST (rotated by [rotationStep]).
     * 2. Previously seen backgrounds follow (rotated by [rotationStep]) so the user
     *    always sees new backgrounds first and fresh variety even after viewing the full catalog.
     */
    fun buildRotatedOrder(
        items: List<RemotePostBackground>,
        seenIds: Set<String>,
        rotationStep: Int
    ): List<RemotePostBackground> {
        if (items.size <= 1) return items
        val fresh = items.filter { it.id !in seenIds }
        val seen = items.filter { it.id in seenIds }
        val rotatedFresh = rotateList(fresh, rotationStep)
        val rotatedSeen = rotateList(seen, rotationStep)
        return rotatedFresh + rotatedSeen
    }

    private fun rotateList(
        list: List<RemotePostBackground>,
        step: Int
    ): List<RemotePostBackground> {
        if (list.size <= 1) return list
        val shift = ((step % list.size) + list.size) % list.size
        if (shift == 0) return list
        return list.drop(shift) + list.take(shift)
    }

    /**
     * Slices the next batch of [batchSize] (5) AI Backgrounds starting at [startIndex],
     * wrapping smoothly in an infinite rotated ring once the user scrolls past the catalog end.
     */
    fun sliceInfiniteBatch(
        rotatedPool: List<RemotePostBackground>,
        startIndex: Int,
        batchSize: Int = AI_BG_BATCH_SIZE
    ): List<AiBgDisplaySlot> {
        if (rotatedPool.isEmpty() || batchSize <= 0) return emptyList()
        val safeStart = startIndex.coerceAtLeast(0)
        val size = rotatedPool.size
        return List(batchSize) { offset ->
            val absolutePos = safeStart + offset
            val cycle = absolutePos / size
            // Shift each subsequent full cycle slightly so infinite wraps feel fresh
            val cycleShift = if (size > 1) (cycle * AI_BG_BATCH_SIZE) % size else 0
            val idx = (absolutePos + cycleShift) % size
            val bg = rotatedPool[idx]
            AiBgDisplaySlot(
                slotKey = "ai_${bg.id}_c${cycle}_p${absolutePos}",
                background = bg
            )
        }
    }

    /**
     * Ensures at least the initial batch of 5 AI Backgrounds is available without fetching
     * the entire catalog up front. Uses persistent metadata cache first (0 KB network).
     */
    suspend fun ensureInitialFiveLoaded(
        context: Context,
        forceCheckServer: Boolean = false
    ): List<RemotePostBackground> = withContext(Dispatchers.IO) {
        initCache(context)
        if (!forceCheckServer && _backgrounds.value.size >= AI_BG_BATCH_SIZE) {
            return@withContext _backgrounds.value
        }
        batchMutex.withLock {
            if (!forceCheckServer && _backgrounds.value.size >= AI_BG_BATCH_SIZE) {
                return@withLock _backgrounds.value
            }
            _isLoading.value = true
            _errorMessage.value = null
            try {
                if (forceCheckServer) {
                    nextServerPage = 1
                    hasMoreServerPages = true
                }
                val fetched = fetchSingleServerPage(page = 1, perPage = AI_BG_BATCH_SIZE)
                if (fetched.isNotEmpty()) {
                    mergeAndPersist(context.applicationContext, fetched)
                    nextServerPage = 2
                    hasMoreServerPages = fetched.size >= AI_BG_BATCH_SIZE
                } else if (_backgrounds.value.isEmpty()) {
                    _errorMessage.value = "No AI backgrounds available right now."
                }
            } catch (e: Exception) {
                if (_backgrounds.value.isEmpty()) {
                    _errorMessage.value = e.message ?: "Unable to load AI backgrounds."
                }
            } finally {
                _isLoading.value = false
            }
            _backgrounds.value
        }
    }

    /**
     * Requests ONLY the next 5 AI Background metadata records from the server when the user
     * scrolls past each group of 5. Returns newly discovered records merged into cache.
     */
    suspend fun fetchNextBatchOfFive(context: Context): List<RemotePostBackground> = withContext(Dispatchers.IO) {
        initCache(context)
        if (!hasMoreServerPages) return@withContext emptyList()
        batchMutex.withLock {
            if (!hasMoreServerPages) return@withLock emptyList()
            _isLoadingMoreBatch.value = true
            try {
                val existingIds = _backgrounds.value.map { it.id }.toSet()
                val pageToRequest = nextServerPage.coerceAtLeast(1)
                val fetched = fetchSingleServerPage(page = pageToRequest, perPage = AI_BG_BATCH_SIZE)
                if (fetched.isEmpty()) {
                    hasMoreServerPages = false
                    return@withLock emptyList()
                }
                val newlyAdded = fetched.filter { it.id !in existingIds }
                mergeAndPersist(context.applicationContext, fetched)
                if (fetched.size < AI_BG_BATCH_SIZE) {
                    hasMoreServerPages = false
                } else if (newlyAdded.isEmpty() && fetched.size > AI_BG_BATCH_SIZE) {
                    // Backend ignored per_page and returned full catalog already
                    hasMoreServerPages = false
                } else {
                    nextServerPage = pageToRequest + 1
                    if (nextServerPage > 40) hasMoreServerPages = false
                }
                newlyAdded
            } catch (_: Exception) {
                emptyList()
            } finally {
                _isLoadingMoreBatch.value = false
            }
        }
    }

    private fun fetchSingleServerPage(page: Int, perPage: Int): List<RemotePostBackground> {
        val ts = System.currentTimeMillis()
        val primary = requestEndpoint("$BASE_URL/api/backgrounds/animated?page=$page&per_page=$perPage&_t=$ts")
        if (primary.isNotEmpty()) return primary
        if (page == 1) {
            return requestEndpoint("$BASE_URL/api/backgrounds/animated?category=reality&per_page=$perPage&_t=$ts")
        }
        return emptyList()
    }

    private fun mergeAndPersist(appContext: Context, incoming: List<RemotePostBackground>) {
        if (incoming.isEmpty()) return
        val byId = LinkedHashMap<String, RemotePostBackground>()
        for (item in _backgrounds.value) {
            byId[item.id] = item
        }
        for (item in incoming) {
            byId[item.id] = item
        }
        val merged = sortBackgrounds(byId.values.toList())
        _backgrounds.value = merged
        saveToCache(appContext, merged)
    }

    /**
     * Fetches a single background record via GET /api/backgrounds/animated/:id (which uses Cache-Control: no-store)
     * as a fallback if a published post references a newly added ID not yet in the list state.
     */
    suspend fun fetchBackgroundById(
        context: Context? = null,
        id: String
    ): RemotePostBackground? = withContext(Dispatchers.IO) {
        val cleanId = id.trim()
        if (cleanId.isBlank() || cleanId.toLongOrNull() == null) return@withContext null
        _backgrounds.value.find { it.id == cleanId }?.let { return@withContext it }

        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/api/backgrounds/animated/$cleanId?_t=${System.currentTimeMillis()}")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                useCaches = false
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode in 200..299) {
                val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (raw.startsWith("{")) {
                    val root = JSONObject(raw)
                    val obj = root.optJSONObject("data")
                        ?: root.optJSONObject("background")
                        ?: root.optJSONObject("record")
                        ?: root
                    val parsed = parseItem(obj, 0)
                    if (parsed != null) {
                        val merged = sortBackgrounds(
                            listOf(parsed) + _backgrounds.value.filterNot { it.id == parsed.id }
                        )
                        _backgrounds.value = merged
                        if (context != null) {
                            saveToCache(context.applicationContext, merged)
                        }
                        return@withContext parsed
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Admin-only endpoint: POST /api/admin/backgrounds (JSON) -> D1 row in animated_backgrounds.
     * Immediately updates local StateFlow and cache so the new row appears in the picker.
     */
    suspend fun createAdminBackground(
        context: Context,
        userId: Long,
        name: String,
        url: String,
        thumbnailUrl: String,
        category: String,
        isAnimated: Boolean = false,
        width: Int = 0,
        height: Int = 0,
        dominantColor: String? = null,
        textColor: String? = null,
        overlayColor: String? = null,
        overlayOpacity: Float = 0.24f,
        sortOrder: Int = 0,
        format: String = "webp",
        mimeType: String = "image/webp",
        fileSize: Int = 0,
        thumbWidth: Int = 0,
        thumbHeight: Int = 0,
        thumbFileSize: Int = 0
    ): Result<RemotePostBackground> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val token = UserSessionManager.getAuthToken(context)
            val cleanName = name.trim().ifBlank { "Reality Scene" }
            val cleanCategory = category.trim().ifBlank { "nature" }
            val payload = JSONObject().apply {
                put("name", cleanName)
                put("url", url)
                put("thumbnail_url", thumbnailUrl)
                put("poster_url", thumbnailUrl)
                put("is_animated", if (isAnimated) 1 else 0)
                put("is_active", 1)
                if (width > 0) put("width", width)
                if (height > 0) put("height", height)
                if (format.isNotBlank()) put("format", format)
                if (mimeType.isNotBlank()) put("mime_type", mimeType)
                if (fileSize > 0) put("file_size", fileSize)
                if (thumbWidth > 0) put("thumb_width", thumbWidth)
                if (thumbHeight > 0) put("thumb_height", thumbHeight)
                if (thumbFileSize > 0) put("thumb_file_size", thumbFileSize)
                if (!dominantColor.isNullOrBlank()) put("dominant_color", dominantColor)
                if (!textColor.isNullOrBlank()) put("text_color", textColor)
                if (!overlayColor.isNullOrBlank()) put("overlay_color", overlayColor)
                put("overlay_opacity", overlayOpacity.toDouble())
                put("category", cleanCategory)
                put("sort_order", sortOrder)
            }

            conn = (URL("$BASE_URL/api/admin/backgrounds").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                connectTimeout = 20000
                readTimeout = 20000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (userId > 0L) {
                    setRequestProperty("x-user-id", userId.toString())
                }
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() }.trim() }.orEmpty()

            if (code in 200..299) {
                val root = if (raw.startsWith("{")) JSONObject(raw) else JSONObject()
                val recordObj = root.optJSONObject("background")
                    ?: root.optJSONObject("data")
                    ?: root.optJSONObject("record")
                    ?: root.optJSONObject("item")
                    ?: root

                val parsed = parseItem(recordObj, 0) ?: run {
                    val returnedId = recordObj.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                        ?: root.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                        ?: System.currentTimeMillis().toString()
                    RemotePostBackground(
                        id = returnedId,
                        name = cleanName,
                        url = resolveMediaUrl(url),
                        thumbnailUrl = resolveMediaUrl(thumbnailUrl),
                        posterUrl = resolveMediaUrl(thumbnailUrl),
                        isAnimated = isAnimated,
                        width = width,
                        height = height,
                        dominantColor = dominantColor,
                        textColor = textColor,
                        overlayColor = overlayColor,
                        overlayOpacity = overlayOpacity,
                        category = cleanCategory,
                        sortOrder = sortOrder
                    )
                }

                // Immediately merge into in-memory list & cache, then sync paginated + cache-busted from /api/backgrounds/animated
                val mergedImmediate = sortBackgrounds(
                    listOf(parsed) + _backgrounds.value.filterNot { it.id == parsed.id }
                )
                _backgrounds.value = mergedImmediate
                saveToCache(context.applicationContext, mergedImmediate)

                val refreshed = fetchAllPages(cacheBustTs = System.currentTimeMillis())
                if (refreshed.isNotEmpty()) {
                    hasFetchedFromNetwork = true
                    val finalList = sortBackgrounds(
                        if (refreshed.any { it.id == parsed.id }) {
                            refreshed
                        } else {
                            listOf(parsed) + refreshed
                        }
                    )
                    _backgrounds.value = finalList
                    saveToCache(context.applicationContext, finalList)
                }

                Result.success(parsed)
            } else {
                val errMsg = if (raw.startsWith("{")) {
                    val errJson = JSONObject(raw)
                    errJson.optString("error").takeIf { it.isNotBlank() && it != "null" }
                        ?: errJson.optString("message").takeIf { it.isNotBlank() && it != "null" }
                        ?: "Server returned HTTP $code"
                } else {
                    "Server returned HTTP $code"
                }
                Result.failure(IllegalStateException(errMsg))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Fetches all pages from GET /api/backgrounds/animated using per_page=100 and a cache-busting
     * query parameter so newly added D1 rows (which have higher auto-increment IDs beyond row 50)
     * are never truncated by the backend's 50-row default page size or stale edge Cache-Control.
     */
    private fun fetchAllPages(cacheBustTs: Long): List<RemotePostBackground> {
        val collected = mutableListOf<RemotePostBackground>()
        val seenIds = mutableSetOf<String>()
        val perPage = 100
        for (page in 1..20) {
            val endpoint = "$BASE_URL/api/backgrounds/animated?page=$page&per_page=$perPage&_t=$cacheBustTs"
            val pageItems = requestEndpoint(endpoint)
            if (pageItems.isEmpty()) break
            var addedNew = 0
            for (item in pageItems) {
                if (seenIds.add(item.id)) {
                    collected.add(item)
                    addedNew++
                }
            }
            if (pageItems.size < perPage || addedNew == 0) break
        }
        return sortBackgrounds(collected)
    }

    private fun requestEndpoint(endpoint: String): List<RemotePostBackground> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                useCaches = false
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode in 200..299) {
                val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                parseResponse(raw)
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseResponse(raw: String): List<RemotePostBackground> {
        if (raw.isBlank()) return emptyList()
        return when {
            raw.startsWith("[") -> parseArray(JSONArray(raw))
            raw.startsWith("{") -> {
                val root = JSONObject(raw)
                val arr = root.optJSONArray("data")
                    ?: root.optJSONArray("backgrounds")
                    ?: root.optJSONArray("items")
                    ?: root.optJSONArray("records")
                    ?: root.optJSONArray("results")
                if (arr != null) parseArray(arr) else emptyList()
            }
            else -> emptyList()
        }
    }

    private fun parseArray(arr: JSONArray): List<RemotePostBackground> {
        val list = mutableListOf<RemotePostBackground>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val parsed = parseItem(obj, i) ?: continue
            if (seenIds.add(parsed.id)) {
                list.add(parsed)
            }
        }
        return sortBackgrounds(list)
    }

    private fun sortBackgrounds(list: List<RemotePostBackground>): List<RemotePostBackground> {
        return list.sortedWith(
            compareBy<RemotePostBackground> { it.sortOrder }
                .thenByDescending { it.id.toLongOrNull() ?: 0L }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun parseItem(obj: JSONObject, index: Int): RemotePostBackground? {
        val rawId = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val rawUrl = resolveMediaUrl(obj.optString("url"))
        if (rawUrl.isBlank()) return null

        val name = obj.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: "Reality Scene"
        val thumb = resolveMediaUrl(obj.optString("thumbnail_url")).ifBlank {
            resolveMediaUrl(obj.optString("poster_url"))
        }.ifBlank { rawUrl }
        val poster = resolveMediaUrl(obj.optString("poster_url")).ifBlank { thumb }

        val lowerUrl = rawUrl.lowercase()
        val explicitAnimated = when {
            obj.has("is_animated") && !obj.isNull("is_animated") -> {
                val rawVal = obj.opt("is_animated")
                when (rawVal) {
                    is Boolean -> rawVal
                    is Number -> rawVal.toInt() != 0
                    is String -> rawVal.equals("true", ignoreCase = true) || rawVal == "1"
                    else -> false
                }
            }
            else -> lowerUrl.contains(".gif") || lowerUrl.contains("animated")
        }

        val width = obj.optInt("width", 0).coerceAtLeast(0)
        val height = obj.optInt("height", 0).coerceAtLeast(0)
        val dominantColor = obj.optString("dominant_color").takeIf { it.isNotBlank() && it != "null" }
        val textColor = obj.optString("text_color").takeIf { it.isNotBlank() && it != "null" }
        val overlayColor = obj.optString("overlay_color").takeIf { it.isNotBlank() && it != "null" }

        val rawOpacity = if (obj.has("overlay_opacity") && !obj.isNull("overlay_opacity")) {
            val v = obj.optDouble("overlay_opacity", 0.25)
            if (v.isNaN()) 0.25f else if (v > 1.0) (v / 100.0).toFloat() else v.toFloat()
        } else 0.25f

        val category = obj.optString("category").takeIf { it.isNotBlank() && it != "null" } ?: "reality"
        val sortOrder = obj.optInt("sort_order", index)

        return RemotePostBackground(
            id = rawId,
            name = name,
            url = rawUrl,
            thumbnailUrl = thumb,
            posterUrl = poster,
            isAnimated = explicitAnimated,
            width = width,
            height = height,
            dominantColor = dominantColor,
            textColor = textColor,
            overlayColor = overlayColor,
            overlayOpacity = min(0.85f, max(0f, rawOpacity)),
            category = category,
            sortOrder = sortOrder
        )
    }

    private fun resolveMediaUrl(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        if (trimmed == "null" || trimmed == "undefined") return ""
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$BASE_URL$trimmed"
            else -> "$BASE_URL/$trimmed"
        }
    }

    private fun saveToCache(appContext: Context, list: List<RemotePostBackground>) {
        try {
            val arr = JSONArray()
            for (item in list) {
                arr.put(item.toJsonObject())
            }
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHE_JSON, arr.toString())
                .apply()
        } catch (_: Exception) {
        }
    }

    fun extractBackgroundId(styleOrId: String?): String? {
        if (styleOrId.isNullOrBlank()) return null
        val clean = styleOrId.trim().removeSurrounding("\"").replace("\\\"", "\"")
        val firstPart = clean.substringBefore("|").trim()
        val extracted = when {
            firstPart.startsWith("reality:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("db:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("remote:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("bg:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("realistic_db:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            else -> firstPart
        }
        return extracted.takeIf { it.isNotBlank() && it.toLongOrNull() != null }
    }

    /**
     * Resolves a post's backgroundStyle string (e.g. "reality:14|bgtype:animated_image|...")
     * or raw background ID / URL against the loaded database records.
     */
    fun findRemoteBackground(styleOrId: String?): RemotePostBackground? {
        if (styleOrId.isNullOrBlank()) return null
        val clean = styleOrId.trim().removeSurrounding("\"").replace("\\\"", "\"")
        val firstPart = clean.substringBefore("|").trim()
        val list = _backgrounds.value

        val extractedId = when {
            firstPart.startsWith("reality:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("db:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("remote:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("bg:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("realistic_db:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            else -> firstPart
        }

        if (extractedId.isNotBlank()) {
            list.find { it.id.equals(extractedId, ignoreCase = true) }?.let { return it }
        }

        val extractedUrl = when {
            firstPart.startsWith("url:", ignoreCase = true) -> firstPart.substringAfter(":").trim()
            firstPart.startsWith("http://", ignoreCase = true) || firstPart.startsWith("https://", ignoreCase = true) -> firstPart
            else -> null
        }
        if (!extractedUrl.isNullOrBlank()) {
            list.find {
                it.url.equals(extractedUrl, ignoreCase = true) ||
                    it.thumbnailUrl.equals(extractedUrl, ignoreCase = true) ||
                    it.posterUrl.equals(extractedUrl, ignoreCase = true)
            }?.let { return it }

            return RemotePostBackground(
                id = extractedUrl.hashCode().toString(),
                name = "Reality",
                url = extractedUrl,
                thumbnailUrl = extractedUrl,
                posterUrl = extractedUrl,
                isAnimated = clean.contains("animated_image", ignoreCase = true) ||
                    extractedUrl.lowercase().let { it.contains(".gif") || it.contains(".webp") }
            )
        }

        return null
    }

    fun isRealityStyle(styleOrId: String?): Boolean {
        if (styleOrId.isNullOrBlank()) return false
        val clean = styleOrId.trim().removeSurrounding("\"").replace("\\\"", "\"")
        val firstPart = clean.substringBefore("|").trim().lowercase()
        return firstPart.startsWith("reality:") ||
            firstPart.startsWith("db:") ||
            firstPart.startsWith("remote:") ||
            firstPart.startsWith("bg:") ||
            firstPart.startsWith("realistic_db:") ||
            firstPart.startsWith("url:") ||
            firstPart.startsWith("http://") ||
            firstPart.startsWith("https://") ||
            _backgrounds.value.any { it.id.equals(firstPart, ignoreCase = true) }
    }
}
