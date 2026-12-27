package com.unera.social.data

import android.content.Context
import android.util.Log
import com.unera.social.model.Post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * FeedDiskCache - Persistent, database-saving & data-saving cache for all 3 feed APIs:
 *   1. Logged-in mixed feed  : `/api/feeds`         -> key "feeds_u<userId>"
 *   2. Guest mixed feed      : `/api/posts`         -> key "posts_guest"
 *   3. User profile timeline : `/api/posts/by-user` -> key "user_posts_<userId>"
 *
 * Architecture (Facebook-style Normalized Stream + Entity Cache):
 * - Stores raw server JSON + ETag / Last-Modified + timestamp in persistent `filesDir/feathered_data_cache/`
 *   so cold starts and tab switches render immediately with 0 DB queries and 0 KB network usage.
 * - Preserves exact server content mixing order from `feeds.ts` / `posts.ts` whenever fresh data arrives.
 * - Tracks local deletions (`deletedPostIds`) and content edits (`editedPostOverrides`) on disk so
 *   edited/deleted posts update instantaneously across all cached streams and never resurface stale.
 * - Supports TTL freshness + dirty invalidation so unchanged feeds are never re-fetched unnecessarily,
 *   while changes (create, edit, delete, follow, pull-to-refresh) trigger clean revalidation.
 */
object FeedDiskCache {
    private const val TAG = "FeedDiskCache"
    private const val CACHE_DIR_NAME = "feathered_data_cache"
    private const val META_SUFFIX = ".meta.json"
    private const val BODY_SUFFIX = ".body.json"
    private const val OVERRIDES_FILE = "local_post_overrides.json"

    // Soft freshness windows: avoid redundant DB hits on tab switching / rapid re-entry
    const val FEED_FRESH_TTL_MS = 4L * 60L * 1000L       // 4 minutes for mixed home feed
    const val USER_POSTS_FRESH_TTL_MS = 5L * 60L * 1000L // 5 minutes for user profile posts

    @Volatile
    private var cacheDir: File? = null

    data class CachedStreamMeta(
        val key: String,
        val savedAtMs: Long,
        val etag: String? = null,
        val lastModified: String? = null,
        val dirty: Boolean = false
    ) {
        fun isFresh(ttlMs: Long): Boolean {
            if (dirty) return false
            return (System.currentTimeMillis() - savedAtMs) < ttlMs
        }
    }

    data class CachedStreamPayload(
        val meta: CachedStreamMeta,
        val rawJson: String
    )

    data class LocalPostEdit(
        val content: String? = null,
        val mediaUrls: List<String>? = null,
        val likesCount: Int? = null,
        val isLiked: Boolean? = null,
        val userReaction: String? = null,
        val hasReactionOverride: Boolean = false,
        val commentsCount: Int? = null,
        val sharesCount: Int? = null,
        val linkPreview: com.unera.social.model.LinkPreview? = null,
        val hasLinkPreviewOverride: Boolean = false,
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    data class LocalEventRsvp(
        val userRsvpStatus: String,
        val goingCount: Int,
        val interestedCount: Int,
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    data class LocalPostMetadata(
        val feeling: String? = null,
        val location: String? = null,
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    // Fast in-memory mirrors for zero-disk-I/O reads during scrolling and reconciliation
    private val parsedMemoryCache = ConcurrentHashMap<String, List<Post>>()
    private val metaMemoryCache = ConcurrentHashMap<String, CachedStreamMeta>()
    private val deletedPostIds = ConcurrentHashMap.newKeySet<Long>()
    private val localEdits = ConcurrentHashMap<Long, LocalPostEdit>()
    private val localPostMetadata = ConcurrentHashMap<Long, LocalPostMetadata>()
    private val localEventRsvps = ConcurrentHashMap<Long, LocalEventRsvp>()

    fun feedKey(userId: Long): String = "feeds_u$userId"
    fun guestPostsKey(): String = "posts_guest"
    fun userPostsKey(userId: Long, viewerId: Long? = null): String {
        val v = viewerId?.takeIf { it > 0L } ?: 0L
        return "user_posts_${userId}_v$v"
    }
    fun eventsKey(userId: Long?): String = if (userId != null && userId > 0L) "events_u$userId" else "events_guest"
    fun storiesKey(viewerId: Long): String = if (viewerId > 0L) "stories_u$viewerId" else "stories_guest"
    fun productsKey(): String = "products_live"

    fun init(context: Context) {
        if (cacheDir != null) return
        synchronized(this) {
            if (cacheDir == null) {
                val dir = File(context.applicationContext.filesDir, CACHE_DIR_NAME).apply {
                    if (!exists()) mkdirs()
                }
                cacheDir = dir
                loadOverridesFromDiskLocked(dir)
            }
        }
    }

    private fun ensureDir(): File? = cacheDir

    private fun safeFileName(key: String): String =
        key.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    fun getMeta(key: String): CachedStreamMeta? {
        metaMemoryCache[key]?.let { return it }
        val dir = ensureDir() ?: return null
        val metaFile = File(dir, "${safeFileName(key)}$META_SUFFIX")
        if (!metaFile.exists()) return null
        return try {
            val obj = JSONObject(metaFile.readText())
            CachedStreamMeta(
                key = key,
                savedAtMs = obj.optLong("savedAtMs", 0L),
                etag = obj.optString("etag").takeIf { it.isNotBlank() },
                lastModified = obj.optString("lastModified").takeIf { it.isNotBlank() },
                dirty = obj.optBoolean("dirty", false)
            ).also { metaMemoryCache[key] = it }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read meta for $key: ${e.message}")
            null
        }
    }

    fun isFresh(key: String, ttlMs: Long = FEED_FRESH_TTL_MS): Boolean {
        val meta = getMeta(key) ?: return false
        return meta.isFresh(ttlMs)
    }

    fun getMemoryPosts(key: String): List<Post>? {
        val list = parsedMemoryCache[key] ?: return null
        return applyLocalOverrides(list)
    }

    fun putMemoryPosts(key: String, posts: List<Post>) {
        parsedMemoryCache[key] = applyLocalOverrides(posts)
    }

    /**
     * Reads cached raw JSON from disk (non-blocking IO recommended).
     */
    fun readStreamSync(key: String): CachedStreamPayload? {
        val dir = ensureDir() ?: return null
        val bodyFile = File(dir, "${safeFileName(key)}$BODY_SUFFIX")
        if (!bodyFile.exists()) return null
        val meta = getMeta(key) ?: CachedStreamMeta(key = key, savedAtMs = bodyFile.lastModified())
        return try {
            val raw = bodyFile.readText()
            if (raw.isBlank()) null else CachedStreamPayload(meta = meta, rawJson = raw)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read body for $key: ${e.message}")
            null
        }
    }

    suspend fun readStream(key: String): CachedStreamPayload? = withContext(Dispatchers.IO) {
        readStreamSync(key)
    }

    /**
     * Saves a fresh server response (raw JSON + HTTP validators) and parsed posts to disk & RAM.
     * Preserves the exact mixed ordering returned by `/api/feeds` or `/api/posts`.
     */
    fun saveStreamSync(
        key: String,
        rawJson: String,
        parsedPosts: List<Post>,
        etag: String? = null,
        lastModified: String? = null
    ) {
        val cleaned = applyLocalOverrides(parsedPosts)
        parsedMemoryCache[key] = cleaned
        val meta = CachedStreamMeta(
            key = key,
            savedAtMs = System.currentTimeMillis(),
            etag = etag?.takeIf { it.isNotBlank() },
            lastModified = lastModified?.takeIf { it.isNotBlank() },
            dirty = false
        )
        metaMemoryCache[key] = meta

        val dir = ensureDir() ?: return
        try {
            val base = safeFileName(key)
            val bodyTmp = File(dir, "$base$BODY_SUFFIX.tmp")
            val bodyFinal = File(dir, "$base$BODY_SUFFIX")
            bodyTmp.writeText(rawJson)
            bodyTmp.renameTo(bodyFinal)

            val metaObj = JSONObject().apply {
                put("savedAtMs", meta.savedAtMs)
                if (!meta.etag.isNullOrBlank()) put("etag", meta.etag)
                if (!meta.lastModified.isNullOrBlank()) put("lastModified", meta.lastModified)
                put("dirty", false)
            }
            val metaTmp = File(dir, "$base$META_SUFFIX.tmp")
            val metaFinal = File(dir, "$base$META_SUFFIX")
            metaTmp.writeText(metaObj.toString())
            metaTmp.renameTo(metaFinal)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist stream $key: ${e.message}")
        }
    }

    /**
     * Saves any raw JSON stream (e.g. `/api/events`) + HTTP ETag/Last-Modified validators to persistent disk.
     */
    fun saveRawStreamSync(
        key: String,
        rawJson: String,
        etag: String? = null,
        lastModified: String? = null
    ) {
        val meta = CachedStreamMeta(
            key = key,
            savedAtMs = System.currentTimeMillis(),
            etag = etag?.takeIf { it.isNotBlank() },
            lastModified = lastModified?.takeIf { it.isNotBlank() },
            dirty = false
        )
        metaMemoryCache[key] = meta

        val dir = ensureDir() ?: return
        try {
            val base = safeFileName(key)
            val bodyTmp = File(dir, "$base$BODY_SUFFIX.tmp")
            val bodyFinal = File(dir, "$base$BODY_SUFFIX")
            bodyTmp.writeText(rawJson)
            bodyTmp.renameTo(bodyFinal)

            val metaObj = JSONObject().apply {
                put("savedAtMs", meta.savedAtMs)
                if (!meta.etag.isNullOrBlank()) put("etag", meta.etag)
                if (!meta.lastModified.isNullOrBlank()) put("lastModified", meta.lastModified)
                put("dirty", false)
            }
            val metaTmp = File(dir, "$base$META_SUFFIX.tmp")
            val metaFinal = File(dir, "$base$META_SUFFIX")
            metaTmp.writeText(metaObj.toString())
            metaTmp.renameTo(metaFinal)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist raw stream $key: ${e.message}")
        }
    }

    /**
     * Refreshes timestamp when server returns 304 Not Modified (0 bytes transferred!).
     */
    fun touchStreamNotModified(key: String, etag: String? = null, lastModified: String? = null) {
        val existing = getMeta(key)
        val updated = CachedStreamMeta(
            key = key,
            savedAtMs = System.currentTimeMillis(),
            etag = etag?.takeIf { it.isNotBlank() } ?: existing?.etag,
            lastModified = lastModified?.takeIf { it.isNotBlank() } ?: existing?.lastModified,
            dirty = false
        )
        metaMemoryCache[key] = updated
        val dir = ensureDir() ?: return
        try {
            val metaFile = File(dir, "${safeFileName(key)}$META_SUFFIX")
            val metaObj = JSONObject().apply {
                put("savedAtMs", updated.savedAtMs)
                if (!updated.etag.isNullOrBlank()) put("etag", updated.etag)
                if (!updated.lastModified.isNullOrBlank()) put("lastModified", updated.lastModified)
                put("dirty", false)
            }
            metaFile.writeText(metaObj.toString())
        } catch (_: Exception) {
        }
    }

    /**
     * Marks a stream dirty so the next visit checks the database for changes
     * (e.g. after creating a new post or following/unfollowing someone).
     */
    fun markDirty(key: String) {
        val existing = getMeta(key) ?: return
        val updated = existing.copy(dirty = true)
        metaMemoryCache[key] = updated
        val dir = ensureDir() ?: return
        try {
            val metaFile = File(dir, "${safeFileName(key)}$META_SUFFIX")
            val metaObj = JSONObject().apply {
                put("savedAtMs", updated.savedAtMs)
                if (!updated.etag.isNullOrBlank()) put("etag", updated.etag)
                if (!updated.lastModified.isNullOrBlank()) put("lastModified", updated.lastModified)
                put("dirty", true)
            }
            metaFile.writeText(metaObj.toString())
        } catch (_: Exception) {
        }
    }

    fun markAllFeedsDirty() {
        metaMemoryCache.keys.toList().forEach { key ->
            if (key.startsWith("feeds_") || key == guestPostsKey()) {
                markDirty(key)
            }
        }
        val dir = ensureDir() ?: return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(META_SUFFIX)) {
                val key = file.name.removeSuffix(META_SUFFIX)
                if (key.startsWith("feeds_") || key == guestPostsKey()) {
                    markDirty(key)
                }
            }
        }
    }

    fun markAllEventsDirty() {
        metaMemoryCache.keys.toList().forEach { key ->
            if (key.startsWith("events_")) {
                markDirty(key)
            }
        }
        val dir = ensureDir() ?: return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(META_SUFFIX)) {
                val key = file.name.removeSuffix(META_SUFFIX)
                if (key.startsWith("events_")) {
                    markDirty(key)
                }
            }
        }
    }

    fun markAllStoriesDirty() {
        metaMemoryCache.keys.toList().forEach { key ->
            if (key.startsWith("stories_")) {
                markDirty(key)
            }
        }
        val dir = ensureDir() ?: return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(META_SUFFIX)) {
                val key = file.name.removeSuffix(META_SUFFIX)
                if (key.startsWith("stories_")) {
                    markDirty(key)
                }
            }
        }
    }

    fun markAllProductsDirty() {
        markDirty(productsKey())
    }

    fun markAllUserPostsDirty(profileUserId: Long? = null) {
        val prefix = if (profileUserId != null && profileUserId > 0L) "user_posts_${profileUserId}_" else "user_posts_"
        metaMemoryCache.keys.toList().forEach { key ->
            if (key.startsWith(prefix)) {
                markDirty(key)
            }
        }
        val dir = ensureDir() ?: return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(META_SUFFIX)) {
                val key = file.name.removeSuffix(META_SUFFIX)
                if (key.startsWith(prefix)) {
                    markDirty(key)
                }
            }
        }
    }

    /**
     * Records a deleted post ID permanently so it immediately disappears from all
     * cached streams (RAM + disk) and never flickers back on cold start.
     */
    fun recordPostDeleted(postId: Long) {
        if (postId <= 0L) return
        deletedPostIds.add(postId)
        localEdits.remove(postId)
        localPostMetadata.remove(postId)
        parsedMemoryCache.keys.toList().forEach { key ->
            parsedMemoryCache[key]?.let { list ->
                parsedMemoryCache[key] = list.filterNot { it.id == postId }
            }
        }
        markAllFeedsDirty()
        persistOverridesAsync()
    }

    /**
     * Records a verified post edit/update so cached streams reflect the new text/media/counts immediately.
     */
    fun recordPostUpdated(updated: Post) {
        if (updated.id <= 0L) return
        deletedPostIds.remove(updated.id)
        localEdits[updated.id] = LocalPostEdit(
            content = updated.content,
            mediaUrls = updated.mediaUrls.takeIf { it.isNotEmpty() },
            likesCount = updated.likesCount,
            isLiked = updated.isLiked,
            userReaction = updated.myReaction,
            hasReactionOverride = true,
            commentsCount = updated.commentsCount,
            sharesCount = updated.sharesCount,
            linkPreview = updated.linkPreview,
            hasLinkPreviewOverride = true,
            updatedAtMs = System.currentTimeMillis()
        )
        parsedMemoryCache.keys.toList().forEach { key ->
            parsedMemoryCache[key]?.let { list ->
                if (list.any { it.id == updated.id }) {
                    parsedMemoryCache[key] = list.map { if (it.id == updated.id) updated else it }
                }
            }
        }
        persistOverridesAsync()
    }

    /**
     * Records a verified reaction update without overwriting post text/media, preserving explicit unlikes.
     */
    fun recordPostReaction(
        postId: Long,
        myReaction: String?,
        likesCount: Int,
        commentsCount: Int? = null,
        sharesCount: Int? = null
    ) {
        if (postId <= 0L) return
        val existing = localEdits[postId]
        localEdits[postId] = LocalPostEdit(
            content = existing?.content,
            mediaUrls = existing?.mediaUrls,
            likesCount = likesCount,
            isLiked = myReaction != null,
            userReaction = myReaction,
            hasReactionOverride = true,
            commentsCount = commentsCount ?: existing?.commentsCount,
            sharesCount = sharesCount ?: existing?.sharesCount,
            linkPreview = existing?.linkPreview,
            hasLinkPreviewOverride = existing?.hasLinkPreviewOverride == true,
            updatedAtMs = System.currentTimeMillis()
        )
        parsedMemoryCache.keys.toList().forEach { key ->
            parsedMemoryCache[key]?.let { list ->
                if (list.any { it.id == postId }) {
                    parsedMemoryCache[key] = list.map { p ->
                        if (p.id == postId) {
                            p.copy(
                                isLiked = myReaction != null,
                                myReaction = myReaction,
                                likesCount = likesCount,
                                commentsCount = commentsCount ?: p.commentsCount,
                                sharesCount = sharesCount ?: p.sharesCount
                            )
                        } else p
                    }
                }
            }
        }
        persistOverridesAsync()
    }

    /**
     * Records a verified Event RSVP (Going / Interested / Removed) so both EventsScreen and FeedScreen
     * immediately stay in sync across RAM caches, disk caches, and 304 responses.
     */
    fun recordEventRsvp(
        eventId: Long,
        userRsvpStatus: String,
        goingCount: Int,
        interestedCount: Int
    ) {
        if (eventId <= 0L) return
        val normalized = when (userRsvpStatus.lowercase().trim()) {
            "going", "attending" -> "going"
            "interested" -> "interested"
            else -> ""
        }
        localEventRsvps[eventId] = LocalEventRsvp(
            userRsvpStatus = normalized,
            goingCount = goingCount.coerceAtLeast(0),
            interestedCount = interestedCount.coerceAtLeast(0),
            updatedAtMs = System.currentTimeMillis()
        )
        parsedMemoryCache.keys.toList().forEach { key ->
            parsedMemoryCache[key]?.let { list ->
                if (list.any { it.event?.id == eventId || it.sharedPost?.event?.id == eventId }) {
                    parsedMemoryCache[key] = list.map { post -> applyEventOverrideToPost(post) }
                }
            }
        }
        markAllEventsDirty()
        markAllFeedsDirty()
    }

    fun applyEventOverrides(events: List<com.unera.social.model.Event>): List<com.unera.social.model.Event> {
        if (events.isEmpty() || localEventRsvps.isEmpty()) return events
        val now = System.currentTimeMillis()
        return events.map { ev ->
            val ov = localEventRsvps[ev.id]
            if (ov != null && (now - ov.updatedAtMs) < 15L * 60L * 1000L) {
                ev.copy(
                    userRsvpStatus = ov.userRsvpStatus,
                    isGoing = ov.userRsvpStatus == "going",
                    isInterested = ov.userRsvpStatus == "interested",
                    goingCount = ov.goingCount,
                    interestedCount = ov.interestedCount
                )
            } else ev
        }
    }

    private fun applyEventOverrideToPost(post: Post, now: Long = System.currentTimeMillis()): Post {
        if (localEventRsvps.isEmpty()) return post
        var result = post
        post.event?.let { ev ->
            val ov = localEventRsvps[ev.id]
            if (ov != null && (now - ov.updatedAtMs) < 15L * 60L * 1000L) {
                result = result.copy(
                    event = ev.copy(
                        userRsvpStatus = ov.userRsvpStatus,
                        isGoing = ov.userRsvpStatus == "going",
                        isInterested = ov.userRsvpStatus == "interested",
                        goingCount = ov.goingCount,
                        interestedCount = ov.interestedCount
                    )
                )
            }
        }
        post.sharedPost?.event?.let { sharedEv ->
            val ov = localEventRsvps[sharedEv.id]
            if (ov != null && (now - ov.updatedAtMs) < 15L * 60L * 1000L) {
                result = result.copy(
                    sharedPost = result.sharedPost?.copy(
                        event = sharedEv.copy(
                            userRsvpStatus = ov.userRsvpStatus,
                            isGoing = ov.userRsvpStatus == "going",
                            isInterested = ov.userRsvpStatus == "interested",
                            goingCount = ov.goingCount,
                            interestedCount = ov.interestedCount
                        )
                    )
                )
            }
        }
        return result
    }

    /**
     * Prepends a newly created post into the active feed cache and marks feed dirty for next sync.
     */
    fun recordPostCreated(post: Post, activeUserId: Long) {
        if (post.id <= 0L) return
        deletedPostIds.remove(post.id)
        val cleanFeeling = post.feeling?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val cleanLocation = post.location?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        if (cleanFeeling != null || cleanLocation != null) {
            localPostMetadata[post.id] = LocalPostMetadata(
                feeling = cleanFeeling,
                location = cleanLocation,
                updatedAtMs = System.currentTimeMillis()
            )
            persistOverridesAsync()
        }
        val keys = listOfNotNull(
            if (activeUserId > 0L) feedKey(activeUserId) else guestPostsKey(),
            if (activeUserId > 0L) userPostsKey(activeUserId, activeUserId) else null
        )
        keys.forEach { key ->
            parsedMemoryCache[key]?.let { existing ->
                if (existing.none { it.id == post.id }) {
                    parsedMemoryCache[key] = listOf(post) + existing
                }
            }
            markDirty(key)
        }
        if (activeUserId > 0L) {
            markAllUserPostsDirty(activeUserId)
        }
    }

    /**
     * Reconciles fresh server posts against any locally verified edits/deletions while
     * strictly keeping the server's exact mixed feed ordering.
     */
    fun applyLocalOverrides(posts: List<Post>): List<Post> {
        if (posts.isEmpty()) return posts
        val now = System.currentTimeMillis()
        return posts.mapNotNull { post ->
            if (deletedPostIds.contains(post.id)) return@mapNotNull null
            val edit = localEdits[post.id]
            val meta = localPostMetadata[post.id]
            // Only apply local edit patches that are recent (< 15 min) so future server updates win cleanly
            val postWithEdit = if (edit != null && (now - edit.updatedAtMs) < 15L * 60L * 1000L) {
                post.copy(
                    content = edit.content ?: post.content,
                    mediaUrls = edit.mediaUrls ?: post.mediaUrls,
                    mediaUrl = edit.mediaUrls?.firstOrNull() ?: post.mediaUrl,
                    likesCount = edit.likesCount ?: post.likesCount,
                    isLiked = edit.isLiked ?: post.isLiked,
                    myReaction = if (edit.hasReactionOverride) edit.userReaction else (edit.userReaction ?: post.myReaction),
                    commentsCount = edit.commentsCount ?: post.commentsCount,
                    sharesCount = edit.sharesCount ?: post.sharesCount,
                    linkPreview = if (edit.hasLinkPreviewOverride) edit.linkPreview else (edit.linkPreview ?: post.linkPreview)
                )
            } else {
                post
            }
            val postWithMeta = if (meta != null) {
                val resolvedFeeling = postWithEdit.feeling?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    ?: meta.feeling
                val resolvedLocation = postWithEdit.location?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    ?: meta.location
                if (resolvedFeeling != postWithEdit.feeling || resolvedLocation != postWithEdit.location) {
                    postWithEdit.copy(feeling = resolvedFeeling, location = resolvedLocation)
                } else {
                    postWithEdit
                }
            } else {
                postWithEdit
            }
            applyEventOverrideToPost(postWithMeta, now)
        }
    }

    fun clearServerReconciledOverride(postId: Long) {
        localEdits.remove(postId)
    }

    private fun persistOverridesAsync() {
        val dir = ensureDir() ?: return
        try {
            val root = JSONObject()
            val delArr = JSONArray()
            deletedPostIds.take(200).forEach { delArr.put(it) }
            root.put("deletedIds", delArr)

            val editsObj = JSONObject()
            val now = System.currentTimeMillis()
            localEdits.entries.forEach { (id, edit) ->
                if ((now - edit.updatedAtMs) < 30L * 60L * 1000L) {
                    val eo = JSONObject().apply {
                        edit.content?.let { put("content", it) }
                        edit.likesCount?.let { put("likesCount", it) }
                        edit.isLiked?.let { put("isLiked", it) }
                        if (edit.hasReactionOverride) {
                            put("hasReactionOverride", true)
                            if (edit.userReaction != null) put("userReaction", edit.userReaction)
                            else put("userReaction", JSONObject.NULL)
                        } else {
                            edit.userReaction?.let { put("userReaction", it) }
                        }
                        edit.commentsCount?.let { put("commentsCount", it) }
                        edit.sharesCount?.let { put("sharesCount", it) }
                        if (edit.hasLinkPreviewOverride) {
                            put("hasLinkPreviewOverride", true)
                            if (edit.linkPreview != null) put("linkPreview", LinkPreviewService.toJsonObject(edit.linkPreview))
                            else put("linkPreview", JSONObject.NULL)
                        }
                        put("updatedAtMs", edit.updatedAtMs)
                    }
                    editsObj.put(id.toString(), eo)
                }
            }
            root.put("edits", editsObj)

            val metaObj = JSONObject()
            localPostMetadata.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(300)
                .forEach { (id, meta) ->
                    val mo = JSONObject().apply {
                        meta.feeling?.let { put("feeling", it) }
                        meta.location?.let { put("location", it) }
                        put("updatedAtMs", meta.updatedAtMs)
                    }
                    metaObj.put(id.toString(), mo)
                }
            root.put("postMetadata", metaObj)

            val tmp = File(dir, "$OVERRIDES_FILE.tmp")
            val finalFile = File(dir, OVERRIDES_FILE)
            tmp.writeText(root.toString())
            tmp.renameTo(finalFile)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist post overrides: ${e.message}")
        }
    }

    private fun loadOverridesFromDiskLocked(dir: File) {
        val file = File(dir, OVERRIDES_FILE)
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            val delArr = root.optJSONArray("deletedIds")
            if (delArr != null) {
                for (i in 0 until delArr.length()) {
                    val id = delArr.optLong(i, 0L)
                    if (id > 0L) deletedPostIds.add(id)
                }
            }
            val editsObj = root.optJSONObject("edits")
            if (editsObj != null) {
                val keys = editsObj.keys()
                val now = System.currentTimeMillis()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    val eo = editsObj.optJSONObject(k) ?: continue
                    val updatedAt = eo.optLong("updatedAtMs", 0L)
                    if ((now - updatedAt) < 30L * 60L * 1000L) {
                        val hasReactOv = eo.optBoolean("hasReactionOverride", false)
                        val parsedReact = if (eo.has("userReaction") && !eo.isNull("userReaction")) {
                            eo.optString("userReaction").takeIf { it.isNotBlank() && it != "null" }
                        } else null
                        val hasLinkOv = eo.optBoolean("hasLinkPreviewOverride", false)
                        val parsedLinkOv = if (eo.has("linkPreview") && !eo.isNull("linkPreview")) {
                            LinkPreviewService.parseLinkPreviewJson(eo.optJSONObject("linkPreview"))
                        } else null
                        localEdits[id] = LocalPostEdit(
                            content = if (eo.has("content") && !eo.isNull("content")) eo.optString("content") else null,
                            likesCount = if (eo.has("likesCount")) eo.optInt("likesCount") else null,
                            isLiked = if (eo.has("isLiked")) eo.optBoolean("isLiked") else null,
                            userReaction = parsedReact,
                            hasReactionOverride = hasReactOv,
                            commentsCount = if (eo.has("commentsCount")) eo.optInt("commentsCount") else null,
                            sharesCount = if (eo.has("sharesCount")) eo.optInt("sharesCount") else null,
                            linkPreview = parsedLinkOv,
                            hasLinkPreviewOverride = hasLinkOv,
                            updatedAtMs = updatedAt
                        )
                    }
                }
            }
            val metaObj = root.optJSONObject("postMetadata")
            if (metaObj != null) {
                val keys = metaObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    val mo = metaObj.optJSONObject(k) ?: continue
                    val feeling = if (mo.has("feeling") && !mo.isNull("feeling")) {
                        mo.optString("feeling").takeIf { it.isNotBlank() && it != "null" }
                    } else null
                    val location = if (mo.has("location") && !mo.isNull("location")) {
                        mo.optString("location").takeIf { it.isNotBlank() && it != "null" }
                    } else null
                    if (feeling != null || location != null) {
                        localPostMetadata[id] = LocalPostMetadata(
                            feeling = feeling,
                            location = location,
                            updatedAtMs = mo.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load overrides: ${e.message}")
        }
    }
}
