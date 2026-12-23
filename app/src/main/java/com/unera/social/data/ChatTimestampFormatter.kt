package com.unera.social.data

import java.text.SimpleDateFormat
import java.util.*

/**
 * Formatter for chat messages, chat list timestamps, and recipient "Last seen" status.
 * Uses human-friendly relative ages (now, 5m, 1 hour, 2 days, 1 week, 1 month, 1 year, etc.).
 */
object ChatTimestampFormatter {

    fun nowIsoUtc(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date())
    }

    /**
     * Formats any message / conversation timestamp into a relative age:
     * now, 1m..59m, 1 hour, 2 hours..23 hours, 1 day, 2 days..6 days,
     * 1 week, 2 weeks..4 weeks, 1 month, 2 months..11 months, 1 year, 2 years...
     */
    fun format(raw: String?, nowMs: Long = System.currentTimeMillis()): String {
        return formatMessageAge(raw, nowMs)
    }

    fun formatMessageAge(raw: String?, nowMs: Long = System.currentTimeMillis()): String {
        if (raw.isNullOrBlank()) return "now"
        val trimmed = raw.trim()

        if (trimmed.equals("now", ignoreCase = true) || trimmed.equals("Just now", ignoreCase = true)) {
            return "now"
        }

        val parsedMs = parseTimestampMillis(trimmed, nowMs)
        if (parsedMs != null) {
            val diffMs = (nowMs - parsedMs).coerceAtLeast(0L)
            return formatRelativeDuration(diffMs, nowLabel = "now")
        }

        normalizeRelativeText(trimmed)?.let { return it }
        return "now"
    }

    /**
     * Formats a recipient's last seen timestamp into:
     * "Last seen just now", "Last seen 5m ago", "Last seen 1 hour ago",
     * "Last seen 2 days ago", "Last seen 1 week ago", "Last seen 1 month ago", etc.
     */
    fun formatLastSeen(raw: String?, nowMs: Long = System.currentTimeMillis()): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace(Regex("^last\\s+seen\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isBlank() || cleaned.equals("null", ignoreCase = true)) return null

        if (cleaned.equals("now", ignoreCase = true) || cleaned.equals("just now", ignoreCase = true)) {
            return "Last seen just now"
        }

        val parsedMs = parseTimestampMillis(cleaned, nowMs)
        if (parsedMs != null) {
            val diffMs = (nowMs - parsedMs).coerceAtLeast(0L)
            if (diffMs < 60_000L) return "Last seen just now"
            val duration = formatRelativeDuration(diffMs, nowLabel = "just now")
            return "Last seen $duration ago"
        }

        val strippedAgo = cleaned.replace(Regex("\\s+ago$", RegexOption.IGNORE_CASE), "").trim()
        normalizeRelativeText(strippedAgo)?.let { normalized ->
            return if (normalized == "now") "Last seen just now" else "Last seen $normalized ago"
        }

        return if (cleaned.endsWith("ago", ignoreCase = true)) {
            "Last seen $cleaned"
        } else {
            "Last seen $cleaned"
        }
    }

    private fun formatRelativeDuration(diffMs: Long, nowLabel: String): String {
        val totalMinutes = diffMs / 60_000L
        if (totalMinutes < 1L) return nowLabel
        if (totalMinutes < 60L) return "${totalMinutes}m"

        val totalHours = totalMinutes / 60L
        if (totalHours < 24L) {
            return if (totalHours == 1L) "1 hour" else "$totalHours hours"
        }

        val totalDays = totalHours / 24L
        if (totalDays < 7L) {
            return if (totalDays == 1L) "1 day" else "$totalDays days"
        }

        if (totalDays < 30L) {
            val weeks = (totalDays / 7L).coerceAtLeast(1L)
            return if (weeks == 1L) "1 week" else "$weeks weeks"
        }

        if (totalDays < 365L) {
            val months = (totalDays / 30L).coerceAtLeast(1L)
            return if (months == 1L) "1 month" else "$months months"
        }

        val years = (totalDays / 365L).coerceAtLeast(1L)
        return if (years == 1L) "1 year" else "$years years"
    }

    private fun normalizeRelativeText(text: String): String? {
        val compact = text.trim()
        if (compact.equals("now", ignoreCase = true) || compact.equals("just now", ignoreCase = true)) {
            return "now"
        }
        val match = Regex(
            "^(\\d+)\\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|mon|month|months|y|yr|yrs|year|years)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(compact) ?: return null

        val value = match.groupValues[1].toLongOrNull() ?: return null
        val unit = match.groupValues[2].lowercase(Locale.US)
        return when {
            unit.startsWith("s") -> "now"
            unit == "m" || unit.startsWith("min") -> "${value}m"
            unit.startsWith("h") -> if (value == 1L) "1 hour" else "$value hours"
            unit.startsWith("d") -> if (value == 1L) "1 day" else "$value days"
            unit.startsWith("w") -> if (value == 1L) "1 week" else "$value weeks"
            unit.startsWith("mo") -> if (value == 1L) "1 month" else "$value months"
            unit.startsWith("y") -> if (value == 1L) "1 year" else "$value years"
            else -> null
        }
    }

    fun parseTimestampMillis(raw: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()

        // Numeric epoch (seconds or milliseconds, integer or decimal)
        val numeric = trimmed.toDoubleOrNull()
        if (numeric != null) {
            val asLong = numeric.toLong()
            return when {
                asLong > 100_000_000_000L -> asLong
                asLong > 1_000_000_000L -> asLong * 1000L
                else -> null
            }
        }

        // Normalize fractional seconds beyond 3 digits (e.g. microseconds .123456 -> .123)
        // and ISO timezone offset (+03:00 -> +0300) for SimpleDateFormat compatibility across API levels
        val normalized = trimmed
            .replace(Regex("(\\.\\d{3})\\d+"), "$1")
            .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")

        val utcPatterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd HH:mm:ss.SSSZ",
            "yyyy-MM-dd HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss.SSS",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )

        for (pattern in utcPatterns) {
            try {
                val hasExplicitTz = pattern.endsWith("'Z'") || pattern.endsWith("Z")
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(normalized)
                if (parsed != null) {
                    // For timezone-less SQL strings, if UTC parsing puts it meaningfully in the future
                    // relative to local clock, retry using local timezone.
                    if (!hasExplicitTz && parsed.time > nowMs + 5 * 60_000L) {
                        val localSdf = SimpleDateFormat(pattern, Locale.US).apply {
                            isLenient = false
                            timeZone = TimeZone.getDefault()
                        }
                        val localParsed = runCatching { localSdf.parse(normalized) }.getOrNull()
                        if (localParsed != null && localParsed.time <= nowMs + 5 * 60_000L) {
                            return localParsed.time
                        }
                    }
                    return parsed.time
                }
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }
}
