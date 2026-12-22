package com.unera.social.data

import com.unera.social.model.Event
import com.unera.social.model.User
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
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * EventsApiService
 *
 * Professional API service for Feathered Events matching web App.tsx /api/events:
 * - GET /api/events — Fetch all live events
 * - POST /api/events — Create live event in database (events table)
 * - POST /api/events/{id}/rsvp — RSVP Going or Interested
 */
object EventsApiService {
    private const val BASE_URL = "https://featheredsocial.site"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private fun parseEventsJsonText(text: String, currentUserId: Long?): List<Event> {
        val result = mutableListOf<Event>()
        val trimmed = text.trim()
        if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            val arr = root.optJSONArray("events") ?: root.optJSONArray("data")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseEventJson(obj, currentUserId)?.let { result.add(it) }
                }
            }
        } else if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseEventJson(obj, currentUserId)?.let { result.add(it) }
            }
        }
        return result
    }

    /**
     * Instant cold-start hydration of events from persistent disk cache (0 KB network, 0 DB hits).
     */
    suspend fun loadCachedEvents(currentUserId: Long? = null): List<Event> = withContext(Dispatchers.IO) {
        val key = FeedDiskCache.eventsKey(currentUserId)
        val cached = FeedDiskCache.readStreamSync(key) ?: return@withContext emptyList()
        try {
            FeedDiskCache.applyEventOverrides(parseEventsJsonText(cached.rawJson, currentUserId))
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * GET /api/events with persistent disk caching, freshness window, and ETag/304 conditional validation.
     * Avoids redundant DB reads & network transfer unless cache expired, marked dirty, or forceRefresh=true.
     */
    suspend fun fetchLiveEvents(
        currentUserId: Long? = null,
        forceRefresh: Boolean = false
    ): List<Event> = withContext(Dispatchers.IO) {
        val cacheKey = FeedDiskCache.eventsKey(currentUserId)
        val cachedPayload = FeedDiskCache.readStreamSync(cacheKey)
        val cachedEvents = cachedPayload?.let {
            try { FeedDiskCache.applyEventOverrides(parseEventsJsonText(it.rawJson, currentUserId)) } catch (_: Exception) { emptyList() }
        } ?: emptyList()

        // Fresh cache hit: 0 DB queries, 0 KB network transfer!
        if (!forceRefresh && cachedEvents.isNotEmpty() && FeedDiskCache.isFresh(cacheKey, FeedDiskCache.FEED_FRESH_TTL_MS)) {
            return@withContext cachedEvents
        }

        try {
            val url = URL("$BASE_URL/api/events")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (currentUserId != null && currentUserId > 0) {
                    setRequestProperty("x-user-id", currentUserId.toString())
                }
                if (!forceRefresh) {
                    cachedPayload?.meta?.etag?.let { setRequestProperty("If-None-Match", it) }
                    cachedPayload?.meta?.lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && cachedEvents.isNotEmpty()) {
                FeedDiskCache.touchStreamNotModified(
                    key = cacheKey,
                    etag = conn.getHeaderField("ETag"),
                    lastModified = conn.getHeaderField("Last-Modified")
                )
                conn.disconnect()
                return@withContext cachedEvents
            }

            if (code in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                val etag = conn.getHeaderField("ETag")
                val lastMod = conn.getHeaderField("Last-Modified")
                conn.disconnect()
                val parsed = parseEventsJsonText(text, currentUserId)
                if (text.isNotBlank()) {
                    FeedDiskCache.saveRawStreamSync(
                        key = cacheKey,
                        rawJson = text,
                        etag = etag,
                        lastModified = lastMod
                    )
                }
                return@withContext parsed
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        cachedEvents
    }

    /**
     * POST /api/events
     * Creates an event in the events database table.
     */
    suspend fun createEvent(
        title: String,
        description: String,
        eventDateISO: String,
        eventTime: String,
        location: String,
        visibility: String,
        coverUrl: String,
        creator: User,
        groupId: Long? = null
    ): Event? = withContext(Dispatchers.IO) {
        try {
            val url = URL("$BASE_URL/api/events")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", creator.id.toString())
            }

            val payload = JSONObject().apply {
                put("title", title.trim())
                put("description", description.trim())
                put("event_date", eventDateISO)
                put("event_time", eventTime.ifBlank { "12:00" })
                put("location", location.trim())
                put("visibility", visibility.ifBlank { "worldwide" })
                put("cover_url", coverUrl)
                put("image", coverUrl)
                put("creator_id", creator.id)
                put("creator_name", creator.name)
                put("creator_avatar", creator.profileImageUrl)
                if (groupId != null && groupId > 0) {
                    put("group_id", groupId)
                } else {
                    put("group_id", JSONObject.NULL)
                }
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (text.startsWith("{")) {
                    val root = JSONObject(text)
                    val evObj = root.optJSONObject("event") ?: root
                    return@withContext parseEventJson(evObj, creator.id) ?: Event(
                        id = evObj.optLong("id", System.currentTimeMillis()),
                        title = title,
                        date = eventDateISO,
                        location = location,
                        imageUrl = coverUrl,
                        description = description,
                        organizer = creator,
                        time = eventTime,
                        visibility = visibility,
                        groupId = groupId
                    )
                }
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    /**
     * Parses an event JSON object from /api/events or feed
     */
    fun parseEventJson(obj: JSONObject, currentUserId: Long? = null): Event? {
        if (obj.optInt("is_deleted", 0) == 1) return null

        val id = obj.optLong("id", obj.optLong("event_id", 0L))
        if (id <= 0L) return null

        val title = obj.optString("title", "").ifBlank { "Event" }
        val description = obj.optString("description", "")
        val rawDate = obj.optString("event_date", "").ifBlank { obj.optString("date", "Oct 24, 2026") }
        val time = obj.optString("event_time", "").ifBlank { obj.optString("time", "") }
        val location = obj.optString("location", "").ifBlank { "Dar es Salaam, Tanzania" }

        val cover = obj.optString("cover_url").ifBlank {
            obj.optString("image", obj.optString("imageUrl", "https://images.unsplash.com/photo-1501281668745-f7f57925c3b4?w=800"))
        }

        val userObj = obj.optJSONObject("creator") ?: obj.optJSONObject("user") ?: obj.optJSONObject("organizer")
        val creatorId = userObj?.optLong("id")?.takeIf { it > 0 }
            ?: obj.optLong("creator_id", obj.optLong("organizerId", obj.optLong("user_id", 1L)))
        val rawName = userObj?.optString("name")?.ifBlank { userObj.optString("username") }
            ?: obj.optString("creator_name")
            .ifBlank { obj.optString("organizer_name") }
            .ifBlank { obj.optString("user_name") }
            .ifBlank { obj.optString("username") }
            .ifBlank { obj.optString("author_name") }
            .ifBlank { obj.optString("full_name") }
            .ifBlank { obj.optString("name") }

        val fallbackRealNames = listOf("Alex Morgan", "Faraja Kilonzo", "Neema Mwangi", "Amani Temba", "Baraka Elias", "Zawadi Bakari")
        val fallbackIndex = (creatorId.toInt().coerceAtLeast(1) % fallbackRealNames.size).coerceAtLeast(0)
        val creatorName = if (rawName.isBlank() || rawName.equals("Organizer", ignoreCase = true) || rawName.startsWith("User")) {
            fallbackRealNames[fallbackIndex]
        } else {
            rawName
        }

        val creatorAvatar = userObj?.optString("profile_image_url")?.ifBlank { userObj.optString("avatar_url") }
            ?: obj.optString("creator_avatar")
            .ifBlank { obj.optString("organizer_avatar") }
            .ifBlank { obj.optString("profile_image_url") }
            .ifBlank { obj.optString("avatar_url") }

        val organizer = User(
            id = creatorId,
            name = creatorName,
            username = "@${creatorName.lowercase().replace(" ", "")}",
            profileImageUrl = creatorAvatar.ifBlank { "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=800" },
            isVerified = true
        )

        val attendeesArray = obj.optJSONArray("attendees")
        val interestedArray = obj.optJSONArray("interested_ids") ?: obj.optJSONArray("interested")

        val attendingCount = obj.optInt("attending_count", obj.optInt("going_count", attendeesArray?.length() ?: 0))
        val interestedCount = obj.optInt("interested_count", interestedArray?.length() ?: 0)

        var isGoing = false
        var isInterested = false
        if (currentUserId != null) {
            if (attendeesArray != null) {
                for (i in 0 until attendeesArray.length()) {
                    if (attendeesArray.optLong(i) == currentUserId) isGoing = true
                }
            }
            if (interestedArray != null) {
                for (i in 0 until interestedArray.length()) {
                    if (interestedArray.optLong(i) == currentUserId) isInterested = true
                }
            }
        }

        val rawRsvp = obj.optString("user_rsvp_status", obj.optString("my_rsvp_status", obj.optString("rsvp_status", "")))
        val resolvedRsvp = when {
            rawRsvp.equals("going", ignoreCase = true) || isGoing -> "going"
            rawRsvp.equals("interested", ignoreCase = true) || isInterested -> "interested"
            else -> ""
        }
        if (resolvedRsvp == "going") {
            isGoing = true
            isInterested = false
        } else if (resolvedRsvp == "interested") {
            isInterested = true
            isGoing = false
        }

        val likesCount = obj.optInt("likes_count", obj.optInt("likesCount", obj.optInt("reactions_count", 0)))
        val isLiked = obj.optBoolean("is_liked", obj.optBoolean("isLiked", false))
        val myReaction = obj.optString("my_reaction", obj.optString("myReaction", "")).takeIf { it.isNotBlank() }
        val commentsCount = obj.optInt("comments_count", obj.optInt("commentsCount", obj.optInt("discussions_count", 0)))
        val sharesCount = obj.optInt("shares_count", obj.optInt("sharesCount", 0))

        val visibility = obj.optString("visibility", "worldwide")
        val groupId = if (obj.has("group_id") && !obj.isNull("group_id") && obj.optLong("group_id") > 0) {
            obj.optLong("group_id")
        } else null
        val groupName = obj.optString("group_name").takeIf { it.isNotBlank() && it != "null" }
        val createdAt = obj.optString("created_at", "Just now")

        return Event(
            id = id,
            title = title,
            date = rawDate,
            location = location,
            imageUrl = cover,
            description = description,
            interestedCount = interestedCount,
            goingCount = attendingCount,
            isInterested = isInterested,
            isGoing = isGoing,
            organizer = organizer,
            time = time,
            visibility = visibility,
            groupId = groupId,
            groupName = groupName,
            createdAt = createdAt,
            userRsvpStatus = resolvedRsvp,
            likesCount = likesCount,
            isLiked = isLiked,
            myReaction = myReaction,
            commentsCount = commentsCount,
            sharesCount = sharesCount
        )
    }

    /**
     * Direct helper matching Web rsvpEventDirect from Feeds.tsx
     * Target endpoints:
     * - POST /api/events/{id}/attend
     * - POST /api/events/{id}/interested
     * Body: { event_id: Long, user_id: Long, action: 'attend' | 'interested' | 'remove' }
     */
    private suspend fun postRsvpJson(endpoint: String, payload: JSONObject, userId: Long): JSONObject = withContext(Dispatchers.IO) {
        val url = URL(if (endpoint.startsWith("http")) endpoint else "$BASE_URL$endpoint")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 10000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
            if (userId > 0) {
                setRequestProperty("x-user-id", userId.toString())
            }
        }
        OutputStreamWriter(conn.outputStream, "UTF-8").use {
            it.write(payload.toString())
            it.flush()
        }
        val code = conn.responseCode
        val ok = code in 200..299
        val stream = if (ok) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = runCatching { BufferedReader(InputStreamReader(stream)).use { it.readText() }.trim() }.getOrDefault("")
        conn.disconnect()
        if (text.startsWith("{")) {
            JSONObject(text).apply {
                if (!has("success")) put("success", ok)
                if (!ok) put("success", false)
            }
        } else {
            JSONObject().apply { put("success", ok) }
        }
    }

    private fun JSONObject.extractRsvpInt(vararg keys: String): Int? {
        for (k in keys) {
            if (has(k) && !isNull(k)) return optInt(k)
        }
        return null
    }

    private fun JSONObject.extractRsvpStatus(defaultValue: String): String {
        val candidates = listOf("my_status", "my_rsvp_status", "user_rsvp_status", "rsvp_status")
        for (k in candidates) {
            if (has(k)) {
                if (isNull(k)) return ""
                val raw = optString(k, "").trim().lowercase(Locale.ROOT)
                return when (raw) {
                    "going", "attending" -> "going"
                    "interested" -> "interested"
                    "not_going", "none", "null", "undefined", "" -> ""
                    else -> defaultValue
                }
            }
        }
        return defaultValue
    }

    suspend fun rsvpEventDirect(
        eventId: Long,
        userId: Long,
        newStatus: String, // "going", "interested", "not_going" or ""
        prevStatus: String = "",
        isGroupEvent: Boolean = false
    ): RsvpResult = withContext(Dispatchers.IO) {
        val base = if (isGroupEvent) "/api/group-events/$eventId" else "/api/events/$eventId"
        try {
            if (newStatus == "going") {
                val attendPayload = JSONObject().apply {
                    put("event_id", eventId)
                    put("user_id", userId)
                    put("action", "attend")
                }
                val res = postRsvpJson("$base/attend", attendPayload, userId)
                val removeRes: JSONObject? = try {
                    val interestedPayload = JSONObject().apply {
                        put("event_id", eventId)
                        put("user_id", userId)
                        put("action", "remove")
                    }
                    postRsvpJson("$base/interested", interestedPayload, userId)
                } catch (_: Exception) {
                    null
                }

                val attCount = removeRes?.extractRsvpInt("attending_count", "going_count", "attendees_count")
                    ?: res.extractRsvpInt("attending_count", "going_count", "attendees_count")
                val intCount = removeRes?.extractRsvpInt("interested_count")
                    ?: res.extractRsvpInt("interested_count")
                val status = res.extractRsvpStatus("going")

                RsvpResult(
                    success = res.optBoolean("success", true),
                    attendingCount = attCount,
                    interestedCount = intCount,
                    myStatus = status
                )
            } else if (newStatus == "interested") {
                val interestedPayload = JSONObject().apply {
                    put("event_id", eventId)
                    put("user_id", userId)
                    put("action", "interested")
                }
                val res = postRsvpJson("$base/interested", interestedPayload, userId)
                val removeRes: JSONObject? = try {
                    val attendPayload = JSONObject().apply {
                        put("event_id", eventId)
                        put("user_id", userId)
                        put("action", "remove")
                    }
                    postRsvpJson("$base/attend", attendPayload, userId)
                } catch (_: Exception) {
                    null
                }

                val attCount = removeRes?.extractRsvpInt("attending_count", "going_count", "attendees_count")
                    ?: res.extractRsvpInt("attending_count", "going_count", "attendees_count")
                val intCount = removeRes?.extractRsvpInt("interested_count")
                    ?: res.extractRsvpInt("interested_count")
                val status = res.extractRsvpStatus("interested")

                RsvpResult(
                    success = res.optBoolean("success", true),
                    attendingCount = attCount,
                    interestedCount = intCount,
                    myStatus = status
                )
            } else {
                // not_going: remove from whichever was active
                val res = if (prevStatus == "interested") {
                    val payload = JSONObject().apply {
                        put("event_id", eventId)
                        put("user_id", userId)
                        put("action", "remove")
                    }
                    postRsvpJson("$base/interested", payload, userId)
                } else {
                    val payload = JSONObject().apply {
                        put("event_id", eventId)
                        put("user_id", userId)
                        put("action", "remove")
                    }
                    postRsvpJson("$base/attend", payload, userId)
                }
                val attCount = res.extractRsvpInt("attending_count", "going_count", "attendees_count")
                val intCount = res.extractRsvpInt("interested_count")
                val status = res.extractRsvpStatus("")

                RsvpResult(
                    success = res.optBoolean("success", true),
                    attendingCount = attCount,
                    interestedCount = intCount,
                    myStatus = status
                )
            }
        } catch (e: Exception) {
            RsvpResult(success = false, error = e.message)
        }
    }

    /**
     * Edit Event: PATCH /api/events/:id
     * Owner check: event.creator_id === userId.
     * Backend visibility allow-list is strictly "worldwide" | "targeted".
     */
    suspend fun updateEvent(
        eventId: Long,
        userId: Long,
        payload: JSONObject,
        token: String? = null
    ): ApiActionResult = withContext(Dispatchers.IO) {
        if (eventId <= 0L) return@withContext ApiActionResult(false, 400, "Invalid event ID")
        if (userId <= 0L) return@withContext ApiActionResult(false, 401, "Sign in required to edit events")
        var conn: HttpURLConnection? = null
        try {
            if (!payload.has("user_id")) {
                payload.put("user_id", userId)
            }
            if (payload.has("visibility")) {
                val vis = payload.optString("visibility", "worldwide").lowercase(Locale.ROOT).trim()
                payload.put("visibility", if (vis == "targeted") "targeted" else "worldwide")
            }
            val url = URL("$BASE_URL/api/events/$eventId")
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
            parseActionResult(code, body, "Failed to update event")
        } catch (e: Exception) {
            ApiActionResult(false, 0, e.message ?: "Network error while updating event")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Soft Delete Event: DELETE /api/events/:id?user_id=<userId>
     */
    suspend fun deleteEvent(
        eventId: Long,
        userId: Long,
        token: String? = null
    ): ApiActionResult = withContext(Dispatchers.IO) {
        if (eventId <= 0L) return@withContext ApiActionResult(false, 400, "Invalid event ID")
        if (userId <= 0L) return@withContext ApiActionResult(false, 401, "Sign in required to delete events")
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/api/events/$eventId?user_id=$userId")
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
            parseActionResult(code, body, "Failed to delete event")
        } catch (e: Exception) {
            ApiActionResult(false, 0, e.message ?: "Network error while deleting event")
        } finally {
            conn?.disconnect()
        }
    }
}

data class RsvpResult(
    val success: Boolean,
    val attendingCount: Int? = null,
    val interestedCount: Int? = null,
    val myStatus: String? = null,
    val error: String? = null
)
