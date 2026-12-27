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
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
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
        return if ((System.currentTimeMillis() - entry.savedAtMs) < CACHE_TTL_MS) {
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
     * Fetches link preview metadata with in-flight deduplication and 6h RAM+disk caching.
     * Primary source: `GET https://featheredsocial.site/api/link-preview?url=ENCODED_URL`
     * Secondary fallback: Hardened direct metadata extractor (only if backend route unavailable/errors).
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
                    val result = fetchFromBackendEndpoint(cleanUrl)
                        ?: fetchDirectlyWithSsrfProtection(cleanUrl)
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
                        // Most metadata lives in <head>; stop reading once well past </head>
                        if (total >= 32 * 1024) {
                            val snippet = out.toString("UTF-8")
                            if (snippet.contains("</head>", ignoreCase = true) &&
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
     * Extracts exact website metadata strictly adhering to priority:
     * Image: og:image -> twitter:image -> Schema.org JSON-LD image -> favicon
     * Title: og:title -> twitter:title -> HTML <title>
     * Description: og:description -> twitter:description -> HTML meta description
     * Site name: og:site_name -> website domain
     */
    internal fun parseMetadataFromHtml(
        html: String,
        originalUrl: String,
        finalUrl: String = originalUrl
    ): LinkPreview? {
        if (html.isBlank()) return null

        val metaByKey = extractMetaTags(html)
        val schema = extractSchemaOrgMetadata(html)

        val ogImage = firstNonBlank(
            metaByKey["og:image:secure_url"],
            metaByKey["og:image"],
            metaByKey["og:image:url"]
        )
        val twitterImage = firstNonBlank(
            metaByKey["twitter:image"],
            metaByKey["twitter:image:src"]
        )
        val schemaImage = schema.image
        val favicon = extractFaviconUrl(html, finalUrl) ?: buildRootFaviconUrl(finalUrl)

        val rawPrimaryImage = firstNonBlank(ogImage, twitterImage, schemaImage)
        val resolvedPrimaryImage = rawPrimaryImage
            ?.let { resolveUrl(finalUrl, it) }
            ?.takeIf { isSafePublicHttpUrl(it) }

        val finalImage = resolvedPrimaryImage ?: favicon?.takeIf { isSafePublicHttpUrl(it) }
        val isFaviconOnly = resolvedPrimaryImage == null && finalImage != null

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

    private fun extractMetaTags(html: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val metaTagRegex = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex(
            """([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
        )

        for (tagMatch in metaTagRegex.findAll(html)) {
            val tag = tagMatch.value
            var key: String? = null
            var content: String? = null
            for (attr in attrRegex.findAll(tag)) {
                val name = attr.groupValues[1].lowercase(Locale.ROOT)
                val value = attr.groupValues[2].ifEmpty {
                    attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                }
                when (name) {
                    "property", "name", "itemprop" -> {
                        if (key == null && value.isNotBlank()) {
                            key = value.trim().lowercase(Locale.ROOT)
                        }
                    }
                    "content" -> {
                        if (value.isNotBlank()) {
                            content = value.trim()
                        }
                    }
                }
            }
            if (!key.isNullOrBlank() && !content.isNullOrBlank() && !result.containsKey(key)) {
                result[key!!] = content!!
            }
        }
        return result
    }

    private data class SchemaMetadata(
        val image: String? = null,
        val title: String? = null,
        val description: String? = null
    )

    private fun extractSchemaOrgMetadata(html: String): SchemaMetadata {
        val scriptRegex = Regex(
            """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""",
            RegexOption.IGNORE_CASE
        )
        var bestImage: String? = null
        var bestTitle: String? = null
        var bestDesc: String? = null

        fun inspectJsonNode(node: Any?) {
            when (node) {
                is JSONObject -> {
                    if (bestImage == null) {
                        bestImage = extractSchemaImageField(node.opt("image"))
                            ?: extractSchemaImageField(node.opt("thumbnailUrl"))
                    }
                    if (bestTitle == null) {
                        bestTitle = firstNonBlank(
                            node.optString("headline").takeIf { it.isNotBlank() && it != "null" },
                            node.optString("name").takeIf { it.isNotBlank() && it != "null" }
                        )
                    }
                    if (bestDesc == null) {
                        bestDesc = node.optString("description").takeIf { it.isNotBlank() && it != "null" }
                    }
                    val graph = node.optJSONArray("@graph")
                    if (graph != null) inspectJsonNode(graph)
                }
                is JSONArray -> {
                    for (i in 0 until minOf(node.length(), 10)) {
                        inspectJsonNode(node.opt(i))
                    }
                }
            }
        }

        for (match in scriptRegex.findAll(html)) {
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isBlank()) continue
            runCatching {
                when {
                    rawJson.startsWith("{") -> inspectJsonNode(JSONObject(rawJson))
                    rawJson.startsWith("[") -> inspectJsonNode(JSONArray(rawJson))
                }
            }
            if (bestImage == null) {
                // Resilient fallback for JSON-LD blocks with minor syntax quirks (e.g., trailing commas)
                val directImg = Regex(
                    """"(?:image|thumbnailUrl)"\s*:\s*(?:\{\s*[^}]*"(?:url|contentUrl)"\s*:\s*"([^"]+)"|\[\s*"([^"]+)"|"([^"]+)")""",
                    RegexOption.IGNORE_CASE
                ).find(rawJson)
                if (directImg != null) {
                    bestImage = listOf(
                        directImg.groupValues[1],
                        directImg.groupValues[2],
                        directImg.groupValues[3]
                    ).firstOrNull { it.isNotBlank() }?.replace("\\/", "/")
                }
            }
            if (bestImage != null && bestTitle != null && bestDesc != null) break
        }
        return SchemaMetadata(image = bestImage, title = bestTitle, description = bestDesc)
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

    private fun buildRootFaviconUrl(url: String): String? {
        return try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            val host = uri.host ?: return null
            "$scheme://$host/favicon.ico"
        } catch (_: Exception) {
            null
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
            (image != null && (image.endsWith(".ico", ignoreCase = true) || image.contains("favicon", ignoreCase = true)))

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
