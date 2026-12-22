package com.unera.social.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.data.FeedMediaTier
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

/**
 * MediaItem - Represents an individual media image matching web MediaItem interface.
 */
data class MediaItem(
    val url: String,
    val alt: String? = null,
    val thumb: String? = null,
    val feed: String? = null,
    val full: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val versions: ImageVersions? = null
)

/**
 * MediaGrid - Complete Android Jetpack Compose counterpart of web MediaGrid.tsx.
 *
 * Implements:
 * - Single image: edge-to-edge container with natural aspect ratio support on #050B18
 * - 2 images: 2-column grid, 320dp height, 2dp gap
 * - 3 images: 2 columns, left tall 420dp image and right 2 stacked 420dp images
 * - 4 images: 2x2 grid, 260dp row heights, 2dp gap
 * - 5+ images (Grid 5):
 *     * Top row: 2 images, 250dp height, 2dp gap
 *     * Bottom row: 3 images, 170dp height, 2dp gap
 *     * 5th image (index 4) displays "+X" overlay if total > 5 (e.g. 10 images shows "+5")
 * - Built-in image preview modal (Lightbox) with:
 *     * Black 92% semi-transparent backdrop
 *     * Top-right close button (✕)
 *     * Top image index counter (e.g., 5 / 10)
 *     * Left (←) and Right (→) circular navigation buttons
 *     * Touch drag/swipe gesture support
 *     * Hardware BackHandler support
 */
@Composable
fun MediaGrid(
    media: List<MediaItem>,
    modifier: Modifier = Modifier,
    onOpen: ((String) -> Unit)? = null,
    onImageClick: ((Int) -> Unit)? = null,
    maxHeight: Dp = 580.dp,
    gap: Dp = 2.dp,
    enableInternalPreview: Boolean = true,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED
) {
    if (media.isEmpty()) return

    var activeIndex by remember { mutableStateOf<Int?>(null) }

    val handleClick = { url: String, index: Int ->
        if (onImageClick != null) {
            onImageClick(index)
        } else if (enableInternalPreview) {
            activeIndex = index
        }
        onOpen?.invoke(url)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("media_grid_${media.size}")
    ) {
        when (media.size) {
            1 -> {
                // Single image layout - uses optimized feed variant in feed (full only when tapped in lightbox)
                val item = media[0]
                val feedUrl = item.feed ?: item.url
                val fullUrl = item.full ?: feedUrl
                val metaRatio = remember(item.width, item.height) {
                    if (item.width != null && item.height != null && item.width > 0 && item.height > 0) {
                        item.width.toFloat() / item.height.toFloat()
                    } else null
                }
                var naturalRatio by remember(feedUrl, metaRatio) { mutableStateOf(metaRatio) }

                val versions = item.versions ?: ImageVersions(
                    original = fullUrl,
                    high = feedUrl,
                    medium = feedUrl,
                    low = item.thumb ?: feedUrl
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .clickable { handleClick(fullUrl, 0) }
                        .testTag("media_grid_item_0")
                ) {
                    val rawRatio = naturalRatio
                    val targetRatio = (rawRatio ?: 1.15f).coerceIn(0.68f, 2.1f)
                    val idealHeight = (maxWidth / targetRatio).coerceIn(180.dp, maxHeight)
                    val renderedRatio = if (idealHeight > 0.dp) maxWidth / idealHeight else targetRatio
                    val zoomFactor = if (rawRatio != null && rawRatio > 0f) {
                        maxOf(renderedRatio / rawRatio, rawRatio / renderedRatio)
                    } else {
                        1f
                    }
                    // Keep natural edge-to-edge framing for normal photos, and switch to Fit if crop would zoom too much
                    val scaleMode = if (rawRatio != null && zoomFactor > 1.22f) {
                        ContentScale.Fit
                    } else {
                        ContentScale.Crop
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(idealHeight)
                            .background(AppColors.bgCardElevated)
                            .clipToBounds(),
                        contentAlignment = Alignment.Center
                    ) {
                        SeamlessImage(
                            urls = versions,
                            contentDescription = item.alt ?: "Post image",
                            contentScale = scaleMode,
                            loadTier = mediaTier,
                            onAspectRatioDetected = { detected ->
                                if (naturalRatio == null && detected > 0f) {
                                    naturalRatio = detected
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                        )
                    }
                }
            }

            2 -> {
                // Two images layout: 2 columns, height 320dp, gap 2dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .background(Color.Black),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    MediaGridTile(
                        item = media[0],
                        index = 0,
                        mediaTier = mediaTier,
                        modifier = Modifier
                            .weight(1f)
                            .height(320.dp),
                        onClick = { handleClick(media[0].full ?: media[0].feed ?: media[0].url, 0) }
                    )
                    MediaGridTile(
                        item = media[1],
                        index = 1,
                        mediaTier = mediaTier,
                        modifier = Modifier
                            .weight(1f)
                            .height(320.dp),
                        onClick = { handleClick(media[1].full ?: media[1].feed ?: media[1].url, 1) }
                    )
                }
            }

            3 -> {
                // Three images layout: left tall tile (420dp), right stacked 2 tiles (420dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .clipToBounds()
                        .background(Color.Black),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    // Left item (row-span-2)
                    MediaGridTile(
                        item = media[0],
                        index = 0,
                        mediaTier = mediaTier,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { handleClick(media[0].full ?: media[0].feed ?: media[0].url, 0) }
                    )

                    // Right column (2 stacked squares)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        MediaGridTile(
                            item = media[1],
                            index = 1,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            onClick = { handleClick(media[1].full ?: media[1].feed ?: media[1].url, 1) }
                        )
                        MediaGridTile(
                            item = media[2],
                            index = 2,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            onClick = { handleClick(media[2].full ?: media[2].feed ?: media[2].url, 2) }
                        )
                    }
                }
            }

            4 -> {
                // Four images layout: 2x2 square grid, height 260dp per row
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .background(Color.Black),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    // Row 1: items 0 & 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        MediaGridTile(
                            item = media[0],
                            index = 0,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(260.dp),
                            onClick = { handleClick(media[0].full ?: media[0].feed ?: media[0].url, 0) }
                        )
                        MediaGridTile(
                            item = media[1],
                            index = 1,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(260.dp),
                            onClick = { handleClick(media[1].full ?: media[1].feed ?: media[1].url, 1) }
                        )
                    }

                    // Row 2: items 2 & 3
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        MediaGridTile(
                            item = media[2],
                            index = 2,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(260.dp),
                            onClick = { handleClick(media[2].full ?: media[2].feed ?: media[2].url, 2) }
                        )
                        MediaGridTile(
                            item = media[3],
                            index = 3,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(260.dp),
                            onClick = { handleClick(media[3].full ?: media[3].feed ?: media[3].url, 3) }
                        )
                    }
                }
            }

            else -> {
                // 5 or more images (Grid 5 layout with +X overlay for extra items):
                // Top row: 2 images, height 250dp
                // Bottom row: 3 images, height 170dp, 5th image (index 4) has +X overlay
                val visibleItems = media.take(5)
                val extra = media.size - 5

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .background(Color.Black),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    // Top row: items 0 & 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        MediaGridTile(
                            item = visibleItems[0],
                            index = 0,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(250.dp),
                            onClick = { handleClick(visibleItems[0].full ?: visibleItems[0].feed ?: visibleItems[0].url, 0) }
                        )
                        MediaGridTile(
                            item = visibleItems[1],
                            index = 1,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(250.dp),
                            onClick = { handleClick(visibleItems[1].full ?: visibleItems[1].feed ?: visibleItems[1].url, 1) }
                        )
                    }

                    // Bottom row: items 2, 3, & 4 (item 4 shows +extra overlay if media.size > 5)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        MediaGridTile(
                            item = visibleItems[2],
                            index = 2,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(170.dp),
                            onClick = { handleClick(visibleItems[2].full ?: visibleItems[2].feed ?: visibleItems[2].url, 2) }
                        )
                        MediaGridTile(
                            item = visibleItems[3],
                            index = 3,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(170.dp),
                            onClick = { handleClick(visibleItems[3].full ?: visibleItems[3].feed ?: visibleItems[3].url, 3) }
                        )
                        MediaGridTile(
                            item = visibleItems[4],
                            index = 4,
                            extraCount = if (extra > 0) extra else 0,
                            mediaTier = mediaTier,
                            modifier = Modifier
                                .weight(1f)
                                .height(170.dp),
                            onClick = { handleClick(visibleItems[4].full ?: visibleItems[4].feed ?: visibleItems[4].url, 4) }
                        )
                    }
                }
            }
        }
    }

    // Image preview modal (Lightbox) matching web React implementation
    if (activeIndex != null) {
        MediaPreviewModal(
            media = media,
            initialIndex = activeIndex!!,
            onDismiss = { activeIndex = null }
        )
    }
}

/**
 * Convenience overload for List<String> URLs.
 */
@JvmName("MediaGridFromStrings")
@Composable
fun MediaGrid(
    images: List<String>,
    modifier: Modifier = Modifier,
    onOpen: ((String) -> Unit)? = null,
    onImageClick: ((Int) -> Unit)? = null,
    maxHeight: Dp = 580.dp,
    gap: Dp = 2.dp,
    enableInternalPreview: Boolean = true,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED
) {
    val mediaItems = remember(images) {
        images.mapIndexed { idx, url -> MediaItem(url = url, alt = "Photo ${idx + 1}") }
    }
    MediaGrid(
        media = mediaItems,
        modifier = modifier,
        onOpen = onOpen,
        onImageClick = onImageClick,
        maxHeight = maxHeight,
        gap = gap,
        enableInternalPreview = enableInternalPreview,
        mediaTier = mediaTier
    )
}

/**
 * MediaGridTile - Renders an individual tile in the media grid with optional +X overlay.
 */
@Composable
fun MediaGridTile(
    item: MediaItem,
    index: Int,
    modifier: Modifier = Modifier,
    extraCount: Int = 0,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED,
    onClick: () -> Unit
) {
    val feedUrl = item.feed ?: item.url
    val fullUrl = item.full ?: feedUrl
    val versions = item.versions ?: ImageVersions(
        original = fullUrl,
        high = feedUrl,
        medium = feedUrl,
        low = item.thumb ?: feedUrl
    )

    Box(
        modifier = modifier
            .clipToBounds()
            .background(AppColors.bgCardElevated)
            .clickable(onClick = onClick)
            .testTag("media_grid_item_$index")
    ) {
        SeamlessImage(
            urls = versions,
            contentDescription = item.alt ?: "Post image ${index + 1}",
            contentScale = ContentScale.Crop,
            loadTier = mediaTier,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        )

        if (extraCount > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .testTag("media_grid_extra_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+$extraCount",
                    color = Color.White,
                    fontSize = 34.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * MediaPreviewModal - Lightbox modal matching React `Image preview modal`.
 */
@Composable
fun MediaPreviewModal(
    media: List<MediaItem>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    if (media.isEmpty()) return

    val safeInitialIndex = initialIndex.coerceIn(0, media.size - 1)
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { media.size }
    )

    BackHandler {
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable { onDismiss() }
                .testTag("media_preview_modal"),
            contentAlignment = Alignment.Center
        ) {
            // Smooth Facebook-style HorizontalPager (swipe left/right with finger, no manual arrows)
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                pageSpacing = 12.dp,
                key = { idx -> "${idx}_${media[idx].url}" },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("media_preview_pager")
            ) { page ->
                val currentItem = media[page]
                val fullPreviewUrl = currentItem.full ?: currentItem.feed ?: currentItem.url
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 72.dp)
                        .clickable(enabled = false) { /* Consume click so tapping image doesn't dismiss */ },
                    contentAlignment = Alignment.Center
                ) {
                    SeamlessImage(
                        urls = currentItem.versions ?: ImageVersions.fromUrl(fullPreviewUrl),
                        contentDescription = currentItem.alt ?: "Preview image ${page + 1}",
                        contentScale = ContentScale.Fit,
                        priority = ImagePriority.HIGH,
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.9f)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            }

            // Header Bar: Close Button on top-left (no X/Y counter label)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Close Button ✕
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("media_preview_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close preview",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Subtle page indicator dots when multiple images exist
            if (media.size in 2..10) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(media.size) { idx ->
                        val isActive = idx == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .size(if (isActive) 7.dp else 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isActive) Color.White else Color.White.copy(alpha = 0.4f)
                                )
                        )
                    }
                }
            }
        }
    }
}
