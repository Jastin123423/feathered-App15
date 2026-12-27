package com.unera.social.data

import android.content.Context
import android.util.Log
import com.unera.social.model.LinkPreview
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * LinkPreviewService
 *
 * Production Facebook-style automatic link preview engine for FEATHERED:
 * 1. Detects the first valid HTTP/HTTPS URL in post text (stripping trailing punctuation).
 * 2. Calls the secure backend endpoint `GET https://featheredsocial.site/api/link-preview?url=...`.
 * 3. Falls back gracefully to a hardened, SSRF-safe metadata fetcher if the backend route
 *    is unavailable or returns an error, so previews work seamlessly right away.
 * 4. Extracts exact website metadata following strict priority:
 *    - Image: og:image -> twitter:image -> Schema.org JSON-LD image -> favicon fallback
 *    - Title: og:title -> twitter:title -> HTML <title>
 *    - Description: og:description -> twitter:description -> <meta name="description">
 *    - Site name: og:site_name -> website domain
 * 5. Caches successful previews in RAM + persistent disk (6h TTL) with in-flight deduplication.
 */
object LinkPreviewService {

    private const val TAG = "LinkPreviewService"
    private const val BASE_URL = "https://featheredsocial.site"
    private const val CACHE_FILE_NAME = "feathered_link_previews.json"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours for full feature-image previews
    private const val FAVICON_ONLY_CACHE_TTL_MS = 10L * 60L * 1000L // 10 min for favicon-only fallbacks
    private const val MAX_CACHE_ENTRIES = 200
    private const val MAX_HTML_BYTES = 512 * 1024 // 512 KB cap
    private const val MAX_REDIRECT_HOPS = 4
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private data class CachedPreviewEntry(
        val preview: LinkPreview,
        val savedAtMs: Long
    )

    private val memoryCache = ConcurrentHashMap<String, CachedPreviewEntry>()
    private val inFlightRequests = ConcurrentHashMap<String, Deferred<LinkPreview?>>()
    @Volatile
    private var cacheFile: File? = null

    private val URL_DETECTION_REGEX = Regex(
        pattern = """(?i)\bhttps?://[^\s<>"{}|\\^`\[\]]+"""
    )

    private val YOUTUBE_ID_REGEX = Regex(
        pattern = """(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\.be/)([a-zA-Z0-9_-]{11})""",
        option = RegexOption.IGNORE_CASE
    )

    fun init(context: Context) {
        if (cacheFile != null) return
        synchronized(this) {
            if (cacheFile == null) {
                val file = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
                cacheFile = file
                loadCacheFromDiskLocked(file)
            }
        }
    }

    /**
     * Detects and normalizes the FIRST valid public HTTP/HTTPS URL inside [text].
     * Trims trailing sentence punctuation while preserving balanced parentheses in URLs (e.g. Wikipedia).
     */
    fun extractFirstValidUrl(text: String): String? {
        if (text.isBlank()) return null
        val matches = URL_DETECTION_REGEX.findAll(text)
        for (match in matches) {
            val cleaned = cleanExtractedUrl(match.value) ?: continue
            if (isSafePublicHttpUrl(cleaned)) {
                return cleaned
            }
        }
        return null
    }

    internal fun cleanExtractedUrl(raw: String): String? {
        var url = raw.trim()
        if (url.isEmpty()) return null

        // Strip trailing punctuation that commonly follows links in prose
        while (url.isNotEmpty()) {
            val last = url.last()
            val shouldTrim = when (last) {
                '.', ',', ';', ':', '!', '?', '\'', '"' -> true
                ')' -> url.count { it == ')' } > url.count { it == '(' }
                ']' -> url.count { it == ']' } > url.count { it == '[' }
                else -> false
            }
            if (shouldTrim) {
                url = url.dropLast(1)
            } else {
                break
            }
        }

        return try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            if (host.isBlank() || !host.contains('.')) return null
            url
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Strict URL validation rejecting non-HTTP(S) schemes, credentials, unsafe ports,
     * localhost, internal domains, and private/loopback/link-local IP literals.
     */
    fun isSafePublicHttpUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "http" && scheme != "https") return false
            if (!uri.rawUserInfo.isNullOrBlank()) return false

            val port = uri.port
            if (port != -1 && port != 80 && port != 443) return false

            val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
            if (host.isBlank()) return false
            if (isBlockedHostName(host)) return false

            // If host is an IP literal, validate address class immediately without DNS
            val strippedIpv6 = host.removePrefix("[").removeSuffix("]")
            if (looksLikeIpLiteral(strippedIpv6)) {
                val addr = runCatching { InetAddress.getByName(strippedIpv6) }.getOrNull() ?: return false
                if (isBlockedIpAddress(addr)) return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun isBlockedHostName(rawHost: String): Boolean {
        val host = rawHost.lowercase(Locale.ROOT).trimEnd('.')
        if (host.isBlank()) return true
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".home.arpa") ||
            host.endsWith(".localdomain") ||
            host == "metadata.google.internal" ||
            host == "metadata" ||
            host == "0.0.0.0" ||
            host == "::1" ||
            host == "[::1]"
        ) {
            return true
        }
        // Single-label hostnames (no dot) cannot be public internet domains
        if (!host.contains('.') && !host.contains(':')) return true
        return false
    }

    private fun looksLikeIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        if (host.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))) return true
        // Numeric / hex / octal IPv4 obfuscations like http://2130706433 or 0x7f000001
        if (host.matches(Regex("""^(0x[0-9a-f]+|\d+)$""", RegexOption.IGNORE_CASE))) return true
        return false
    }

    internal fun isBlockedIpAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }

        if (addr is Inet4Address) {
            val b = addr.address
            val o0 = b[0].toInt() and 0xFF
            val o1 = b[1].toInt() and 0xFF
            // 0.0.0.0/8, 10.0.0.0/8, 127.0.0.0/8
            if (o0 == 0 || o0 == 10 || o0 == 127) return true
            // 100.64.0.0/10 (Carrier-Grade NAT / shared space)
            if (o0 == 100 && o1 in 64..127) return true
            // 169.254.0.0/16 (Link-local / Cloud metadata 169.254.169.254)
            if (o0 == 169 && o1 == 254) return true
            // 172.16.0.0/12
            if (o0 == 172 && o1 in 16..31) return true
            // 192.168.0.0/16
            if (o0 == 192 && o1 == 168) return true
            // 192.0.0.0/24, 192.0.2.0/24, 198.18.0.0/15, 224.0.0.0/4+
            if (o0 == 198 && (o1 == 18 || o1 == 19)) return true
            if (o0 >= 224) return true
            return false
        }

        if (addr is Inet6Address) {
            val b = addr.address
            val first = b[0].toInt() and 0xFF
            val second = b[1].toInt() and 0xFF
            // fc00::/7 Unique local address (fc00..fdff)
            if ((first and 0xFE) == 0xFC) return true
            // fe80::/10 Link-local
            if (first == 0xFE && (second and 0xC0) == 0x80) return true
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            val isIpv4Mapped = (0 until 10).all { b[it].toInt() == 0 } &&
                (b[10].toInt() and 0xFF) == 0xFF &&
                (b[11].toInt() and 0xFF) == 0xFF
            if (isIpv4Mapped) {
                val ipv4Bytes = byteArrayOf(b[12], b[13], b[14], b[15])
                val mappedV4 = runCatching { InetAddress.getByAddress(ipv4Bytes) }.getOrNull()
                if (mappedV4 != null && isBlockedIpAddress(mappedV4)) return true
            }
        }
        return false
    }

    /**
     * Synchronous RAM lookup so composables can render already-cached previews with 0 flicker.
     */
    fun getCachedPreview(url: String?): LinkPreview? {
        if (url.isNullOrBlank()) return null
        val key = normalizeCacheKey(url)
        val entry = memoryCache[key] ?: return null
        val ttl = if (entry.preview.isFaviconOnly || entry.preview.image.isNullOrBlank()) {
            FAVICON_ONLY_CACHE_TTL_MS
        } else {
            CACHE_TTL_MS
        }
        return if ((System.currentTimeMillis() - entry.savedAtMs) < ttl) {
            entry.preview
        } else {
            memoryCache.remove(key)
            null
        }
    }

    fun cachePreview(preview: LinkPreview) {
        if (preview.url.isBlank()) return
        val key = normalizeCacheKey(preview.url)
        memoryCache[key] = CachedPreviewEntry(preview, System.currentTimeMillis())
        trimAndPersistCache()
    }

    /**
     * Fetches link preview metadata with in-flight deduplication and RAM+disk caching.
     * Primary source: `GET https://featheredsocial.site/api/link-preview?url=ENCODED_URL`
     * Secondary fallback / feature-image upgrade: If backend is unavailable OR only returned
     * a web icon / empty image, runs the hardened direct metadata extractor to prioritize
     * the page's real feature image before falling back to the web icon.
     */
    suspend fun fetchPreview(rawUrl: String): LinkPreview? {
        val cleanUrl = cleanExtractedUrl(rawUrl) ?: return null
        if (!isSafePublicHttpUrl(cleanUrl)) return null

        val key = normalizeCacheKey(cleanUrl)
        getCachedPreview(cleanUrl)?.let { return it }

        return coroutineScope {
            val existing = inFlightRequests[key]
            if (existing != null && existing.isActive) {
                return@coroutineScope existing.await()
            }

            val deferred = async(Dispatchers.IO) {
                try {
                    val backendResult = fetchFromBackendEndpoint(cleanUrl)
                    val backendHasFeatureImage = backendResult != null &&
                        !backendResult.isFaviconOnly &&
                        !backendResult.image.isNullOrBlank() &&
                        !isLikelyWebIconUrl(backendResult.image)

                    val result = if (backendHasFeatureImage) {
                        backendResult
                    } else {
                        val directResult = fetchDirectlyWithSsrfProtection(cleanUrl)
                        val directHasFeatureImage = directResult != null &&
                            !directResult.isFaviconOnly &&
                            !directResult.image.isNullOrBlank() &&
                            !isLikelyWebIconUrl(directResult.image)

                        when {
                            directHasFeatureImage && backendResult != null -> directResult!!.copy(
                                title = directResult.title.ifBlank { backendResult.title },
                                description = directResult.description.ifBlank { backendResult.description },
                                siteName = directResult.siteName.ifBlank { backendResult.siteName }
                            )
                            directHasFeatureImage -> directResult
                            backendResult != null -> backendResult
                            else -> directResult
                        }
                    }

                    if (result != null) {
                        cachePreview(result)
                    }
                    result
                } finally {
                    inFlightRequests.remove(key)
                }
            }
            inFlightRequests[key] = deferred
            deferred.await()
        }
    }

    private fun fetchFromBackendEndpoint(targetUrl: String): LinkPreview? {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(targetUrl, "UTF-8")
            val endpoint = URL("$BASE_URL/api/link-preview?url=$encoded")
            conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", BROWSER_USER_AGENT)
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return null
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
            if (!body.startsWith("{")) return null
            val root = JSONObject(body)
            val data = root.optJSONObject("preview")
                ?: root.optJSONObject("data")
                ?: root
            parseLinkPreviewJson(data, fallbackUrl = targetUrl)
        } catch (e: Exception) {
            Log.d(TAG, "Backend /api/link-preview unavailable, falling back: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Hardened direct metadata fetcher:
     * - Re-validates DNS/IP and URL on EVERY redirect hop (blocks redirect-based SSRF).
     * - Enforces strict timeouts & 512 KB response size limit.
     * - Uses YouTube oEmbed fallback if YouTube HTML is bot-gated.
     * - Gracefully returns a clean domain/favicon preview if a site blocks bots.
     */
    private fun fetchDirectlyWithSsrfProtection(targetUrl: String): LinkPreview? {
        val domain = extractDisplayDomain(targetUrl)

        // Check if YouTube URL — HTML metadata + reliable oEmbed fallback
        val youtubeId = extractYoutubeVideoId(targetUrl)
        if (youtubeId != null) {
            fetchYoutubePreview(targetUrl, youtubeId)?.let { return it }
        }

        val htmlResult = fetchHtmlWithSafeRedirects(targetUrl)
        if (htmlResult != null) {
            val parsed = parseMetadataFromHtml(
                html = htmlResult.html,
                originalUrl = targetUrl,
                finalUrl = htmlResult.finalUrl
            )
            if (parsed != null) return parsed
        }

        // Graceful fallback for sites that block bots or return minimal headers
        val fallbackFavicon = buildRootFaviconUrl(targetUrl)
        return LinkPreview(
            url = targetUrl,
            title = domain.ifBlank { targetUrl },
            description = "",
            image = fallbackFavicon,
            domain = domain,
            siteName = domain,
            isFaviconOnly = fallbackFavicon != null
        )
    }

    private fun fetchYoutubePreview(targetUrl: String, videoId: String): LinkPreview? {
        var conn: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(targetUrl, "UTF-8")
            val oembedUrl = URL("https://www.youtube.com/oembed?url=$encoded&format=json")
            conn = (oembedUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", BROWSER_USER_AGENT)
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                if (text.startsWith("{")) {
                    val obj = JSONObject(text)
                    val title = obj.optString("title").trim()
                    val author = obj.optString("author_name").trim()
                    val thumb = obj.optString("thumbnail_url").trim()
                        .takeIf { isSafePublicHttpUrl(it) }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    if (title.isNotBlank()) {
                        return LinkPreview(
                            url = targetUrl,
                            title = title,
                            description = if (author.isNotBlank()) "Watch on YouTube • $author" else "Watch on YouTube",
                            image = thumb,
                            domain = "youtube.com",
                            siteName = "YouTube",
                            isFaviconOnly = false
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to HTML fetch / default YouTube metadata
        } finally {
            conn?.disconnect()
        }
        return null
    }

    private data class HtmlFetchResult(
        val finalUrl: String,
        val html: String
    )

    private fun fetchHtmlWithSafeRedirects(startUrl: String): HtmlFetchResult? {
        var currentUrl = startUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!isSafePublicHttpUrl(currentUrl)) return null

            // Resolve DNS and verify ALL resolved IPs are public (blocks DNS rebinding / private IPs)
            val uri = runCatching { URI(currentUrl) }.getOrNull() ?: return null
            val host = uri.host ?: return null
            val resolvedAddresses = runCatching { InetAddress.getAllByName(host) }.getOrNull()
            if (resolvedAddresses.isNullOrEmpty() || resolvedAddresses.any { isBlockedIpAddress(it) }) {
                return null
            }

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false // Manual redirect validation against SSRF
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                }

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (location.isNullOrBlank()) return null
                    val nextUrl = resolveUrl(currentUrl, location) ?: return null
                    if (!isSafePublicHttpUrl(nextUrl)) return null
                    currentUrl = nextUrl
                    continue
                }

                if (code !in 200..299) return null

                val contentType = conn.contentType?.lowercase(Locale.ROOT).orEmpty()
                if (contentType.isNotBlank() &&
                    !contentType.contains("text/html") &&
                    !contentType.contains("application/xhtml")
                ) {
                    return null
                }

                // Stream up to MAX_HTML_BYTES (512 KB), stopping early once </head> is read
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                conn.inputStream.use { input ->
                    while (total < MAX_HTML_BYTES) {
                        val remaining = MAX_HTML_BYTES - total
                        val read = input.read(buf, 0, minOf(buf.size, remaining))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                        // Only stop early after </head> if <head> already contains og:image or twitter:image
                        // Otherwise continue streaming the body to find JSON-LD and featured article <img> tags.
                        if (total >= 32 * 1024) {
                            val snippet = out.toString("UTF-8")
                            if (snippet.contains("</head>", ignoreCase = true) &&
                                (snippet.contains("og:image", ignoreCase = true) ||
                                    snippet.contains("twitter:image", ignoreCase = true)) &&
                                !snippet.contains("application/ld+json", ignoreCase = true)
                            ) {
                                break
                            }
                        }
                    }
                }
                return HtmlFetchResult(
                    finalUrl = currentUrl,
                    html = out.toString("UTF-8")
                )
            } catch (e: Exception) {
                Log.d(TAG, "Direct fetch error for $currentUrl: ${e.message}")
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    /**
     * Extracts exact website metadata strictly prioritizing the page's FEATURE IMAGE over web icons:
     * Image priority:
     *   1. og:image / og:image:secure_url / og:image:url (non-icon candidates first)
     *   2. twitter:image / twitter:image:src (non-icon candidates first)
     *   3. Schema.org JSON-LD primary content image (Article / WebPage primaryImageOfPage / Product / VideoObject)
     *   4. Explicit HTML featured image hints (<link rel="image_src">, <meta itemprop="image">, <meta name="thumbnail">, preload image)
     *   5. Featured / hero <img> inside <article>, <main>, <figure>, or <body> (e.g. wp-post-image, large hero photo)
     *   6. Fallback to website icon (apple-touch-icon / favicon) ONLY when no feature image exists.
     * Title: og:title -> twitter:title -> HTML <title> -> Schema.org title
     * Description: og:description -> twitter:description -> HTML meta description -> Schema.org description
     * Site name: og:site_name -> website domain
     */
    internal fun parseMetadataFromHtml(
        html: String,
        originalUrl: String,
        finalUrl: String = originalUrl
    ): LinkPreview? {
        if (html.isBlank()) return null

        val metaLists = extractMetaTagLists(html)
        val metaByKey = metaLists.mapValues { it.value.first() }
        val schema = extractSchemaOrgMetadata(html)

        // Collect all feature-image candidates in strict priority order
        val rawCandidates = buildList {
            metaLists["og:image:secure_url"]?.forEach { add(it) }
            metaLists["og:image"]?.forEach { add(it) }
            metaLists["og:image:url"]?.forEach { add(it) }
            metaLists["twitter:image"]?.forEach { add(it) }
            metaLists["twitter:image:src"]?.forEach { add(it) }
            schema.primaryImage?.let { add(it) }
            extractLinkImageHints(html, finalUrl).forEach { add(it) }
            metaLists["image"]?.forEach { add(it) } // <meta itemprop="image">
            metaLists["thumbnail"]?.forEach { add(it) }
            schema.secondaryImage?.let { add(it) }
            extractFeaturedBodyImage(html, finalUrl)?.let { add(it) }
        }

        val resolvedCandidates = rawCandidates.mapNotNull { candidate ->
            resolveUrl(finalUrl, candidate)?.takeIf { isSafePublicHttpUrl(it) }
        }.distinct()

        // Strictly prioritize a real feature image (not a favicon / site icon)
        val bestFeatureImage = resolvedCandidates.firstOrNull { !isLikelyWebIconUrl(it) }

        // Only fall back to a web icon when NO real feature image exists on the page
        val webIconFallback = firstNonBlank(
            extractFaviconUrl(html, finalUrl),
            resolvedCandidates.firstOrNull { isLikelyWebIconUrl(it) },
            buildRootFaviconUrl(finalUrl)
        )?.takeIf { isSafePublicHttpUrl(it) }

        val finalImage = bestFeatureImage ?: webIconFallback
        val isFaviconOnly = bestFeatureImage == null && finalImage != null

        val htmlTitle = extractHtmlTitle(html)
        val title = firstNonBlank(
            metaByKey["og:title"],
            metaByKey["twitter:title"],
            htmlTitle,
            schema.title
        )?.let { decodeHtmlEntities(it).trim() }

        val description = firstNonBlank(
            metaByKey["og:description"],
            metaByKey["twitter:description"],
            metaByKey["description"],
            schema.description
        )?.let { decodeHtmlEntities(it).trim() }.orEmpty()

        val domain = extractDisplayDomain(finalUrl).ifBlank { extractDisplayDomain(originalUrl) }
        val siteName = firstNonBlank(
            metaByKey["og:site_name"]?.let { decodeHtmlEntities(it).trim() },
            domain
        ).orEmpty()

        val resolvedTitle = title?.takeIf { it.isNotBlank() } ?: siteName.ifBlank { domain }
        if (resolvedTitle.isBlank()) return null

        return LinkPreview(
            url = originalUrl,
            title = resolvedTitle.take(240),
            description = description.take(400),
            image = finalImage,
            domain = domain,
            siteName = siteName.take(80),
            isFaviconOnly = isFaviconOnly
        )
    }

    /**
     * Detects URLs that represent small website icons / favicons / WordPress site-icons
     * rather than full article or page feature images.
     */
    internal fun isLikelyWebIconUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val lower = rawUrl.trim().lowercase(Locale.ROOT)
        val pathOnly = lower.substringBefore('?').substringBefore('#')

        if (pathOnly.endsWith(".ico")) return true
        if (lower.contains("favicon") ||
            lower.contains("apple-touch-icon") ||
            lower.contains("android-chrome") ||
            lower.contains("mstile-") ||
            lower.contains("safari-pinned-tab") ||
            lower.contains("site-icon") ||
            lower.contains("site_icon") ||
            lower.contains("web-app-manifest-") ||
            lower.contains("/icons/favicon") ||
            lower.contains("/favicons/")
        ) {
            return true
        }
        // WordPress Site Icon cropped square thumbnails (e.g. cropped-logo-32x32.png, 180x180, 192x192, 270x270)
        if (Regex("""cropped-[^/]*-(?:32x32|48x48|64x64|96x96|128x128|150x150|180x180|192x192|270x270)\.""").containsMatchIn(pathOnly)) {
            return true
        }
        // Tiny explicit pixel dimensions in path or query
        if (Regex("""(?:^|[/_\-.])(?:16x16|24x24|32x32|48x48|64x64)(?:[/_\-.]|$)""").containsMatchIn(pathOnly)) {
            return true
        }
        if (Regex("""[?&](?:w|width|s|size)=(?:16|24|32|48|64)(?:&|$)""").containsMatchIn(lower)) {
            return true
        }
        // SVG files named icon/logo are usually vector icons rather than featured photos
        if (pathOnly.endsWith(".svg") && (pathOnly.contains("icon") || pathOnly.contains("logo"))) {
            return true
        }
        return false
    }

    private fun extractMetaTagLists(html: String): Map<String, MutableList<String>> {
        val result = LinkedHashMap<String, MutableList<String>>()
        val metaTagRegex = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex(
            """([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
        )

        for (tagMatch in metaTagRegex.findAll(html)) {
            val tag = tagMatch.value
            val keys = mutableListOf<String>()
            var content: String? = null
            for (attr in attrRegex.findAll(tag)) {
                val name = attr.groupValues[1].lowercase(Locale.ROOT)
                val value = attr.groupValues[2].ifEmpty {
                    attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                }
                when (name) {
                    "property", "name", "itemprop" -> {
                        if (value.isNotBlank()) {
                            keys.add(value.trim().lowercase(Locale.ROOT))
                        }
                    }
                    "content" -> {
                        if (value.isNotBlank()) {
                            content = value.trim()
                        }
                    }
                }
            }
            if (keys.isNotEmpty() && !content.isNullOrBlank()) {
                for (k in keys) {
                    val list = result.getOrPut(k) { mutableListOf() }
                    if (content !in list) list.add(content!!)
                }
            }
        }
        return result
    }

    private data class SchemaMetadata(
        val primaryImage: String? = null,
        val secondaryImage: String? = null,
        val title: String? = null,
        val description: String? = null
    )

    private fun extractSchemaOrgMetadata(html: String): SchemaMetadata {
        val scriptRegex = Regex(
            """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""",
            RegexOption.IGNORE_CASE
        )
        var primaryImage: String? = null
        var secondaryImage: String? = null
        var bestTitle: String? = null
        var bestDesc: String? = null

        val primaryContentTypes = setOf(
            "article", "newsarticle", "blogposting", "reportagearticle", "techarticle",
            "webpage", "itempage", "product", "videoobject", "recipe", "event",
            "course", "creativework", "socialmediaposting", "liveblogposting"
        )
        val nonContentTypes = setOf("organization", "person", "website", "breadcrumblist")

        fun collectImageObjectsById(node: Any?, out: MutableMap<String, String>) {
            when (node) {
                is JSONObject -> {
                    val id = node.optString("@id").takeIf { it.isNotBlank() && it != "null" }
                    val url = firstNonBlank(
                        node.optString("url").takeIf { it.isNotBlank() && it != "null" },
                        node.optString("contentUrl").takeIf { it.isNotBlank() && it != "null" }
                    )
                    if (id != null && url != null) {
                        out[id] = url
                    }
                    val graph = node.optJSONArray("@graph")
                    if (graph != null) collectImageObjectsById(graph, out)
                }
                is JSONArray -> {
                    for (i in 0 until minOf(node.length(), 25)) {
                        collectImageObjectsById(node.opt(i), out)
                    }
                }
            }
        }

        fun resolveRefOrImage(value: Any?, imageById: Map<String, String>): String? {
            if (value is JSONObject) {
                val refId = value.optString("@id").takeIf { it.isNotBlank() && it != "null" }
                if (refId != null && value.optString("url").isBlank() && value.optString("contentUrl").isBlank()) {
                    imageById[refId]?.let { return it }
                }
            }
            return extractSchemaImageField(value)
        }

        fun extractTypeNames(obj: JSONObject): Set<String> {
            val raw = obj.opt("@type") ?: return emptySet()
            return when (raw) {
                is String -> setOf(raw.lowercase(Locale.ROOT))
                is JSONArray -> (0 until raw.length())
                    .mapNotNull { raw.optString(it)?.takeIf { s -> s.isNotBlank() }?.lowercase(Locale.ROOT) }
                    .toSet()
                else -> emptySet()
            }
        }

        fun inspectJsonNode(node: Any?, imageById: Map<String, String>) {
            when (node) {
                is JSONObject -> {
                    val types = extractTypeNames(node)
                    val isPrimaryContent = types.any { it in primaryContentTypes }
                    val isOrgOrSite = types.isNotEmpty() && types.all { it in nonContentTypes }

                    val primaryFieldImg = resolveRefOrImage(node.opt("primaryImageOfPage"), imageById)
                    val nodeImg = resolveRefOrImage(node.opt("image"), imageById)
                        ?: resolveRefOrImage(node.opt("thumbnailUrl"), imageById)

                    if (primaryImage == null) {
                        val candidate = when {
                            primaryFieldImg != null && !isLikelyWebIconUrl(primaryFieldImg) -> primaryFieldImg
                            isPrimaryContent && nodeImg != null && !isLikelyWebIconUrl(nodeImg) -> nodeImg
                            else -> null
                        }
                        if (candidate != null) primaryImage = candidate
                    }

                    if (secondaryImage == null && !isOrgOrSite && nodeImg != null && !isLikelyWebIconUrl(nodeImg)) {
                        // Skip ImageObject nodes explicitly marked as site logo (#logo)
                        val nodeId = node.optString("@id").lowercase(Locale.ROOT)
                        if (!nodeId.contains("logo") && !nodeId.contains("favicon")) {
                            secondaryImage = nodeImg
                        }
                    }

                    if (bestTitle == null && !isOrgOrSite) {
                        bestTitle = firstNonBlank(
                            node.optString("headline").takeIf { it.isNotBlank() && it != "null" },
                            node.optString("name").takeIf { it.isNotBlank() && it != "null" }
                        )
                    }
                    if (bestDesc == null && !isOrgOrSite) {
                        bestDesc = node.optString("description").takeIf { it.isNotBlank() && it != "null" }
                    }

                    val graph = node.optJSONArray("@graph")
                    if (graph != null) inspectJsonNode(graph, imageById)
                }
                is JSONArray -> {
                    for (i in 0 until minOf(node.length(), 25)) {
                        inspectJsonNode(node.opt(i), imageById)
                    }
                }
            }
        }

        for (match in scriptRegex.findAll(html)) {
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isBlank()) continue
            runCatching {
                val parsed: Any? = when {
                    rawJson.startsWith("{") -> JSONObject(rawJson)
                    rawJson.startsWith("[") -> JSONArray(rawJson)
                    else -> null
                }
                if (parsed != null) {
                    val imageById = HashMap<String, String>()
                    collectImageObjectsById(parsed, imageById)
                    inspectJsonNode(parsed, imageById)
                }
            }
            if (primaryImage == null && secondaryImage == null) {
                val directImgRegex = Regex(
                    """"(?:primaryImageOfPage|image|thumbnailUrl)"\s*:\s*(?:\{\s*[^}]*"(?:url|contentUrl)"\s*:\s*"([^"]+)"|\[\s*"([^"]+)"|"([^"]+)")""",
                    RegexOption.IGNORE_CASE
                )
                for (directImg in directImgRegex.findAll(rawJson)) {
                    val candidate = listOf(
                        directImg.groupValues[1],
                        directImg.groupValues[2],
                        directImg.groupValues[3]
                    ).firstOrNull { it.isNotBlank() }?.replace("\\/", "/")
                    if (candidate != null && !isLikelyWebIconUrl(candidate)) {
                        secondaryImage = candidate
                        break
                    }
                }
                if (secondaryImage == null) {
                    val imageObjectRegex = Regex(
                        """"@type"\s*:\s*"ImageObject"[\s\S]{0,400}?"(?:url|contentUrl)"\s*:\s*"([^"]+)"""",
                        RegexOption.IGNORE_CASE
                    )
                    for (imgObj in imageObjectRegex.findAll(rawJson)) {
                        val block = imgObj.value.lowercase(Locale.ROOT)
                        if (block.contains("#logo") || block.contains("favicon")) continue
                        val candidate = imgObj.groupValues[1].replace("\\/", "/")
                        if (candidate.isNotBlank() && !isLikelyWebIconUrl(candidate)) {
                            primaryImage = candidate
                            break
                        }
                    }
                }
            }
            if (primaryImage != null && bestTitle != null && bestDesc != null) break
        }
        return SchemaMetadata(
            primaryImage = primaryImage,
            secondaryImage = secondaryImage,
            title = bestTitle,
            description = bestDesc
        )
    }

    private fun extractLinkImageHints(html: String, baseUrl: String): List<String> {
        val results = mutableListOf<String>()
        val linkRegex = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex(
            """([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
        )
        for (match in linkRegex.findAll(html)) {
            var rel = ""
            var asAttr = ""
            var href = ""
            for (attr in attrRegex.findAll(match.value)) {
                val name = attr.groupValues[1].lowercase(Locale.ROOT)
                val value = attr.groupValues[2].ifEmpty {
                    attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                }
                when (name) {
                    "rel" -> rel = value.lowercase(Locale.ROOT)
                    "as" -> asAttr = value.lowercase(Locale.ROOT)
                    "href" -> href = value.trim()
                }
            }
            if (href.isBlank()) continue
            val isImageSrc = rel.split(Regex("""\s+""")).any { it == "image_src" }
            val isPreloadHero = rel.contains("preload") && asAttr == "image"
            if (isImageSrc || isPreloadHero) {
                val resolved = resolveUrl(baseUrl, href)
                if (resolved != null && !isLikelyWebIconUrl(resolved) && resolved !in results) {
                    results.add(resolved)
                }
            }
        }
        return results
    }

    /**
     * Scans the HTML body for the strongest featured / hero <img> when Open Graph / Twitter / Schema
     * tags are missing or only specify an icon. Strictly ignores icons, logos, avatars, badges, and tiny pixels.
     */
    private fun extractFeaturedBodyImage(html: String, baseUrl: String): String? {
        // Prefer searching inside <article> or <main> first, then fall back to full document
        val scopedSections = buildList {
            Regex("""<article\b[^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.let { add(it to 40) }
            Regex("""<main\b[^>]*>([\s\S]*?)</main>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.let { add(it to 25) }
            Regex("""<figure\b[^>]*>([\s\S]*?)</figure>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.let { add(it to 20) }
            add(html to 0)
        }

        val imgRegex = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex(
            """([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
        )

        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE

        for ((sectionHtml, sectionBoost) in scopedSections) {
            var inspected = 0
            for (match in imgRegex.findAll(sectionHtml)) {
                if (++inspected > 60) break
                val attrs = HashMap<String, String>()
                for (attr in attrRegex.findAll(match.value)) {
                    val name = attr.groupValues[1].lowercase(Locale.ROOT)
                    val value = attr.groupValues[2].ifEmpty {
                        attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                    }.trim()
                    if (value.isNotBlank()) attrs[name] = value
                }

                val candidateSrc = firstNonBlank(
                    attrs["data-full-src"],
                    attrs["data-large-file"],
                    attrs["data-orig-file"],
                    attrs["data-lazy-src"],
                    attrs["data-src"],
                    attrs["data-original"],
                    pickLargestFromSrcset(attrs["srcset"] ?: attrs["data-srcset"]),
                    attrs["src"]
                ) ?: continue

                val lowerSrc = candidateSrc.lowercase(Locale.ROOT)
                if (lowerSrc.startsWith("data:") || lowerSrc.startsWith("blob:")) continue

                val resolved = resolveUrl(baseUrl, candidateSrc) ?: continue
                if (!isSafePublicHttpUrl(resolved) || isLikelyWebIconUrl(resolved)) continue

                val resolvedPath = resolved.lowercase(Locale.ROOT).substringBefore('?').substringBefore('#')
                if (resolvedPath.endsWith(".svg") || resolvedPath.endsWith(".ico")) continue

                val width = attrs["width"]?.filter { it.isDigit() }?.toIntOrNull()
                val height = attrs["height"]?.filter { it.isDigit() }?.toIntOrNull()
                if ((width != null && width in 1..199) || (height != null && height in 1..119)) {
                    continue
                }

                val metaText = "${attrs["class"].orEmpty()} ${attrs["id"].orEmpty()} ${attrs["alt"].orEmpty()} $resolvedPath"
                    .lowercase(Locale.ROOT)
                if (Regex("""\b(avatar|gravatar|logo|brand|favicon|emoji|smiley|badge|spinner|loader|pixel|spacer|tracking|advert|ad-banner|doubleclick)\b""")
                        .containsMatchIn(metaText)
                ) {
                    continue
                }

                var score = sectionBoost
                if (Regex("""(wp-post-image|featured|post-thumbnail|hero|article-image|cover|lead-image|entry-image|attachment-full|attachment-large)""")
                        .containsMatchIn(metaText)
                ) {
                    score += 60
                }
                if (attrs["fetchpriority"]?.equals("high", ignoreCase = true) == true) {
                    score += 30
                }
                if (width != null && width >= 600) score += 35
                else if (width != null && width >= 400) score += 20
                if (height != null && height >= 300) score += 15
                if (resolvedPath.endsWith(".jpg") || resolvedPath.endsWith(".jpeg") || resolvedPath.endsWith(".webp")) {
                    score += 10
                }
                // Slight preference for earlier images in the main content
                score -= (inspected / 4)

                if (score > bestScore) {
                    bestScore = score
                    bestUrl = resolved
                }
            }
            if (bestUrl != null && bestScore >= 40) break
        }
        return bestUrl
    }

    private fun pickLargestFromSrcset(srcset: String?): String? {
        if (srcset.isNullOrBlank()) return null
        var bestUrl: String? = null
        var bestWeight = -1
        for (entry in srcset.split(',')) {
            val parts = entry.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
            if (parts.isEmpty()) continue
            val url = parts[0]
            val descriptor = parts.getOrNull(1)?.lowercase(Locale.ROOT).orEmpty()
            val weight = when {
                descriptor.endsWith("w") -> descriptor.dropLast(1).toIntOrNull() ?: 0
                descriptor.endsWith("x") -> ((descriptor.dropLast(1).toFloatOrNull() ?: 1f) * 400).toInt()
                else -> 1
            }
            if (weight > bestWeight) {
                bestWeight = weight
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun extractSchemaImageField(value: Any?): String? {
        return when (value) {
            is String -> value.trim().takeIf { it.isNotBlank() }
            is JSONObject -> firstNonBlank(
                value.optString("url").takeIf { it.isNotBlank() && it != "null" },
                value.optString("contentUrl").takeIf { it.isNotBlank() && it != "null" }
            )
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    val found = extractSchemaImageField(value.opt(i))
                    if (!found.isNullOrBlank()) return found
                }
                null
            }
            else -> null
        }
    }

    private fun extractHtmlTitle(html: String): String? {
        val match = Regex("""<title\b[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE).find(html)
        return match?.groupValues?.getOrNull(1)
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun extractFaviconUrl(html: String, baseUrl: String): String? {
        val linkRegex = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex(
            """([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
        )
        var appleTouchIcon: String? = null
        var standardIcon: String? = null

        for (match in linkRegex.findAll(html)) {
            val tag = match.value
            var rel = ""
            var href = ""
            for (attr in attrRegex.findAll(tag)) {
                val name = attr.groupValues[1].lowercase(Locale.ROOT)
                val value = attr.groupValues[2].ifEmpty {
                    attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                }
                when (name) {
                    "rel" -> rel = value.lowercase(Locale.ROOT)
                    "href" -> href = value.trim()
                }
            }
            if (href.isBlank()) continue
            if (rel.contains("apple-touch-icon") && appleTouchIcon == null) {
                appleTouchIcon = resolveUrl(baseUrl, href)
            } else if (rel.contains("icon") && standardIcon == null) {
                standardIcon = resolveUrl(baseUrl, href)
            }
        }
        return appleTouchIcon ?: standardIcon
    }

    fun buildRootFaviconUrl(url: String): String? {
        return try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            val host = uri.host ?: return null
            "$scheme://$host/favicon.ico"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Strips social/referral campaign tracking query parameters (utm_*, fbclid, igshid, etc.)
     * while preserving all functional parameters and URL fragments so destination websites'
     * Google Analytics classifies visits opened from FEATHERED as Direct ((direct) / (none)).
     */
    fun prepareDirectAnalyticsUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (!isSafePublicHttpUrl(trimmed)) return trimmed
        return try {
            val uri = URI(trimmed)
            val rawQuery = uri.rawQuery
            if (rawQuery.isNullOrBlank()) return trimmed

            val blockedParams = setOf(
                "utm_source", "utm_medium", "utm_campaign", "utm_term",
                "utm_content", "utm_id", "utm_source_platform", "utm_creative_format",
                "utm_marketing_tactic", "fbclid", "igshid", "twclid"
            )
            val keptPairs = rawQuery.split('&').filter { pair ->
                if (pair.isBlank()) return@filter false
                val key = pair.substringBefore('=').lowercase(Locale.ROOT)
                key !in blockedParams
            }
            val newQuery = keptPairs.joinToString("&").ifBlank { null }

            val base = buildString {
                append(uri.scheme).append("://")
                append(uri.rawAuthority)
                append(uri.rawPath.orEmpty())
                if (newQuery != null) append('?').append(newQuery)
                if (!uri.rawFragment.isNullOrBlank()) append('#').append(uri.rawFragment)
            }
            base
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String? {
        val trimmed = decodeHtmlEntities(relativeOrAbsolute).trim()
        if (trimmed.isBlank()) return null
        return try {
            val resolved = when {
                trimmed.startsWith("//") -> {
                    val baseScheme = URI(baseUrl).scheme ?: "https"
                    "$baseScheme:$trimmed"
                }
                else -> URI(baseUrl).resolve(trimmed).toString()
            }
            resolved
        } catch (_: Exception) {
            null
        }
    }

    fun extractDisplayDomain(url: String): String {
        return try {
            val host = URI(url.trim()).host?.lowercase(Locale.ROOT).orEmpty()
            host.removePrefix("www.").removePrefix("m.")
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractYoutubeVideoId(url: String): String? {
        return YOUTUBE_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
    }

    internal fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var s = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
        // Decode numeric decimal entities &#NNN;
        s = Regex("""&#(\d{1,7});""").replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) {
                runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
            } else m.value
        }
        // Decode hex entities &#xHHH;
        s = Regex("""&#x([0-9a-fA-F]{1,6});""").replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..0x10FFFF) {
                runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
            } else m.value
        }
        return s
    }

    private fun firstNonBlank(vararg values: String?): String? {
        return values.firstOrNull { !it.isNullOrBlank() && !it.equals("null", ignoreCase = true) }?.trim()
    }

    private fun normalizeCacheKey(url: String): String {
        return url.trim().trimEnd('/')
    }

    /**
     * Parses a LinkPreview JSON object returned by either `/api/link-preview`,
     * `/api/posts`, or `/api/feeds` (supporting snake_case and camelCase keys).
     */
    fun parseLinkPreviewJson(obj: JSONObject?, fallbackUrl: String? = null): LinkPreview? {
        if (obj == null) return null
        val url = firstNonBlank(
            obj.optString("url"),
            obj.optString("link_url"),
            fallbackUrl
        )?.takeIf { isSafePublicHttpUrl(it) } ?: return null

        val domain = firstNonBlank(
            obj.optString("domain"),
            obj.optString("link_domain"),
            extractDisplayDomain(url)
        ).orEmpty()

        val siteName = firstNonBlank(
            obj.optString("site_name"),
            obj.optString("siteName"),
            domain
        ).orEmpty()

        val title = firstNonBlank(
            obj.optString("title"),
            obj.optString("link_title"),
            siteName,
            domain
        ).orEmpty()

        val description = firstNonBlank(
            obj.optString("description"),
            obj.optString("link_description")
        ).orEmpty()

        val image = firstNonBlank(
            obj.optString("image"),
            obj.optString("image_url"),
            obj.optString("imageUrl"),
            obj.optString("link_image")
        )?.takeIf { isSafePublicHttpUrl(it) }

        val isFaviconOnly = obj.optBoolean("is_favicon_only", false) ||
            obj.optBoolean("isFaviconOnly", false) ||
            isLikelyWebIconUrl(image)

        if (title.isBlank() && description.isBlank() && image.isNullOrBlank()) return null

        return LinkPreview(
            url = url,
            title = title,
            description = description,
            image = image,
            domain = domain,
            siteName = siteName,
            isFaviconOnly = isFaviconOnly
        )
    }

    fun toJsonObject(preview: LinkPreview): JSONObject = JSONObject().apply {
        put("url", preview.url)
        put("title", preview.title)
        put("description", preview.description)
        if (!preview.image.isNullOrBlank()) put("image", preview.image)
        put("domain", preview.domain)
        if (preview.siteName.isNotBlank()) put("site_name", preview.siteName)
        if (preview.isFaviconOnly) put("is_favicon_only", true)
    }

    private fun trimAndPersistCache() {
        val file = cacheFile ?: return
        try {
            val now = System.currentTimeMillis()
            val validEntries = memoryCache.entries
                .filter { (now - it.value.savedAtMs) < CACHE_TTL_MS }
                .sortedByDescending { it.value.savedAtMs }
                .take(MAX_CACHE_ENTRIES)

            if (memoryCache.size > MAX_CACHE_ENTRIES) {
                val keepKeys = validEntries.map { it.key }.toSet()
                memoryCache.keys.filter { it !in keepKeys }.forEach { memoryCache.remove(it) }
            }

            val root = JSONObject()
            for ((k, entry) in validEntries) {
                val item = toJsonObject(entry.preview).apply {
                    put("savedAtMs", entry.savedAtMs)
                }
                root.put(k, item)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist link preview cache: ${e.message}")
        }
    }

    private fun loadCacheFromDiskLocked(file: File) {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            val now = System.currentTimeMillis()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val savedAt = obj.optLong("savedAtMs", 0L)
                if ((now - savedAt) < CACHE_TTL_MS) {
                    val parsed = parseLinkPreviewJson(obj)
                    if (parsed != null) {
                        memoryCache[k] = CachedPreviewEntry(parsed, savedAt)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load link preview cache: ${e.message}")
        }
    }
}
