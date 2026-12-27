package com.unera.social.data

import com.unera.social.model.AdCampaign
import com.unera.social.model.SponsoredFeedAd
import com.unera.social.ui.components.AdActionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AdTrackingResponse(
    val success: Boolean,
    val adId: Long = 0L,
    val impressions: Int = 0,
    val views: Int = 0,
    val clicks: Int = 0,
    val ctr: Double = 0.0
)

data class MyAdsFetchResult(
    val success: Boolean,
    val campaigns: List<AdCampaign> = emptyList(),
    val error: String? = null
)

data class AdPushResult(
    val success: Boolean,
    val adId: Long? = null,
    val campaign: AdCampaign? = null,
    val message: String? = null,
    val error: String? = null
)

data class AdActionResult(
    val success: Boolean,
    val status: String? = null,
    val error: String? = null
)

/**
 * AdsApiService - Connects to all 8 live Feathered Ads API endpoints:
 * - GET  /api/ads/feeds
 * - GET  /api/ads/my         (x-user-id required)
 * - POST /api/ads/push       (x-user-id required)
 * - POST /api/ads/pause      (x-user-id required)
 * - POST /api/ads/delete     (x-user-id required)
 * - POST /api/ads/impression (optional x-user-id / body.user_id)
 * - POST /api/ads/view       (optional x-user-id / body.user_id)
 * - POST /api/ads/click      (optional x-user-id / body.user_id)
 */
object AdsApiService {
    private const val BASE_URL = "https://featheredsocial.site"

    private data class RawHttpResponse(
        val code: Int,
        val body: String
    )

    private fun executeRequest(
        method: String,
        endpoint: String,
        userId: Long? = null,
        jsonBody: JSONObject? = null,
        connectTimeoutMs: Int = 12000,
        readTimeoutMs: Int = 12000
    ): RawHttpResponse {
        val url = URL("$BASE_URL$endpoint")
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Cache-Control", "no-store")
            if (userId != null && userId > 0L) {
                conn.setRequestProperty("x-user-id", userId.toString())
            }
            if (jsonBody != null) {
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                OutputStreamWriter(conn.outputStream).use { writer ->
                    writer.write(jsonBody.toString())
                    writer.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it)).use { reader -> reader.readText() }
            }.orEmpty()
            RawHttpResponse(code, body)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 1. GET /api/ads/feeds
     * Returns up to 3 active ads within their start_date/end_date window.
     * Note: media_urls & media_types arrive as raw JSON strings in this endpoint.
     */
    suspend fun fetchFeedAds(): List<SponsoredFeedAd> = withContext(Dispatchers.IO) {
        val endpoints = listOf("/api/ads/feeds", "/api/ads/feed")
        for ((index, endpoint) in endpoints.withIndex()) {
            try {
                val resp = executeRequest(method = "GET", endpoint = endpoint)
                if (resp.code in 200..299 && resp.body.isNotBlank()) {
                    val parsed = parseFeedAdsPayload(resp.body)
                    // Primary endpoint /api/ads/feeds succeeded cleanly — even if empty, don't retry legacy fallback
                    if (index == 0 || parsed.isNotEmpty()) {
                        return@withContext parsed
                    }
                }
            } catch (_: Exception) {
                // Fall through to legacy fallback only on network/transport error
            }
        }
        emptyList()
    }

    /**
     * 2. GET /api/ads/my
     * Requires x-user-id header. Returns all advertiser campaigns newest first.
     */
    suspend fun fetchMyAdsDetailed(userId: Long): MyAdsFetchResult = withContext(Dispatchers.IO) {
        if (userId <= 0L) {
            return@withContext MyAdsFetchResult(success = false, error = "Missing user id")
        }
        try {
            val resp = executeRequest(method = "GET", endpoint = "/api/ads/my", userId = userId)
            if (resp.code !in 200..299) {
                return@withContext MyAdsFetchResult(
                    success = false,
                    error = extractErrorMessage(resp.body, "Failed to load campaigns (${resp.code})")
                )
            }
            val list = mutableListOf<AdCampaign>()
            if (resp.body.startsWith("[")) {
                val arr = JSONArray(resp.body)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    list.add(parseAdCampaign(obj))
                }
            } else if (resp.body.isNotBlank()) {
                val root = JSONObject(resp.body)
                val arr = root.optJSONArray("ads")
                    ?: root.optJSONArray("campaigns")
                    ?: root.optJSONArray("data")
                    ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    list.add(parseAdCampaign(obj))
                }
            }
            MyAdsFetchResult(success = true, campaigns = list)
        } catch (e: Exception) {
            MyAdsFetchResult(success = false, error = e.message ?: "Network error")
        }
    }

    suspend fun fetchMyAds(userId: Long): List<AdCampaign> = fetchMyAdsDetailed(userId).campaigns

    /**
     * 3. POST /api/ads/push
     * Boosts an existing post into an active ad campaign.
     * Sends exact backend fields: post_id, name, link / phone / email (respecting priority), cta, location, budget, days.
     */
    suspend fun createCampaign(
        userId: Long,
        postId: Long,
        name: String,
        link: String? = null,
        phone: String? = null,
        email: String? = null,
        cta: String = "Learn More",
        location: String = "Global",
        budget: Int = 0,
        days: Int = 3
    ): AdPushResult = withContext(Dispatchers.IO) {
        if (userId <= 0L) {
            return@withContext AdPushResult(success = false, error = "Missing user id")
        }
        if (postId <= 0L) {
            return@withContext AdPushResult(success = false, error = "Select a post to promote")
        }
        try {
            val cleanPhone = phone?.trim().orEmpty()
            val cleanEmail = email?.trim().orEmpty()
            val cleanLink = link?.trim().orEmpty()
            val safeDays = days.coerceAtLeast(1)
            val safeBudget = budget.coerceAtLeast(0)

            val payload = JSONObject().apply {
                put("post_id", postId)
                if (name.trim().isNotEmpty()) put("name", name.trim())
                put("cta", cta.trim().ifEmpty { "Learn More" })
                put("location", location.trim().ifEmpty { "Global" })
                put("budget", safeBudget)
                put("days", safeDays)

                // Respect backend contact priority: send ONLY the active contact field
                when {
                    cleanPhone.isNotEmpty() -> put("phone", cleanPhone)
                    cleanEmail.isNotEmpty() -> put("email", cleanEmail)
                    cleanLink.isNotEmpty() -> put("link", AdActionUtils.normalizeExternalUrl(cleanLink))
                }
            }

            val resp = executeRequest(
                method = "POST",
                endpoint = "/api/ads/push",
                userId = userId,
                jsonBody = payload,
                connectTimeoutMs = 15000,
                readTimeoutMs = 15000
            )
            if (resp.code in 200..299 && resp.body.isNotBlank()) {
                val root = JSONObject(resp.body)
                if (root.optBoolean("success", true)) {
                    val campaignObj = root.optJSONObject("campaign")
                        ?: root.optJSONObject("ad")
                        ?: root.optJSONObject("data")
                    val parsedCampaign = campaignObj?.let { parseAdCampaign(it) }
                    val adId = root.optLong("ad_id", parsedCampaign?.id ?: 0L).takeIf { it > 0L }
                    return@withContext AdPushResult(
                        success = true,
                        adId = adId,
                        campaign = parsedCampaign,
                        message = root.optString("message", "Campaign created successfully")
                    )
                }
                return@withContext AdPushResult(
                    success = false,
                    error = root.optString("error", root.optString("message", "Failed to create campaign"))
                )
            }
            AdPushResult(
                success = false,
                error = extractErrorMessage(resp.body, "Failed to create campaign (${resp.code})")
            )
        } catch (e: Exception) {
            AdPushResult(success = false, error = e.message ?: "Network error")
        }
    }

    /**
     * 4. POST /api/ads/pause
     * Toggles campaign status between "paused" (action="pause") and "active" (action="resume").
     */
    suspend fun pauseOrResumeCampaign(
        adId: Long,
        action: String, // "pause" or "resume"
        userId: Long
    ): AdActionResult = withContext(Dispatchers.IO) {
        if (userId <= 0L) return@withContext AdActionResult(false, error = "Missing user id")
        if (adId <= 0L) return@withContext AdActionResult(false, error = "Invalid ad id")
        val normalizedAction = action.trim().lowercase()
        if (normalizedAction != "pause" && normalizedAction != "resume") {
            return@withContext AdActionResult(false, error = "action must be pause or resume")
        }
        try {
            val payload = JSONObject().apply {
                put("ad_id", adId)
                put("action", normalizedAction)
            }
            val resp = executeRequest(
                method = "POST",
                endpoint = "/api/ads/pause",
                userId = userId,
                jsonBody = payload
            )
            if (resp.code in 200..299) {
                val root = if (resp.body.isNotBlank()) JSONObject(resp.body) else JSONObject()
                val ok = root.optBoolean("success", true)
                val status = root.optString("status", if (normalizedAction == "pause") "paused" else "active")
                return@withContext AdActionResult(
                    success = ok,
                    status = status,
                    error = if (ok) null else extractErrorMessage(resp.body, "Failed to update campaign")
                )
            }
            AdActionResult(false, error = extractErrorMessage(resp.body, "Failed to update campaign (${resp.code})"))
        } catch (e: Exception) {
            AdActionResult(false, error = e.message ?: "Network error")
        }
    }

    /**
     * 5. POST /api/ads/delete
     * Hard-deletes a campaign owned by x-user-id.
     */
    suspend fun deleteCampaign(adId: Long, userId: Long): AdActionResult = withContext(Dispatchers.IO) {
        if (userId <= 0L) return@withContext AdActionResult(false, error = "Missing user id")
        if (adId <= 0L) return@withContext AdActionResult(false, error = "Invalid ad id")
        try {
            val payload = JSONObject().apply {
                put("ad_id", adId)
            }
            val resp = executeRequest(
                method = "POST",
                endpoint = "/api/ads/delete",
                userId = userId,
                jsonBody = payload
            )
            if (resp.code in 200..299) {
                val root = if (resp.body.isNotBlank()) JSONObject(resp.body) else JSONObject()
                val ok = root.optBoolean("success", true)
                return@withContext AdActionResult(
                    success = ok,
                    error = if (ok) null else extractErrorMessage(resp.body, "Failed to delete campaign")
                )
            }
            AdActionResult(false, error = extractErrorMessage(resp.body, "Failed to delete campaign (${resp.code})"))
        } catch (e: Exception) {
            AdActionResult(false, error = e.message ?: "Network error")
        }
    }

    /**
     * 6. POST /api/ads/impression
     * Records an ad impression AND increments views + recalculates CTR on backend.
     * Accepts guests (userId null or <= 0).
     */
    suspend fun recordImpression(adId: Long, userId: Long? = null): AdTrackingResponse? =
        postTrackingEvent("/api/ads/impression", adId, userId)

    /**
     * 7. POST /api/ads/view
     * Records a deliberate view (e.g., video playback start or media inspection).
     * Never call simultaneously with recordImpression on card mount to avoid double-counting.
     */
    suspend fun recordView(adId: Long, userId: Long? = null): AdTrackingResponse? =
        postTrackingEvent("/api/ads/view", adId, userId)

    /**
     * 8. POST /api/ads/click
     * Records an ad click and recalculates CTR on backend.
     */
    suspend fun recordClick(adId: Long, userId: Long? = null): AdTrackingResponse? =
        postTrackingEvent("/api/ads/click", adId, userId)

    private suspend fun postTrackingEvent(
        endpoint: String,
        adId: Long,
        userId: Long?
    ): AdTrackingResponse? = withContext(Dispatchers.IO) {
        if (adId <= 0L) return@withContext null
        try {
            val validUserId = userId?.takeIf { it > 0L }
            val payload = JSONObject().apply {
                put("ad_id", adId)
                if (validUserId != null) {
                    put("user_id", validUserId)
                }
            }
            val resp = executeRequest(
                method = "POST",
                endpoint = endpoint,
                userId = validUserId,
                jsonBody = payload,
                connectTimeoutMs = 8000,
                readTimeoutMs = 8000
            )
            if (resp.code in 200..299 && resp.body.isNotBlank()) {
                val root = JSONObject(resp.body)
                return@withContext AdTrackingResponse(
                    success = root.optBoolean("success", true),
                    adId = root.optLong("ad_id", adId),
                    impressions = root.optInt("impressions", 0),
                    views = root.optInt("views", 0),
                    clicks = root.optInt("clicks", 0),
                    ctr = root.optDouble("ctr", 0.0)
                )
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseFeedAdsPayload(rawBody: String): List<SponsoredFeedAd> {
        val result = mutableListOf<SponsoredFeedAd>()
        if (rawBody.startsWith("[")) {
            val arr = JSONArray(rawBody)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(parseFeedAd(obj))
            }
        } else {
            val root = JSONObject(rawBody)
            val arr = root.optJSONArray("ads")
                ?: root.optJSONArray("data")
                ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(parseFeedAd(obj))
            }
        }
        return result
    }

    private fun extractStringList(obj: JSONObject, vararg keys: String): List<String> {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val rawVal = obj.opt(key) ?: continue
            when (rawVal) {
                is JSONArray -> {
                    val out = mutableListOf<String>()
                    for (i in 0 until rawVal.length()) {
                        val s = rawVal.optString(i, "").trim()
                        if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) out.add(s)
                    }
                    if (out.isNotEmpty()) return out
                }
                is String -> {
                    val parsed = AdActionUtils.parseStringifiedList(rawVal)
                    if (parsed.isNotEmpty()) return parsed
                }
            }
        }
        return emptyList()
    }

    private fun cleanOptString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val v = obj.optString(key, "").trim()
            if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
        }
        return ""
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        if (body.isBlank()) return fallback
        return try {
            val obj = JSONObject(body)
            cleanOptString(obj, "error", "message").ifEmpty { fallback }
        } catch (_: Exception) {
            fallback
        }
    }

    private fun isVideoUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".mp4") ||
            lower.endsWith(".mov") ||
            lower.endsWith(".webm") ||
            lower.endsWith(".m3u8") ||
            lower.contains("/video/") ||
            lower.contains("/videos/")
    }

    private fun parseFeedAd(obj: JSONObject): SponsoredFeedAd {
        val id = obj.optLong("id", obj.optLong("ad_id", 0L))
        val postId = obj.optLong("post_id", 0L).takeIf { it > 0L }
        val advertiserId = obj.optLong("advertiser_id", obj.optLong("user_id", 0L)).takeIf { it > 0L }
        val campaignName = cleanOptString(obj, "campaign_name", "name")
        val title = cleanOptString(obj, "title", "campaign_name", "name")
        val headline = cleanOptString(obj, "headline", "title", "campaign_name")
        val description = cleanOptString(obj, "description", "content")

        // Defensively parse both JSONArray and raw JSON-stringified media_urls / media_types
        val parsedMediaUrls = extractStringList(obj, "media_urls", "mediaUrls")
        val parsedMediaTypes = extractStringList(obj, "media_types", "mediaTypes")
        val singleMedia = cleanOptString(obj, "media_url", "mediaUrl", "image_url", "video_url")
        val allMediaUrls = if (parsedMediaUrls.isNotEmpty()) {
            parsedMediaUrls
        } else if (singleMedia.isNotEmpty()) {
            listOf(singleMedia)
        } else {
            emptyList()
        }

        val primaryMedia = allMediaUrls.firstOrNull().orEmpty()
        val rawMediaType = cleanOptString(obj, "media_type", "type").lowercase()
        val firstMediaType = parsedMediaTypes.firstOrNull()?.lowercase().orEmpty()
        val isVideo = rawMediaType.contains("video") ||
            firstMediaType.contains("video") ||
            isVideoUrl(primaryMedia)

        val phoneNumber = cleanOptString(obj, "phone_number", "phone").ifEmpty { null }
        val emailAddress = cleanOptString(obj, "email_address", "email").ifEmpty { null }
        val destinationUrl = cleanOptString(obj, "destination_url", "cta_url", "link")
        val rawContactType = cleanOptString(obj, "contact_type").lowercase()
        val contactType = when {
            rawContactType in listOf("phone", "email", "link") -> rawContactType
            phoneNumber != null -> "phone"
            emailAddress != null -> "email"
            else -> "link"
        }

        val ctaText = cleanOptString(obj, "cta_button", "cta_text", "cta").ifEmpty { "Learn More" }
        val sponsorName = cleanOptString(obj, "sponsor_name", "brand_name", "campaign_name", "name")
            .ifEmpty { title.ifEmpty { "Sponsored" } }
        val sponsorAvatar = cleanOptString(obj, "sponsor_avatar", "profile_image_url", "avatar")
        val location = cleanOptString(obj, "target_location", "location").ifEmpty { "Global" }

        val impressions = obj.optInt("impressions", 0)
        val clicks = obj.optInt("clicks", 0)
        val views = obj.optInt("views", 0)
        val ctr = obj.optDouble("ctr", if (impressions > 0) clicks.toDouble() / impressions else 0.0)

        return SponsoredFeedAd(
            id = id,
            postId = postId,
            advertiserId = advertiserId,
            campaignName = campaignName.ifEmpty { sponsorName },
            title = title,
            headline = headline,
            description = description,
            imageUrl = if (!isVideo && primaryMedia.isNotEmpty()) primaryMedia else null,
            videoUrl = if (isVideo && primaryMedia.isNotEmpty()) primaryMedia else null,
            mediaUrls = allMediaUrls,
            mediaTypes = parsedMediaTypes,
            contactType = contactType,
            ctaText = ctaText,
            ctaUrl = destinationUrl,
            phoneNumber = phoneNumber,
            emailAddress = emailAddress,
            sponsorName = sponsorName,
            sponsorAvatar = sponsorAvatar,
            location = location,
            brandId = advertiserId,
            isVideo = isVideo,
            impressions = impressions,
            clicks = clicks,
            views = views,
            ctr = ctr,
            startDate = cleanOptString(obj, "start_date"),
            endDate = cleanOptString(obj, "end_date")
        )
    }

    private fun parseAdCampaign(obj: JSONObject): AdCampaign {
        val id = obj.optLong("id", obj.optLong("ad_id", 0L))
        val advertiserId = obj.optLong("advertiser_id", obj.optLong("user_id", 0L))
        val name = cleanOptString(obj, "name", "campaign_name", "title").ifEmpty { "Campaign #$id" }
        val rawStatus = cleanOptString(obj, "status").lowercase().ifEmpty { "active" }
        val description = cleanOptString(obj, "description", "content")

        val parsedMediaUrls = extractStringList(obj, "media_urls", "mediaUrls")
        val parsedMediaTypes = extractStringList(obj, "media_types", "mediaTypes")
        val singleMedia = cleanOptString(obj, "mediaUrl", "media_url")
        val mediaUrls = if (parsedMediaUrls.isNotEmpty()) {
            parsedMediaUrls
        } else if (singleMedia.isNotEmpty()) {
            listOf(singleMedia)
        } else {
            emptyList()
        }
        val mediaUrl = mediaUrls.firstOrNull()
        val rawType = cleanOptString(obj, "type", "media_type").lowercase()
        val firstMediaType = parsedMediaTypes.firstOrNull()?.lowercase().orEmpty()
        val resolvedType = if (
            rawType.contains("video") ||
            firstMediaType.contains("video") ||
            (mediaUrl != null && isVideoUrl(mediaUrl))
        ) "video" else "image"

        val phone = cleanOptString(obj, "phone_number", "phone", "whatsapp_number").ifEmpty { null }
        val email = cleanOptString(obj, "email_address", "email").ifEmpty { null }
        val link = cleanOptString(obj, "destination_url", "link", "cta_url").ifEmpty { null }
        val rawContactType = cleanOptString(obj, "contact_type").lowercase()
        val contactType = when {
            rawContactType in listOf("phone", "email", "link") -> rawContactType
            phone != null -> "phone"
            email != null -> "email"
            else -> "link"
        }

        val cta = cleanOptString(obj, "cta_button", "cta", "cta_text").ifEmpty { "Learn More" }
        val location = cleanOptString(obj, "target_location", "location").ifEmpty { "Global" }
        val budget = obj.optInt("budget", obj.optInt("daily_budget", obj.optInt("total_budget", 0)))
        val days = obj.optInt("days", 3).coerceAtLeast(1)
        val startDate = cleanOptString(obj, "start_date").take(10)
        val endDate = cleanOptString(obj, "end_date").take(10)

        val analyticsObj = obj.optJSONObject("analytics")
        val impressions = obj.optInt("impressions", analyticsObj?.optInt("impressions", 0) ?: 0)
        val views = obj.optInt("views", analyticsObj?.optInt("views", 0) ?: 0)
        val clicks = obj.optInt("clicks", analyticsObj?.optInt("clicks", 0) ?: 0)
        val ctr = obj.optDouble("ctr", if (impressions > 0) clicks.toDouble() / impressions else 0.0)
        val isFree = when {
            obj.has("is_free") -> {
                val raw = obj.opt("is_free")
                raw == true || raw == 1 || raw?.toString() == "1" || raw?.toString()?.equals("true", true) == true
            }
            else -> true
        }
        val postId = obj.optLong("post_id", 0L).takeIf { it > 0L }

        return AdCampaign(
            id = id,
            advertiserId = advertiserId,
            name = name,
            type = resolvedType,
            status = rawStatus,
            mediaUrl = mediaUrl,
            mediaUrls = mediaUrls,
            mediaTypes = parsedMediaTypes,
            description = description,
            contactType = contactType,
            cta = cta,
            link = link,
            phone = phone,
            email = email,
            location = location,
            budget = budget,
            days = days,
            startDate = startDate,
            endDate = endDate,
            impressions = impressions,
            views = views,
            clicks = clicks,
            ctr = ctr,
            isFree = isFree,
            postId = postId
        )
    }
}
