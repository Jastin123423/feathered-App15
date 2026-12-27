package com.unera.social.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.unera.social.R
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

/**
 * 3D Feeling / Activity definition matching FEATHERED's Facebook-style 3D reaction icons.
 */
data class PostFeelingOption(
    val id: String,
    val label: String,
    val emoji: String,
    @DrawableRes val drawableRes: Int,
    val isAnimatedGif: Boolean = false,
    val accentColor: Color = Color(0xFFF59E0B),
    val aliases: List<String> = emptyList()
) {
    /** Canonical wire value stored in Post.feeling for full backward compatibility. */
    val wireValue: String get() = "$label $emoji"
}

/**
 * Resolved feeling ready for UI display with its 3D emoji asset and clean display label
 * (without duplicate flat Unicode emoji).
 */
data class ParsedPostFeeling(
    val label: String,
    val option: PostFeelingOption
)

val POST_FEELING_OPTIONS: List<PostFeelingOption> = listOf(
    PostFeelingOption(
        id = "happy",
        label = "Happy",
        emoji = "😊",
        drawableRes = R.drawable.feeling_3d_happy,
        accentColor = Color(0xFFF59E0B),
        aliases = listOf("joy", "cheerful", "glad", "smiling", "smile", "good", "great")
    ),
    PostFeelingOption(
        id = "blessed",
        label = "Blessed",
        emoji = "✨",
        drawableRes = R.drawable.feeling_3d_blessed,
        accentColor = Color(0xFFEAB308),
        aliases = listOf("angelic", "fortunate", "lucky", "😇")
    ),
    PostFeelingOption(
        id = "loved",
        label = "Loved",
        emoji = "❤️",
        drawableRes = R.drawable.reaction_love,
        isAnimatedGif = true,
        accentColor = Color(0xFFF43F5E),
        aliases = listOf("love", "in love", "lovely", "romantic", "😍", "❤")
    ),
    PostFeelingOption(
        id = "sad",
        label = "Sad",
        emoji = "😢",
        drawableRes = R.drawable.reaction_sad,
        isAnimatedGif = true,
        accentColor = Color(0xFF38BDF8),
        aliases = listOf("down", "crying", "heartbroken", "upset", "😭", "😔")
    ),
    PostFeelingOption(
        id = "excited",
        label = "Excited",
        emoji = "🤩",
        drawableRes = R.drawable.feeling_3d_excited,
        accentColor = Color(0xFFF97316),
        aliases = listOf("pumped", "thrilled", "hyped", "ecstatic", "🚀", "⭐")
    ),
    PostFeelingOption(
        id = "thankful",
        label = "Thankful",
        emoji = "🙏",
        drawableRes = R.drawable.feeling_3d_thankful,
        accentColor = Color(0xFF3B82F6),
        aliases = listOf("grateful", "appreciative", "gratitude")
    ),
    PostFeelingOption(
        id = "crazy",
        label = "Crazy",
        emoji = "😜",
        drawableRes = R.drawable.feeling_3d_crazy,
        accentColor = Color(0xFFEC4899),
        aliases = listOf("silly", "playful", "goofy", "wild", "🤪")
    ),
    PostFeelingOption(
        id = "tired",
        label = "Tired",
        emoji = "😴",
        drawableRes = R.drawable.feeling_3d_tired,
        accentColor = Color(0xFF60A5FA),
        aliases = listOf("sleepy", "exhausted", "drained", "yawning", "🥱")
    ),
    PostFeelingOption(
        id = "cool",
        label = "Cool",
        emoji = "😎",
        drawableRes = R.drawable.feeling_3d_cool,
        accentColor = Color(0xFF0EA5E9),
        aliases = listOf("confident", "awesome", "chill", "fresh")
    ),
    PostFeelingOption(
        id = "relaxed",
        label = "Relaxed",
        emoji = "😌",
        drawableRes = R.drawable.feeling_3d_relaxed,
        accentColor = Color(0xFF10B981),
        aliases = listOf("peaceful", "calm", "content", "serene")
    ),
    PostFeelingOption(
        id = "celebrating",
        label = "Celebrating",
        emoji = "🥳",
        drawableRes = R.drawable.feeling_3d_celebrating,
        accentColor = Color(0xFF8B5CF6),
        aliases = listOf("festive", "party", "partying", "🎉")
    ),
    PostFeelingOption(
        id = "laughing",
        label = "Laughing",
        emoji = "😆",
        drawableRes = R.drawable.reaction_haha,
        isAnimatedGif = true,
        accentColor = Color(0xFFFBBF24),
        aliases = listOf("haha", "joyful", "amused", "funny", "😂", "🤣")
    ),
    PostFeelingOption(
        id = "caring",
        label = "Caring",
        emoji = "🥰",
        drawableRes = R.drawable.reaction_care,
        isAnimatedGif = true,
        accentColor = Color(0xFFF59E0B),
        aliases = listOf("care", "adored", "warm", "supported")
    ),
    PostFeelingOption(
        id = "amazed",
        label = "Amazed",
        emoji = "😮",
        drawableRes = R.drawable.reaction_wow,
        isAnimatedGif = true,
        accentColor = Color(0xFFFBBF24),
        aliases = listOf("wow", "surprised", "shocked", "astonished", "😲")
    ),
    PostFeelingOption(
        id = "proud",
        label = "Proud",
        emoji = "👍",
        drawableRes = R.drawable.reaction_like,
        isAnimatedGif = true,
        accentColor = Color(0xFF1877F2),
        aliases = listOf("motivated", "accomplished", "winning", "like")
    ),
    PostFeelingOption(
        id = "angry",
        label = "Angry",
        emoji = "😡",
        drawableRes = R.drawable.reaction_angry,
        isAnimatedGif = true,
        accentColor = Color(0xFFEA580C),
        aliases = listOf("mad", "furious", "annoyed", "frustrated", "😠")
    )
)

/**
 * Parses a stored Post.feeling string (such as `"Happy 😊"`, `"Loved ❤️"`, `"feeling Excited 🚀"`,
 * or `"Cool"`) into its matching 3D feeling option and clean text label.
 */
fun resolvePostFeeling(raw: String?): ParsedPostFeeling? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true) || trimmed.equals("undefined", ignoreCase = true)) {
        return null
    }

    val withoutPrefix = trimmed
        .replace(Regex("^(is\\s+feeling|feeling)\\s+", RegexOption.IGNORE_CASE), "")
        .trim()
    if (withoutPrefix.isEmpty()) return null

    // Strip non-letter/digit emoji symbols to extract the clean readable word(s)
    val cleanLabel = withoutPrefix
        .replace(Regex("[\\p{So}\\p{Cn}\\uFE0F\\u200D]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    val lowerRaw = withoutPrefix.lowercase()
    val lowerClean = cleanLabel.lowercase()

    // 1. Exact id / label / emoji match
    val exactMatch = POST_FEELING_OPTIONS.firstOrNull { opt ->
        opt.id.equals(lowerClean, ignoreCase = true) ||
            opt.label.equals(lowerClean, ignoreCase = true) ||
            opt.wireValue.equals(withoutPrefix, ignoreCase = true) ||
            withoutPrefix.contains(opt.emoji)
    }
    if (exactMatch != null) {
        val displayLabel = cleanLabel.ifBlank { exactMatch.label }
        return ParsedPostFeeling(label = displayLabel, option = exactMatch)
    }

    // 2. Alias or substring match
    val aliasMatch = POST_FEELING_OPTIONS.firstOrNull { opt ->
        opt.aliases.any { alias ->
            lowerClean == alias || lowerRaw.contains(alias)
        } || (lowerClean.isNotBlank() && (lowerClean.contains(opt.id) || opt.label.lowercase().startsWith(lowerClean)))
    }
    if (aliasMatch != null) {
        val displayLabel = cleanLabel.ifBlank { aliasMatch.label }
        return ParsedPostFeeling(label = displayLabel, option = aliasMatch)
    }

    // 3. Fallback for custom server feelings: preserve custom label with our 3D happy icon
    val fallbackLabel = cleanLabel.ifBlank { withoutPrefix }
    return ParsedPostFeeling(label = fallbackLabel, option = POST_FEELING_OPTIONS.first())
}

/**
 * Renders a glossy 3D feeling emoji matching the exact 3D style of FEATHERED's Facebook reactions.
 * Supports both animated 3D GIF assets and crisp 3D rendered PNG assets.
 */
@Composable
fun Feeling3DIcon(
    feeling: PostFeelingOption,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
    gifLoader: ImageLoader = rememberReactionGifLoader()
) {
    val context = LocalContext.current
    val previewPainter = if (LocalInspectionMode.current && !feeling.isAnimatedGif) {
        painterResource(feeling.drawableRes)
    } else {
        null
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (feeling.isAnimatedGif) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(feeling.drawableRes)
                    .crossfade(true)
                    .build(),
                imageLoader = gifLoader,
                contentDescription = feeling.label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(feeling.drawableRes)
                    .crossfade(true)
                    .build(),
                contentDescription = feeling.label,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Inline feeling row for post headers and the Create Post composer:
 * renders `"is feeling [3D Emoji] Happy"` cleanly with zero flat Unicode fallback.
 */
@Composable
fun PostFeelingInlineRow(
    rawFeeling: String?,
    modifier: Modifier = Modifier,
    prefixText: String = "is feeling",
    iconSize: Dp = 20.dp,
    fontSize: TextUnit = 13.5.sp,
    prefixColor: Color = AppColors.textSecondary,
    labelColor: Color = AppColors.textPrimary
) {
    val parsed = resolvePostFeeling(rawFeeling) ?: return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Text(
            text = prefixText,
            fontSize = fontSize,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            color = prefixColor,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(5.dp))
        Feeling3DIcon(
            feeling = parsed.option,
            size = iconSize
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = parsed.label,
            fontSize = fontSize,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
