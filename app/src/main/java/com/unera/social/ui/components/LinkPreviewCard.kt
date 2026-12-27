package com.unera.social.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.unera.social.data.FeedMediaTier
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.LinkPreviewService
import com.unera.social.model.LinkPreview
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import java.util.Locale

/**
 * Facebook-style Link Preview Card adapted to FEATHERED's dark and blue design system.
 *
 * - Displays the exact preview image extracted from the linked site (og:image / twitter:image / Schema.org).
 * - Gracefully switches to a clean compact favicon/domain card when no full preview image exists
 *   (never invents fake images or stretches tiny favicons).
 * - Entire card opens the original validated HTTP/HTTPS link.
 * - Supports an accessible 48dp touch-target remove button in post composer / edit modal.
 */
@Composable
fun FacebookLinkPreviewCard(
    preview: LinkPreview,
    modifier: Modifier = Modifier,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED,
    isComposerMode: Boolean = false,
    onRemove: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val safeUrl = remember(preview.url) {
        preview.url.takeIf { LinkPreviewService.isSafePublicHttpUrl(it) }
    }
    val displayDomain = remember(preview.domain, preview.siteName, preview.url) {
        val rawDomain = preview.domain.ifBlank { LinkPreviewService.extractDisplayDomain(preview.url) }
        val site = preview.siteName.trim()
        when {
            site.isNotBlank() && !site.equals(rawDomain, ignoreCase = true) && rawDomain.isNotBlank() ->
                "${rawDomain.uppercase(Locale.ROOT)} • $site"
            rawDomain.isNotBlank() -> rawDomain.uppercase(Locale.ROOT)
            site.isNotBlank() -> site.uppercase(Locale.ROOT)
            else -> ""
        }
    }

    val directUrlOpener = LocalDirectUrlOpener.current
    val previewImageUrl = remember(preview.image) {
        preview.image?.takeIf { raw ->
            if (!LinkPreviewService.isSafePublicHttpUrl(raw)) return@takeIf false
            val pathOnly = raw.lowercase(Locale.ROOT).substringBefore('?').substringBefore('#')
            !(pathOnly.endsWith(".mp4") || pathOnly.endsWith(".webm") ||
                pathOnly.endsWith(".mov") || pathOnly.endsWith(".m3u8"))
        }
    }
    val webIconFallbackUrl = remember(preview.url, preview.isFaviconOnly, previewImageUrl) {
        if (preview.isFaviconOnly && !previewImageUrl.isNullOrBlank()) {
            previewImageUrl
        } else {
            LinkPreviewService.buildRootFaviconUrl(preview.url)
        }
    }

    var heroImageFailed by remember(previewImageUrl) { mutableStateOf(false) }
    var faviconFailed by remember(webIconFallbackUrl) { mutableStateOf(false) }

    val showLargeHeroImage = !previewImageUrl.isNullOrBlank() && !preview.isFaviconOnly && !heroImageFailed

    val openOriginalLink: () -> Unit = {
        if (onClick != null) {
            onClick()
        } else if (safeUrl != null) {
            if (directUrlOpener != null) {
                directUrlOpener(safeUrl)
            } else {
                try {
                    val directUrl = LinkPreviewService.prepareDirectAnalyticsUrl(safeUrl)
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(directUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val cardShape = RoundedCornerShape(12.dp)
    val footerBg = if (AppColors.isLight) Color(0xFFF0F2F5) else Color(0xFF1F2633)

    Surface(
        shape = cardShape,
        color = footerBg,
        border = BorderStroke(1.dp, AppColors.border),
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable(enabled = safeUrl != null || onClick != null, onClick = openOriginalLink)
            .testTag(if (isComposerMode) "composer_link_preview_card" else "feed_link_preview_card")
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (showLargeHeroImage) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Large responsive Facebook 1.91:1 Open Graph preview image
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.91f)
                            .heightIn(min = 160.dp, max = 260.dp)
                            .background(AppColors.bgCard)
                    ) {
                        val heroUrl = previewImageUrl
                        if (mediaTier != FeedMediaTier.NONE && heroUrl != null) {
                            val request = remember(heroUrl, mediaTier) {
                                val maxDim = if (mediaTier == FeedMediaTier.THUMB_ONLY) 480 else 1080
                                FeatheredMediaCache.buildFeedRequest(
                                    context = context,
                                    feedUrl = heroUrl,
                                    thumbUrl = null,
                                    maxDimensionPx = maxDim
                                )
                            }
                            AsyncImage(
                                model = request,
                                contentDescription = preview.title.ifBlank { displayDomain },
                                contentScale = ContentScale.Crop,
                                onState = { state ->
                                    if (state is AsyncImagePainter.State.Error) {
                                        heroImageFailed = true
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.border)

                    // Metadata tray (Domain + Title + Description)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (displayDomain.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Language,
                                    contentDescription = null,
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = displayDomain,
                                    fontSize = 11.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!isComposerMode) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = "Open external link",
                                        tint = AppColors.textMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        if (preview.title.isNotBlank()) {
                            Text(
                                text = preview.title,
                                fontSize = 16.sp,
                                lineHeight = 21.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (preview.description.isNotBlank()) {
                            Text(
                                text = preview.description,
                                fontSize = 13.5.sp,
                                lineHeight = 18.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                // Compact Facebook fallback card when no large preview image exists (favicon or domain badge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            top = 12.dp,
                            bottom = 12.dp,
                            end = if (onRemove != null) 48.dp else 12.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.primaryBlue.copy(alpha = 0.14f))
                            .border(1.dp, AppColors.primaryBlue.copy(alpha = 0.28f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!webIconFallbackUrl.isNullOrBlank() && !faviconFailed && mediaTier != FeedMediaTier.NONE) {
                            AsyncImage(
                                model = FeatheredMediaCache.buildAvatarRequest(context, webIconFallbackUrl),
                                contentDescription = displayDomain.ifBlank { "Website icon" },
                                contentScale = ContentScale.Fit,
                                onState = { state ->
                                    if (state is AsyncImagePainter.State.Error) {
                                        faviconFailed = true
                                    }
                                },
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                tint = AppColors.primaryBlue,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (displayDomain.isNotBlank()) {
                            Text(
                                text = displayDomain,
                                fontSize = 11.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                color = AppColors.primaryBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = preview.title.ifBlank { preview.url },
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (preview.description.isNotBlank()) {
                            Text(
                                text = preview.description,
                                fontSize = 13.sp,
                                lineHeight = 17.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                color = AppColors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Accessible 48dp touch-target Remove button in Composer / Edit Post modal
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("remove_link_preview_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove link preview",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Loading shimmer card shown in the Post Composer / Editor while fetching link metadata.
 */
@Composable
fun LinkPreviewLoadingCard(
    url: String,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null
) {
    val domain = remember(url) { LinkPreviewService.extractDisplayDomain(url).ifBlank { url } }
    val transition = rememberInfiniteTransition(label = "link_preview_shimmer")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )

    val cardShape = RoundedCornerShape(12.dp)
    val footerBg = if (AppColors.isLight) Color(0xFFF0F2F5) else Color(0xFF1F2633)

    Surface(
        shape = cardShape,
        color = footerBg,
        border = BorderStroke(1.dp, AppColors.border),
        modifier = modifier
            .fillMaxWidth()
            .testTag("link_preview_loading_card")
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Shimmering 16:9 image placeholder with spinner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(AppColors.bgCard.copy(alpha = pulseAlpha)),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp,
                            color = AppColors.primaryBlue
                        )
                        Text(
                            text = "Loading preview for $domain…",
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Shimmer text lines
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.32f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(AppColors.border.copy(alpha = pulseAlpha))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(AppColors.border.copy(alpha = pulseAlpha))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(AppColors.border.copy(alpha = pulseAlpha))
                    )
                }
            }

            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("cancel_link_preview_loading_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel link preview",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Feed & Detail Post Link Preview host:
 * - Renders persisted `post.linkPreview` immediately (0 extra network calls).
 * - For backward-compatible posts containing a URL without persisted metadata or media,
 *   lazily resolves and caches the preview ONLY once the post approaches viewport (`mediaTier != NONE`).
 */
@Composable
fun PostLinkPreviewSection(
    persistedPreview: LinkPreview?,
    postContent: String,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED,
    modifier: Modifier = Modifier
) {
    val fallbackUrl = remember(persistedPreview, postContent) {
        if (persistedPreview != null) null else LinkPreviewService.extractFirstValidUrl(postContent)
    }

    var resolvedPreview by remember(persistedPreview, fallbackUrl) {
        mutableStateOf(
            persistedPreview ?: fallbackUrl?.let { LinkPreviewService.getCachedPreview(it) }
        )
    }

    LaunchedEffect(persistedPreview, fallbackUrl, mediaTier) {
        if (persistedPreview != null) {
            resolvedPreview = persistedPreview
            return@LaunchedEffect
        }
        val target = fallbackUrl ?: return@LaunchedEffect
        if (mediaTier == FeedMediaTier.NONE) return@LaunchedEffect
        if (resolvedPreview?.url == target) return@LaunchedEffect

        val fetched = LinkPreviewService.fetchPreview(target)
        if (fetched != null) {
            resolvedPreview = fetched
        }
    }

    val previewToShow = persistedPreview ?: resolvedPreview
    if (previewToShow != null) {
        FacebookLinkPreviewCard(
            preview = previewToShow,
            mediaTier = mediaTier,
            isComposerMode = false,
            modifier = modifier
        )
    }
}
