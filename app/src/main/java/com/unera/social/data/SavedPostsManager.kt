package com.unera.social.data

import android.content.Context
import com.unera.social.model.Event
import com.unera.social.model.LinkPreview
import com.unera.social.model.MediaMetaItem
import com.unera.social.model.Post
import com.unera.social.model.Product
import com.unera.social.model.Song
import com.unera.social.model.SongStats
import com.unera.social.model.SponsoredMeta
import com.unera.social.model.User
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local device persistence for Saved Posts & Saved Reels using SharedPreferences.
 * Stores complete Post snapshots locally so saved posts survive feed refreshes,
 * navigation across tabs, and app restarts.
 */
object SavedPostsManager {
    private const val PREFS_NAME = "feathered_saved_posts_prefs"
    private const val KEY_SAVED_POSTS_PREFIX = "saved_posts_json_"
    private const val KEY_SAVED_REEL_IDS_PREFIX = "saved_reel_ids_"

    data class SavedSnapshot(
        val posts: List<Post>,
        val savedIds: Set<Long>,
        val savedTimestamps: Map<Long, Long>
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun postsKey(userId: Long): String = "${KEY_SAVED_POSTS_PREFIX}$userId"
    private fun reelIdsKey(userId: Long): String = "${KEY_SAVED_REEL_IDS_PREFIX}$userId"

    @Synchronized
    fun getSavedSnapshot(context: Context, userId: Long): SavedSnapshot {
        val raw = prefs(context).getString(postsKey(userId), null)
        if (raw.isNullOrBlank()) {
            return SavedSnapshot(emptyList(), emptySet(), emptyMap())
        }
        return parseSnapshotJson(raw)
    }

    fun getSavedPosts(context: Context, userId: Long): List<Post> =
        getSavedSnapshot(context, userId).posts

    fun getSavedPostIds(context: Context, userId: Long): Set<Long> =
        getSavedSnapshot(context, userId).savedIds

    fun getSavedTimestamps(context: Context, userId: Long): Map<Long, Long> =
        getSavedSnapshot(context, userId).savedTimestamps

    @Synchronized
    fun toggleSavePost(context: Context, userId: Long, post: Post): Pair<Boolean, SavedSnapshot> {
        val current = getSavedSnapshot(context, userId)
        val exists = current.savedIds.contains(post.id)
        val records = mutableListOf<Pair<Long, Post>>()

        if (exists) {
            for (existing in current.posts) {
                if (existing.id != post.id) {
                    val ts = current.savedTimestamps[existing.id] ?: System.currentTimeMillis()
                    records.add(ts to existing.copy(isSaved = true))
                }
            }
            val next = persistRecords(context, userId, records)
            return false to next
        } else {
            val now = System.currentTimeMillis()
            records.add(now to post.copy(isSaved = true))
            for (existing in current.posts) {
                if (existing.id != post.id) {
                    val ts = current.savedTimestamps[existing.id] ?: (now - 1L)
                    records.add(ts to existing.copy(isSaved = true))
                }
            }
            val next = persistRecords(context, userId, records)
            return true to next
        }
    }

    @Synchronized
    fun savePost(context: Context, userId: Long, post: Post): SavedSnapshot {
        val current = getSavedSnapshot(context, userId)
        val now = System.currentTimeMillis()
        val preservedTs = current.savedTimestamps[post.id] ?: now
        val records = mutableListOf<Pair<Long, Post>>()
        records.add(preservedTs to post.copy(isSaved = true))
        for (existing in current.posts) {
            if (existing.id != post.id) {
                val ts = current.savedTimestamps[existing.id] ?: (now - 1L)
                records.add(ts to existing.copy(isSaved = true))
            }
        }
        return persistRecords(context, userId, records.sortedByDescending { it.first })
    }

    @Synchronized
    fun removeSavedPost(context: Context, userId: Long, postId: Long): SavedSnapshot {
        val current = getSavedSnapshot(context, userId)
        if (!current.savedIds.contains(postId)) return current
        val records = current.posts
            .filter { it.id != postId }
            .map { existing ->
                val ts = current.savedTimestamps[existing.id] ?: System.currentTimeMillis()
                ts to existing.copy(isSaved = true)
            }
        return persistRecords(context, userId, records)
    }

    @Synchronized
    fun updateSavedSnapshots(context: Context, userId: Long, freshPosts: List<Post>): SavedSnapshot {
        val current = getSavedSnapshot(context, userId)
        if (current.posts.isEmpty() || freshPosts.isEmpty()) return current
        val freshMap = freshPosts.associateBy { it.id }
        var changed = false
        val records = current.posts.map { existing ->
            val ts = current.savedTimestamps[existing.id] ?: System.currentTimeMillis()
            val fresh = freshMap[existing.id]
            if (fresh != null) {
                changed = true
                ts to fresh.copy(isSaved = true)
            } else {
                ts to existing.copy(isSaved = true)
            }
        }
        return if (changed) persistRecords(context, userId, records) else current
    }

    @Synchronized
    fun getSavedReelIds(context: Context, userId: Long): Set<Long> {
        val raw = prefs(context).getString(reelIdsKey(userId), null) ?: return emptySet()
        return try {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val id = arr.optLong(i, -1L)
                    if (id > 0L) add(id)
                }
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    @Synchronized
    fun toggleSaveReelId(context: Context, userId: Long, reelId: Long): Set<Long> {
        val current = getSavedReelIds(context, userId).toMutableSet()
        if (current.contains(reelId)) current.remove(reelId) else current.add(reelId)
        val arr = JSONArray()
        current.forEach { arr.put(it) }
        prefs(context).edit().putString(reelIdsKey(userId), arr.toString()).apply()
        return current
    }

    @Synchronized
    fun removeSavedReelId(context: Context, userId: Long, reelId: Long): Set<Long> {
        val current = getSavedReelIds(context, userId).toMutableSet()
        if (!current.remove(reelId)) return current
        val arr = JSONArray()
        current.forEach { arr.put(it) }
        prefs(context).edit().putString(reelIdsKey(userId), arr.toString()).apply()
        return current
    }

    private fun persistRecords(
        context: Context,
        userId: Long,
        records: List<Pair<Long, Post>>
    ): SavedSnapshot {
        val arr = JSONArray()
        val deduped = linkedMapOf<Long, Pair<Long, Post>>()
        for ((ts, post) in records) {
            if (!deduped.containsKey(post.id)) {
                deduped[post.id] = ts to post.copy(isSaved = true)
            }
        }
        for ((ts, post) in deduped.values) {
            val entry = JSONObject().apply {
                put("savedAt", ts)
                put("post", postToJson(post.copy(isSaved = true)))
            }
            arr.put(entry)
        }
        prefs(context).edit().putString(postsKey(userId), arr.toString()).apply()
        val posts = deduped.values.map { it.second }
        val ids = deduped.keys.toSet()
        val timestamps = deduped.mapValues { it.value.first }
        return SavedSnapshot(posts, ids, timestamps)
    }

    private fun parseSnapshotJson(raw: String): SavedSnapshot {
        return try {
            val arr = JSONArray(raw)
            val posts = mutableListOf<Post>()
            val ids = linkedSetOf<Long>()
            val timestamps = linkedMapOf<Long, Long>()
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                val postJson = entry.optJSONObject("post") ?: entry
                val post = jsonToPost(postJson)?.copy(isSaved = true) ?: continue
                if (ids.add(post.id)) {
                    val savedAt = entry.optLong("savedAt", System.currentTimeMillis() - i)
                    posts.add(post)
                    timestamps[post.id] = savedAt
                }
            }
            SavedSnapshot(posts, ids, timestamps)
        } catch (_: Exception) {
            SavedSnapshot(emptyList(), emptySet(), emptyMap())
        }
    }

    internal fun postToJson(post: Post, depth: Int = 0): JSONObject = JSONObject().apply {
        put("id", post.id)
        put("userId", post.userId)
        put("author", userToJson(post.author))
        put("content", post.content)
        post.mediaUrl?.let { put("mediaUrl", it) }
        put("mediaUrls", JSONArray(post.mediaUrls))
        put("timestamp", post.timestamp)
        put("likesCount", post.likesCount)
        put("commentsCount", post.commentsCount)
        put("sharesCount", post.sharesCount)
        put("isLiked", post.isLiked)
        put("isSaved", post.isSaved)
        post.myReaction?.let { put("myReaction", it) }
        post.feeling?.let { put("feeling", it) }
        post.location?.let { put("location", it) }
        post.backgroundStyle?.let { put("backgroundStyle", it) }
        put("postType", post.postType)
        put("isSponsored", post.isSponsored)
        put("sponsoredHeadline", post.sponsoredHeadline)
        put("sponsoredCtaText", post.sponsoredCtaText)
        put("sponsoredCtaUrl", post.sponsoredCtaUrl)
        post.groupId?.let { put("groupId", it) }
        post.groupName?.let { put("groupName", it) }
        post.groupImageUrl?.let { put("groupImageUrl", it) }
        post.jobTitle?.let { put("jobTitle", it) }
        post.company?.let { put("company", it) }
        post.jobType?.let { put("jobType", it) }
        post.salary?.let { put("salary", it) }
        post.applicationValue?.let { put("applicationValue", it) }
        post.videoUrl?.let { put("videoUrl", it) }
        post.mediaType?.let { put("mediaType", it) }
        put("mediaTypes", JSONArray(post.mediaTypes))
        put("mediaMeta", JSONArray().apply {
            post.mediaMeta.forEach { put(mediaMetaToJson(it)) }
        })
        post.createdAt?.let { put("createdAt", it) }
        put("taggedUsers", JSONArray(post.taggedUsers))
        put("isPushed", post.isPushed)
        post.linkPreview?.let { put("linkPreview", linkPreviewToJson(it)) }
        post.product?.let { put("product", productToJson(it)) }
        post.event?.let { put("event", eventToJson(it)) }
        post.song?.let { put("song", songToJson(it)) }
        post.sponsoredMeta?.let { put("sponsoredMeta", sponsoredMetaToJson(it)) }
        if (depth == 0 && post.sharedPost != null) {
            put("sharedPost", postToJson(post.sharedPost, depth = 1))
        }
    }

    internal fun jsonToPost(obj: JSONObject, depth: Int = 0): Post? {
        val id = obj.optLong("id", 0L)
        if (id == 0L) return null
        val authorObj = obj.optJSONObject("author")
        val author = if (authorObj != null) jsonToUser(authorObj) else User(
            id = obj.optLong("userId", 0L),
            name = "User",
            username = ""
        )
        return Post(
            id = id,
            author = author,
            content = obj.optString("content", ""),
            mediaUrl = obj.optNullableString("mediaUrl"),
            mediaUrls = obj.optStringList("mediaUrls"),
            timestamp = obj.optString("timestamp", "Recently"),
            likesCount = obj.optInt("likesCount", 0),
            commentsCount = obj.optInt("commentsCount", 0),
            sharesCount = obj.optInt("sharesCount", 0),
            isLiked = obj.optBoolean("isLiked", false),
            isSaved = obj.optBoolean("isSaved", true),
            myReaction = obj.optNullableString("myReaction"),
            feeling = obj.optNullableString("feeling"),
            location = obj.optNullableString("location"),
            backgroundStyle = obj.optNullableString("backgroundStyle"),
            postType = obj.optString("postType", "post"),
            isSponsored = obj.optBoolean("isSponsored", false),
            sponsoredHeadline = obj.optString("sponsoredHeadline", ""),
            sponsoredCtaText = obj.optString("sponsoredCtaText", "Learn More"),
            sponsoredCtaUrl = obj.optString("sponsoredCtaUrl", ""),
            groupId = if (obj.has("groupId") && !obj.isNull("groupId")) obj.optLong("groupId") else null,
            groupName = obj.optNullableString("groupName"),
            groupImageUrl = obj.optNullableString("groupImageUrl"),
            jobTitle = obj.optNullableString("jobTitle"),
            company = obj.optNullableString("company"),
            jobType = obj.optNullableString("jobType"),
            salary = obj.optNullableString("salary"),
            applicationValue = obj.optNullableString("applicationValue"),
            product = obj.optJSONObject("product")?.let { jsonToProduct(it) },
            event = obj.optJSONObject("event")?.let { jsonToEvent(it) },
            song = obj.optJSONObject("song")?.let { jsonToSong(it) },
            sharedPost = if (depth == 0) obj.optJSONObject("sharedPost")?.let { jsonToPost(it, depth = 1) } else null,
            linkPreview = obj.optJSONObject("linkPreview")?.let { jsonToLinkPreview(it) },
            videoUrl = obj.optNullableString("videoUrl"),
            mediaType = obj.optNullableString("mediaType"),
            mediaTypes = obj.optStringList("mediaTypes"),
            mediaMeta = obj.optJSONArray("mediaMeta")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(jsonToMediaMeta(it)) }
                    }
                }
            } ?: emptyList(),
            createdAt = obj.optNullableString("createdAt"),
            userId = obj.optLong("userId", author.id),
            taggedUsers = obj.optJSONArray("taggedUsers")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        add(arr.optLong(i))
                    }
                }
            } ?: emptyList(),
            sponsoredMeta = obj.optJSONObject("sponsoredMeta")?.let { jsonToSponsoredMeta(it) },
            isPushed = obj.optBoolean("isPushed", false)
        )
    }

    private fun userToJson(u: User) = JSONObject().apply {
        put("id", u.id)
        put("name", u.name)
        put("username", u.username)
        put("profileImageUrl", u.profileImageUrl)
        put("coverImageUrl", u.coverImageUrl)
        put("bio", u.bio)
        put("location", u.location)
        put("work", u.work)
        put("education", u.education)
        put("website", u.website)
        put("followersCount", u.followersCount)
        put("followingCount", u.followingCount)
        put("isVerified", u.isVerified)
        put("isOnline", u.isOnline)
        u.birthDate?.let { put("birthDate", it) }
        put("isFollowing", u.isFollowing)
        put("role", u.role)
        put("email", u.email)
        put("gender", u.gender)
    }

    private fun jsonToUser(obj: JSONObject) = User(
        id = obj.optLong("id", 0L),
        name = obj.optString("name", "User"),
        username = obj.optString("username", ""),
        profileImageUrl = obj.optString("profileImageUrl", ""),
        coverImageUrl = obj.optString("coverImageUrl", ""),
        bio = obj.optString("bio", ""),
        location = obj.optString("location", ""),
        work = obj.optString("work", ""),
        education = obj.optString("education", ""),
        website = obj.optString("website", ""),
        followersCount = obj.optInt("followersCount", 0),
        followingCount = obj.optInt("followingCount", 0),
        isVerified = obj.optBoolean("isVerified", false),
        isOnline = obj.optBoolean("isOnline", false),
        birthDate = obj.optNullableString("birthDate"),
        isFollowing = obj.optBoolean("isFollowing", false),
        role = obj.optString("role", "user"),
        email = obj.optString("email", ""),
        gender = obj.optString("gender", "Male")
    )

    private fun mediaMetaToJson(m: MediaMetaItem) = JSONObject().apply {
        m.original?.let { put("original", it) }
        m.resolution1080?.let { put("resolution1080", it) }
        m.resolution720?.let { put("resolution720", it) }
        m.thumbnailUrl?.let { put("thumbnailUrl", it) }
        m.thumb?.let { put("thumb", it) }
        m.feed?.let { put("feed", it) }
        m.full?.let { put("full", it) }
        m.type?.let { put("type", it) }
        m.width?.let { put("width", it) }
        m.height?.let { put("height", it) }
        m.duration?.let { put("duration", it) }
    }

    private fun jsonToMediaMeta(obj: JSONObject) = MediaMetaItem(
        original = obj.optNullableString("original"),
        resolution1080 = obj.optNullableString("resolution1080"),
        resolution720 = obj.optNullableString("resolution720"),
        thumbnailUrl = obj.optNullableString("thumbnailUrl"),
        thumb = obj.optNullableString("thumb"),
        feed = obj.optNullableString("feed"),
        full = obj.optNullableString("full"),
        type = obj.optNullableString("type"),
        width = if (obj.has("width") && !obj.isNull("width")) obj.optInt("width") else null,
        height = if (obj.has("height") && !obj.isNull("height")) obj.optInt("height") else null,
        duration = if (obj.has("duration") && !obj.isNull("duration")) obj.optDouble("duration") else null
    )

    private fun linkPreviewToJson(lp: LinkPreview) = JSONObject().apply {
        put("url", lp.url)
        put("title", lp.title)
        put("description", lp.description)
        lp.image?.let { put("image", it) }
        put("domain", lp.domain)
        if (lp.siteName.isNotBlank()) put("siteName", lp.siteName)
        if (lp.isFaviconOnly) put("isFaviconOnly", true)
    }

    private fun jsonToLinkPreview(obj: JSONObject) = LinkPreview(
        url = obj.optString("url", ""),
        title = obj.optString("title", ""),
        description = obj.optString("description", ""),
        image = obj.optNullableString("image"),
        domain = obj.optString("domain", ""),
        siteName = obj.optString("siteName", obj.optString("site_name", "")),
        isFaviconOnly = obj.optBoolean("isFaviconOnly", obj.optBoolean("is_favicon_only", false))
    )

    private fun productToJson(p: Product) = JSONObject().apply {
        put("id", p.id)
        put("title", p.title)
        put("price", p.price)
        p.discountPrice?.let { put("discountPrice", it) }
        put("currency", p.currency)
        put("category", p.category)
        put("location", p.location)
        put("country", p.country)
        put("imageUrl", p.imageUrl)
        put("images", JSONArray(p.images))
        put("description", p.description)
        put("seller", userToJson(p.seller))
        put("phoneNumber", p.phoneNumber)
        put("isSaved", p.isSaved)
        put("isSponsored", p.isSponsored)
        put("isFresh", p.isFresh)
        put("quantity", p.quantity)
        put("createdAt", p.createdAt)
        put("views", p.views)
        put("likesCount", p.likesCount)
        put("commentsCount", p.commentsCount)
        put("sharesCount", p.sharesCount)
        put("isLiked", p.isLiked)
        p.myReaction?.let { put("myReaction", it) }
    }

    private fun jsonToProduct(obj: JSONObject) = Product(
        id = obj.optLong("id", 0L),
        title = obj.optString("title", ""),
        price = obj.optDouble("price", 0.0),
        discountPrice = if (obj.has("discountPrice") && !obj.isNull("discountPrice")) obj.optDouble("discountPrice") else null,
        currency = obj.optString("currency", "TZS"),
        category = obj.optString("category", "General"),
        location = obj.optString("location", ""),
        country = obj.optString("country", "TZ"),
        imageUrl = obj.optString("imageUrl", ""),
        images = obj.optStringList("images"),
        description = obj.optString("description", ""),
        seller = obj.optJSONObject("seller")?.let { jsonToUser(it) } ?: User(0L, "Seller", "seller"),
        phoneNumber = obj.optString("phoneNumber", ""),
        isSaved = obj.optBoolean("isSaved", false),
        isSponsored = obj.optBoolean("isSponsored", false),
        isFresh = obj.optBoolean("isFresh", true),
        quantity = obj.optInt("quantity", 1),
        createdAt = obj.optString("createdAt", ""),
        views = obj.optInt("views", 0),
        likesCount = obj.optInt("likesCount", 0),
        commentsCount = obj.optInt("commentsCount", 0),
        sharesCount = obj.optInt("sharesCount", 0),
        isLiked = obj.optBoolean("isLiked", false),
        myReaction = obj.optNullableString("myReaction")
    )

    private fun eventToJson(e: Event) = JSONObject().apply {
        put("id", e.id)
        put("title", e.title)
        put("date", e.date)
        put("location", e.location)
        put("imageUrl", e.imageUrl)
        put("description", e.description)
        put("interestedCount", e.interestedCount)
        put("goingCount", e.goingCount)
        put("isInterested", e.isInterested)
        put("isGoing", e.isGoing)
        put("organizer", userToJson(e.organizer))
        put("time", e.time)
        put("visibility", e.visibility)
        e.groupId?.let { put("groupId", it) }
        e.groupName?.let { put("groupName", it) }
        put("createdAt", e.createdAt)
        put("userRsvpStatus", e.userRsvpStatus)
        put("likesCount", e.likesCount)
        put("isLiked", e.isLiked)
        e.myReaction?.let { put("myReaction", it) }
        put("commentsCount", e.commentsCount)
        put("sharesCount", e.sharesCount)
    }

    private fun jsonToEvent(obj: JSONObject) = Event(
        id = obj.optLong("id", 0L),
        title = obj.optString("title", ""),
        date = obj.optString("date", ""),
        location = obj.optString("location", ""),
        imageUrl = obj.optString("imageUrl", ""),
        description = obj.optString("description", ""),
        interestedCount = obj.optInt("interestedCount", 0),
        goingCount = obj.optInt("goingCount", 0),
        isInterested = obj.optBoolean("isInterested", false),
        isGoing = obj.optBoolean("isGoing", false),
        organizer = obj.optJSONObject("organizer")?.let { jsonToUser(it) } ?: User(0L, "Organizer", "organizer"),
        time = obj.optString("time", ""),
        visibility = obj.optString("visibility", "worldwide"),
        groupId = if (obj.has("groupId") && !obj.isNull("groupId")) obj.optLong("groupId") else null,
        groupName = obj.optNullableString("groupName"),
        createdAt = obj.optString("createdAt", "Just now"),
        userRsvpStatus = obj.optString("userRsvpStatus", ""),
        likesCount = obj.optInt("likesCount", 0),
        isLiked = obj.optBoolean("isLiked", false),
        myReaction = obj.optNullableString("myReaction"),
        commentsCount = obj.optInt("commentsCount", 0),
        sharesCount = obj.optInt("sharesCount", 0)
    )

    private fun songToJson(s: Song) = JSONObject().apply {
        put("id", s.id)
        put("title", s.title)
        put("artist", s.artist)
        put("cover", s.cover)
        put("audioUrl", s.audioUrl)
        put("duration", s.duration)
        put("durationSeconds", s.durationSeconds)
        put("uploaderId", s.uploaderId)
        put("uploadDate", s.uploadDate)
        put("genre", s.genre)
        put("album", s.album)
        put("isVerified", s.isVerified)
        put("stats", JSONObject().apply {
            put("plays", s.stats.plays)
            put("likes", s.stats.likes)
            put("shares", s.stats.shares)
            put("downloads", s.stats.downloads)
            put("reelsUse", s.stats.reelsUse)
        })
    }

    private fun jsonToSong(obj: JSONObject): Song {
        val statsObj = obj.optJSONObject("stats")
        return Song(
            id = obj.optString("id", ""),
            title = obj.optString("title", ""),
            artist = obj.optString("artist", ""),
            cover = obj.optString("cover", ""),
            audioUrl = obj.optString("audioUrl", ""),
            duration = obj.optString("duration", "3:24"),
            durationSeconds = obj.optInt("durationSeconds", 204),
            uploaderId = obj.optLong("uploaderId", 1L),
            uploadDate = obj.optString("uploadDate", ""),
            genre = obj.optString("genre", "Afrobeats"),
            album = obj.optString("album", "Single"),
            isVerified = obj.optBoolean("isVerified", false),
            stats = SongStats(
                plays = statsObj?.optLong("plays", 0L) ?: 0L,
                likes = statsObj?.optLong("likes", 0L) ?: 0L,
                shares = statsObj?.optLong("shares", 0L) ?: 0L,
                downloads = statsObj?.optLong("downloads", 0L) ?: 0L,
                reelsUse = statsObj?.optLong("reelsUse", 0L) ?: 0L
            )
        )
    }

    private fun sponsoredMetaToJson(sm: SponsoredMeta) = JSONObject().apply {
        put("adId", sm.adId)
        put("advertiserId", sm.advertiserId)
        put("campaignName", sm.campaignName)
        put("headline", sm.headline)
        put("ctaText", sm.ctaText)
        put("ctaUrl", sm.ctaUrl)
        put("contactType", sm.contactType)
        put("phoneNumber", sm.phoneNumber)
        put("emailAddress", sm.emailAddress)
    }

    private fun jsonToSponsoredMeta(obj: JSONObject) = SponsoredMeta(
        adId = obj.optLong("adId", 0L),
        advertiserId = obj.optLong("advertiserId", 0L),
        campaignName = obj.optString("campaignName", "Sponsored Product"),
        headline = obj.optString("headline", ""),
        ctaText = obj.optString("ctaText", "Shop Now"),
        ctaUrl = obj.optString("ctaUrl", ""),
        contactType = obj.optString("contactType", "link"),
        phoneNumber = obj.optString("phoneNumber", ""),
        emailAddress = obj.optString("emailAddress", "")
    )

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return if (v.isBlank() || v == "null") null else v
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotBlank() && s != "null") add(s)
            }
        }
    }
}
