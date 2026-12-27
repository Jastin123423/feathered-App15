package com.unera.social.data

import com.unera.social.model.Comment
import com.unera.social.model.Post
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

data class LiveReactResult(
    val success: Boolean,
    val myReaction: String?,
    val reactionsCount: Int,
    val sharesCount: Int? = null,
    val commentsCount: Int? = null
)

data class LiveReactionsResult(
    val success: Boolean,
    val reactions: List<com.unera.social.model.UserReaction>,
    val count: Int,
    val myReaction: String?
)

data class LiveShareResult(
    val success: Boolean,
    val sharesCount: Int,
    val newPost: Post? = null,
    val error: String? = null
)

/**
 * FeedInteractionApiService
 * Implements the verbatim API specification from web Feed.tsx for:
 * 1. React (Posts, Videos, Groups, Music, Products, Events, Stories)
 * 2. Discuss / Comments (Fetch, Add, Like, Hide, Delete)
 * 3. Share (Posts, Videos, Groups, Music, Products, Events, Stories)
 */
object FeedInteractionApiService {

    private const val BASE_URL = "https://featheredsocial.site"
    private const val USER_AGENT = "FeatheredAndroid/1.0 (Linux; Android)"

    // =========================================================================
    // 1. REACT
    // =========================================================================

    /**
     * Reacts to any feed item type matching Feed.tsx / App.tsx reactToFeedItem
     */
    suspend fun reactToFeedItem(
        post: Post,
        userId: Long,
        reactionType: String
    ): LiveReactResult = withContext(Dispatchers.IO) {
        val isGroup = post.groupId != null || post.postType == "group_post"
        val isMusic = post.song != null || post.postType == "music" || post.postType == "song"
        val isProduct = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isEvent = post.event != null || post.postType == "event"
        val isStory = post.story != null || post.postType == "story"

        val endpointUrl: String
        val payload = JSONObject()
        val extraHeaders = mutableMapOf<String, String>()

        when {
            isGroup -> {
                endpointUrl = "$BASE_URL/api/group-post-likes"
                val targetPostId = post.id
                payload.put("user_id", userId)
                payload.put("post_id", targetPostId)
                payload.put("type", reactionType)
            }
            isMusic -> {
                val songId = post.song?.id?.toLongOrNull() ?: post.id
                endpointUrl = "$BASE_URL/api/songs/$songId/react"
                payload.put("type", reactionType)
                payload.put("user_id", userId)
            }
            isProduct -> {
                val productId = post.product?.id ?: post.id
                endpointUrl = "$BASE_URL/api/products/$productId/react"
                payload.put("type", reactionType)
                payload.put("user_id", userId)
            }
            isEvent -> {
                val eventId = post.event?.id ?: post.id
                endpointUrl = "$BASE_URL/api/events/$eventId/react"
                payload.put("type", reactionType)
                payload.put("user_id", userId)
            }
            isStory -> {
                val storyId = post.story?.id ?: post.id
                endpointUrl = "$BASE_URL/api/stories/$storyId/react"
                extraHeaders["x-user-id"] = userId.toString()
                payload.put("user_id", userId)
                payload.put("type", reactionType)
            }
            else -> {
                // Default: Regular Post or Video Reel
                endpointUrl = "$BASE_URL/api/posts/${post.id}/react"
                payload.put("type", reactionType)
                payload.put("user_id", userId)
            }
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                conn.disconnect()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    val success = root.optBoolean("success", true)
                    val wasRemoved = root.optBoolean("removed", false) ||
                        (root.has("liked") && !root.optBoolean("liked", true))
                    val myReactionRaw: String? = when {
                        root.has("my_reaction") -> if (root.isNull("my_reaction")) null else root.optString("my_reaction")
                        root.has("myReaction") -> if (root.isNull("myReaction")) null else root.optString("myReaction")
                        root.has("user_reaction") -> if (root.isNull("user_reaction")) null else root.optString("user_reaction")
                        wasRemoved || reactionType == "unlike" -> null
                        root.has("reaction") && !root.isNull("reaction") -> root.optString("reaction")
                        root.has("type") && !root.isNull("type") -> root.optString("type")
                        else -> reactionType
                    }

                    val finalMyReaction = if (
                        myReactionRaw.isNullOrBlank() ||
                        myReactionRaw.equals("unlike", ignoreCase = true) ||
                        myReactionRaw.equals("null", ignoreCase = true) ||
                        myReactionRaw.equals("undefined", ignoreCase = true)
                    ) null else myReactionRaw

                    val reactionsCount = when {
                        root.has("reactions_count") -> root.optInt("reactions_count")
                        root.has("likes_count") -> root.optInt("likes_count")
                        root.has("likesCount") -> root.optInt("likesCount")
                        root.has("count") -> root.optInt("count")
                        else -> {
                            val prevHad = post.myReaction != null
                            when {
                                !prevHad && finalMyReaction != null -> post.likesCount + 1
                                prevHad && finalMyReaction == null -> (post.likesCount - 1).coerceAtLeast(0)
                                else -> post.likesCount
                            }
                        }
                    }

                    val sharesCount = if (root.has("shares_count")) root.optInt("shares_count")
                        else if (root.has("shares")) root.optInt("shares") else null

                    val commentsCount = if (root.has("comments_count")) root.optInt("comments_count") else null

                    return@withContext LiveReactResult(
                        success = success,
                        myReaction = finalMyReaction,
                        reactionsCount = reactionsCount.coerceAtLeast(0),
                        sharesCount = sharesCount,
                        commentsCount = commentsCount
                    )
                }
            } else {
                conn.disconnect()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Fallback optimistic calculation if network failure
        val isSame = post.myReaction == reactionType
        val newReaction = if (isSame || reactionType == "unlike") null else reactionType
        val prevHad = post.myReaction != null
        val newCount = when {
            !prevHad && newReaction != null -> post.likesCount + 1
            prevHad && newReaction == null -> (post.likesCount - 1).coerceAtLeast(0)
            else -> post.likesCount
        }
        LiveReactResult(success = false, myReaction = newReaction, reactionsCount = newCount)
    }

    /**
     * Fetch live reactions for any post/item matching web endpoints, including count and viewer's own reaction.
     */
    suspend fun fetchReactionsDetailed(post: Post, viewerId: Long): LiveReactionsResult = withContext(Dispatchers.IO) {
        val reactionsList = mutableListOf<com.unera.social.model.UserReaction>()
        var count = post.likesCount
        var myReaction: String? = null
        var success = false

        val isMusic = post.song != null || post.postType == "music" || post.postType == "song"
        val isProduct = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isEvent = post.event != null || post.postType == "event"
        val isStory = post.story != null || post.postType == "story"

        val viewerQuery = if (viewerId > 0L) "?viewerId=$viewerId&viewer_id=$viewerId" else ""
        val endpointUrl = when {
            isMusic -> {
                val songId = post.song?.id?.toLongOrNull() ?: post.id
                "$BASE_URL/api/songs/$songId/reactions$viewerQuery"
            }
            isProduct -> {
                val productId = post.product?.id ?: post.id
                "$BASE_URL/api/products/$productId/reactions$viewerQuery"
            }
            isEvent -> {
                val eventId = post.event?.id ?: post.id
                "$BASE_URL/api/events/$eventId/reactions$viewerQuery"
            }
            isStory -> {
                val storyId = post.story?.id ?: post.id
                "$BASE_URL/api/stories/$storyId/reactions$viewerQuery"
            }
            else -> "$BASE_URL/api/posts/${post.id}/reactions$viewerQuery"
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (viewerId > 0L) {
                    setRequestProperty("x-user-id", viewerId.toString())
                }
            }

            if (conn.responseCode in 200..299) {
                success = true
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    if (root.has("reactions_count")) count = root.optInt("reactions_count")
                    else if (root.has("likes_count")) count = root.optInt("likes_count")
                    else if (root.has("count")) count = root.optInt("count")

                    val rawMy = when {
                        root.has("my_reaction") && !root.isNull("my_reaction") -> root.optString("my_reaction")
                        root.has("myReaction") && !root.isNull("myReaction") -> root.optString("myReaction")
                        root.has("user_reaction") && !root.isNull("user_reaction") -> root.optString("user_reaction")
                        else -> null
                    }
                    myReaction = rawMy?.takeIf {
                        it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.equals("unlike", ignoreCase = true)
                    }

                    val arr = root.optJSONArray("reactions")
                        ?: root.optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            reactionsList.add(parseUserReaction(obj))
                        }
                        if (!root.has("reactions_count") && !root.has("likes_count") && !root.has("count")) {
                            count = reactionsList.size
                        }
                    }
                } else if (responseText.startsWith("[")) {
                    val arr = JSONArray(responseText)
                    count = arr.length()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        reactionsList.add(parseUserReaction(obj))
                    }
                }
                if (myReaction == null && viewerId > 0L) {
                    myReaction = reactionsList.firstOrNull { it.userId == viewerId }?.type
                }
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        LiveReactionsResult(
            success = success,
            reactions = reactionsList,
            count = count.coerceAtLeast(reactionsList.size),
            myReaction = myReaction
        )
    }

    /**
     * Fetch live reactions for any post/item matching web endpoints
     */
    suspend fun fetchReactions(post: Post, viewerId: Long): Pair<List<com.unera.social.model.UserReaction>, Int> {
        val detailed = fetchReactionsDetailed(post, viewerId)
        return Pair(detailed.reactions, detailed.count)
    }

    // =========================================================================
    // 2. DISCUSS / COMMENTS
    // =========================================================================

    /**
     * Fetch live comments from the server matching getFeedCommentFetchEndpoint
     */
    suspend fun fetchComments(post: Post, viewerId: Long): List<Comment> = withContext(Dispatchers.IO) {
        val commentsList = mutableListOf<Comment>()
        val isGroup = post.groupId != null || post.postType == "group_post"
        val isMusic = post.song != null || post.postType == "music" || post.postType == "song"
        val isProduct = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isEvent = post.event != null || post.postType == "event"
        val isStory = post.story != null || post.postType == "story"

        val viewerQuery = if (viewerId > 0L) "?viewerId=$viewerId" else ""
        val groupViewerQuery = if (viewerId > 0L) "&viewerId=$viewerId" else ""
        val endpointUrl = when {
            isGroup -> "$BASE_URL/api/group-post-comments?post_id=${post.id}$groupViewerQuery"
            isMusic -> {
                val songId = post.song?.id?.toLongOrNull() ?: post.id
                "$BASE_URL/api/songs/$songId/comments$viewerQuery"
            }
            isProduct -> {
                val productId = post.product?.id ?: post.id
                "$BASE_URL/api/products/$productId/reviews$viewerQuery"
            }
            isEvent -> {
                val eventId = post.event?.id ?: post.id
                "$BASE_URL/api/events/$eventId/comments$viewerQuery"
            }
            isStory -> {
                val storyId = post.story?.id ?: post.id
                "$BASE_URL/api/stories/$storyId/comments$viewerQuery"
            }
            else -> "$BASE_URL/api/posts/${post.id}/comments$viewerQuery"
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                if (viewerId > 0L) {
                    setRequestProperty("x-user-id", viewerId.toString())
                }
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                if (responseText.startsWith("{")) {
                    val root = JSONObject(responseText)
                    val arr = root.optJSONArray("comments")
                        ?: root.optJSONArray("reviews")
                        ?: root.optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            parseComment(obj, viewerId)?.let { commentsList.add(it) }
                        }
                    }
                } else if (responseText.startsWith("[")) {
                    val arr = JSONArray(responseText)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        parseComment(obj, viewerId)?.let { commentsList.add(it) }
                    }
                }
            }
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        val organizedComments = organizeCommentsIntoThreads(commentsList)
        if (organizedComments.isNotEmpty()) {
            CommentsCache.setCachedComments(CommentsCache.resolveItemType(post), post.id, organizedComments)
        }
        organizedComments
    }

    /**
     * Organizes flat or nested comments into top-level comments with threaded replies in chronological order.
     * Oldest comments are at the top, and newer comments appear down below.
     * Replies are strictly placed in their parent's replies list and never appear as top-level comments.
     */
    fun organizeCommentsIntoThreads(comments: List<Comment>): List<Comment> {
        if (comments.isEmpty()) return emptyList()

        // Flatten all comments & any already-nested replies into one unique lookup map
        val allById = LinkedHashMap<Long, Comment>()
        fun collect(list: List<Comment>, implicitParentId: Long? = null) {
            for (item in list) {
                val effectiveParent = item.parentCommentId?.takeIf { it > 0L } ?: implicitParentId
                val normalized = item.copy(
                    parentCommentId = effectiveParent,
                    replies = emptyList()
                )
                val existing = allById[item.id]
                if (existing == null) {
                    allById[item.id] = normalized
                } else {
                    allById[item.id] = existing.copy(
                        parentCommentId = existing.parentCommentId ?: normalized.parentCommentId,
                        replyToAuthorName = existing.replyToAuthorName ?: normalized.replyToAuthorName,
                        likesCount = maxOf(existing.likesCount, normalized.likesCount),
                        isLiked = existing.isLiked || normalized.isLiked,
                        myReaction = existing.myReaction ?: normalized.myReaction
                    )
                }
                if (item.replies.isNotEmpty()) {
                    collect(item.replies, item.id)
                }
            }
        }
        collect(comments)

        // Identify true root (top-level) comments
        val topLevelIds = allById.values
            .filter { it.parentCommentId == null || it.parentCommentId == 0L }
            .map { it.id }
            .toMutableSet()

        // Walk parent chains so replies-to-replies attach cleanly to their root comment thread
        // while preserving replyToAuthorName from the immediate parent reply.
        fun resolveRootParentId(comment: Comment): Long? {
            var currentParentId = comment.parentCommentId?.takeIf { it > 0L } ?: return null
            val visited = HashSet<Long>()
            visited.add(comment.id)
            while (currentParentId > 0L && visited.add(currentParentId)) {
                if (topLevelIds.contains(currentParentId)) {
                    return currentParentId
                }
                val parentObj = allById[currentParentId] ?: return currentParentId
                val nextParent = parentObj.parentCommentId?.takeIf { it > 0L }
                if (nextParent == null) {
                    topLevelIds.add(parentObj.id)
                    return parentObj.id
                }
                currentParentId = nextParent
            }
            return currentParentId
        }

        val repliesByRoot = LinkedHashMap<Long, MutableList<Comment>>()
        for (item in allById.values) {
            val directParentId = item.parentCommentId?.takeIf { it > 0L } ?: continue
            val rootId = resolveRootParentId(item) ?: continue
            val directParent = allById[directParentId]
            val resolvedReplyToName = item.replyToAuthorName?.takeIf { it.isNotBlank() }
                ?: if (directParentId != rootId && directParent != null) {
                    directParent.author.name.takeIf { it.isNotBlank() }
                } else null
            val enrichedReply = item.copy(
                parentCommentId = rootId,
                replyToAuthorName = resolvedReplyToName
            )
            repliesByRoot.getOrPut(rootId) { mutableListOf() }.add(enrichedReply)
        }

        val topLevel = allById.values.filter { topLevelIds.contains(it.id) }
        return topLevel.map { parent ->
            val threadReplies = (repliesByRoot[parent.id] ?: emptyList())
                .distinctBy { it.id }
                .sortedBy { it.id }
            parent.copy(replies = threadReplies)
        }.sortedBy { it.id } // Chronological: oldest at top, newest at bottom
    }

data class AddCommentResult(
    val comment: Comment,
    val commentsCount: Int? = null
)

    /**
     * Submit a new live comment matching App.tsx createComment
     */
    suspend fun addComment(
        post: Post,
        userId: Long,
        text: String,
        parentCommentId: Long? = null,
        imageUrl: String? = null,
        mentionedUserIds: List<Long> = emptyList()
    ): AddCommentResult? = withContext(Dispatchers.IO) {
        val isGroup = post.groupId != null || post.postType == "group_post"
        val isMusic = post.song != null || post.postType == "music" || post.postType == "song"
        val isProduct = post.product != null || post.postType == "product" || post.postType == "marketplace"
        val isEvent = post.event != null || post.postType == "event"
        val isStory = post.story != null || post.postType == "story"

        val endpointUrl: String
        val payload = JSONObject().apply {
            put("user_id", userId)
            val extractedHashtags = SocialEntityParser.extractHashtags(text)
            if (extractedHashtags.isNotEmpty()) {
                put("hashtags", JSONArray(extractedHashtags))
            }
            if (mentionedUserIds.isNotEmpty()) {
                put("mentioned_user_ids", JSONArray(mentionedUserIds.distinct()))
            }
        }

        when {
            isGroup -> {
                endpointUrl = "$BASE_URL/api/group-post-comments"
                payload.put("post_id", post.id)
                payload.put("text", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_comment_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
            isMusic -> {
                val songId = post.song?.id?.toLongOrNull() ?: post.id
                endpointUrl = "$BASE_URL/api/songs/$songId/comment"
                payload.put("text", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_comment_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
            isProduct -> {
                val productId = post.product?.id ?: post.id
                endpointUrl = "$BASE_URL/api/products/$productId/review"
                payload.put("rating", JSONObject.NULL)
                payload.put("text", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_comment_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
            isEvent -> {
                val eventId = post.event?.id ?: post.id
                endpointUrl = "$BASE_URL/api/events/$eventId/comment"
                payload.put("text", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_comment_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
            isStory -> {
                val storyId = post.story?.id ?: post.id
                endpointUrl = "$BASE_URL/api/stories/$storyId/comments"
                payload.put("content", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
            else -> {
                endpointUrl = "$BASE_URL/api/posts/${post.id}/comments"
                payload.put("text", text)
                if (parentCommentId != null && parentCommentId > 0) payload.put("parent_comment_id", parentCommentId)
                if (!imageUrl.isNullOrBlank()) payload.put("image_url", imageUrl)
            }
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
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
                    val commentObj = root.optJSONObject("comment")
                        ?: root.optJSONObject("review")
                        ?: root.optJSONObject("data")
                        ?: root

                    val serverCommentsCount = if (root.has("comments_count") && !root.isNull("comments_count")) {
                        root.optInt("comments_count")
                    } else if (commentObj.has("comments_count") && !commentObj.isNull("comments_count")) {
                        commentObj.optInt("comments_count")
                    } else null

                    val serverId = commentObj.optLong("id", System.currentTimeMillis())
                    val serverCreatedAt = commentObj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
                    val serverText = (commentObj.optString("text").takeIf { it.isNotBlank() && it != "null" }
                        ?: commentObj.optString("content").takeIf { it.isNotBlank() && it != "null" }
                        ?: text).trim()
                    val serverImage = commentObj.optString("image_url").takeIf { it.isNotBlank() && it != "null" } ?: imageUrl
                    val serverParentId = if (commentObj.has("parent_comment_id") && !commentObj.isNull("parent_comment_id")) {
                        commentObj.optLong("parent_comment_id")
                    } else if (commentObj.has("parent_id") && !commentObj.isNull("parent_id")) {
                        commentObj.optLong("parent_id")
                    } else parentCommentId

                    val parsed = parseComment(commentObj, userId)
                    val currentUser = UserSessionManager.getCurrentUser()
                    val finalAuthor = if (parsed != null && parsed.author.name.isNotBlank() && parsed.author.id > 0) {
                        parsed.author.copy(
                            name = parsed.author.name.ifBlank { currentUser?.name ?: "You" },
                            profileImageUrl = parsed.author.profileImageUrl.ifBlank { currentUser?.profileImageUrl ?: "" },
                            isVerified = parsed.author.isVerified || (currentUser?.isVerified == true && (parsed.author.id == currentUser.id || parsed.author.id == userId))
                        )
                    } else {
                        currentUser ?: User(id = userId, name = "You", username = "", profileImageUrl = "", isVerified = false)
                    }

                    val finalComment = Comment(
                        id = serverId,
                        author = finalAuthor,
                        text = serverText,
                        timestamp = if (serverCreatedAt != null) PostsApiService.formatRelativeTime(serverCreatedAt) else "Just now",
                        likesCount = parsed?.likesCount ?: 0,
                        isLiked = parsed?.isLiked ?: false,
                        imageUrl = serverImage,
                        parentCommentId = serverParentId,
                        isHidden = parsed?.isHidden ?: false
                    )

                    val itemType = CommentsCache.resolveItemType(post)
                    val existing = CommentsCache.getCachedComments(itemType, post.id) ?: emptyList()
                    val mergedCache = if (serverParentId != null && serverParentId > 0L) {
                        organizeCommentsIntoThreads(existing + finalComment)
                    } else {
                        organizeCommentsIntoThreads(existing.filter { it.id != finalComment.id } + finalComment)
                    }
                    CommentsCache.setCachedComments(itemType, post.id, mergedCache)

                    return@withContext AddCommentResult(
                        comment = finalComment,
                        commentsCount = serverCommentsCount
                    )
                }
            } else {
                conn.disconnect()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    data class CommentLikeResult(
        val success: Boolean,
        val isLiked: Boolean? = null,
        val likesCount: Int? = null
    )

    /**
     * Like/unlike a comment or reply matching getCommentLikeEndpoint and parse server state.
     */
    suspend fun likeCommentDetailed(
        itemType: String,
        commentId: Long,
        userId: Long
    ): CommentLikeResult = withContext(Dispatchers.IO) {
        if (commentId <= 0L || userId <= 0L) {
            return@withContext CommentLikeResult(success = false)
        }
        val normalizedType = itemType.lowercase().trim()
        val endpointUrl = when (normalizedType) {
            "group_post" -> "$BASE_URL/api/group-post-comment-likes"
            "song", "music" -> "$BASE_URL/api/song-comments/$commentId/like"
            "product", "marketplace" -> "$BASE_URL/api/product-reviews/$commentId/like"
            "event" -> "$BASE_URL/api/event-comments/$commentId/like"
            "story" -> "$BASE_URL/api/story-comments/$commentId/like"
            else -> "$BASE_URL/api/post-comments/$commentId/like"
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
            }

            val payload = JSONObject().apply {
                put("user_id", userId)
                if (normalizedType == "group_post") {
                    put("comment_id", commentId)
                }
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            val code = conn.responseCode
            val responseText = if (code in 200..299) {
                runCatching {
                    BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }.trim()
                }.getOrDefault("")
            } else {
                ""
            }
            conn.disconnect()

            if (code !in 200..299) {
                return@withContext CommentLikeResult(success = false)
            }

            var parsedLiked: Boolean? = null
            var parsedCount: Int? = null
            if (responseText.startsWith("{")) {
                runCatching {
                    val root = JSONObject(responseText)
                    val dataObj = root.optJSONObject("data") ?: root
                    parsedLiked = when {
                        dataObj.has("liked") && !dataObj.isNull("liked") -> dataObj.optBoolean("liked")
                        dataObj.has("is_liked") && !dataObj.isNull("is_liked") -> dataObj.optBoolean("is_liked")
                        dataObj.has("liked_by_me") && !dataObj.isNull("liked_by_me") -> {
                            dataObj.optBoolean("liked_by_me") || dataObj.optInt("liked_by_me", 0) == 1
                        }
                        root.has("liked") && !root.isNull("liked") -> root.optBoolean("liked")
                        root.has("is_liked") && !root.isNull("is_liked") -> root.optBoolean("is_liked")
                        else -> null
                    }
                    parsedCount = when {
                        dataObj.has("likes_count") && !dataObj.isNull("likes_count") -> dataObj.optInt("likes_count")
                        dataObj.has("likes") && !dataObj.isNull("likes") -> dataObj.optInt("likes")
                        dataObj.has("count") && !dataObj.isNull("count") -> dataObj.optInt("count")
                        root.has("likes_count") && !root.isNull("likes_count") -> root.optInt("likes_count")
                        root.has("likes") && !root.isNull("likes") -> root.optInt("likes")
                        root.has("count") && !root.isNull("count") -> root.optInt("count")
                        else -> null
                    }
                }
            }
            return@withContext CommentLikeResult(
                success = true,
                isLiked = parsedLiked,
                likesCount = parsedCount
            )
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext CommentLikeResult(success = false)
        }
    }

    /**
     * Like a comment matching getCommentLikeEndpoint
     */
    suspend fun likeComment(
        itemType: String,
        commentId: Long,
        userId: Long
    ): Boolean {
        val result = likeCommentDetailed(itemType, commentId, userId)
        if (result.success) {
            CommentsCache.updateCachedComment(commentId) { c ->
                val newLiked = result.isLiked ?: !c.isLiked
                val newCount = result.likesCount
                    ?: if (newLiked) c.likesCount + 1 else (c.likesCount - 1).coerceAtLeast(0)
                c.copy(
                    isLiked = newLiked,
                    myReaction = if (newLiked) (c.myReaction ?: "like") else null,
                    likesCount = newCount
                )
            }
        }
        return result.success
    }

    /**
     * Delete a comment matching CommentsSheet.handleDelete
     */
    suspend fun deleteComment(
        itemType: String,
        commentId: Long,
        userId: Long,
        parentId: Long
    ): Boolean = withContext(Dispatchers.IO) {
        val endpointUrl = when (itemType) {
            "song", "music" -> "$BASE_URL/api/songs/$parentId/comments?comment_id=$commentId&user_id=$userId"
            "product" -> "$BASE_URL/api/products/$parentId/reviews?comment_id=$commentId&user_id=$userId"
            "story" -> "$BASE_URL/api/stories/$parentId/comments?comment_id=$commentId&user_id=$userId"
            else -> "$BASE_URL/api/post-comments/$commentId/delete?user_id=$userId"
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
            }
            val code = conn.responseCode
            conn.disconnect()
            return@withContext code in 200..299
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext false
        }
    }

    /**
     * Hide or unhide a comment matching CommentsSheet.handleToggleHide
     */
    suspend fun hideComment(
        itemType: String,
        commentId: Long,
        userId: Long,
        parentId: Long,
        action: String // "hide" | "unhide"
    ): Boolean = withContext(Dispatchers.IO) {
        val isPatch = itemType in listOf("song", "music", "product", "story")
        val endpointUrl = when (itemType) {
            "song", "music" -> "$BASE_URL/api/songs/$parentId/comments"
            "product" -> "$BASE_URL/api/products/$parentId/reviews"
            "story" -> "$BASE_URL/api/stories/$parentId/comments"
            else -> "$BASE_URL/api/post-comments/$commentId/hide"
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = if (isPatch) "PATCH" else "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
            }

            val payload = JSONObject().apply {
                put("user_id", userId)
                put("action", action)
                if (isPatch) {
                    put("comment_id", commentId)
                }
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            val code = conn.responseCode
            conn.disconnect()
            return@withContext code in 200..299
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext false
        }
    }

    // =========================================================================
    // 3. SHARE
    // =========================================================================

    /**
     * Share feed item matching ShareBottomSheet.getShareEndpoint
     */
    suspend fun shareItem(
        post: Post,
        userId: Long,
        destination: String = "feed",
        message: String = ""
    ): LiveShareResult = withContext(Dispatchers.IO) {
        val isEvent = post.event != null ||
            post.postType == "event" ||
            post.postType == "event_share" ||
            post.sharedPost?.event != null ||
            post.sharedPost?.postType == "event"
        val isGroup = (post.groupId != null || post.postType == "group_post") && !isEvent
        val isMusic = (post.song != null || post.postType == "music" || post.postType == "song") && !isEvent
        val isProduct = (post.product != null || post.postType == "product" || post.postType == "marketplace") && !isEvent
        val isStory = (post.story != null || post.postType == "story") && !isEvent

        val endpointUrl: String
        val payload = JSONObject()
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val isoDate = isoFormat.format(Date())

        when {
            isEvent -> {
                val eventId = post.event?.id ?: post.sharedPost?.event?.id ?: post.id
                endpointUrl = "$BASE_URL/api/event/share"
                payload.put("event_id", eventId)
                payload.put("destination", destination.ifBlank { "feed" })
                payload.put("item_type", "event")
                if (message.isNotBlank()) payload.put("message", message)
            }
            isGroup -> {
                endpointUrl = "$BASE_URL/api/groups/posts/share"
                payload.put("user_id", userId)
                payload.put("post_id", post.id)
                payload.put("group_id", post.groupId ?: 0L)
                payload.put("destination", destination)
                payload.put("source", "feed")
                if (message.isNotBlank()) payload.put("message", message)
            }
            isMusic -> {
                val songId = post.song?.id?.toLongOrNull() ?: post.id
                endpointUrl = "$BASE_URL/api/songs/$songId/share"
                payload.put("user_id", userId)
                payload.put("destination", destination)
                payload.put("shared_at", isoDate)
                payload.put("item_type", "music")
                payload.put("post_id", post.id)
                payload.put("song_id", songId)
                if (message.isNotBlank()) payload.put("message", message)
            }
            isProduct -> {
                val productId = post.product?.id ?: post.id
                endpointUrl = "$BASE_URL/api/products/$productId/share"
                payload.put("user_id", userId)
                payload.put("destination", destination)
                payload.put("shared_at", isoDate)
                payload.put("item_type", "product")
                payload.put("post_id", post.id)
                payload.put("product_id", productId)
                if (message.isNotBlank()) payload.put("message", message)
            }
            isStory -> {
                val storyId = post.story?.id ?: post.id
                endpointUrl = "$BASE_URL/api/stories/$storyId/share"
                payload.put("user_id", userId)
                payload.put("destination", destination)
                if (message.isNotBlank()) payload.put("message", message)
            }
            else -> {
                endpointUrl = "$BASE_URL/api/posts/${post.id}/share"
                payload.put("user_id", userId)
                payload.put("destination", destination)
                payload.put("shared_at", isoDate)
                payload.put("item_type", "post")
                payload.put("post_id", post.id)
                if (message.isNotBlank()) payload.put("message", message)
                payload.put("audience", "Public")
            }
        }

        try {
            val url = URL(endpointUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("x-user-id", userId.toString())
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use {
                it.write(payload.toString())
                it.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.let { s ->
                BufferedReader(InputStreamReader(s)).use { it.readText() }.trim()
            }.orEmpty()
            conn.disconnect()

            if (responseText.startsWith("{")) {
                val root = JSONObject(responseText)
                val success = (code in 200..299) && root.optBoolean("success", true)
                val errorMsg = root.optString("error", root.optString("message", ""))
                    .takeIf { !success && it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                if (!success) {
                    return@withContext LiveShareResult(
                        success = false,
                        sharesCount = post.sharesCount,
                        error = errorMsg
                    )
                }
                val sharesCount = when {
                    root.has("shares_count") -> root.optInt("shares_count")
                    root.has("shares") -> root.optInt("shares")
                    else -> post.sharesCount + 1
                }
                val postObj = root.optJSONObject("post")
                val newPost = if (postObj != null) {
                    PostsApiService.parseFeedItemToPostExternal(postObj)
                } else null

                return@withContext LiveShareResult(
                    success = true,
                    sharesCount = sharesCount,
                    newPost = newPost
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext LiveShareResult(
                success = false,
                sharesCount = post.sharesCount,
                error = e.message
            )
        }

        LiveShareResult(success = false, sharesCount = post.sharesCount)
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun parseUserReaction(obj: JSONObject): com.unera.social.model.UserReaction {
        val userObj = obj.optJSONObject("user") ?: obj.optJSONObject("author")
        val uid = obj.optLong("user_id", obj.optLong("id", userObj?.optLong("id", 0L) ?: 0L))

        val rawName = (userObj?.optString("name") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: (userObj?.optString("display_name") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_name", "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("name", "").takeIf { it.isNotBlank() && it != "null" }
            ?: (userObj?.optString("username") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username", "")

        val rawUsername = (userObj?.optString("username") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username", "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_username", "").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val rawAvatar = (userObj?.optString("profile_image_url") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: (userObj?.optString("avatar_url") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: (userObj?.optString("avatar") ?: "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_avatar", "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image_url", "").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("avatar", "").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val type = obj.optString("type", obj.optString("reaction", "like"))

        val isVerified = (userObj?.optBoolean("is_verified") ?: obj.optBoolean("is_verified", false)) ||
            (userObj?.optInt("is_verified", 0) == 1) ||
            (obj.optInt("is_verified", 0) == 1) ||
            (userObj?.optBoolean("isVerified") ?: obj.optBoolean("isVerified", false)) ||
            (userObj?.optBoolean("verified") ?: obj.optBoolean("verified", false))

        val resolvedName = when {
            rawName.isNotBlank() && !rawName.equals("User", ignoreCase = true) && !rawName.startsWith("User ", ignoreCase = true) -> rawName
            rawUsername.isNotBlank() -> rawUsername.removePrefix("@")
            rawName.isNotBlank() -> rawName
            else -> "Member"
        }

        return com.unera.social.model.UserReaction(
            userId = uid,
            userName = resolvedName,
            userAvatar = rawAvatar,
            type = type,
            username = rawUsername,
            isVerified = isVerified
        )
    }

    private fun parseComment(obj: JSONObject, viewerId: Long): Comment? {
        val id = obj.optLong("id", obj.optLong("comment_id", System.currentTimeMillis()))
        val text = obj.optString("text").takeIf { it != "null" }
            ?: obj.optString("content").takeIf { it != "null" }
            ?: ""
        val userId = obj.optLong("user_id", obj.optLong("userId", 0L))
        val userObj = obj.optJSONObject("user") ?: obj.optJSONObject("author")

        val authorName = userObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("display_name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("fullName")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_fullname").takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val username = userObj?.optString("username")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: if (authorName.isNotBlank()) "@${authorName.lowercase().replace(" ", "")}" else ""

        val avatar = userObj?.optString("profile_image_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("avatar_url")?.takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("avatar")?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("author_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("profile_image_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("user_avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("avatar").takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        val isVerified = (userObj?.optBoolean("is_verified") ?: obj.optBoolean("is_verified", false)) ||
            (userObj?.optInt("is_verified", 0) == 1) ||
            (obj.optInt("is_verified", 0) == 1) ||
            (userObj?.optBoolean("isVerified") ?: obj.optBoolean("isVerified", false)) ||
            (userObj?.optBoolean("verified") ?: obj.optBoolean("verified", false)) ||
            (obj.optBoolean("verified", false))

        val loggedInUser = UserSessionManager.getCurrentUser()
        val isMe = (loggedInUser != null && (userId == loggedInUser.id || (userId <= 0 && viewerId == loggedInUser.id))) ||
                   (viewerId > 0 && userId == viewerId)

        val resolvedName = if (authorName.isNotBlank()) authorName else if (isMe && loggedInUser != null) loggedInUser.name else username.removePrefix("@").ifBlank { "User" }
        val resolvedUsername = if (username.isNotBlank()) username else if (isMe && loggedInUser != null) loggedInUser.username else if (resolvedName.isNotBlank()) "@${resolvedName.lowercase().replace(" ", "")}" else ""
        val resolvedAvatar = if (avatar.isNotBlank()) avatar else if (isMe && loggedInUser != null) loggedInUser.profileImageUrl else ""
        val resolvedVerified = isVerified || (isMe && loggedInUser?.isVerified == true)
        val resolvedUserId = if (userId > 0) userId else if (isMe && loggedInUser != null) loggedInUser.id else viewerId

        val author = User(
            id = resolvedUserId,
            name = resolvedName,
            username = resolvedUsername,
            profileImageUrl = resolvedAvatar,
            isVerified = resolvedVerified
        )

        val rawDate = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
        val timestamp = PostsApiService.formatRelativeTime(rawDate)
        val likesCount = obj.optInt("likes_count", obj.optInt("likes", 0))
        val isLiked = obj.optBoolean("is_liked", false) ||
            obj.optBoolean("liked", false) ||
            obj.optInt("liked_by_me", 0) == 1 ||
            obj.optBoolean("liked_by_me", false)
        val parsedMyReaction = obj.optString("my_reaction").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("reaction").takeIf { it.isNotBlank() && it != "null" }
            ?: if (isLiked) "like" else null
        val imageUrl = obj.optString("image_url").takeIf { it.isNotBlank() && it != "null" }
        val parentCommentId = if (obj.has("parent_comment_id") && !obj.isNull("parent_comment_id")) {
            obj.optLong("parent_comment_id")
        } else if (obj.has("parent_id") && !obj.isNull("parent_id")) {
            obj.optLong("parent_id")
        } else null
        val isHidden = obj.optBoolean("is_hidden", false) || obj.optInt("hidden", 0) == 1 || obj.optBoolean("hidden", false)
        val replyToAuthorName = obj.optString("reply_to_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("reply_to_author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("reply_to_user").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optJSONObject("reply_to_user")?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }

        val nestedReplies = mutableListOf<Comment>()
        val repliesArr = obj.optJSONArray("replies")
        if (repliesArr != null) {
            for (r in 0 until repliesArr.length()) {
                val rObj = repliesArr.optJSONObject(r) ?: continue
                parseComment(rObj, viewerId)?.let { nestedReplies.add(it) }
            }
        }

        return Comment(
            id = id,
            author = author,
            text = text,
            timestamp = timestamp,
            likesCount = likesCount,
            isLiked = isLiked,
            myReaction = parsedMyReaction,
            imageUrl = imageUrl,
            parentCommentId = parentCommentId,
            replies = nestedReplies,
            isHidden = isHidden,
            userId = resolvedUserId,
            replyToAuthorName = replyToAuthorName
        )
    }
}
