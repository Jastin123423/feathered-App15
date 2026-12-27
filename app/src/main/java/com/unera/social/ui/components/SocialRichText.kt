package com.unera.social.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unera.social.data.ActiveMentionQuery
import com.unera.social.data.LinkPreviewService
import com.unera.social.data.SocialEntityParser
import com.unera.social.data.SocialTokenType
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay

const val TAG_HASHTAG_ANNOTATION = "SOCIAL_HASHTAG"
const val TAG_MENTION_ANNOTATION = "SOCIAL_MENTION"
const val TAG_URL_ANNOTATION = "SOCIAL_URL"

private val INLINE_URL_REGEX = Regex("""(?i)\bhttps?://[^\s<>"{}|\\^`\[\]]+""")

/**
 * Ambient actions provided at root (MainActivity) so every post, group post, comment, reply,
 * and composer automatically supports clickable #hashtags, clickable @mentions, and live @mention search.
 */
data class SocialTextActions(
    val knownUsers: List<User> = emptyList(),
    val onHashtagClick: (canonicalTag: String) -> Unit = {},
    val onMentionClick: (username: String, userId: Long?) -> Unit = { _, _ -> },
    val searchUsersForMention: suspend (query: String) -> List<User> = { emptyList() }
)

val LocalSocialTextActions = compositionLocalOf { SocialTextActions() }

/**
 * Builds an AnnotatedString highlighting valid #hashtags and @mentions in the app's accent color
 * with clickable string annotations attached.
 */
fun buildSocialAnnotatedString(
    text: String,
    accentColor: Color,
    highlightWeight: FontWeight = FontWeight.SemiBold,
    underline: Boolean = false
): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    val tokens = SocialEntityParser.findAllTokens(text)
    val urlMatches = INLINE_URL_REGEX.findAll(text).mapNotNull { match ->
        val cleaned = LinkPreviewService.cleanExtractedUrl(match.value) ?: return@mapNotNull null
        if (!LinkPreviewService.isSafePublicHttpUrl(cleaned)) return@mapNotNull null
        val end = match.range.first + cleaned.length
        Triple(match.range.first, end, cleaned)
    }.toList()

    if (tokens.isEmpty() && urlMatches.isEmpty()) return AnnotatedString(text)

    return buildAnnotatedString {
        append(text)
        for ((start, end, url) in urlMatches) {
            addStyle(
                style = SpanStyle(
                    color = accentColor,
                    fontWeight = FontWeight.Medium,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                ),
                start = start,
                end = end
            )
            addStringAnnotation(
                tag = TAG_URL_ANNOTATION,
                annotation = url,
                start = start,
                end = end
            )
        }
        for (token in tokens) {
            // Skip hashtags/mentions that live inside a URL (e.g. URL anchors #section)
            val overlapsUrl = urlMatches.any { (uStart, uEnd, _) ->
                token.start < uEnd && token.end > uStart
            }
            if (overlapsUrl) continue
            val tag = when (token.type) {
                SocialTokenType.HASHTAG -> TAG_HASHTAG_ANNOTATION
                SocialTokenType.MENTION -> TAG_MENTION_ANNOTATION
            }
            addStyle(
                style = SpanStyle(
                    color = accentColor,
                    fontWeight = highlightWeight,
                    textDecoration = if (underline) androidx.compose.ui.text.style.TextDecoration.Underline else null
                ),
                start = token.start,
                end = token.end
            )
            addStringAnnotation(
                tag = tag,
                annotation = token.normalizedValue,
                start = token.start,
                end = token.end
            )
        }
    }
}

/**
 * VisualTransformation for TextField / OutlinedTextField that highlights #hashtags and @mentions
 * live in the app's accent color while preserving natural cursor movement and editing.
 */
class SocialTextVisualTransformation(
    private val accentColor: Color,
    private val highlightWeight: FontWeight = FontWeight.SemiBold
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = buildSocialAnnotatedString(
            text = text.text,
            accentColor = accentColor,
            highlightWeight = highlightWeight
        )
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

/**
 * SocialRichText
 *
 * Drop-in replacement for Text across posts, discussions, comments, and replies.
 * Recognizes #hashtags and @mentions, styles them in the app's accent color, and makes them
 * clickable while optionally supporting plain-text click and long-press callbacks.
 */
@Composable
fun SocialRichText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = AppColors.textBody,
    accentColor: Color = AppColors.primaryBlue,
    fontSize: TextUnit = 16.sp,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight = FontWeight.Normal,
    highlightWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily = InterFontFamily,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    onPlainTextClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    val socialActions = LocalSocialTextActions.current
    val directUrlOpener = LocalDirectUrlOpener.current
    val annotated = remember(text, accentColor, highlightWeight) {
        buildSocialAnnotatedString(
            text = text,
            accentColor = accentColor,
            highlightWeight = highlightWeight
        )
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val hasInteractiveSpans = remember(annotated) {
        annotated.getStringAnnotations(TAG_URL_ANNOTATION, 0, annotated.length).isNotEmpty() ||
            annotated.getStringAnnotations(TAG_HASHTAG_ANNOTATION, 0, annotated.length).isNotEmpty() ||
            annotated.getStringAnnotations(TAG_MENTION_ANNOTATION, 0, annotated.length).isNotEmpty()
    }

    val gestureModifier = if (hasInteractiveSpans || onPlainTextClick != null || onLongPress != null) {
        Modifier.scrollSafeTapGestures(
            annotated,
            socialActions,
            onPlainTextClick,
            onLongPress,
            onTap = { tapOffset ->
                val layout = layoutResult
                if (layout != null && hasInteractiveSpans) {
                    val charOffset = layout.getOffsetForPosition(tapOffset)
                    val urlSpan = annotated
                        .getStringAnnotations(TAG_URL_ANNOTATION, charOffset, charOffset)
                        .firstOrNull()
                    if (urlSpan != null && directUrlOpener != null) {
                        directUrlOpener(urlSpan.item)
                        return@scrollSafeTapGestures
                    }
                    val hashtag = annotated
                        .getStringAnnotations(TAG_HASHTAG_ANNOTATION, charOffset, charOffset)
                        .firstOrNull()
                    if (hashtag != null) {
                        socialActions.onHashtagClick(hashtag.item)
                        return@scrollSafeTapGestures
                    }
                    val mention = annotated
                        .getStringAnnotations(TAG_MENTION_ANNOTATION, charOffset, charOffset)
                        .firstOrNull()
                    if (mention != null) {
                        val matched = SocialEntityParser.findUserByMentionHandle(
                            mention.item,
                            socialActions.knownUsers
                        )
                        socialActions.onMentionClick(mention.item, matched?.id)
                        return@scrollSafeTapGestures
                    }
                }
                onPlainTextClick?.invoke()
            },
            onLongPress = if (onLongPress != null) {
                { onLongPress.invoke() }
            } else {
                null
            }
        )
    } else {
        Modifier
    }

    Text(
        text = annotated,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = overflow,
        style = style,
        onTextLayout = { result ->
            layoutResult = result
            onTextLayout?.invoke(result)
        },
        modifier = modifier.then(gestureModifier)
    )
}

/**
 * MentionAutocompletePanel
 *
 * Polished, keyboard-friendly autocomplete panel positioned directly next to the active text input.
 * Combines instant local matches with debounced (200ms) live database user search, displaying
 * profile photo, display name, verified badge, and @username.
 */
@Composable
fun MentionAutocompletePanel(
    activeMention: ActiveMentionQuery?,
    onSelectUser: (User) -> Unit,
    modifier: Modifier = Modifier,
    maxHeightDp: Int = 220
) {
    val socialActions = LocalSocialTextActions.current
    val query = activeMention?.query
    var suggestions by remember { mutableStateOf<List<User>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(query, socialActions.knownUsers) {
        if (query == null) {
            suggestions = emptyList()
            isLoading = false
            return@LaunchedEffect
        }

        val cleanLower = query.trim().lowercase()

        // 1. Immediate responsive local filter so the dropdown feels instant
        val localMatches = socialActions.knownUsers
            .distinctBy { it.id }
            .filter { user ->
                if (cleanLower.isBlank()) true
                else {
                    val handle = SocialEntityParser.resolveMentionHandle(user).lowercase()
                    user.name.lowercase().contains(cleanLower) ||
                        user.username.lowercase().removePrefix("@").contains(cleanLower) ||
                        handle.contains(cleanLower)
                }
            }
            .sortedWith(
                compareByDescending<User> {
                    val handle = SocialEntityParser.resolveMentionHandle(it).lowercase()
                    cleanLower.isNotEmpty() && (handle == cleanLower || it.username.lowercase().removePrefix("@") == cleanLower)
                }.thenByDescending {
                    val handle = SocialEntityParser.resolveMentionHandle(it).lowercase()
                    cleanLower.isNotEmpty() && (handle.startsWith(cleanLower) || it.name.lowercase().startsWith(cleanLower))
                }.thenByDescending { it.isVerified }
            )
            .take(10)

        suggestions = localMatches

        // 2. Debounced live database query to find any registered users not yet in local cache
        isLoading = true
        delay(200L)
        try {
            val remote = socialActions.searchUsersForMention(cleanLower)
            if (remote.isNotEmpty()) {
                val merged = (remote + localMatches)
                    .distinctBy { it.id }
                    .sortedWith(
                        compareByDescending<User> {
                            val handle = SocialEntityParser.resolveMentionHandle(it).lowercase()
                            cleanLower.isNotEmpty() && (handle == cleanLower || it.username.lowercase().removePrefix("@") == cleanLower)
                        }.thenByDescending {
                            val handle = SocialEntityParser.resolveMentionHandle(it).lowercase()
                            cleanLower.isNotEmpty() && (handle.startsWith(cleanLower) || it.name.lowercase().startsWith(cleanLower))
                        }.thenByDescending { it.isVerified }
                    )
                    .take(12)
                suggestions = merged
            }
        } catch (_: Exception) {
            // Keep localMatches cleanly on transient network issues
        } finally {
            isLoading = false
        }
    }

    AnimatedVisibility(
        visible = activeMention != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        Surface(
            color = AppColors.bgCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, AppColors.borderStrong),
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mention_autocomplete_panel")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.bgInput.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AlternateEmail,
                            contentDescription = null,
                            tint = AppColors.primaryBlue,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (query.isNullOrBlank()) "Mention someone" else "Matching @$query",
                            color = AppColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = InterFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isLoading) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                HorizontalDivider(color = AppColors.border, thickness = 0.8.dp)

                if (suggestions.isEmpty() && !isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonSearch,
                            contentDescription = null,
                            tint = AppColors.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (query.isNullOrBlank()) "Start typing a name or username" else "No matching users for \"@$query\"",
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxHeightDp.dp)
                    ) {
                        items(suggestions, key = { it.id }) { user ->
                            val displayHandle = remember(user) {
                                "@${SocialEntityParser.resolveMentionHandle(user)}"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clickable { onSelectUser(user) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("mention_suggestion_${user.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FeatheredAvatar(
                                    name = user.name,
                                    imageUrl = user.profileImageUrl,
                                    size = 38.dp,
                                    username = user.username
                                )

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = user.name,
                                            color = AppColors.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = InterFontFamily,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (user.isVerified) {
                                            VerifiedBadge(size = 14.dp)
                                        }
                                    }
                                    Text(
                                        text = displayHandle,
                                        color = AppColors.primaryBlue,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = InterFontFamily,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(
                                color = AppColors.border.copy(alpha = 0.5f),
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 60.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
