package com.unera.social.data

import com.unera.social.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object PostsApiService {
    private const val BASE_URL = "https://featheredsocial.site"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun isValidMediaUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (trimmed == "0" || trimmed == "1" || trimmed == "null" || trimmed == "undefined" || trimmed == "false") return false
        return trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("content://") || trimmed.startsWith("file://")
    }

    fun isValidVideoUrl(url: String?): Boolean {
        if (!isValidMediaUrl(url)) return false
        val u = url!!.trim().lowercase()
        // Images must NEVER be classified as videos
        if (u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png") ||
            u.endsWith(".webp") || u.endsWith(".gif") || u.endsWith(".bmp") ||
            u.endsWith(".heic") || u.endsWith(".heif") ||
            u.contains(".jpg?") || u.contains(".jpeg?") || u.contains(".png?") || u.contains(".webp?")
        ) {
            return false
        }
        return u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mov") || u.endsWith(".m4v") ||
                u.endsWith(".mkv") || u.endsWith(".3gp") || u.contains("/video/") || u.contains("/videos/") ||
                u.contains(".mp4?") || u.contains(".mov?") || u.contains(".webm?")
    }

    fun isImageUrl(url: String?): Boolean {
        if (!isValidMediaUrl(url)) return false
        val u = url!!.trim().lowercase()
        return u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png") || u.endsWith(".webp") ||
                u.endsWith(".gif") || u.contains("/image/") || u.contains("image_") || u.contains(".jpg?")
    }

    /**
     * Parses a raw JSON payload returned by `/api/feeds`, `/api/posts`, or `/api/posts/by-user`.
     */
    fun parseFeedResponseJson(
        responseText: String,
        allowLegacyPostParser: Boolean = false,
        viewerId: Long? = null
    ): List<Post> {
        val result = mutableListOf<Post>()
        val trimmed = responseText.trim()
        if (trimmed.isBlank()) return result
        try {
            if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("feed")
                    ?: root.optJSONArray("posts")
                    ?: root.optJSONArray("data")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val parsed = if (allowLegacyPostParser) {
                            parseFeedItemToPost(obj, viewerId) ?: parsePostJson(obj, viewerId)
                        } else {
                            parseFeedItemToPost(obj, viewerId)
                        }
                        parsed?.let { result.add(it) }
                    }
                }
            } else if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = if (allowLegacyPostParser) {
                        parseFeedItemToPost(obj, viewerId) ?: parsePostJson(obj, viewerId)
                    } else {
                        parseFeedItemToPost(obj, viewerId)
                    }
                    parsed?.let { result.add(it) }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    /**
     * Loads previously persisted feed posts from local disk cache (0 KB network, 0 DB hits).
     */
    suspend fun loadCachedFeedPosts(userId: Long?): List<Post> = withContext(Dispatchers.IO) {
        val key = if (userId != null && userId > 0L) {
            FeedDiskCache.feedKey(userId)
        } else {
            FeedDiskCache.guestPostsKey()
        }
        FeedDiskCache.getMemoryPosts(key)?.let { if (it.isNotEmpty()) return@withContext it }
        val payload = FeedDiskCache.readStreamSync(key) ?: return@withContext emptyList()
        val parsed = parseFeedResponseJson(
            responseText = payload.rawJson,
            allowLegacyPostParser = (userId == null || userId <= 0L),
            viewerId = userId?.takeIf { it > 0L }
        )
        val reconciled = FeedDiskCache.applyLocalOverrides(parsed)
        if (reconciled.isNotEmpty()) {
            FeedDiskCache.putMemoryPosts(key, reconciled)
        }
        reconciled
    }

    /**
     * Loads previously persisted user profile posts from local disk cache (0 KB network, 0 DB hits).
     */
    suspend fun loadCachedUserPosts(userId: Long, viewerId: Long? = null): List<Post> = withContext(Dispatchers.IO) {
        if (userId <= 0L) return@withContext emptyList()
        val resolvedViewerId = viewerId?.takeIf { it > 0L }
        val key = FeedDiskCache.userPostsKey(userId, resolvedViewerId)
        FeedDiskCache.getMemoryPosts(key)?.let { if (it.isNotEmpty()) return@withContext it }
        val payload = FeedDiskCache.readStreamSync(key) ?: return@withContext emptyList()
        val parsed = parseFeedResponseJson(
            responseText = payload.rawJson,
            allowLegacyPostParser = true,
            viewerId = resolvedViewerId
        )
        val reconciled = FeedDiskCache.applyLocalOverrides(parsed)
        if (reconciled.isNotEmpty()) {
            FeedDiskCache.putMemoryPosts(key, reconciled)
        }
        reconciled
    }

    /**
     * Fetch feed posts from api/feeds (used when user is logged in).
     * Uses persistent FeedDiskCache + conditional ETag/If-Modified-Since headers (304 = 0 bytes)
     * while strictly preserving server-side content mixing order from feeds.ts.
     */
    suspend fun fetchFeedPosts(
        userId: Long? = null,
        limit: Int = 25,
        forceRefresh: Boolean = false
    ): List<Post> = withContext(Dispatchers.IO) {
        val cacheKey = if (userId != null && userId > 0L) {
            FeedDiskCache.feedKey(userId)
        } else {
            FeedDiskCache.guestPostsKey()
        }

        // Fast path: return cached mixed feed if still fresh and not dirty
        if (!forceRefresh && FeedDiskCache.isFresh(cacheKey, FeedDiskCache.FEED_FRESH_TTL_MS)) {
            val cached = loadCachedFeedPosts(userId)
            if (cached.isNotEmpty()) return@withContext cached
        }

        val existingMeta = FeedDiskCache.getMeta(cacheKey)
        try {
            val url = if (userId != null && userId > 0) {
                URL("$BASE_URL/api/feeds?userId=$userId&limit=$limit")
            } else {
                URL("$BASE_URL/api/feeds?limit=$limit")
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (userId != null && userId > 0) {
                    setRequestProperty("x-user-id", userId.toString())
                }
                if (!forceRefresh) {
                    existingMeta?.etag?.let { setRequestProperty("If-None-Match", it) }
                    existingMeta?.lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
            }

            val code = conn.responseCode
            val respEtag = conn.getHeaderField("ETag")
            val respLastMod = conn.getHeaderField("Last-Modified")

            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                conn.disconnect()
                FeedDiskCache.touchStreamNotModified(cacheKey, respEtag, respLastMod)
                return@withContext loadCachedFeedPosts(userId)
            }

            if (code in 200..299) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val responseText = reader.use { it.readText() }.trim()
                conn.disconnect()
                val parsed = parseFeedResponseJson(
                    responseText = responseText,
                    allowLegacyPostParser = false,
                    viewerId = userId?.takeIf { it > 0L }
                )
                if (parsed.isNotEmpty()) {
                    // Preserve server's exact mixed feed order and persist to disk
                    FeedDiskCache.saveStreamSync(
                        key = cacheKey,
                        rawJson = responseText,
                        parsedPosts = parsed,
                        etag = respEtag,
                        lastModified = respLastMod
                    )
                    return@withContext FeedDiskCache.applyLocalOverrides(parsed)
                }
                return@withContext loadCachedFeedPosts(userId)
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // Offline / error resilience: fall back cleanly to persistent disk cache
        loadCachedFeedPosts(userId)
    }

    /**
     * Fetch public posts from api/posts (used for non-logged-in guest users).
     * Persists mixed responses in FeedDiskCache and supports conditional 304 revalidation.
     */
    suspend fun fetchPublicPosts(
        limit: Int = 25,
        forceRefresh: Boolean = false
    ): List<Post> = withContext(Dispatchers.IO) {
        val cacheKey = FeedDiskCache.guestPostsKey()
        if (!forceRefresh && FeedDiskCache.isFresh(cacheKey, FeedDiskCache.FEED_FRESH_TTL_MS)) {
            val cached = loadCachedFeedPosts(null)
            if (cached.isNotEmpty()) return@withContext cached
        }

        val existingMeta = FeedDiskCache.getMeta(cacheKey)
        try {
            val url = URL("$BASE_URL/api/posts?limit=$limit")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (!forceRefresh) {
                    existingMeta?.etag?.let { setRequestProperty("If-None-Match", it) }
                    existingMeta?.lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
            }

            val code = conn.responseCode
            val respEtag = conn.getHeaderField("ETag")
            val respLastMod = conn.getHeaderField("Last-Modified")

            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                conn.disconnect()
                FeedDiskCache.touchStreamNotModified(cacheKey, respEtag, respLastMod)
                return@withContext loadCachedFeedPosts(null)
            }

            if (code in 200..299) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val responseText = reader.use { it.readText() }.trim()
                conn.disconnect()
                val parsed = parseFeedResponseJson(responseText, allowLegacyPostParser = true)
                if (parsed.isNotEmpty()) {
                    FeedDiskCache.saveStreamSync(
                        key = cacheKey,
                        rawJson = responseText,
                        parsedPosts = parsed,
                        etag = respEtag,
                        lastModified = respLastMod
                    )
                    return@withContext FeedDiskCache.applyLocalOverrides(parsed)
                }
                return@withContext loadCachedFeedPosts(null)
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        loadCachedFeedPosts(null)
    }

    /**
     * Fetch paginated public posts matching a canonical hashtag (e.g. "gpt", "technology").
     * Queries backend hashtag endpoint when available and falls back to paginated /api/posts & /api/feeds
     * filtered strictly by SocialEntityParser canonical hashtag match.
     */
    suspend fun fetchPostsByHashtag(
        rawTag: String,
        userId: Long? = null,
        limit: Int = 10,
        offset: Int = 0,
        sort: String = "latest"
    ): List<Post> = withContext(Dispatchers.IO) {
        val canonical = SocialEntityParser.normalizeHashtag(rawTag)
        if (canonical.isBlank()) return@withContext emptyList()

        val collected = mutableListOf<Post>()

        fun parseListResponse(responseText: String) {
            if (responseText.startsWith("[")) {
                val arr = JSONArray(responseText)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    (parseFeedItemToPost(obj) ?: parsePostJson(obj))?.let { collected.add(it) }
                }
            } else if (responseText.startsWith("{")) {
                val root = JSONObject(responseText)
                val arr = root.optJSONArray("posts")
                    ?: root.optJSONArray("feed")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("results")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        (parseFeedItemToPost(obj) ?: parsePostJson(obj))?.let { collected.add(it) }
                    }
                }
            }
        }

        // 1. Try dedicated hashtag query parameter on /api/posts
        try {
            val encodedTag = java.net.URLEncoder.encode(canonical, "UTF-8")
            val encodedSort = java.net.URLEncoder.encode(sort, "UTF-8")
            val url = URL("$BASE_URL/api/posts?hashtag=$encodedTag&limit=$limit&offset=$offset&sort=$encodedSort")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (userId != null && userId > 0) setRequestProperty("x-user-id", userId.toString())
            }
            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                parseListResponse(text)
            }
            conn.disconnect()
        } catch (_: Exception) {}

        // Strictly verify hashtag match so backends that ignore ?hashtag= never return unrelated posts
        var matched = collected.filter { p ->
            SocialEntityParser.containsHashtag(p.content, canonical) ||
                SocialEntityParser.containsHashtag(p.sharedPost?.content, canonical)
        }.distinctBy { "${it.postType}:${it.id}" }

        // 2. If server ignored pagination/hashtag or returned empty on first page, use cached feed first before network
        if (matched.isEmpty() && offset == 0) {
            val fallbackFeed = fetchFeedPosts(userId = userId, limit = 30, forceRefresh = false)
            val fallbackPublic = if (fallbackFeed.size < 20) fetchPublicPosts(limit = 30, forceRefresh = false) else emptyList()
            matched = (fallbackFeed + fallbackPublic)
                .distinctBy { "${it.postType}:${it.id}" }
                .filter { p ->
                    SocialEntityParser.containsHashtag(p.content, canonical) ||
                        SocialEntityParser.containsHashtag(p.sharedPost?.content, canonical)
                }
        }

        val sorted = if (sort.equals("popular", ignoreCase = true)) {
            matched.sortedByDescending { it.likesCount + it.commentsCount * 2 + it.sharesCount * 2 }
        } else {
            matched.sortedByDescending { it.id }
        }

        if (offset > 0 && sorted.size > offset) {
            sorted.drop(offset).take(limit)
        } else {
            sorted.take(limit)
        }
    }

    /**
     * Fetch user posts from api/posts/by-user (used for user profiles).
     * Persisted in FeedDiskCache with conditional 304 support to avoid repeat DB hits.
     */
    suspend fun fetchUserPosts(
        userId: Long,
        limit: Int = 25,
        forceRefresh: Boolean = false,
        viewerId: Long? = null
    ): List<Post> = withContext(Dispatchers.IO) {
        val resolvedViewerId = viewerId?.takeIf { it > 0L }
            ?: UserSessionManager.getCurrentUser()?.id?.takeIf { it > 0L }
        val cacheKey = FeedDiskCache.userPostsKey(userId, resolvedViewerId)
        if (!forceRefresh && FeedDiskCache.isFresh(cacheKey, FeedDiskCache.USER_POSTS_FRESH_TTL_MS)) {
            val cached = loadCachedUserPosts(userId, resolvedViewerId)
            if (cached.isNotEmpty()) return@withContext cached
        }

        val existingMeta = FeedDiskCache.getMeta(cacheKey)
        val result = mutableListOf<Post>()
        var rawSaved: String? = null
        var etagSaved: String? = null
        var lastModSaved: String? = null
        val viewerQuerySuffix = if (resolvedViewerId != null) {
            "&viewer_id=$resolvedViewerId&viewerId=$resolvedViewerId"
        } else ""

        try {
            val url = URL("$BASE_URL/api/posts/by-user?user_id=$userId&limit=$limit$viewerQuerySuffix")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (resolvedViewerId != null) {
                    setRequestProperty("x-user-id", resolvedViewerId.toString())
                }
                if (!forceRefresh) {
                    existingMeta?.etag?.let { setRequestProperty("If-None-Match", it) }
                    existingMeta?.lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
            }

            val code = conn.responseCode
            etagSaved = conn.getHeaderField("ETag")
            lastModSaved = conn.getHeaderField("Last-Modified")

            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                conn.disconnect()
                FeedDiskCache.touchStreamNotModified(cacheKey, etagSaved, lastModSaved)
                return@withContext loadCachedUserPosts(userId, resolvedViewerId)
            }

            if (code in 200..299) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val responseText = reader.use { it.readText() }.trim()
                val parsed = parseFeedResponseJson(
                    responseText = responseText,
                    allowLegacyPostParser = false,
                    viewerId = resolvedViewerId
                )
                if (parsed.isNotEmpty()) {
                    result.addAll(parsed)
                    rawSaved = responseText
                }
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Fallback to /api/posts?user_id=$userId if empty
        if (result.isEmpty()) {
            try {
                val url = URL("$BASE_URL/api/posts?user_id=$userId&limit=$limit$viewerQuerySuffix")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    if (resolvedViewerId != null) {
                        setRequestProperty("x-user-id", resolvedViewerId.toString())
                    }
                }
                if (conn.responseCode in 200..299) {
                    val reader = BufferedReader(InputStreamReader(conn.inputStream))
                    val responseText = reader.use { it.readText() }.trim()
                    val parsed = parseFeedResponseJson(
                        responseText = responseText,
                        allowLegacyPostParser = true,
                        viewerId = resolvedViewerId
                    )
                    if (parsed.isNotEmpty()) {
                        result.addAll(parsed)
                        rawSaved = responseText
                    }
                }
                conn.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (result.isNotEmpty() && !rawSaved.isNullOrBlank()) {
            FeedDiskCache.saveStreamSync(
                key = cacheKey,
                rawJson = rawSaved,
                parsedPosts = result,
                etag = etagSaved,
                lastModified = lastModSaved
            )
            return@withContext FeedDiskCache.applyLocalOverrides(result)
        }

        loadCachedUserPosts(userId, resolvedViewerId)
    }

    /**
     * Create post via POST /api/posts — single endpoint for text, images, and videos
     */
    suspend fun createPost(
        userId: Long,
        content: String,
        mediaUrl: String? = null,
        mediaUrls: List<String> = emptyList(),
        mediaType: String? = null,
        mediaTypes: List<String> = emptyList(),
        videoUrl: String? = null,
        thumbnailUrl: String? = null,
        mediaMeta: List<MediaMetaItem> = emptyList(),
        feeling: String? = null,
        location: String? = null,
        background: String? = null,
        taggedUsers: List<Long> = emptyList(),
        type: String? = null,
        visibility: String = "public",
        linkPreview: LinkPreview? = null
    ): Post? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/api/posts")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 60000
                readTimeout = 120000
                useCaches = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
            }

            val isVideo = (type == "video" || mediaType == "video")
            val isImage = (type == "image" || mediaType == "image" || (!isVideo && (mediaUrls.isNotEmpty() || !mediaUrl.isNullOrBlank())))
            val resolvedPostType = if (isVideo) "video" else if (isImage) "image" else (type ?: "text")

            val body = JSONObject().apply {
                put("user_id", userId)
                put("content", content.trim())
                if (!mediaUrl.isNullOrBlank()) put("media_url", mediaUrl)
                if (mediaUrls.isNotEmpty()) {
                    put("media_urls", JSONArray(mediaUrls))
                }

                if (isImage) {
                    put("media_type", "image")
                    put("type", "image")
                    // Do NOT send video_url, thumbnail_url, or thumb for image posts
                } else if (isVideo) {
                    put("media_type", "video")
                    put("type", "video")
                    if (!videoUrl.isNullOrBlank()) put("video_url", videoUrl)
                    val resolvedThumb = thumbnailUrl ?: mediaMeta.firstOrNull()?.thumbnailUrl ?: mediaMeta.firstOrNull()?.thumb
                    if (!resolvedThumb.isNullOrBlank()) {
                        put("thumbnail_url", resolvedThumb)
                        put("thumb_url", resolvedThumb)
                        put("thumb", resolvedThumb)
                    }
                } else {
                    put("type", resolvedPostType)
                    if (!mediaType.isNullOrBlank()) put("media_type", mediaType)
                }

                if (mediaTypes.isNotEmpty()) {
                    put("media_types", JSONArray(mediaTypes))
                }

                if (mediaMeta.isNotEmpty()) {
                    val metaArray = JSONArray()
                    for (item in mediaMeta) {
                        val itemType = if (!item.type.isNullOrBlank()) item.type else (if (isVideo) "video" else "image")
                        if (itemType == "image" || (isImage && !isVideo)) {
                            // Exact web outcome: [{"thumb":"...","feed":"...","full":"...","type":"image"}]
                            val mObj = JSONObject().apply {
                                val th = item.thumb ?: item.thumbnailUrl ?: item.feed ?: item.full
                                if (!th.isNullOrBlank()) put("thumb", th)
                                val fd = item.feed ?: item.full ?: item.thumb
                                if (!fd.isNullOrBlank()) put("feed", fd)
                                val fl = item.full ?: item.feed ?: item.thumb
                                if (!fl.isNullOrBlank()) put("full", fl)
                                put("type", "image")
                                if (item.width != null && item.width > 0) put("width", item.width)
                                if (item.height != null && item.height > 0) put("height", item.height)
                            }
                            metaArray.put(mObj)
                        } else {
                            // Video format
                            val mObj = JSONObject().apply {
                                if (!item.original.isNullOrBlank()) put("original", item.original)
                                if (!item.resolution1080.isNullOrBlank()) put("1080", item.resolution1080)
                                if (!item.resolution720.isNullOrBlank()) put("720", item.resolution720)
                                val th = item.thumbnailUrl ?: item.thumb
                                if (!th.isNullOrBlank()) {
                                    put("thumbnail_url", th)
                                    put("thumb", th)
                                }
                                if (!item.feed.isNullOrBlank()) put("feed", item.feed)
                                if (!item.full.isNullOrBlank()) put("full", item.full)
                                put("type", "video")
                                if (item.width != null) put("width", item.width)
                                if (item.height != null) put("height", item.height)
                                if (item.duration != null) put("duration", item.duration)
                            }
                            metaArray.put(mObj)
                        }
                    }
                    put("media_meta", metaArray)
                }
                put("feed_key", "post:${System.currentTimeMillis()}")
                put("visibility", visibility)
                if (!feeling.isNullOrBlank()) put("feeling", feeling)
                if (!location.isNullOrBlank()) put("location", location)
                val isMedia = mediaUrls.isNotEmpty() || !mediaUrl.isNullOrBlank() || type == "video" || type == "image"
                if (!isMedia && linkPreview != null) {
                    put("link_preview", LinkPreviewService.toJsonObject(linkPreview))
                    put("link_url", linkPreview.url)
                    put("link_title", linkPreview.title)
                    put("link_description", linkPreview.description)
                    if (!linkPreview.image.isNullOrBlank()) put("link_image", linkPreview.image)
                    put("link_domain", linkPreview.domain)
                }
                val cleanBackground = if (isMedia) null else background?.takeIf {
                    it.isNotBlank() && !it.startsWith("style:none") && !it.equals("none", ignoreCase = true) && !it.equals("null", ignoreCase = true)
                }
                if (!cleanBackground.isNullOrBlank()) {
                    put("background", cleanBackground)
                    put("colours", cleanBackground)
                    put("background_style", cleanBackground)
                    if (cleanBackground.startsWith("reality:", ignoreCase = true)) {
                        val parts = cleanBackground.split("|")
                        val bgId = parts.firstOrNull()?.substringAfter(":")?.trim()
                        if (!bgId.isNullOrBlank()) {
                            put("background_id", bgId)
                            put("animated_background_id", bgId.toLongOrNull() ?: bgId)
                        }
                        for (part in parts.drop(1)) {
                            val idx = part.indexOf(':')
                            if (idx > 0 && idx < part.lastIndex) {
                                val k = part.substring(0, idx).trim().lowercase()
                                val v = part.substring(idx + 1).trim()
                                when (k) {
                                    "bgtype" -> put("background_type", v)
                                    "color" -> put("text_color", v)
                                    "size" -> v.toIntOrNull()?.let { put("font_size", it) }
                                    "font" -> put("font_style", v)
                                    "weight" -> put("font_weight", v)
                                    "align" -> put("text_align", v)
                                    "pos" -> put("text_position", v)
                                }
                            }
                        }
                    }
                }
                if (taggedUsers.isNotEmpty()) {
                    put("tagged_users", JSONArray(taggedUsers))
                }
                val extractedHashtags = SocialEntityParser.extractHashtags(content)
                if (extractedHashtags.isNotEmpty()) {
                    put("hashtags", JSONArray(extractedHashtags))
                }
                if (taggedUsers.isNotEmpty()) {
                    put("mentioned_user_ids", JSONArray(taggedUsers))
                }
            }

            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                if (text.startsWith("{")) {
                    val root = JSONObject(text)
                    val postObj = root.optJSONObject("post") ?: root
                    return@withContext parseFeedItemToPost(postObj)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
        null
    }

    fun parseFeedItemToPostExternal(obj: JSONObject, viewerId: Long? = null): Post? = parseFeedItemToPost(obj, viewerId)

    private fun extractEventRsvpTriple(
        primary: JSONObject,
        secondary: JSONObject?,
        viewerId: Long?
    ): Triple<String, Int, Int> {
        fun optIntFromBoth(vararg keys: String): Int? {
            for (k in keys) {
                if (primary.has(k) && !primary.isNull(k)) return primary.optInt(k)
                if (secondary != null && secondary.has(k) && !secondary.isNull(k)) return secondary.optInt(k)
            }
            return null
        }

        val attendeesArr = primary.optJSONArray("attendees")
            ?: secondary?.optJSONArray("attendees")
        val interestedArr = primary.optJSONArray("interested_ids")
            ?: primary.optJSONArray("interested")
            ?: secondary?.optJSONArray("interested_ids")
            ?: secondary?.optJSONArray("interested")

        val goingCount = (optIntFromBoth("attending_count", "going_count", "attendees_count")
            ?: attendeesArr?.length()
            ?: 0).coerceAtLeast(0)
        val interestedCount = (optIntFromBoth("interested_count")
            ?: interestedArr?.length()
            ?: 0).coerceAtLeast(0)

        var isGoingFromArray = false
        var isInterestedFromArray = false
        if (viewerId != null && viewerId > 0L) {
            if (attendeesArr != null) {
                for (i in 0 until attendeesArr.length()) {
                    val v = attendeesArr.optLong(i, -1L)
                    val objId = attendeesArr.optJSONObject(i)?.optLong("user_id", attendeesArr.optJSONObject(i)?.optLong("id", -1L) ?: -1L) ?: -1L
                    if (v == viewerId || objId == viewerId) {
                        isGoingFromArray = true
                        break
                    }
                }
            }
            if (interestedArr != null) {
                for (i in 0 until interestedArr.length()) {
                    val v = interestedArr.optLong(i, -1L)
                    val objId = interestedArr.optJSONObject(i)?.optLong("user_id", interestedArr.optJSONObject(i)?.optLong("id", -1L) ?: -1L) ?: -1L
                    if (v == viewerId || objId == viewerId) {
                        isInterestedFromArray = true
                        break
                    }
                }
            }
        }

        val statusKeys = listOf("user_rsvp_status", "my_rsvp_status", "rsvp_status", "my_status")
        var rawRsvp = ""
        for (k in statusKeys) {
            val v1 = if (primary.has(k) && !primary.isNull(k)) primary.optString(k, "").trim() else ""
            if (v1.isNotBlank() && !v1.equals("null", ignoreCase = true) && !v1.equals("undefined", ignoreCase = true)) {
                rawRsvp = v1
                break
            }
            val v2 = if (secondary != null && secondary.has(k) && !secondary.isNull(k)) secondary.optString(k, "").trim() else ""
            if (v2.isNotBlank() && !v2.equals("null", ignoreCase = true) && !v2.equals("undefined", ignoreCase = true)) {
                rawRsvp = v2
                break
            }
        }

        val flagGoing = primary.optBoolean("is_going", false) || primary.optBoolean("isGoing", false) ||
            primary.optBoolean("is_attending", false) || primary.optInt("is_going", 0) == 1 ||
            (secondary?.optBoolean("is_going", false) == true) || (secondary?.optBoolean("isGoing", false) == true) ||
            (secondary?.optBoolean("is_attending", false) == true) || (secondary?.optInt("is_going", 0) == 1)
        val flagInterested = primary.optBoolean("is_interested", false) || primary.optBoolean("isInterested", false) ||
            primary.optInt("is_interested", 0) == 1 ||
            (secondary?.optBoolean("is_interested", false) == true) || (secondary?.optBoolean("isInterested", false) == true) ||
            (secondary?.optInt("is_interested", 0) == 1)

        val resolvedStatus = when {
            rawRsvp.equals("going", ignoreCase = true) || rawRsvp.equals("attending", ignoreCase = true) || isGoingFromArray || flagGoing -> "going"
            rawRsvp.equals("interested", ignoreCase = true) || isInterestedFromArray || flagInterested -> "interested"
            else -> ""
        }
        return Triple(resolvedStatus, goingCount, interestedCount)
    }

    internal fun parseFeedItemToPost(rawObj: JSONObject, viewerId: Long? = null): Post? {
        if (rawObj.optInt("is_deleted", 0) == 1) return null

        val dataObj = rawObj.optJSONObject("data") ?: rawObj.optJSONObject("post")
        val obj = dataObj ?: rawObj
        if (obj.optInt("is_deleted", 0) == 1) return null

        val id = obj.optLong("id", rawObj.optLong("id", obj.optLong("post_id", rawObj.optLong("post_id", System.currentTimeMillis()))))
        val userId = obj.optLong("user_id", rawObj.optLong("user_id", obj.optLong("owner_id", rawObj.optLong("owner_id", 1L))))
        val authorObj = obj.optJSONObject("author") ?: obj.optJSONObject("user")
            ?: rawObj.optJSONObject("author") ?: rawObj.optJSONObject("user")

        val authorName = authorObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("display_name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("full_name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("full_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("full_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("owner_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("owner_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("creator_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("creator_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("display_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("display_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val username = authorObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: if (authorName.isNotBlank() && !authorName.startsWith("User")) "@${authorName.lowercase().replace(" ", "")}" else ""

        val avatar = authorObj?.optString("profile_image_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("avatar_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("profile_image")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("profile_image").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val isVerified = authorObj?.optBoolean("is_verified", false)
            ?: (authorObj?.optInt("is_verified", 0) == 1)
            || obj.optBoolean("is_verified", rawObj.optBoolean("is_verified", obj.optBoolean("verified", rawObj.optBoolean("verified", false))))
            || obj.optInt("is_verified", 0) == 1
            || rawObj.optInt("is_verified", 0) == 1
        val role = authorObj?.optString("role") ?: obj.optString("role", rawObj.optString("role", "user"))

        val author = User(
            id = userId,
            name = authorName.ifBlank { if (username.isNotBlank()) username.removePrefix("@") else "" },
            username = username,
            profileImageUrl = avatar,
            isVerified = isVerified,
            role = role
        )

        val rawContent = obj.optString("content").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("content").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: obj.optString("description").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("description").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: ""
        val content = rawContent.trim().let { if (it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)) "" else it }

        val mediaUrls = extractMediaUrls(obj).ifEmpty { extractMediaUrls(rawObj) }
        val mediaTypes = extractMediaTypes(obj).ifEmpty { extractMediaTypes(rawObj) }
        val mediaMeta = extractMediaMeta(obj).ifEmpty { extractMediaMeta(rawObj) }
        val mediaUrl = obj.optString("media_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("media_url").takeIf { it.isNotBlank() && it != "null" }
            ?: mediaUrls.firstOrNull()

        val metaObj = obj.optJSONObject("meta") ?: rawObj.optJSONObject("meta")
        val rawBackgroundStyle = obj.optString("colours").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("colours").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background_style").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background_style").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background_color").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background_color").takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("colours")?.takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("background_style")?.takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("background")?.takeIf { it.isNotBlank() && it != "null" }
            ?: synthesizeRealityStyleFromFields(obj, rawObj, metaObj)

        val hasMedia = !mediaUrl.isNullOrBlank() || mediaUrls.isNotEmpty()
        val backgroundStyle = if (hasMedia) null else rawBackgroundStyle?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")?.takeIf {
            it.isNotBlank() && it != "null" && it != "undefined" && !it.equals("none", ignoreCase = true) && !it.startsWith("style:none") && !it.startsWith("none|")
        }

        val groupId = if (obj.has("group_id") && !obj.isNull("group_id") && obj.optLong("group_id") > 0) {
            obj.optLong("group_id")
        } else if (rawObj.has("group_id") && !rawObj.isNull("group_id") && rawObj.optLong("group_id") > 0) {
            rawObj.optLong("group_id")
        } else null

        val groupName = obj.optString("group_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("group_name").takeIf { it.isNotBlank() && it != "null" }
        val groupImage = obj.optString("group_image").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("group_image").takeIf { it.isNotBlank() && it != "null" }

        val rawDate = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
        val timestamp = formatTimestamp(rawDate)

        val likesCount = when {
            obj.has("reactions_count") && !obj.isNull("reactions_count") -> obj.optInt("reactions_count", 0)
            obj.has("likes_count") && !obj.isNull("likes_count") -> obj.optInt("likes_count", 0)
            obj.has("likesCount") && !obj.isNull("likesCount") -> obj.optInt("likesCount", 0)
            rawObj.has("reactions_count") && !rawObj.isNull("reactions_count") -> rawObj.optInt("reactions_count", 0)
            rawObj.has("likes_count") && !rawObj.isNull("likes_count") -> rawObj.optInt("likes_count", 0)
            rawObj.has("likesCount") && !rawObj.isNull("likesCount") -> rawObj.optInt("likesCount", 0)
            else -> 0
        }
        val commentsCount = when {
            obj.has("comments_count") && !obj.isNull("comments_count") -> obj.optInt("comments_count", 0)
            obj.has("commentsCount") && !obj.isNull("commentsCount") -> obj.optInt("commentsCount", 0)
            obj.has("reviews_count") && !obj.isNull("reviews_count") -> obj.optInt("reviews_count", 0)
            rawObj.has("comments_count") && !rawObj.isNull("comments_count") -> rawObj.optInt("comments_count", 0)
            rawObj.has("commentsCount") && !rawObj.isNull("commentsCount") -> rawObj.optInt("commentsCount", 0)
            else -> 0
        }
        val sharesCount = obj.optInt("shares", obj.optInt("shares_count", rawObj.optInt("shares", rawObj.optInt("shares_count", 0))))

        val source = obj.optString("source").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val itemType = obj.optString("item_type").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val postTypeRaw = obj.optString("post_type").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val feedKey = obj.optString("feed_key", "")

        val metaKind = metaObj?.optString("kind", "")?.takeIf { it.isNotBlank() }
            ?: metaObj?.optString("type", "")?.takeIf { it.isNotBlank() }
            ?: ""

        // Strict source classification: posts must NEVER be classified as events, products, or songs
        val isSourcePost = source == "post" || itemType == "post" || feedKey.startsWith("post:") || feedKey.startsWith("ad_post:")

        // 1. EVENT DETECTION: only true if item is genuinely an event from feeds.ts
        val isEvent = !isSourcePost && (
            source == "event" || itemType == "event" || postTypeRaw == "event" ||
            feedKey.startsWith("event:") || metaKind == "event" ||
            (!obj.isNull("event_id") && obj.optLong("event_id", 0L) > 0)
        )

        val event = if (isEvent) {
            val evObj = metaObj?.optJSONObject("event") ?: obj.optJSONObject("event") ?: obj
            val evId = evObj.optLong("id", obj.optLong("event_id", obj.optLong("id", id)))
            val evTitle = evObj.optString("title").ifBlank { obj.optString("title", content) }
            val evDate = evObj.optString("event_date").ifBlank {
                evObj.optString("date", obj.optString("event_date", obj.optString("date", "Oct 24, 2026")))
            }
            val evLoc = evObj.optString("location", obj.optString("location", "Tanzania"))
            val evImg = evObj.optString("cover_url").ifBlank {
                evObj.optString("image", obj.optString("cover_url", mediaUrl ?: "https://images.unsplash.com/photo-1501281668745-f7f57925c3b4?auto=format&fit=crop&w=1500&q=80"))
            }
            val evDesc = evObj.optString("description").ifBlank {
                obj.optString("event_description", obj.optString("description", content))
            }
            val (resolvedRsvp, evGoing, evInterested) = extractEventRsvpTriple(
                primary = obj,
                secondary = if (evObj === obj) rawObj else evObj,
                viewerId = viewerId
            )

            Event(
                id = evId,
                title = evTitle,
                date = evDate,
                location = evLoc,
                imageUrl = evImg,
                description = evDesc,
                interestedCount = evInterested,
                goingCount = evGoing,
                isGoing = resolvedRsvp == "going",
                isInterested = resolvedRsvp == "interested",
                organizer = author,
                userRsvpStatus = resolvedRsvp,
                likesCount = likesCount,
                commentsCount = commentsCount,
                sharesCount = sharesCount
            )
        } else null

        // 2. PRODUCT DETECTION: only true if item is genuinely a product from feeds.ts
        val isProduct = !isSourcePost && !isEvent && (
            source == "product" || itemType == "product" || postTypeRaw == "product" || postTypeRaw == "marketplace" ||
            feedKey.startsWith("product:") || metaKind == "product" ||
            (!obj.isNull("product_id2") && obj.optLong("product_id2", 0L) > 0) ||
            (!obj.isNull("product_id") && obj.optLong("product_id", 0L) > 0)
        )

        val product = if (isProduct) {
            val pObj = metaObj?.optJSONObject("marketplace") ?: metaObj?.optJSONObject("product") ?: obj.optJSONObject("product") ?: obj
            val pId = pObj.optLong("product_id", pObj.optLong("id", obj.optLong("id", id)))
            val pTitle = pObj.optString("title").ifBlank { obj.optString("title", content) }
            val pMainPrice = pObj.optDouble("main_price", pObj.optDouble("price", obj.optDouble("main_price", 0.0)))
            val pDiscPrice = if (pObj.has("discount_price") && !pObj.isNull("discount_price")) {
                pObj.optDouble("discount_price", 0.0).takeIf { it > 0 }
            } else null
            val pLoc = pObj.optString("location", pObj.optString("address", obj.optString("location", "Tanzania")))
            val pDesc = pObj.optString("description", obj.optString("description", content))
            val pImages = extractMediaUrls(pObj).ifEmpty { mediaUrls }
            val pPrimaryImg = pImages.firstOrNull() ?: mediaUrl ?: "https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f?w=800"

            fun JSONObject.optClean(key: String): String {
                if (!has(key) || isNull(key)) return ""
                val v = optString(key, "").trim()
                return if (v.equals("null", ignoreCase = true) || v.equals("undefined", ignoreCase = true)) "" else v
            }
            val pSellerObj = pObj.optJSONObject("seller") ?: pObj.optJSONObject("user") ?: obj.optJSONObject("seller")
            val pSellerName = author.name.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("undefined", ignoreCase = true) }
                ?: pObj.optClean("seller_name")
                    .ifBlank { pObj.optClean("sellerName") }
                    .ifBlank { obj.optClean("seller_name") }
                    .ifBlank { pSellerObj?.optClean("name").orEmpty() }
                    .ifBlank { pSellerObj?.optClean("username")?.removePrefix("@").orEmpty() }
                    .ifBlank { pObj.optClean("seller_username").removePrefix("@") }
                    .ifBlank { author.username.removePrefix("@") }
                    .ifBlank { "Seller" }
            val pSellerId = author.id.takeIf { it > 0L }
                ?: pObj.optLong("seller_id", pObj.optLong("user_id", pSellerObj?.optLong("id", 0L) ?: 0L))
            val pSellerAvatar = author.profileImageUrl.ifBlank {
                pObj.optClean("seller_avatar")
                    .ifBlank { pSellerObj?.optClean("profile_image_url").orEmpty() }
                    .ifBlank { pSellerObj?.optClean("avatar_url").orEmpty() }
            }
            val resolvedSeller = author.copy(
                id = if (pSellerId > 0L) pSellerId else author.id,
                name = pSellerName,
                profileImageUrl = pSellerAvatar
            )

            Product(
                id = pId,
                title = pTitle,
                price = pMainPrice,
                discountPrice = pDiscPrice,
                currency = pObj.optString("currency", "TZS"),
                category = pObj.optString("category", "General"),
                location = pLoc,
                country = pObj.optString("country", "TZ"),
                imageUrl = pPrimaryImg,
                images = pImages,
                description = pDesc,
                seller = resolvedSeller,
                views = obj.optInt("views", 0),
                likesCount = likesCount,
                commentsCount = commentsCount,
                sharesCount = sharesCount,
                myReaction = obj.optString("my_reaction").takeIf { it.isNotBlank() && it != "null" },
                isLiked = obj.optBoolean("is_liked", false)
            )
        } else null

        // 3. MUSIC / SONG DETECTION
        val isMusic = !isSourcePost && !isEvent && !isProduct && (
            source == "song" || itemType == "song" || postTypeRaw == "song" || postTypeRaw == "music" ||
            feedKey.startsWith("song:") || feedKey.startsWith("music:") || metaKind == "music" ||
            (!obj.isNull("song_id2") && obj.optLong("song_id2", 0L) > 0)
        )

        val song = if (isMusic) {
            val sObj = metaObj?.optJSONObject("song") ?: obj.optJSONObject("song") ?: obj
            Song(
                id = sObj.optString("id", obj.optString("song_id2", id.toString())),
                title = sObj.optString("title", obj.optString("song_title", "Audio Track")),
                artist = sObj.optString("artist_name", obj.optString("song_artist_name", author.name)),
                album = sObj.optString("album_name", obj.optString("song_album_name", "Single")),
                cover = sObj.optString("cover_image_url", obj.optString("song_cover_image_url", mediaUrl ?: "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp")),
                audioUrl = sObj.optString("audio_url", ""),
                durationSeconds = sObj.optInt("duration_seconds", obj.optInt("song_duration_seconds", 204)),
                genre = sObj.optString("genre", obj.optString("song_genre", "Afrobeats"))
            )
        } else null

        // 4. STORY DETECTION
        val isStory = !isSourcePost && (
            source == "story" || itemType == "story" || postTypeRaw == "story" ||
            feedKey.startsWith("story:") || metaKind == "story"
        )
        val story = if (isStory) {
            val stObj = obj.optJSONObject("story") ?: obj
            val stId = stObj.optLong("story_id", stObj.optLong("id", id))
            val stType = stObj.optString("type", if (mediaUrl?.contains("mp4") == true) "video" else "image")
            Story(
                id = stId,
                author = author,
                mediaUrl = mediaUrl ?: "",
                type = stType,
                textContent = content,
                backgroundStyle = backgroundStyle ?: "linear-gradient(45deg, #1877F2, #0055FF)",
                viewsCount = obj.optInt("views_count", obj.optInt("views", 0)),
                reactionsCount = likesCount,
                commentsCount = commentsCount,
                sharesCount = sharesCount
            )
        } else null

        // 5. SHARED ITEM DETECTION: product_share, event_share, song_share, story_share, share
        val isProductShare = source == "product_share" || itemType == "product_share" ||
                feedKey.startsWith("product_share:") || (!obj.isNull("shared_product") && obj.has("shared_product"))

        val isEventShare = source == "event_share" || itemType == "event_share" ||
                feedKey.startsWith("event_share:") || (!obj.isNull("shared_event") && obj.has("shared_event"))

        val isSongShare = source == "song_share" || itemType == "song_share" ||
                feedKey.startsWith("song_share:") || (!obj.isNull("shared_song") && obj.has("shared_song"))

        val isStoryShare = source == "story_share" || itemType == "story_share" ||
                feedKey.startsWith("story_share:") || (!obj.isNull("shared_story") && obj.has("shared_story"))

        val isPostShare = source == "share" || itemType == "share" || feedKey.startsWith("share:") ||
                (!obj.isNull("shared_post") && obj.has("shared_post") && !isProductShare && !isEventShare && !isSongShare && !isStoryShare)

        val sharedPost: Post? = when {
            isProductShare -> {
                val spObj = obj.optJSONObject("shared_product") ?: obj.optJSONObject("shared_post")
                if (spObj != null) {
                    val parsedP = MarketplaceApiService.parseProductJson(spObj) ?: Product(
                        id = spObj.optLong("product_id", spObj.optLong("id", 0L)),
                        title = spObj.optString("title", "Marketplace Item"),
                        price = spObj.optDouble("price", spObj.optDouble("main_price", 0.0)),
                        imageUrl = spObj.optString("image_url", spObj.optString("imageUrl", "")),
                        category = spObj.optString("category", "General"),
                        location = spObj.optString("location", spObj.optString("address", "Tanzania")),
                        description = spObj.optString("description", ""),
                        seller = author
                    )
                    val p = if ((parsedP.seller.name.isBlank() || parsedP.seller.name == "Seller" || parsedP.seller.name.equals("null", true)) && author.name.isNotBlank() && !author.name.equals("null", true)) {
                        parsedP.copy(seller = author)
                    } else parsedP
                    Post(
                        id = p.id,
                        author = p.seller,
                        content = p.description.ifBlank { p.title },
                        product = p,
                        postType = "product",
                        timestamp = timestamp
                    )
                } else null
            }
            isEventShare -> {
                val seObj = obj.optJSONObject("shared_event") ?: obj.optJSONObject("shared_post")
                if (seObj != null) {
                    val (sharedRsvp, sharedGoing, sharedInterested) = extractEventRsvpTriple(
                        primary = seObj,
                        secondary = obj,
                        viewerId = viewerId
                    )
                    val ev = Event(
                        id = seObj.optLong("id", 0L),
                        title = seObj.optString("title", "Event"),
                        date = seObj.optString("event_date", seObj.optString("date", "Oct 24, 2026")),
                        location = seObj.optString("location", "Tanzania"),
                        imageUrl = seObj.optString("cover_url", seObj.optString("image", "")),
                        description = seObj.optString("description", ""),
                        interestedCount = sharedInterested,
                        goingCount = sharedGoing,
                        isGoing = sharedRsvp == "going",
                        isInterested = sharedRsvp == "interested",
                        userRsvpStatus = sharedRsvp,
                        organizer = author
                    )
                    Post(
                        id = ev.id,
                        author = author,
                        content = ev.title,
                        event = ev,
                        postType = "event",
                        timestamp = timestamp
                    )
                } else null
            }
            isSongShare -> {
                val ssObj = obj.optJSONObject("shared_song") ?: obj.optJSONObject("shared_post")
                if (ssObj != null) {
                    val s = Song(
                        id = ssObj.optString("id", "0"),
                        title = ssObj.optString("title", "Track"),
                        artist = ssObj.optString("artist_name", author.name),
                        cover = ssObj.optString("cover_image_url", ""),
                        audioUrl = ssObj.optString("audio_url", ""),
                        durationSeconds = ssObj.optInt("duration_seconds", 204),
                        genre = ssObj.optString("genre", "Afrobeats")
                    )
                    Post(
                        id = s.id.toLongOrNull() ?: 0L,
                        author = author,
                        content = s.title,
                        song = s,
                        postType = "music",
                        timestamp = timestamp
                    )
                } else null
            }
            isStoryShare -> {
                val stObj = obj.optJSONObject("shared_story") ?: obj.optJSONObject("shared_post")
                if (stObj != null) {
                    val st = Story(
                        id = stObj.optLong("id", stObj.optLong("story_id", 0L)),
                        author = author,
                        mediaUrl = stObj.optString("media_url", ""),
                        type = stObj.optString("type", "image"),
                        textContent = stObj.optString("text_content", ""),
                        backgroundStyle = stObj.optString("background_style", "")
                    )
                    Post(
                        id = st.id,
                        author = author,
                        content = st.textContent,
                        story = st,
                        postType = "story",
                        timestamp = timestamp
                    )
                } else null
            }
            isPostShare -> {
                val spObj = obj.optJSONObject("shared_post") ?: obj.optJSONObject("sharedPost")
                spObj?.let { parseFeedItemToPost(it, viewerId) }
            }
            else -> {
                val spObj = obj.optJSONObject("shared_post") ?: obj.optJSONObject("sharedPost")
                spObj?.let { parseFeedItemToPost(it, viewerId) }
            }
        }

        // Sponsored / Ad detection from feeds.ts
        val sponsoredMetaJson = obj.optJSONObject("sponsored_meta") ?: metaObj?.optJSONObject("sponsored_meta")
        val isSponsored = feedKey.startsWith("ad_post:") ||
                obj.optBoolean("is_sponsored", false) || obj.optBoolean("sponsored", false) ||
                metaObj?.optInt("is_sponsored", 0) == 1 || sponsoredMetaJson != null
        val sponsoredHeadline = sponsoredMetaJson?.optString("headline")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("headline", "").takeIf { it != "null" }.orEmpty()
        val sponsoredCtaText = sponsoredMetaJson?.optString("cta_text")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("cta_text", "Learn More").takeIf { it.isNotBlank() && it != "null" }
            ?: "Learn More"
        val sponsoredCtaUrl = sponsoredMetaJson?.optString("cta_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: sponsoredMetaJson?.optString("destination_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("cta_url", "").takeIf { it != "null" }.orEmpty()
        val parsedSponsoredMeta = if (isSponsored) {
            val smAdId = sponsoredMetaJson?.optLong("ad_id", 0L)
                ?.takeIf { it > 0L }
                ?: obj.optLong("ad_id", 0L).takeIf { it > 0L }
                ?: 0L
            val smAdvertiserId = sponsoredMetaJson?.optLong("advertiser_id", 0L)
                ?.takeIf { it > 0L }
                ?: userId
            val smCampaignName = sponsoredMetaJson?.optString("campaign_name")?.takeIf { it.isNotBlank() && it != "null" }
                ?: sponsoredHeadline.ifBlank { "Sponsored" }
            val smPhone = sponsoredMetaJson?.optString("phone_number")?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val smEmail = sponsoredMetaJson?.optString("email_address")?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val smContactType = sponsoredMetaJson?.optString("contact_type")?.takeIf { it.isNotBlank() && it != "null" }?.lowercase()
                ?: when {
                    smPhone.isNotBlank() -> "phone"
                    smEmail.isNotBlank() -> "email"
                    else -> "link"
                }
            SponsoredMeta(
                adId = smAdId,
                advertiserId = smAdvertiserId,
                campaignName = smCampaignName,
                headline = sponsoredHeadline,
                ctaText = sponsoredCtaText,
                ctaUrl = sponsoredCtaUrl,
                contactType = smContactType,
                phoneNumber = smPhone,
                emailAddress = smEmail
            )
        } else null

        // Reactions list
        val reactionsList = mutableListOf<UserReaction>()
        val reactionsArr = obj.optJSONArray("reactions")
            ?: obj.optJSONArray("reactions_preview")
            ?: rawObj.optJSONArray("reactions")
            ?: rawObj.optJSONArray("reactions_preview")
        if (reactionsArr != null) {
            for (i in 0 until reactionsArr.length()) {
                val rObj = reactionsArr.optJSONObject(i) ?: continue
                val rUserObj = rObj.optJSONObject("user") ?: rObj.optJSONObject("author")
                val rUid = rObj.optLong("user_id", rObj.optLong("userId", rUserObj?.optLong("id", 0L) ?: 0L))
                val rType = rObj.optString("type", rObj.optString("reaction", "like")).ifBlank { "like" }
                val rName = rUserObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("name").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("username", "")
                val rAvatar = rUserObj?.optString("profile_image_url")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
                    ?: ""
                val rUsername = rUserObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("username").takeIf { it.isNotBlank() && it != "null" }
                    ?: ""
                reactionsList.add(
                    UserReaction(
                        userId = rUid,
                        userName = rName,
                        userAvatar = rAvatar,
                        type = rType,
                        username = rUsername
                    )
                )
            }
        }

        val feedUrl = obj.optString("feed_url").takeIf { isValidMediaUrl(it) }
        val fullUrl = obj.optString("full_url").takeIf { isValidMediaUrl(it) }
        val thumbUrl = obj.optString("thumb_url").takeIf { isValidMediaUrl(it) }

        val mediaTypeRaw = obj.optString("media_type").takeIf { it.isNotBlank() && it != "null" }
        val typeRaw = obj.optString("type").takeIf { it.isNotBlank() && it != "null" }
        val rawVideo = obj.optString("video_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("video").takeIf { it.isNotBlank() && it != "null" }
        val videoUrlRaw = rawVideo?.takeIf { isValidVideoUrl(it) }

        val isVideoExt = !mediaUrl.isNullOrBlank() && isValidVideoUrl(mediaUrl)
        val isImageExt = !mediaUrl.isNullOrBlank() && isImageUrl(mediaUrl)

        val isGroupPost = (groupId != null && groupId > 0) || source == "group_post" || itemType == "group_post"

        // Strict classification matching feeds.ts getFeedItemType:
        // Group posts, marketplace, event, music, story, and share cards are never classified as standalone videos!
        val isVideo = !isEvent && !isProduct && !isMusic && !isGroupPost && !isStory &&
                !isProductShare && !isEventShare && !isSongShare && !isStoryShare && (
            (mediaTypeRaw == "video" && (videoUrlRaw != null || isVideoExt || (!isImageExt && mediaUrls.isEmpty()))) ||
            (typeRaw == "video" && (videoUrlRaw != null || isVideoExt || (!isImageExt && mediaUrls.isEmpty()))) ||
            postTypeRaw == "video" ||
            postTypeRaw == "reel" ||
            videoUrlRaw != null ||
            (isVideoExt && !isImageExt) ||
            (mediaMeta.firstOrNull()?.type == "video" && isValidVideoUrl(mediaMeta.firstOrNull()?.resolution720 ?: mediaMeta.firstOrNull()?.original))
        )

        val resolvedMediaMeta = if (mediaMeta.isNotEmpty()) {
            mediaMeta
        } else if (feedUrl != null || fullUrl != null || thumbUrl != null) {
            listOf(
                MediaMetaItem(
                    feed = feedUrl,
                    full = fullUrl,
                    resolution720 = feedUrl,
                    resolution1080 = fullUrl,
                    thumb = thumbUrl,
                    thumbnailUrl = thumbUrl,
                    type = if (isVideo) "video" else "image"
                )
            )
        } else {
            emptyList()
        }

        val resolvedMediaUrls = if (mediaUrls.isNotEmpty()) {
            mediaUrls.filter { isValidMediaUrl(it) }
        } else {
            listOfNotNull(fullUrl, feedUrl, thumbUrl).filter { isValidMediaUrl(it) }
        }

        val finalPostType = when {
            isProductShare -> "product_share"
            isEventShare -> "event_share"
            isSongShare -> "song_share"
            isStoryShare -> "story_share"
            isPostShare || sharedPost != null -> "shared_post"
            isEvent -> "event"
            isProduct -> "product"
            isMusic -> "music"
            isStory -> "story"
            isGroupPost -> "group_post"
            isSponsored -> "sponsored"
            isVideo -> "video"
            else -> "post"
        }
        val finalVideoUrl = videoUrlRaw ?: if (isVideo && isVideoExt) mediaUrl else null
        val finalMediaType = if (isVideo) "video" else if (mediaTypeRaw != null && mediaTypeRaw != "video") mediaTypeRaw else if (resolvedMediaUrls.isNotEmpty()) "image" else null
        val rawMyReaction = listOf(
            if (obj.has("my_reaction") && !obj.isNull("my_reaction")) obj.optString("my_reaction") else null,
            if (obj.has("myReaction") && !obj.isNull("myReaction")) obj.optString("myReaction") else null,
            if (obj.has("user_reaction") && !obj.isNull("user_reaction")) obj.optString("user_reaction") else null,
            if (obj.has("viewer_reaction") && !obj.isNull("viewer_reaction")) obj.optString("viewer_reaction") else null,
            if (rawObj.has("my_reaction") && !rawObj.isNull("my_reaction")) rawObj.optString("my_reaction") else null,
            if (rawObj.has("myReaction") && !rawObj.isNull("myReaction")) rawObj.optString("myReaction") else null,
            if (rawObj.has("user_reaction") && !rawObj.isNull("user_reaction")) rawObj.optString("user_reaction") else null
        ).firstOrNull {
            !it.isNullOrBlank() &&
                !it.equals("null", ignoreCase = true) &&
                !it.equals("undefined", ignoreCase = true) &&
                !it.equals("unlike", ignoreCase = true)
        } ?: viewerId?.takeIf { it > 0L }?.let { vid ->
            reactionsList.firstOrNull { it.userId == vid }?.type
        }
        val isLikedFlag = obj.optBoolean("is_liked", false) ||
            obj.optBoolean("isLiked", false) ||
            obj.optInt("liked_by_me", 0) == 1 ||
            rawObj.optBoolean("is_liked", false) ||
            rawObj.optBoolean("isLiked", false) ||
            rawObj.optInt("liked_by_me", 0) == 1
        val myReaction = rawMyReaction ?: if (isLikedFlag) "like" else null
        val isLiked = myReaction != null || isLikedFlag
        val finalLikesCount = maxOf(likesCount, reactionsList.size)
        val syncedEvent = event?.copy(
            isLiked = isLiked,
            myReaction = myReaction,
            likesCount = finalLikesCount
        )

        val parsedFeeling = extractFeeling(obj, rawObj, metaObj)
        val parsedLocation = obj.optString("location").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("location").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: metaObj?.optString("location")?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: product?.location?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: syncedEvent?.location?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }

        val parsedLinkPreview = extractLinkPreview(obj, rawObj, metaObj)

        return Post(
            id = id,
            author = author,
            content = content,
            mediaUrl = mediaUrl ?: feedUrl ?: fullUrl,
            mediaUrls = resolvedMediaUrls,
            mediaTypes = mediaTypes,
            mediaMeta = resolvedMediaMeta,
            timestamp = timestamp,
            likesCount = finalLikesCount,
            commentsCount = commentsCount,
            sharesCount = sharesCount,
            isLiked = isLiked,
            isSaved = false,
            myReaction = myReaction,
            reactions = reactionsList,
            feeling = parsedFeeling,
            location = parsedLocation,
            backgroundStyle = backgroundStyle,
            groupId = groupId,
            groupName = groupName,
            groupImageUrl = groupImage,
            postType = finalPostType,
            product = product,
            event = syncedEvent,
            song = song,
            story = story,
            sharedPost = sharedPost,
            linkPreview = parsedLinkPreview,
            isSponsored = isSponsored,
            sponsoredHeadline = sponsoredHeadline,
            sponsoredCtaText = sponsoredCtaText,
            sponsoredCtaUrl = sponsoredCtaUrl,
            sponsoredMeta = parsedSponsoredMeta,
            videoUrl = finalVideoUrl,
            mediaType = finalMediaType,
            createdAt = rawDate,
            userId = userId
        )
    }

    private fun parsePostJson(rawObj: JSONObject, viewerId: Long? = null): Post? {
        if (rawObj.optInt("is_deleted", 0) == 1) return null

        val dataObj = rawObj.optJSONObject("data") ?: rawObj.optJSONObject("post")
        val obj = dataObj ?: rawObj
        if (obj.optInt("is_deleted", 0) == 1) return null

        val id = obj.optLong("id", rawObj.optLong("id", System.currentTimeMillis()))
        val userId = obj.optLong("user_id", rawObj.optLong("user_id", obj.optLong("owner_id", rawObj.optLong("owner_id", 0L))))
        val authorObj = obj.optJSONObject("author") ?: obj.optJSONObject("user")
            ?: rawObj.optJSONObject("author") ?: rawObj.optJSONObject("user")

        val authorName = authorObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("display_name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("full_name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("full_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("full_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("owner_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("owner_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("creator_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("creator_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("display_name").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("display_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: ""
        val username = authorObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_username").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: if (authorName.isNotBlank() && !authorName.startsWith("User")) "@${authorName.lowercase().replace(" ", "")}" else ""
        val avatar = authorObj?.optString("profile_image_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("avatar_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: authorObj?.optString("profile_image")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("author_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("profile_image").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val isVerified = authorObj?.optBoolean("is_verified", false)
            ?: (authorObj?.optInt("is_verified", 0) == 1)
            || obj.optBoolean("is_verified", rawObj.optBoolean("is_verified", false))
            || obj.optInt("is_verified", 0) == 1
            || rawObj.optInt("is_verified", 0) == 1
        val role = authorObj?.optString("role") ?: obj.optString("role", rawObj.optString("role", "user"))

        val author = User(
            id = userId,
            name = authorName.ifBlank { if (username.isNotBlank()) username.removePrefix("@") else "" },
            username = username,
            profileImageUrl = avatar,
            isVerified = isVerified,
            role = role
        )

        val rawContent = obj.optString("content").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("content").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: obj.optString("description").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("description").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: ""
        val content = rawContent.trim().let { if (it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)) "" else it }

        val mediaUrls = extractMediaUrls(obj).ifEmpty { extractMediaUrls(rawObj) }
        val mediaTypes = extractMediaTypes(obj).ifEmpty { extractMediaTypes(rawObj) }
        val mediaMeta = extractMediaMeta(obj).ifEmpty { extractMediaMeta(rawObj) }
        val mediaUrl = obj.optString("media_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("media_url").takeIf { it.isNotBlank() && it != "null" }
            ?: mediaUrls.firstOrNull()

        val metaObj = obj.optJSONObject("meta") ?: rawObj.optJSONObject("meta")
        val rawBackgroundStyle = obj.optString("colours").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("colours").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background_style").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background_style").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("background_color").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background_color").takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("colours")?.takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("background_style")?.takeIf { it.isNotBlank() && it != "null" }
            ?: metaObj?.optString("background")?.takeIf { it.isNotBlank() && it != "null" }
            ?: synthesizeRealityStyleFromFields(obj, rawObj, metaObj)

        val hasMedia = !mediaUrl.isNullOrBlank() || mediaUrls.isNotEmpty()
        val backgroundStyle = if (hasMedia) null else rawBackgroundStyle?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")?.takeIf {
            it.isNotBlank() && it != "null" && it != "undefined" && !it.equals("none", ignoreCase = true) && !it.startsWith("style:none") && !it.startsWith("none|")
        }

        val groupId = if (obj.has("group_id") && !obj.isNull("group_id") && obj.optLong("group_id") > 0) {
            obj.optLong("group_id")
        } else if (rawObj.has("group_id") && !rawObj.isNull("group_id") && rawObj.optLong("group_id") > 0) {
            rawObj.optLong("group_id")
        } else null

        val rawDate = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
        val timestamp = formatTimestamp(rawDate)

        val sharesCount = obj.optInt("shares", obj.optInt("shares_count", 0))

        val feedUrl = obj.optString("feed_url").takeIf { isValidMediaUrl(it) }
        val fullUrl = obj.optString("full_url").takeIf { isValidMediaUrl(it) }
        val thumbUrl = obj.optString("thumb_url").takeIf { isValidMediaUrl(it) }

        val mediaTypeRaw = obj.optString("media_type").takeIf { it.isNotBlank() && it != "null" }
        val typeRaw = obj.optString("type").takeIf { it.isNotBlank() && it != "null" }
        val rawVideo = obj.optString("video_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("video").takeIf { it.isNotBlank() && it != "null" }
        val videoUrlRaw = rawVideo?.takeIf { isValidVideoUrl(it) }

        val isVideoExt = !mediaUrl.isNullOrBlank() && isValidVideoUrl(mediaUrl)
        val isImageExt = !mediaUrl.isNullOrBlank() && isImageUrl(mediaUrl)

        val isVideo = (videoUrlRaw != null) ||
                (isVideoExt && !isImageExt) ||
                (mediaTypeRaw == "video" && (videoUrlRaw != null || isVideoExt || (!isImageExt && mediaUrls.isEmpty()))) ||
                (typeRaw == "video" && (videoUrlRaw != null || isVideoExt || (!isImageExt && mediaUrls.isEmpty()))) ||
                (mediaMeta.firstOrNull()?.type == "video" && isValidVideoUrl(mediaMeta.firstOrNull()?.resolution720 ?: mediaMeta.firstOrNull()?.original))

        val resolvedMediaMeta = if (mediaMeta.isNotEmpty()) {
            mediaMeta
        } else if (feedUrl != null || fullUrl != null || thumbUrl != null) {
            listOf(
                MediaMetaItem(
                    feed = feedUrl,
                    full = fullUrl,
                    resolution720 = feedUrl,
                    resolution1080 = fullUrl,
                    thumb = thumbUrl,
                    thumbnailUrl = thumbUrl,
                    type = if (isVideo) "video" else "image"
                )
            )
        } else {
            emptyList()
        }

        val resolvedMediaUrls = if (mediaUrls.isNotEmpty()) {
            mediaUrls.filter { isValidMediaUrl(it) }
        } else {
            listOfNotNull(fullUrl, feedUrl, thumbUrl).filter { isValidMediaUrl(it) }
        }

        val finalVideoUrl = videoUrlRaw ?: if (isVideo && isVideoExt) mediaUrl else null
        val finalMediaType = if (isVideo) "video" else if (mediaTypeRaw != null && mediaTypeRaw != "video") mediaTypeRaw else if (resolvedMediaUrls.isNotEmpty()) "image" else null

        val parsedFeeling = extractFeeling(obj, rawObj, metaObj)
        val parsedLocation = obj.optString("location").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: rawObj.optString("location").takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            ?: metaObj?.optString("location")?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }

        val parsedReactions = mutableListOf<UserReaction>()
        val rArr = obj.optJSONArray("reactions")
            ?: obj.optJSONArray("reactions_preview")
            ?: rawObj.optJSONArray("reactions")
            ?: rawObj.optJSONArray("reactions_preview")
        if (rArr != null) {
            for (i in 0 until rArr.length()) {
                val rObj = rArr.optJSONObject(i) ?: continue
                val rUserObj = rObj.optJSONObject("user") ?: rObj.optJSONObject("author")
                val rUid = rObj.optLong("user_id", rObj.optLong("userId", rUserObj?.optLong("id", 0L) ?: 0L))
                val rType = rObj.optString("type", rObj.optString("reaction", "like")).ifBlank { "like" }
                val rName = rUserObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("name").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("username", "")
                val rAvatar = rUserObj?.optString("profile_image_url")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
                    ?: rObj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
                    ?: ""
                parsedReactions.add(UserReaction(userId = rUid, userName = rName, userAvatar = rAvatar, type = rType))
            }
        }
        val parsedLikesCount = maxOf(
            when {
                obj.has("reactions_count") && !obj.isNull("reactions_count") -> obj.optInt("reactions_count", 0)
                obj.has("likes_count") && !obj.isNull("likes_count") -> obj.optInt("likes_count", 0)
                obj.has("likesCount") && !obj.isNull("likesCount") -> obj.optInt("likesCount", 0)
                rawObj.has("reactions_count") && !rawObj.isNull("reactions_count") -> rawObj.optInt("reactions_count", 0)
                rawObj.has("likes_count") && !rawObj.isNull("likes_count") -> rawObj.optInt("likes_count", 0)
                else -> 0
            },
            parsedReactions.size
        )
        val parsedCommentsCount = when {
            obj.has("comments_count") && !obj.isNull("comments_count") -> obj.optInt("comments_count", 0)
            obj.has("commentsCount") && !obj.isNull("commentsCount") -> obj.optInt("commentsCount", 0)
            rawObj.has("comments_count") && !rawObj.isNull("comments_count") -> rawObj.optInt("comments_count", 0)
            else -> 0
        }
        val rawMyReact = listOf(
            if (obj.has("my_reaction") && !obj.isNull("my_reaction")) obj.optString("my_reaction") else null,
            if (obj.has("myReaction") && !obj.isNull("myReaction")) obj.optString("myReaction") else null,
            if (obj.has("user_reaction") && !obj.isNull("user_reaction")) obj.optString("user_reaction") else null,
            if (rawObj.has("my_reaction") && !rawObj.isNull("my_reaction")) rawObj.optString("my_reaction") else null
        ).firstOrNull {
            !it.isNullOrBlank() &&
                !it.equals("null", ignoreCase = true) &&
                !it.equals("undefined", ignoreCase = true) &&
                !it.equals("unlike", ignoreCase = true)
        } ?: viewerId?.takeIf { it > 0L }?.let { vid ->
            parsedReactions.firstOrNull { it.userId == vid }?.type
        }
        val parsedIsLikedFlag = obj.optBoolean("is_liked", false) ||
            obj.optBoolean("isLiked", false) ||
            obj.optInt("liked_by_me", 0) == 1 ||
            rawObj.optBoolean("is_liked", false) ||
            rawObj.optInt("liked_by_me", 0) == 1
        val parsedMyReaction = rawMyReact ?: if (parsedIsLikedFlag) "like" else null
        val parsedIsLiked = parsedMyReaction != null || parsedIsLikedFlag

        val parsedLinkPreview = extractLinkPreview(obj, rawObj, metaObj)

        return Post(
            id = id,
            author = author,
            content = content,
            mediaUrl = mediaUrl ?: feedUrl ?: fullUrl,
            mediaUrls = resolvedMediaUrls,
            mediaTypes = mediaTypes,
            mediaMeta = resolvedMediaMeta,
            timestamp = timestamp,
            likesCount = parsedLikesCount,
            commentsCount = parsedCommentsCount,
            sharesCount = sharesCount,
            isLiked = parsedIsLiked,
            isSaved = false,
            myReaction = parsedMyReaction,
            reactions = parsedReactions,
            feeling = parsedFeeling,
            location = parsedLocation,
            backgroundStyle = backgroundStyle,
            groupId = groupId,
            postType = if (isVideo) "video" else "post",
            linkPreview = parsedLinkPreview,
            videoUrl = finalVideoUrl,
            mediaType = finalMediaType,
            createdAt = rawDate,
            userId = userId
        )
    }

    private fun extractFeeling(
        obj: JSONObject,
        rawObj: JSONObject,
        metaObj: JSONObject? = null
    ): String? {
        val keys = listOf("feeling", "feeling_activity", "feelingActivity", "activity", "mood")
        val containers = listOfNotNull(obj, rawObj, metaObj)
        for (container in containers) {
            for (key in keys) {
                if (container.has(key) && !container.isNull(key)) {
                    val value = container.optString(key, "").trim()
                    if (value.isNotEmpty() && !value.equals("null", ignoreCase = true) && !value.equals("undefined", ignoreCase = true)) {
                        return value
                    }
                }
            }
        }
        return null
    }

    private fun extractLinkPreview(
        obj: JSONObject,
        rawObj: JSONObject,
        metaObj: JSONObject? = null
    ): LinkPreview? {
        fun tryParseField(container: JSONObject?, key: String): LinkPreview? {
            if (container == null || !container.has(key) || container.isNull(key)) return null
            val raw = container.opt(key) ?: return null
            return when (raw) {
                is JSONObject -> LinkPreviewService.parseLinkPreviewJson(raw)
                is String -> {
                    val trimmed = raw.trim()
                    if (trimmed.startsWith("{")) {
                        runCatching { LinkPreviewService.parseLinkPreviewJson(JSONObject(trimmed)) }.getOrNull()
                    } else null
                }
                else -> null
            }
        }

        val nested = tryParseField(obj, "link_preview")
            ?: tryParseField(obj, "linkPreview")
            ?: tryParseField(rawObj, "link_preview")
            ?: tryParseField(rawObj, "linkPreview")
            ?: tryParseField(metaObj, "link_preview")
            ?: tryParseField(metaObj, "linkPreview")
        if (nested != null) return nested

        // Flat column fallback: link_url, link_title, link_description, link_image, link_domain
        val flatUrl = obj.optString("link_url").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("link_url").takeIf { it.isNotBlank() && it != "null" }
        if (!flatUrl.isNullOrBlank()) {
            val flatContainer = if (obj.optString("link_url").isNotBlank()) obj else rawObj
            return LinkPreviewService.parseLinkPreviewJson(flatContainer, fallbackUrl = flatUrl)
        }
        return null
    }

    private fun synthesizeRealityStyleFromFields(
        obj: JSONObject,
        rawObj: JSONObject,
        metaObj: JSONObject?
    ): String? {
        val bgId = obj.optString("animated_background_id").takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: obj.optString("background_id").takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: rawObj.optString("animated_background_id").takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: rawObj.optString("background_id").takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: metaObj?.optString("animated_background_id")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: metaObj?.optString("background_id")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: return null
        val sb = StringBuilder("reality:$bgId")
        val bgType = obj.optString("background_type").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("background_type").takeIf { it.isNotBlank() && it != "null" }
        if (!bgType.isNullOrBlank()) sb.append("|bgtype:$bgType")
        val align = obj.optString("text_align").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("text_align").takeIf { it.isNotBlank() && it != "null" }
        if (!align.isNullOrBlank()) sb.append("|align:$align")
        val pos = obj.optString("text_position").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("text_position").takeIf { it.isNotBlank() && it != "null" }
        if (!pos.isNullOrBlank()) sb.append("|pos:$pos")
        val color = obj.optString("text_color").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("text_color").takeIf { it.isNotBlank() && it != "null" }
        if (!color.isNullOrBlank()) sb.append("|color:$color")
        val size = obj.optInt("font_size", rawObj.optInt("font_size", 0))
        if (size in 16..32) sb.append("|size:$size")
        val font = obj.optString("font_style").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("font_style").takeIf { it.isNotBlank() && it != "null" }
        if (!font.isNullOrBlank()) sb.append("|font:$font")
        val weight = obj.optString("font_weight").takeIf { it.isNotBlank() && it != "null" }
            ?: rawObj.optString("font_weight").takeIf { it.isNotBlank() && it != "null" }
        if (!weight.isNullOrBlank()) sb.append("|weight:$weight")
        return sb.toString()
    }

    private fun extractMediaUrls(obj: JSONObject): List<String> {
        val list = mutableListOf<String>()
        val mediaObj = obj.opt("media_urls")
        if (mediaObj is JSONArray) {
            for (i in 0 until mediaObj.length()) {
                val u = mediaObj.optString(i)
                if (isValidMediaUrl(u)) list.add(u)
            }
        } else if (mediaObj is String && mediaObj.startsWith("[")) {
            try {
                val arr = JSONArray(mediaObj)
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i)
                    if (isValidMediaUrl(u)) list.add(u)
                }
            } catch (_: Exception) {}
        }

        val mediaArray = obj.optJSONArray("media")
        if (mediaArray != null && list.isEmpty()) {
            for (i in 0 until mediaArray.length()) {
                val m = mediaArray.optJSONObject(i) ?: continue
                val u = m.optString("feed").takeIf { isValidMediaUrl(it) }
                    ?: m.optString("full").takeIf { isValidMediaUrl(it) }
                    ?: m.optString("original").takeIf { isValidMediaUrl(it) }
                    ?: m.optString("720").takeIf { isValidMediaUrl(it) }
                    ?: m.optString("thumb").takeIf { isValidMediaUrl(it) }
                if (u != null) list.add(u)
            }
        }

        val single = obj.optString("media_url").takeIf { isValidMediaUrl(it) }
            ?: obj.optString("feed_url").takeIf { isValidMediaUrl(it) }
            ?: obj.optString("full_url").takeIf { isValidMediaUrl(it) }
            ?: obj.optString("thumb_url").takeIf { isValidMediaUrl(it) }
        if (single != null && !list.contains(single)) {
            list.add(0, single)
        }

        return list
    }

    fun formatRelativeTime(raw: String?): String {
        if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return "Just now"
        val trimmed = raw.trim()

        if (trimmed.equals("Just now", ignoreCase = true)) return "Just now"
        if (Regex("""^\d+\s*(hr|hrs|hour|hours|day|days|week|weeks|Month|Months|Year|Years|m|d)$""", RegexOption.IGNORE_CASE).matches(trimmed)) return trimmed

        val epochMillis = when {
            trimmed.toLongOrNull() != null -> {
                val num = trimmed.toLong()
                if (num > 100_000_000_000L) num else num * 1000L
            }
            else -> parseDateToMillis(trimmed)
        }

        if (epochMillis == null || epochMillis <= 0L) {
            val agoMatch = Regex("""(\d+)\s*([mhdwMy])\s*(?:ago)?""", RegexOption.IGNORE_CASE).find(trimmed)
            if (agoMatch != null) {
                val amount = agoMatch.groupValues[1].toIntOrNull() ?: 1
                val unit = agoMatch.groupValues[2].lowercase()
                return when (unit) {
                    "m" -> "${amount}m"
                    "h" -> if (amount == 1) "1 hour" else "${amount}hours"
                    "d" -> if (amount == 1) "1 day" else "${amount} days"
                    "w" -> if (amount == 1) "1 week" else "${amount} weeks"
                    "y" -> if (amount == 1) "1 Year" else "${amount} Years"
                    else -> trimmed
                }
            }
            return trimmed
        }

        val now = System.currentTimeMillis()
        val diffMillis = (now - epochMillis).coerceAtLeast(0L)

        val seconds = diffMillis / 1000L
        val minutes = seconds / 60L
        val hours = minutes / 60L
        val days = hours / 24L
        val weeks = days / 7L
        val months = days / 30L
        val years = days / 365L

        return when {
            minutes < 1 -> "Just now"
            hours < 1 -> "${minutes}m"
            hours < 24 -> if (hours == 1L) "1 hour" else "${hours}hours"
            days < 7 -> if (days == 1L) "1 day" else "${days} days"
            days < 30 -> if (weeks <= 1L) "1 week" else "${weeks} weeks"
            days < 365 -> if (months <= 1L) "1 Month" else "${months} Months"
            else -> if (years <= 1L) "1 Year" else "${years} Years"
        }
    }

    fun parseDateToEpochMillis(raw: String?): Long? {
        if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return null
        val trimmed = raw.trim()
        val numeric = trimmed.toLongOrNull()
        if (numeric != null && numeric > 0L) {
            return if (numeric > 100_000_000_000L) numeric else numeric * 1000L
        }
        return parseDateToMillis(trimmed)
    }

    private fun parseDateToMillis(str: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(str)
                if (date != null) return date.time
            } catch (_: Exception) {}
        }
        return null
    }

    private fun formatTimestamp(raw: String?): String {
        return formatRelativeTime(raw)
    }

    private fun extractMediaTypes(obj: JSONObject): List<String> {
        val list = mutableListOf<String>()
        val typesObj = obj.opt("media_types")
        if (typesObj is JSONArray) {
            for (i in 0 until typesObj.length()) {
                val t = typesObj.optString(i)
                if (t.isNotBlank() && t != "null") list.add(t)
            }
        } else if (typesObj is String && typesObj.startsWith("[")) {
            try {
                val arr = JSONArray(typesObj)
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i)
                    if (t.isNotBlank() && t != "null") list.add(t)
                }
            } catch (_: Exception) {}
        }
        return list
    }

    private fun extractMediaMeta(obj: JSONObject): List<MediaMetaItem> {
        val list = mutableListOf<MediaMetaItem>()
        val metaObj = obj.opt("media_meta")
        if (metaObj is JSONArray) {
            for (i in 0 until metaObj.length()) {
                val m = metaObj.optJSONObject(i) ?: continue
                parseMediaMetaItem(m)?.let { list.add(it) }
            }
        } else if (metaObj is JSONObject) {
            parseMediaMetaItem(metaObj)?.let { list.add(it) }
        } else if (metaObj is String && metaObj.startsWith("[")) {
            try {
                val arr = JSONArray(metaObj)
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    parseMediaMetaItem(m)?.let { list.add(it) }
                }
            } catch (_: Exception) {}
        } else if (metaObj is String && metaObj.startsWith("{")) {
            try {
                val m = JSONObject(metaObj)
                parseMediaMetaItem(m)?.let { list.add(it) }
            } catch (_: Exception) {}
        }

        // Also fallback to "media" array if media_meta is empty
        if (list.isEmpty()) {
            val mediaArr = obj.optJSONArray("media")
            if (mediaArr != null) {
                for (i in 0 until mediaArr.length()) {
                    val m = mediaArr.optJSONObject(i) ?: continue
                    parseMediaMetaItem(m)?.let { list.add(it) }
                }
            }
        }

        // Also fallback to direct feed_url, full_url, thumb_url from feeds.ts
        if (list.isEmpty()) {
            val feedUrl = obj.optString("feed_url").takeIf { isValidMediaUrl(it) }
            val fullUrl = obj.optString("full_url").takeIf { isValidMediaUrl(it) }
            val thumbUrl = obj.optString("thumb_url").takeIf { isValidMediaUrl(it) }
            if (feedUrl != null || fullUrl != null || thumbUrl != null) {
                val candidate = (fullUrl ?: feedUrl ?: thumbUrl ?: "")
                val isVid = isValidVideoUrl(candidate)
                list.add(
                    MediaMetaItem(
                        feed = feedUrl,
                        full = fullUrl,
                        resolution720 = feedUrl,
                        resolution1080 = fullUrl,
                        thumb = thumbUrl,
                        thumbnailUrl = thumbUrl,
                        type = if (isVid) "video" else "image"
                    )
                )
            }
        }
        return list
    }

    private fun parseMediaMetaItem(m: JSONObject): MediaMetaItem? {
        val original = m.optString("original").takeIf { it.isNotBlank() && it != "null" }
        val res1080 = m.optString("1080").takeIf { it.isNotBlank() && it != "null" }
            ?: m.optString("full").takeIf { it.isNotBlank() && it != "null" }
        val res720 = m.optString("720").takeIf { it.isNotBlank() && it != "null" }
            ?: m.optString("feed").takeIf { it.isNotBlank() && it != "null" }
        val thumbUrl = m.optString("thumbnail_url").takeIf { it.isNotBlank() && it != "null" }
            ?: m.optString("thumb").takeIf { it.isNotBlank() && it != "null" }
        val thumb = m.optString("thumb").takeIf { it.isNotBlank() && it != "null" }
            ?: thumbUrl
        val feed = m.optString("feed").takeIf { it.isNotBlank() && it != "null" }
            ?: res720
        val full = m.optString("full").takeIf { it.isNotBlank() && it != "null" }
            ?: res1080
        val type = m.optString("type").takeIf { it.isNotBlank() && it != "null" }
        val width = if (m.has("width") && !m.isNull("width")) m.optInt("width") else null
        val height = if (m.has("height") && !m.isNull("height")) m.optInt("height") else null
        val duration = if (m.has("duration") && !m.isNull("duration")) m.optDouble("duration") else null

        if (original == null && res1080 == null && res720 == null && thumb == null && feed == null && full == null) {
            return null
        }

        return MediaMetaItem(
            original = original,
            resolution1080 = res1080,
            resolution720 = res720,
            thumbnailUrl = thumbUrl,
            thumb = thumb,
            feed = feed,
            full = full,
            type = type,
            width = width,
            height = height,
            duration = duration
        )
    }

    /**
     * Fetch a single post by ID (used when opening a post from a notification).
     */
    suspend fun fetchPostById(postId: Long, viewerId: Long = 0L, token: String? = null): Post? = withContext(Dispatchers.IO) {
        if (postId <= 0L) return@withContext null
        val candidateUrls = listOf(
            "$BASE_URL/api/posts/$postId?viewerId=$viewerId",
            "$BASE_URL/api/posts?id=$postId&viewerId=$viewerId"
        )
        for (urlStr in candidateUrls) {
            try {
                val url = URL(urlStr)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    if (viewerId > 0L) {
                        setRequestProperty("x-user-id", viewerId.toString())
                    }
                    if (!token.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                }
                if (conn.responseCode in 200..299) {
                    val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                    conn.disconnect()
                    if (responseText.startsWith("{")) {
                        val root = JSONObject(responseText)
                        val singleObj = root.optJSONObject("post") ?: root.optJSONObject("data")
                        if (singleObj != null) {
                            (parseFeedItemToPost(singleObj) ?: parsePostJson(singleObj))?.let {
                                if (it.id == postId || it.id > 0L) return@withContext it
                            }
                        }
                        val arr = root.optJSONArray("posts") ?: root.optJSONArray("data") ?: root.optJSONArray("feed")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val parsed = parseFeedItemToPost(item) ?: parsePostJson(item)
                                if (parsed != null && parsed.id == postId) return@withContext parsed
                            }
                        }
                        (parseFeedItemToPost(root) ?: parsePostJson(root))?.let {
                            if (it.id == postId) return@withContext it
                        }
                    } else if (responseText.startsWith("[")) {
                        val arr = JSONArray(responseText)
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val parsed = parseFeedItemToPost(item) ?: parsePostJson(item)
                            if (parsed != null && parsed.id == postId) return@withContext parsed
                        }
                    }
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {}
        }

        // Fallback to user's own posts or wider feed
        if (viewerId > 0L) {
            fetchUserPosts(viewerId, limit = 100).find { it.id == postId }?.let { return@withContext it }
        }
        fetchFeedPosts(userId = viewerId.takeIf { it > 0L }, limit = 100).find { it.id == postId }
    }

    /**
     * Record a view on a post via POST /api/posts/:id with x-user-id header
     */
    suspend fun recordPostView(postId: Long, viewerId: Long, token: String? = null): Boolean = withContext(Dispatchers.IO) {
        if (postId <= 0L || viewerId <= 0L) return@withContext false
        try {
            val url = URL("$BASE_URL/api/posts/$postId")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", viewerId.toString())
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            conn.outputStream.use { os ->
                val writer = OutputStreamWriter(os, "UTF-8")
                writer.write("{\"action\":\"view\"}")
                writer.flush()
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Report a post to moderators via POST /api/posts/{postId}/report
     */
    suspend fun reportPost(postId: Long, userId: Long, reason: String = "Inappropriate content"): Boolean = withContext(Dispatchers.IO) {
        if (postId <= 0L) return@withContext false
        val endpoints = listOf(
            "$BASE_URL/api/posts/$postId/report",
            "$BASE_URL/api/reports"
        )
        for (endpoint in endpoints) {
            try {
                val url = URL(endpoint)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    if (userId > 0L) setRequestProperty("x-user-id", userId.toString())
                }
                val payload = JSONObject().apply {
                    put("post_id", postId)
                    put("target_type", "post")
                    put("target_id", postId)
                    if (userId > 0L) put("user_id", userId)
                    put("reason", reason)
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..299) return@withContext true
            } catch (_: Exception) {
            }
        }
        false
    }

    /**
     * Edit Post: PATCH /api/posts/:id
     * Owner check: post.user_id === userId (header x-user-id + body.user_id)
     */
    suspend fun updatePost(
        postId: Long,
        userId: Long,
        payload: JSONObject,
        token: String? = null
    ): ApiActionResult = withContext(Dispatchers.IO) {
        if (postId <= 0L) return@withContext ApiActionResult(false, 400, "Invalid post ID")
        if (userId <= 0L) return@withContext ApiActionResult(false, 401, "Sign in required to edit posts")
        var conn: HttpURLConnection? = null
        try {
            if (!payload.has("user_id")) {
                payload.put("user_id", userId)
            }
            val url = URL("$BASE_URL/api/posts/$postId")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PATCH"
                doOutput = true
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = runCatching { BufferedReader(InputStreamReader(stream)).use { it.readText() }.trim() }.getOrDefault("")
            parseActionResult(code, body, "Failed to update post")
        } catch (e: Exception) {
            ApiActionResult(false, 0, e.message ?: "Network error while updating post")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Soft Delete Post: DELETE /api/posts/:id?user_id=<userId>
     */
    suspend fun deletePost(
        postId: Long,
        userId: Long,
        token: String? = null
    ): ApiActionResult = withContext(Dispatchers.IO) {
        if (postId <= 0L) return@withContext ApiActionResult(false, 400, "Invalid post ID")
        if (userId <= 0L) return@withContext ApiActionResult(false, 401, "Sign in required to delete posts")
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/api/posts/$postId?user_id=$userId")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = runCatching { BufferedReader(InputStreamReader(stream)).use { it.readText() }.trim() }.getOrDefault("")
            parseActionResult(code, body, "Failed to delete post")
        } catch (e: Exception) {
            ApiActionResult(false, 0, e.message ?: "Network error while deleting post")
        } finally {
            conn?.disconnect()
        }
    }
}

data class ApiActionResult(
    val success: Boolean,
    val statusCode: Int = 0,
    val error: String? = null,
    val dataJson: JSONObject? = null
)

internal fun parseActionResult(statusCode: Int, responseBody: String, defaultError: String): ApiActionResult {
    val json = if (responseBody.startsWith("{")) runCatching { JSONObject(responseBody) }.getOrNull() else null
    val isHttpOk = statusCode in 200..299
    val isBodyOk = json?.optBoolean("success", true) ?: true
    val ok = isHttpOk && isBodyOk
    val errMsg = if (!ok) {
        val raw = json?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
            ?: json?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
        raw ?: when (statusCode) {
            401 -> "Please sign in to perform this action"
            403 -> "You don't have permission to modify this item"
            404 -> "This item was not found or already deleted"
            400 -> "Invalid details provided. Please check your entries."
            in 500..599 -> "Server error ($statusCode). Please try again."
            else -> "$defaultError ($statusCode)"
        }
    } else null
    return ApiActionResult(
        success = ok,
        statusCode = statusCode,
        error = errMsg,
        dataJson = json
    )
}


