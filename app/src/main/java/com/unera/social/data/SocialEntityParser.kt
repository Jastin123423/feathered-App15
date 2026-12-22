package com.unera.social.data

import com.unera.social.model.Comment
import com.unera.social.model.Group
import com.unera.social.model.GroupPost
import com.unera.social.model.Post
import com.unera.social.model.User
import java.util.Locale

enum class SocialTokenType {
    HASHTAG,
    MENTION
}

data class SocialTokenSpan(
    val type: SocialTokenType,
    val start: Int,
    val end: Int,
    val rawText: String,
    val normalizedValue: String
)

data class ActiveMentionQuery(
    val startIndex: Int, // Index of '@'
    val endIndex: Int,   // Current cursor index
    val query: String    // Characters typed after '@'
)

data class HashtagSummary(
    val canonicalTag: String, // Always lowercase, without '#'
    val displayTag: String,   // Preserved preferred casing, without '#'
    val postsCount: Int,
    val discussionsCount: Int,
    val totalEngagement: Int
) {
    val totalCount: Int get() = postsCount + discussionsCount
}

data class HashtagDiscussionItem(
    val commentId: Long,
    val parentPost: Post,
    val comment: Comment,
    val isReply: Boolean = false
)

/**
 * SocialEntityParser
 *
 * Production-grade parser and normalizer for #hashtags and @mentions across
 * posts, group posts, discussions, comments, replies, and search.
 *
 * Rules:
 * - Hashtags must start at string start or after whitespace / opening punctuation
 *   (so URLs like example.com#anchor or mid-word characters like foo#bar are NOT matched).
 * - Hashtags allow letters, numbers, and underscores (1..64 chars) and MUST contain
 *   at least one letter (preventing pure numbers like #123 or hex-like noise from polluting topics,
 *   while allowing #Web3, #AI_2026, #GPT4, #2026Tech).
 * - Normalization maps #GPT, #gpt, #Gpt -> canonical key "gpt".
 * - Mentions must start at string start or after whitespace / opening punctuation
 *   (preventing email addresses like john@example.com from matching as mentions).
 * - Mentions allow letters, numbers, underscores, hyphens, and interior dots (1..32 chars),
 *   trimming trailing dots/punctuation cleanly.
 */
object SocialEntityParser {

    // Matches #hashtag with valid leading boundary (never preceded by word char, '/', '&', or '#')
    private val HASHTAG_REGEX = Regex("""(?<![A-Za-z0-9_/#&])#([A-Za-z0-9_]{1,64})(?![A-Za-z0-9_])""")

    // Matches @mention with valid leading boundary (never preceded by word char, '@', or '.')
    private val MENTION_REGEX = Regex("""(?<![A-Za-z0-9_.@])@([A-Za-z0-9_](?:[A-Za-z0-9_.\-]{0,30}[A-Za-z0-9_])?)""")

    // Matches active typing mention query immediately before cursor (allows empty query right after '@')
    private val ACTIVE_MENTION_REGEX = Regex("""(?:^|[\s(\[{\n,;!?])@([A-Za-z0-9_.\-]{0,32})$""")

    private val HAS_LETTER_REGEX = Regex("""[A-Za-z]""")
    private val HEX_COLOR_REGEX = Regex("""^[0-9a-fA-F]{6}$|^[0-9a-fA-F]{8}$""")

    /**
     * Normalize any hashtag input ("#GPT", "gpt", " #Tech_AI ") into canonical lowercase key ("gpt", "tech_ai").
     * Returns empty string if invalid.
     */
    fun normalizeHashtag(raw: String): String {
        val cleaned = raw.trim().removePrefix("#").trim()
        if (cleaned.isEmpty() || cleaned.length > 64) return ""
        if (!cleaned.all { it.isLetterOrDigit() || it == '_' }) return ""
        if (!HAS_LETTER_REGEX.containsMatchIn(cleaned)) return ""
        return cleaned.lowercase(Locale.ROOT)
    }

    /**
     * Normalize a username ("@JohnDoe", "johndoe") into lowercase handle without leading '@'.
     */
    fun normalizeUsername(raw: String): String {
        return raw.trim().removePrefix("@").trim().lowercase(Locale.ROOT)
    }

    /**
     * Derive a clean @handle string (without '@') for inserting a mention of a User.
     */
    fun resolveMentionHandle(user: User): String {
        val fromUsername = user.username
            .trim()
            .removePrefix("@")
            .replace(Regex("""[^A-Za-z0-9_.\-]"""), "")
            .trim('.')
        if (fromUsername.isNotBlank()) return fromUsername

        val fromName = user.name
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), "_")
            .replace(Regex("""[^a-z0-9_]"""), "")
        return fromName.ifBlank { "user${user.id}" }
    }

    /**
     * Find all valid, non-overlapping hashtag and mention token spans in text, sorted by start offset.
     */
    fun findAllTokens(text: String): List<SocialTokenSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<SocialTokenSpan>()

        for (match in HASHTAG_REGEX.findAll(text)) {
            val tagBody = match.groupValues[1]
            if (!HAS_LETTER_REGEX.containsMatchIn(tagBody)) continue
            // Skip common CSS 6/8-char hex color codes unless preceded by non-color context;
            // only filter when all hex chars AND preceded by ':' or '='
            val startIdx = match.range.first
            val prevNonSpace = text.substring(0, startIdx).trimEnd().lastOrNull()
            if (HEX_COLOR_REGEX.matches(tagBody) && (prevNonSpace == ':' || prevNonSpace == '=')) {
                continue
            }
            spans.add(
                SocialTokenSpan(
                    type = SocialTokenType.HASHTAG,
                    start = match.range.first,
                    end = match.range.last + 1,
                    rawText = match.value,
                    normalizedValue = tagBody.lowercase(Locale.ROOT)
                )
            )
        }

        for (match in MENTION_REGEX.findAll(text)) {
            val handle = match.groupValues[1]
            val endExclusive = match.range.last + 1
            // Guard against email domains (e.g. name@domain.com)
            if (match.range.first > 0 && text[match.range.first - 1].let { it.isLetterOrDigit() || it == '+' || it == '-' }) {
                continue
            }
            spans.add(
                SocialTokenSpan(
                    type = SocialTokenType.MENTION,
                    start = match.range.first,
                    end = endExclusive,
                    rawText = match.value,
                    normalizedValue = handle.lowercase(Locale.ROOT)
                )
            )
        }

        if (spans.size <= 1) return spans
        spans.sortBy { it.start }

        // Remove any overlapping tokens (keep earlier span)
        val nonOverlapping = mutableListOf<SocialTokenSpan>()
        var lastEnd = -1
        for (span in spans) {
            if (span.start >= lastEnd) {
                nonOverlapping.add(span)
                lastEnd = span.end
            }
        }
        return nonOverlapping
    }

    /**
     * Extract unique canonical lowercase hashtags (without '#') preserving order of first appearance.
     */
    fun extractHashtags(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return findAllTokens(text)
            .filter { it.type == SocialTokenType.HASHTAG }
            .map { it.normalizedValue }
            .distinct()
    }

    /**
     * Check whether text contains a specific canonical hashtag.
     */
    fun containsHashtag(text: String?, canonicalTag: String): Boolean {
        if (text.isNullOrBlank() || canonicalTag.isBlank()) return false
        val target = normalizeHashtag(canonicalTag)
        if (target.isBlank()) return false
        return extractHashtags(text).any { it == target }
    }

    /**
     * Extract unique normalized mention handles (without '@') preserving order of first appearance.
     */
    fun extractMentionUsernames(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return findAllTokens(text)
            .filter { it.type == SocialTokenType.MENTION }
            .map { it.normalizedValue }
            .distinct()
    }

    /**
     * Resolve all @mentions in text to real user IDs using both explicit autocomplete selections
     * and the known registered user directory.
     */
    fun resolveMentionedUserIds(
        text: String,
        knownUsers: List<User>,
        selectedHandleToUserId: Map<String, Long> = emptyMap(),
        excludeUserId: Long? = null
    ): List<Long> {
        val handles = extractMentionUsernames(text)
        if (handles.isEmpty()) return emptyList()

        val resolvedIds = LinkedHashSet<Long>()
        for (handle in handles) {
            val explicitId = selectedHandleToUserId[handle]
            if (explicitId != null && explicitId > 0L) {
                if (excludeUserId == null || explicitId != excludeUserId) {
                    resolvedIds.add(explicitId)
                }
                continue
            }
            val matchedUser = findUserByMentionHandle(handle, knownUsers)
            if (matchedUser != null && matchedUser.id > 0L) {
                if (excludeUserId == null || matchedUser.id != excludeUserId) {
                    resolvedIds.add(matchedUser.id)
                }
            }
        }
        return resolvedIds.toList()
    }

    /**
     * Find a real registered User matching a mention handle (exact username match first,
     * then derived handle / spaceless name match).
     */
    fun findUserByMentionHandle(rawHandle: String, users: List<User>): User? {
        val target = normalizeUsername(rawHandle)
        if (target.isBlank()) return null

        // 1. Exact username match
        users.firstOrNull { normalizeUsername(it.username) == target }?.let { return it }
        // 2. Exact derived mention handle match
        users.firstOrNull { resolveMentionHandle(it).lowercase(Locale.ROOT) == target }?.let { return it }
        // 3. Exact display name match (ignoring spaces/underscores)
        val compactTarget = target.replace("_", "").replace(".", "").replace("-", "")
        users.firstOrNull {
            val compactName = it.name.trim().lowercase(Locale.ROOT).replace(Regex("""[\s_.\-]+"""), "")
            compactName.isNotBlank() && compactName == compactTarget
        }?.let { return it }

        // 4. First-name exact match fallback (e.g. @Jastin matching "Jastin Mrema")
        return users.firstOrNull {
            val firstName = it.name.trim().split(Regex("""\s+""")).firstOrNull()
                ?.lowercase(Locale.ROOT)
                ?.replace(Regex("""[^a-z0-9]"""), "")
                .orEmpty()
            firstName.isNotBlank() && firstName == compactTarget
        }
    }

    /**
     * Detect if the user is currently typing an @mention at [cursorIndex].
     */
    fun detectActiveMentionQuery(text: String, cursorIndex: Int): ActiveMentionQuery? {
        if (text.isEmpty() || cursorIndex <= 0) return null
        val safeCursor = cursorIndex.coerceIn(0, text.length)
        val prefix = text.substring(0, safeCursor)
        val match = ACTIVE_MENTION_REGEX.find(prefix) ?: return null
        val query = match.groupValues[1]
        val atIndex = prefix.lastIndexOf('@')
        if (atIndex < 0) return null
        return ActiveMentionQuery(
            startIndex = atIndex,
            endIndex = safeCursor,
            query = query
        )
    }

    /**
     * Replace the active @mention token with `@handle ` and return Pair(updatedText, newCursorIndex).
     */
    fun insertMention(
        text: String,
        token: ActiveMentionQuery,
        user: User
    ): Pair<String, Int> {
        val handle = resolveMentionHandle(user)
        val replacement = "@$handle "
        val safeStart = token.startIndex.coerceIn(0, text.length)
        val safeEnd = token.endIndex.coerceIn(safeStart, text.length)
        val before = text.substring(0, safeStart)
        val after = text.substring(safeEnd).let { rest ->
            if (rest.startsWith(" ")) rest.substring(1) else rest
        }
        val updated = before + replacement + after
        val newCursor = (before.length + replacement.length).coerceAtMost(updated.length)
        return updated to newCursor
    }

    /**
     * Check whether a Post is publicly accessible to the current user (privacy-respecting filter
     * for Hashtag pages & Search).
     */
    fun isPostPubliclyAccessible(
        post: Post,
        currentUserId: Long,
        groups: List<Group>,
        hiddenPostIds: Set<Long> = emptySet(),
        blockedUserIds: Set<Long> = emptySet()
    ): Boolean {
        if (post.id in hiddenPostIds) return false
        if (post.author.id in blockedUserIds) return false

        val gid = post.groupId
        if (gid != null && gid > 0L) {
            val group = groups.firstOrNull { it.id == gid }
            if (group != null && group.isPrivate && !group.isMember) {
                return false
            }
        }
        return true
    }

    /**
     * Convert a GroupPost into a full Post object so Hashtag pages can render it using the
     * exact same FeedScreen WebPostCard.
     */
    fun groupPostToFeedPost(groupPost: GroupPost, group: Group): Post {
        val allUrls = buildList {
            addAll(groupPost.imageUrls.filter { it.isNotBlank() })
            groupPost.videoUrl?.takeIf { it.isNotBlank() && it !in this }?.let { add(it) }
        }
        val allTypes = allUrls.map { url ->
            if (url == groupPost.videoUrl || PostsApiService.isValidVideoUrl(url)) "video" else "image"
        }
        return Post(
            id = groupPost.id,
            author = groupPost.author,
            content = groupPost.content,
            mediaUrl = allUrls.firstOrNull(),
            mediaUrls = allUrls,
            mediaTypes = allTypes,
            mediaType = allTypes.firstOrNull(),
            videoUrl = groupPost.videoUrl?.takeIf { it.isNotBlank() }
                ?: allUrls.firstOrNull { PostsApiService.isValidVideoUrl(it) },
            timestamp = groupPost.createdAt,
            likesCount = groupPost.likesCount,
            commentsCount = groupPost.commentsCount,
            sharesCount = groupPost.sharesCount,
            isLiked = groupPost.isLiked,
            isSaved = groupPost.isSaved,
            myReaction = groupPost.myReaction,
            location = groupPost.location,
            backgroundStyle = groupPost.backgroundStyle,
            postType = "group_post",
            groupId = group.id,
            groupName = group.name,
            groupImageUrl = group.profileImageUrl.ifBlank { group.coverImageUrl },
            jobTitle = groupPost.jobTitle,
            company = groupPost.company,
            jobType = groupPost.jobType,
            salary = groupPost.salary,
            applicationValue = groupPost.applicationValue,
            comments = groupPost.comments,
            createdAt = groupPost.createdAt,
            userId = groupPost.author.id
        )
    }

    /**
     * Dynamically aggregate deduplicated, case-normalized hashtag summaries from real posts,
     * accessible group posts, and cached comments/discussions. Never uses hardcoded tags.
     */
    fun buildHashtagSummaries(
        posts: List<Post>,
        groupPostsByGroup: Map<Long, List<GroupPost>>,
        groups: List<Group>,
        currentUserId: Long,
        hiddenPostIds: Set<Long> = emptySet(),
        blockedUserIds: Set<Long> = emptySet(),
        queryFilter: String = ""
    ): List<HashtagSummary> {
        data class MutableAcc(
            val canonical: String,
            val casingCounts: MutableMap<String, Int> = mutableMapOf(),
            val postIds: MutableSet<String> = mutableSetOf(),
            val discussionIds: MutableSet<Long> = mutableSetOf(),
            var engagement: Int = 0
        )

        val accMap = linkedMapOf<String, MutableAcc>()

        fun recordTag(rawTagWithHash: String, postKey: String? = null, discussionId: Long? = null, engagementDelta: Int = 0) {
            val rawBody = rawTagWithHash.removePrefix("#")
            val canonical = normalizeHashtag(rawBody)
            if (canonical.isBlank()) return
            val acc = accMap.getOrPut(canonical) { MutableAcc(canonical) }
            acc.casingCounts[rawBody] = (acc.casingCounts[rawBody] ?: 0) + 1
            if (postKey != null && acc.postIds.add(postKey)) {
                acc.engagement += engagementDelta
            }
            if (discussionId != null && acc.discussionIds.add(discussionId)) {
                acc.engagement += engagementDelta
            }
        }

        // 1. Scan public feed posts + embedded comments & replies
        for (post in posts) {
            if (!isPostPubliclyAccessible(post, currentUserId, groups, hiddenPostIds, blockedUserIds)) continue
            val engagement = post.likesCount + post.commentsCount * 2 + post.sharesCount * 2
            val postKey = "${post.postType}:${post.id}"
            for (token in findAllTokens(post.content)) {
                if (token.type == SocialTokenType.HASHTAG) {
                    recordTag(token.rawText, postKey = postKey, engagementDelta = engagement)
                }
            }
            post.sharedPost?.let { shared ->
                for (token in findAllTokens(shared.content)) {
                    if (token.type == SocialTokenType.HASHTAG) {
                        recordTag(token.rawText, postKey = postKey, engagementDelta = engagement)
                    }
                }
            }
            for (comment in post.comments) {
                if (comment.isHidden || comment.author.id in blockedUserIds) continue
                for (token in findAllTokens(comment.text)) {
                    if (token.type == SocialTokenType.HASHTAG) {
                        recordTag(token.rawText, discussionId = comment.id, engagementDelta = comment.likesCount + 1)
                    }
                }
            }
        }

        // 2. Scan accessible group posts & their comments
        for ((groupId, gPosts) in groupPostsByGroup) {
            val group = groups.firstOrNull { it.id == groupId } ?: continue
            if (group.isPrivate && !group.isMember) continue
            for (gp in gPosts) {
                if (gp.author.id in blockedUserIds) continue
                val engagement = gp.likesCount + gp.commentsCount * 2 + gp.sharesCount * 2
                val postKey = "group_post:${gp.id}"
                for (token in findAllTokens(gp.content)) {
                    if (token.type == SocialTokenType.HASHTAG) {
                        recordTag(token.rawText, postKey = postKey, engagementDelta = engagement)
                    }
                }
                for (comment in gp.comments) {
                    if (comment.isHidden || comment.author.id in blockedUserIds) continue
                    for (token in findAllTokens(comment.text)) {
                        if (token.type == SocialTokenType.HASHTAG) {
                            recordTag(token.rawText, discussionId = comment.id, engagementDelta = comment.likesCount + 1)
                        }
                    }
                }
            }
        }

        val cleanFilter = queryFilter.trim().removePrefix("#").lowercase(Locale.ROOT)
        return accMap.values
            .filter { acc ->
                cleanFilter.isBlank() || acc.canonical.contains(cleanFilter)
            }
            .map { acc ->
                // Prefer most common casing, favoring mixed/uppercase (e.g. "GPT" or "Technology") on tie
                val bestDisplay = acc.casingCounts.entries
                    .sortedWith(
                        compareByDescending<Map.Entry<String, Int>> { it.value }
                            .thenByDescending { entry -> entry.key.count { it.isUpperCase() } }
                    )
                    .firstOrNull()?.key ?: acc.canonical
                HashtagSummary(
                    canonicalTag = acc.canonical,
                    displayTag = bestDisplay,
                    postsCount = acc.postIds.size,
                    discussionsCount = acc.discussionIds.size,
                    totalEngagement = acc.engagement
                )
            }
            .sortedWith(
                compareByDescending<HashtagSummary> { it.canonicalTag == cleanFilter }
                    .thenByDescending { it.canonicalTag.startsWith(cleanFilter) && cleanFilter.isNotBlank() }
                    .thenByDescending { it.totalCount }
                    .thenByDescending { it.totalEngagement }
            )
    }

    /**
     * Collect all discussions/comments/replies mentioning a canonical hashtag across accessible posts.
     */
    fun findDiscussionsForHashtag(
        canonicalTag: String,
        posts: List<Post>,
        groupPostsByGroup: Map<Long, List<GroupPost>>,
        groups: List<Group>,
        currentUserId: Long,
        hiddenPostIds: Set<Long> = emptySet(),
        blockedUserIds: Set<Long> = emptySet()
    ): List<HashtagDiscussionItem> {
        val target = normalizeHashtag(canonicalTag)
        if (target.isBlank()) return emptyList()

        val items = mutableListOf<HashtagDiscussionItem>()
        val seenCommentIds = HashSet<Long>()

        fun scanPostComments(post: Post, comments: List<Comment>) {
            for (comment in comments) {
                if (comment.isHidden || comment.author.id in blockedUserIds) continue
                if (containsHashtag(comment.text, target) && seenCommentIds.add(comment.id)) {
                    items.add(
                        HashtagDiscussionItem(
                            commentId = comment.id,
                            parentPost = post,
                            comment = comment,
                            isReply = (comment.parentCommentId ?: 0L) > 0L
                        )
                    )
                }
            }
        }

        for (post in posts) {
            if (!isPostPubliclyAccessible(post, currentUserId, groups, hiddenPostIds, blockedUserIds)) continue
            val itemType = CommentsCache.resolveItemType(post)
            val cached = CommentsCache.getCachedComments(itemType, post.id)
            val mergedComments = ((cached ?: emptyList()) + post.comments).distinctBy { it.id }
            scanPostComments(post, mergedComments)
        }

        for ((groupId, gPosts) in groupPostsByGroup) {
            val group = groups.firstOrNull { it.id == groupId } ?: continue
            if (group.isPrivate && !group.isMember) continue
            for (gp in gPosts) {
                if (gp.author.id in blockedUserIds) continue
                val feedPost = groupPostToFeedPost(gp, group)
                val cached = CommentsCache.getCachedComments("group_post", gp.id)
                val mergedComments = ((cached ?: emptyList()) + gp.comments).distinctBy { it.id }
                scanPostComments(feedPost, mergedComments)
            }
        }

        return items
    }
}
