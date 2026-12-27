package com.unera.social.ui.components

import com.unera.social.model.ChatMessage

/**
 * Pure helper utilities for chat message visibility, call log sanitization,
 * and standalone 3D animated reaction emoji extraction.
 */
object ChatMessageUtils {

    private val CALL_EMOJI_REGEX = Regex("[📞🎥📹📵❌]+\\s*")
    private val PRODUCT_TAG_REGEX = Regex("\\[product:(\\d+)\\]")

    /**
     * Extracts a MarketPoint product ID from a chat message containing `[product:<id>]`.
     */
    fun extractProductId(raw: String): Long? {
        return PRODUCT_TAG_REGEX.find(raw)
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
    }

    /**
     * Removes `[product:<id>]` tags from display/preview text cleanly.
     */
    fun stripProductTag(raw: String): String {
        return PRODUCT_TAG_REGEX.replace(raw, "").replace(Regex("\\s{2,}"), " ").trim()
    }

    /**
     * When User A calls User B and User B misses or declines the call,
     * the missed call message is logged with senderId = User A (isMine == true for caller).
     * Only the callee who missed the call (!isMine) should see the missed call message.
     */
    fun shouldDisplayChatMessage(msg: ChatMessage): Boolean {
        return !(msg.isCallMessage && msg.isMissedCall && msg.isMine)
    }

    /**
     * Strips raw call emojis (e.g. 📞, 🎥) from call log strings so UI renders
     * crisp Material vector icons instead of emojis.
     */
    fun sanitizeCallMessageText(raw: String): String {
        return CALL_EMOJI_REGEX.replace(raw.trim(), "").trim()
    }

    fun isCallPreviewText(raw: String): Boolean {
        val cleaned = sanitizeCallMessageText(raw)
        return cleaned.equals("Missed voice call", ignoreCase = true) ||
            cleaned.equals("Missed video call", ignoreCase = true) ||
            cleaned.equals("Voice call", ignoreCase = true) ||
            cleaned.equals("Video call", ignoreCase = true) ||
            cleaned.contains("missed voice call", ignoreCase = true) ||
            cleaned.contains("missed video call", ignoreCase = true)
    }

    fun isMissedCallPreviewText(raw: String): Boolean {
        val cleaned = sanitizeCallMessageText(raw)
        return cleaned.contains("missed", ignoreCase = true) &&
            cleaned.contains("call", ignoreCase = true)
    }

    /**
     * Extracts 1 to 3 standalone 3D reaction emojis from a message when no other text is present.
     * Normalizes Unicode variation selector U+FE0F so both "❤️" and "❤" match cleanly.
     */
    fun extractStandaloneReactions(raw: String): List<FacebookReaction> {
        val normalized = raw
            .replace("\uFE0F", "")
            .replace("\u200D", "")
            .filterNot { it.isWhitespace() }
        if (normalized.isEmpty()) return emptyList()

        val sortedReactions = FACEBOOK_REACTIONS.map { reaction ->
            reaction to reaction.emoji.replace("\uFE0F", "")
        }.sortedByDescending { it.second.length }

        val matched = mutableListOf<FacebookReaction>()
        var idx = 0
        while (idx < normalized.length) {
            val found = sortedReactions.firstOrNull { (_, token) ->
                token.isNotEmpty() && normalized.startsWith(token, startIndex = idx)
            } ?: return emptyList()

            matched.add(found.first)
            if (matched.size > 3) return emptyList()
            idx += found.second.length
        }
        return matched
    }

    /**
     * Checks if a short text message contains only 1-3 standard Unicode emojis/symbols
     * (no letters or digits) so standalone non-reaction emojis can also render enlarged cleanly.
     */
    fun isStandaloneStandardEmojiText(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 16) return false
        var hasSymbolOrEmoji = false
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            val charCount = Character.charCount(cp)
            val type = Character.getType(cp)
            val isEmojiRange = cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0x2300..0x23FF ||
                type == Character.OTHER_SYMBOL.toInt()
            val isJoinerOrSelector = cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D ||
                cp in 0x1F3FB..0x1F3FF
            val isSpace = Character.isWhitespace(cp)

            if (isEmojiRange) {
                hasSymbolOrEmoji = true
            } else if (!isJoinerOrSelector && !isSpace) {
                return false
            }
            i += charCount
        }
        return hasSymbolOrEmoji
    }

    data class ConversationMergeResult(
        val conversations: List<com.unera.social.model.Conversation>,
        val remappedActiveConversationId: String?,
        val migratedIdPairs: Map<String, String>
    )

    /**
     * Merges freshly fetched server conversations with existing local state so that:
     * 1. Newly started local conversations (rawConversationId <= 0, e.g. "conv_99") are preserved
     *    across background polls even before the first message is sent.
     * 2. Once the server assigns a real numeric ID (e.g. "42") for that participant,
     *    activeConversationId and draft keys migrate seamlessly from "conv_99" -> "42"
     *    and local/optimistic messages are retained.
     */
    fun mergeConversationsPreservingPending(
        liveConversations: List<com.unera.social.model.Conversation>,
        existingConversations: List<com.unera.social.model.Conversation>,
        activeConversationId: String?,
        draftConversationIds: Set<String> = emptySet()
    ): ConversationMergeResult {
        val migratedIds = mutableMapOf<String, String>()
        var nextActiveId = activeConversationId

        val mergedLive = liveConversations.map { liveConv ->
            val match = existingConversations.find { ex ->
                ex.id == liveConv.id ||
                    (ex.rawConversationId > 0L && ex.rawConversationId == liveConv.rawConversationId) ||
                    (liveConv.participant.id > 0L && ex.participant.id == liveConv.participant.id)
            }
            if (match != null && match.id != liveConv.id) {
                migratedIds[match.id] = liveConv.id
                if (activeConversationId == match.id) {
                    nextActiveId = liveConv.id
                }
            }
            liveConv
        }

        val liveParticipantIds = mergedLive.mapNotNull { it.participant.id.takeIf { id -> id > 0L } }.toSet()
        val liveIds = mergedLive.map { it.id }.toSet()

        val pendingLocal = existingConversations.filter { ex ->
            val alreadyInLive = ex.id in liveIds ||
                (ex.participant.id > 0L && ex.participant.id in liveParticipantIds)
            if (alreadyInLive) return@filter false

            val isActive = ex.id == nextActiveId
            val isUnpersistedNewChat = ex.rawConversationId <= 0L &&
                (ex.id.startsWith("conv_") || ex.messages.isNotEmpty() || ex.id in draftConversationIds)
            isActive || isUnpersistedNewChat
        }

        val combined = (pendingLocal + mergedLive).distinctBy {
            if (it.participant.id > 0L) it.participant.id else it.id
        }

        return ConversationMergeResult(
            conversations = combined,
            remappedActiveConversationId = nextActiveId,
            migratedIdPairs = migratedIds
        )
    }

    fun findConversationByIdOrParticipant(
        conversations: List<com.unera.social.model.Conversation>,
        convId: String
    ): com.unera.social.model.Conversation? {
        conversations.find { it.id == convId }?.let { return it }
        val participantId = convId.removePrefix("conv_").toLongOrNull()
        if (participantId != null && participantId > 0L) {
            conversations.find { it.participant.id == participantId }?.let { return it }
        }
        return null
    }
}
