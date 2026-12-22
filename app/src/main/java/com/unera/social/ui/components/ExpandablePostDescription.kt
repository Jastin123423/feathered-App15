package com.unera.social.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

/**
 * Premium expandable post description:
 * - Slightly heavier Medium (500) typography for crisp, editorial readability.
 * - Tap anywhere on an expandable description (not just "See More" / "See Less") to toggle expansion.
 * - Long-press (hold) when the full description is open to show a clean floating Copy action menu
 *   that copies the entire description to the clipboard.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpandablePostDescription(
    text: String,
    modifier: Modifier = Modifier,
    wordLimit: Int = 8,
    fontSize: TextUnit = 20.sp,
    lineHeight: TextUnit = 28.sp,
    accentColor: Color = Color(0xFF1877F2),
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    initialExpanded: Boolean = false,
    testTagPrefix: String? = null
) {
    val cleanText = remember(text) { text.trim() }
    if (cleanText.isBlank()) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val words = remember(cleanText) {
        cleanText.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    val isExpandable = words.size > wordLimit
    val truncatedText = remember(cleanText, words, wordLimit) {
        if (words.size > wordLimit) words.take(wordLimit).joinToString(" ") + "…" else cleanText
    }

    var isExpanded by remember(cleanText) { mutableStateOf(initialExpanded) }
    var showCopyMenu by remember { mutableStateOf(false) }

    val isFullyOpen = !isExpandable || isExpanded

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (showCopyMenu) accentColor.copy(alpha = 0.12f) else Color.Transparent
                )
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .padding(
                    horizontal = if (showCopyMenu) 6.dp else 0.dp,
                    vertical = if (showCopyMenu) 4.dp else 0.dp
                )
                .let { base ->
                    if (testTagPrefix != null) base.testTag("${testTagPrefix}_description") else base
                }
        ) {
            SocialRichText(
                text = if (isFullyOpen) cleanText else truncatedText,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                highlightWeight = FontWeight.SemiBold,
                color = AppColors.textBody,
                accentColor = accentColor,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = (-0.1).sp),
                onPlainTextClick = {
                    if (isExpandable) {
                        isExpanded = !isExpanded
                    }
                },
                onLongPress = {
                    if (isFullyOpen) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showCopyMenu = true
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (isExpandable) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .scrollSafeTapGestures(
                            isExpanded,
                            isFullyOpen,
                            onTap = { isExpanded = !isExpanded },
                            onLongPress = {
                                if (isFullyOpen) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showCopyMenu = true
                                }
                            }
                        )
                        .padding(vertical = 2.dp)
                ) {
                    Text(
                        text = if (isExpanded) "See Less" else "See More",
                        color = accentColor,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isExpanded) "See Less" else "See More",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = showCopyMenu,
            onDismissRequest = { showCopyMenu = false },
            offset = DpOffset(x = 8.dp, y = 4.dp),
            modifier = Modifier.background(AppColors.bgCardElevated)
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Copy",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        color = AppColors.textPrimary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy description",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    showCopyMenu = false
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Post description", cleanText))
                    Toast.makeText(context, "Description copied", Toast.LENGTH_SHORT).show()
                },
                modifier = if (testTagPrefix != null) {
                    Modifier.testTag("${testTagPrefix}_copy_description")
                } else {
                    Modifier
                }
            )
        }
    }
}
