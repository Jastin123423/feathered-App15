package com.unera.social.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.concurrent.ConcurrentHashMap

/**
 * Deterministic variable-spacing ad mixer matching web `utils/adMixer.ts`.
 * Weaves sponsored ads into organic items using spacing pattern [4, 6, 5, 7, 5, 6, 4, 7]
 * with an initial offset of 2 organic items, ensuring two ads are never adjacent.
 */
object AdMixer {
    val DEFAULT_SPACING_PATTERN: List<Int> = listOf(4, 6, 5, 7, 5, 6, 4, 7)

    sealed class MixedItem<out T, out A> {
        data class Organic<T>(val item: T, val organicIndex: Int) : MixedItem<T, Nothing>()
        data class Sponsored<A>(val ad: A, val slotIndex: Int) : MixedItem<Nothing, A>()
    }

    fun <T, A> mixOrganicAndSponsored(
        organic: List<T>,
        ads: List<A>,
        minSpacing: Int = 4,
        maxSpacing: Int = 7,
        initialOffset: Int = 2,
        adKeySelector: ((A) -> Any?)? = null
    ): List<MixedItem<T, A>> {
        if (organic.isEmpty()) return emptyList()
        val uniqueAds = if (adKeySelector != null) {
            val seen = LinkedHashSet<Any?>()
            ads.filter { ad ->
                val key = adKeySelector(ad)
                key == null || seen.add(key)
            }
        } else {
            ads
        }
        if (uniqueAds.isEmpty()) {
            return organic.mapIndexed { idx, item -> MixedItem.Organic(item, idx) }
        }

        val safeMin = minSpacing.coerceAtLeast(1)
        val safeMax = maxSpacing.coerceAtLeast(safeMin)
        val safeInitial = initialOffset.coerceAtLeast(1)

        val result = ArrayList<MixedItem<T, A>>(organic.size + (organic.size / safeMin) + 1)
        var nextAdAfterOrganicCount = safeInitial
        var patternIndex = 0
        var adIndex = 0
        var slotIndex = 0

        organic.forEachIndexed { idx, item ->
            result.add(MixedItem.Organic(item, idx))
            val organicSeen = idx + 1
            if (organicSeen == nextAdAfterOrganicCount) {
                val ad = uniqueAds[adIndex % uniqueAds.size]
                result.add(MixedItem.Sponsored(ad, slotIndex))
                adIndex++
                slotIndex++
                val step = DEFAULT_SPACING_PATTERN[patternIndex % DEFAULT_SPACING_PATTERN.size]
                    .coerceIn(safeMin, safeMax)
                patternIndex++
                nextAdAfterOrganicCount += step
            }
        }
        return result
    }
}

sealed class AdContactAction {
    data class Dial(val phoneNumber: String, val uriString: String) : AdContactAction()
    data class Email(val emailAddress: String, val uriString: String) : AdContactAction()
    data class OpenUrl(val normalizedUrl: String) : AdContactAction()
    data object None : AdContactAction()
}

/**
 * Normalizes ad click destinations and parses raw JSON-stringified media lists returned
 * by GET /api/ads/feeds (pure Kotlin so JVM unit tests run without android.org.json).
 */
object AdActionUtils {
    fun normalizeExternalUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("tel:") ||
            lower.startsWith("mailto:")
        ) {
            return trimmed
        }
        return "https://$trimmed"
    }

    fun resolveContactAction(
        contactType: String?,
        destinationUrl: String?,
        phoneNumber: String?,
        emailAddress: String?
    ): AdContactAction {
        val type = contactType?.trim()?.lowercase().orEmpty()
        val cleanPhone = phoneNumber?.trim().orEmpty()
        val cleanEmail = emailAddress?.trim().orEmpty()
        val cleanUrl = destinationUrl?.trim().orEmpty()

        fun buildDial(rawPhone: String): AdContactAction.Dial {
            val digits = rawPhone.removePrefix("tel:").trim()
            return AdContactAction.Dial(digits, "tel:$digits")
        }

        fun buildEmail(rawEmail: String): AdContactAction.Email {
            val addr = rawEmail.removePrefix("mailto:").trim()
            return AdContactAction.Email(addr, "mailto:$addr")
        }

        // Explicit contact_type priority
        when (type) {
            "phone" -> if (cleanPhone.isNotBlank()) return buildDial(cleanPhone)
            "email" -> if (cleanEmail.isNotBlank()) return buildEmail(cleanEmail)
            "link" -> if (cleanUrl.isNotBlank()) {
                val lower = cleanUrl.lowercase()
                if (lower.startsWith("tel:")) return buildDial(cleanUrl)
                if (lower.startsWith("mailto:")) return buildEmail(cleanUrl)
                return AdContactAction.OpenUrl(normalizeExternalUrl(cleanUrl))
            }
        }

        // Fallback priority matching backend push.ts (phone -> email -> link)
        if (cleanPhone.isNotBlank()) return buildDial(cleanPhone)
        if (cleanEmail.isNotBlank()) return buildEmail(cleanEmail)
        if (cleanUrl.isNotBlank()) {
            val lower = cleanUrl.lowercase()
            if (lower.startsWith("tel:")) return buildDial(cleanUrl)
            if (lower.startsWith("mailto:")) return buildEmail(cleanUrl)
            return AdContactAction.OpenUrl(normalizeExternalUrl(cleanUrl))
        }
        return AdContactAction.None
    }

    fun openAdAction(
        context: Context,
        contactType: String?,
        destinationUrl: String?,
        phoneNumber: String?,
        emailAddress: String?
    ): Boolean {
        val action = resolveContactAction(contactType, destinationUrl, phoneNumber, emailAddress)
        return try {
            val intent = when (action) {
                is AdContactAction.Dial -> Intent(Intent.ACTION_DIAL, Uri.parse(action.uriString))
                is AdContactAction.Email -> Intent(Intent.ACTION_SENDTO, Uri.parse(action.uriString))
                is AdContactAction.OpenUrl -> Intent(Intent.ACTION_VIEW, Uri.parse(action.normalizedUrl))
                AdContactAction.None -> return false
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Parses a raw JSON-stringified string array such as `["https://a.jpg","https://b.jpg"]`
     * returned by `GET /api/ads/feeds` (or a single direct URL/type string).
     */
    fun parseStringifiedList(raw: String?): List<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true) || trimmed == "[]") {
            return emptyList()
        }
        if (!trimmed.startsWith("[")) {
            return listOf(trimmed)
        }
        val items = mutableListOf<String>()
        var i = 1
        val n = trimmed.length
        while (i < n) {
            while (i < n && (trimmed[i].isWhitespace() || trimmed[i] == ',' || trimmed[i] == ']')) {
                i++
            }
            if (i >= n) break
            if (trimmed[i] == '"') {
                i++
                val sb = StringBuilder()
                while (i < n) {
                    val c = trimmed[i]
                    if (c == '\\' && i + 1 < n) {
                        val next = trimmed[i + 1]
                        when (next) {
                            '"', '\\', '/' -> sb.append(next)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> sb.append(next)
                        }
                        i += 2
                    } else if (c == '"') {
                        i++
                        break
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                val value = sb.toString().trim()
                if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                    items.add(value)
                }
            } else {
                val start = i
                while (i < n && trimmed[i] != ',' && trimmed[i] != ']') {
                    i++
                }
                val token = trimmed.substring(start, i).trim().trim('"')
                if (token.isNotEmpty() && !token.equals("null", ignoreCase = true)) {
                    items.add(token)
                }
            }
        }
        return items
    }
}

/**
 * In-memory session deduplication for ad analytics tracking so:
 * - POST /api/ads/impression fires at most once per (surface, adId) per session
 *   (backend already increments BOTH impressions and views on /impression).
 * - POST /api/ads/view fires ONLY on deliberate video playback or media inspection,
 *   never simultaneously with /impression on card mount.
 */
object AdSessionTracker {
    private val recordedImpressions = ConcurrentHashMap.newKeySet<String>()
    private val recordedViews = ConcurrentHashMap.newKeySet<String>()

    fun shouldRecordImpression(surface: String, adId: Long): Boolean {
        if (adId <= 0L) return false
        return recordedImpressions.add("${surface.trim().lowercase()}:$adId")
    }

    fun shouldRecordView(surface: String, adId: Long): Boolean {
        if (adId <= 0L) return false
        return recordedViews.add("${surface.trim().lowercase()}:$adId")
    }

    fun reset() {
        recordedImpressions.clear()
        recordedViews.clear()
    }
}
