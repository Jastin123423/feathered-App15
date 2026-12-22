package com.unera.social.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.FeedMediaTier
import com.unera.social.ui.theme.AppColors

/**
 * ImageVersions - Encapsulates multiple resolution levels of an image, matching web ImageVersions.
 */
data class ImageVersions(
    val original: String = "",
    val high: String = original,
    val medium: String? = null,
    val low: String? = null,
    val placeholder: String? = null
) {
    companion object {
        fun fromUrl(url: String): ImageVersions = ImageVersions(
            original = url,
            high = url,
            medium = url,
            low = url,
            placeholder = null
        )
    }
}

/**
 * Priority for fetching and decoding image assets.
 */
enum class ImagePriority {
    HIGH,
    LOW,
    AUTO
}

/**
 * ImagePreloader - Delegates to FeatheredMediaCache so all preloads share
 * the persistent disk cache and exact memory cache keys.
 */
object ImagePreloader {
    fun preload(context: Context, url: String) {
        if (!FeatheredMediaCache.isSafeImageUrl(url)) return
        FeatheredMediaCache.prefetchFeed(context, url, url)
    }

    fun preload(context: Context, urls: ImageVersions) {
        val thumb = urls.low?.takeIf { FeatheredMediaCache.isSafeImageUrl(it) }
        val feed = (urls.medium?.takeIf { FeatheredMediaCache.isSafeImageUrl(it) }
            ?: urls.high.takeIf { FeatheredMediaCache.isSafeImageUrl(it) }
            ?: urls.original.takeIf { FeatheredMediaCache.isSafeImageUrl(it) })
        if (thumb != null) FeatheredMediaCache.prefetchThumb(context, thumb)
        if (feed != null) FeatheredMediaCache.prefetchFeed(context, feed, thumb)
    }
}

/**
 * SeamlessImage - Facebook-style progressive, distance-aware image component.
 *
 * Guarantees:
 * - FeedMediaTier.NONE       : 0 KB downloaded (renders lightweight placeholder only).
 * - FeedMediaTier.THUMB_ONLY : Loads ONLY the thumbnail variant (~360px cap), never feed/full.
 * - FeedMediaTier.FEED       : Upgrades seamlessly from the pre-cached thumbnail to the feed
 *   variant using shared `placeholderMemoryCacheKey` and synchronous memory-cache detection,
 *   eliminating blur flicker, pop-in, or visible thumb->feed swapping.
 * - Strictly blocks video URLs from ever entering Coil (0 KB video guarantee).
 */
@Composable
fun SeamlessImage(
    urls: ImageVersions,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    aspectRatio: Float? = null,
    priority: ImagePriority = ImagePriority.AUTO,
    contentScale: ContentScale = ContentScale.Crop,
    shape: Shape = RectangleShape,
    loadTier: FeedMediaTier = FeedMediaTier.FEED,
    onLoad: (() -> Unit)? = null,
    onAspectRatioDetected: ((Float) -> Unit)? = null
) {
    val context = LocalContext.current

    val thumbUrl = remember(urls) {
        listOfNotNull(urls.low, urls.placeholder, urls.medium, urls.high, urls.original)
            .firstOrNull { FeatheredMediaCache.isSafeImageUrl(it) }
            .orEmpty()
    }

    // In feed mode use medium/feed first when HIGH priority is not explicitly requested (lightbox uses HIGH -> full/original)
    val primaryUrl = remember(urls, priority) {
        val candidates = if (priority == ImagePriority.HIGH) {
            listOfNotNull(urls.high, urls.original, urls.medium, urls.low)
        } else {
            listOfNotNull(urls.medium, urls.high, urls.original, urls.low)
        }
        candidates.firstOrNull { FeatheredMediaCache.isSafeImageUrl(it) }.orEmpty()
    }

    val maxDimPx = if (priority == ImagePriority.HIGH) 2048 else 1080
    val isPrimaryInMemory = remember(primaryUrl, loadTier) {
        loadTier == FeedMediaTier.FEED &&
            primaryUrl.isNotBlank() &&
            FeatheredMediaCache.isInMemoryCache(context, FeatheredMediaCache.feedCacheKey(primaryUrl))
    }

    var isPrimaryLoaded by remember(primaryUrl) { mutableStateOf(isPrimaryInMemory) }

    val containerModifier = modifier
        .then(
            if (aspectRatio != null) Modifier.aspectRatio(aspectRatio)
            else Modifier
        )
        .clip(shape)
        .clipToBounds()
        .background(AppColors.bgCardElevated)

    Box(modifier = containerModifier) {
        when (loadTier) {
            FeedMediaTier.NONE -> {
                // Distance > 4 items from viewport: 0 KB downloaded
            }

            FeedMediaTier.THUMB_ONLY -> {
                // Distance 3..4 items from viewport:
                // - If post has a distinct thumbnail variant -> load tiny thumbnail ONLY
                // - If post has no separate thumbnail -> load once at feed key so distance 2->0 costs 0 extra KB
                val hasDistinct = FeatheredMediaCache.hasDistinctThumb(primaryUrl, thumbUrl)
                val targetUrl = if (hasDistinct) thumbUrl else primaryUrl.ifBlank { thumbUrl }
                if (targetUrl.isNotBlank()) {
                    val tierRequest = remember(targetUrl, hasDistinct) {
                        if (hasDistinct) {
                            FeatheredMediaCache.buildThumbRequest(context, targetUrl)
                        } else {
                            FeatheredMediaCache.buildFeedRequest(context, targetUrl, null, maxDimPx)
                        }
                    }
                    AsyncImage(
                        model = tierRequest,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Success) {
                                val drawable = state.result.drawable
                                val dw = drawable.intrinsicWidth.toFloat()
                                val dh = drawable.intrinsicHeight.toFloat()
                                if (dw > 0f && dh > 0f) {
                                    onAspectRatioDetected?.invoke(dw / dh)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    )
                }
            }

            FeedMediaTier.FEED -> {
                // 1. Keep pre-cached thumb underneath ONLY if feed image isn't already ready in RAM
                if (thumbUrl.isNotBlank() && thumbUrl != primaryUrl && !isPrimaryLoaded) {
                    val thumbRequest = remember(thumbUrl) {
                        FeatheredMediaCache.buildThumbRequest(context, thumbUrl)
                    }
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = null,
                        contentScale = contentScale,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Success) {
                                val drawable = state.result.drawable
                                val dw = drawable.intrinsicWidth.toFloat()
                                val dh = drawable.intrinsicHeight.toFloat()
                                if (dw > 0f && dh > 0f) {
                                    onAspectRatioDetected?.invoke(dw / dh)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    )
                }

                // 2. Crisp Feed Image Layer (uses placeholderMemoryCacheKey from thumb -> zero flash/swap)
                if (primaryUrl.isNotBlank()) {
                    val feedRequest = remember(primaryUrl, thumbUrl, maxDimPx) {
                        FeatheredMediaCache.buildFeedRequest(
                            context = context,
                            feedUrl = primaryUrl,
                            thumbUrl = thumbUrl.takeIf { it.isNotBlank() },
                            maxDimensionPx = maxDimPx
                        )
                    }
                    AsyncImage(
                        model = feedRequest,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Success) {
                                val drawable = state.result.drawable
                                val dw = drawable.intrinsicWidth.toFloat()
                                val dh = drawable.intrinsicHeight.toFloat()
                                val naturalRatio = if (dw > 0f && dh > 0f) {
                                    dw / dh
                                } else {
                                    val size = state.painter.intrinsicSize
                                    if (size.width > 0f && size.height > 0f) size.width / size.height else null
                                }
                                if (naturalRatio != null && naturalRatio > 0f) {
                                    onAspectRatioDetected?.invoke(naturalRatio)
                                }
                                if (!isPrimaryLoaded) {
                                    isPrimaryLoaded = true
                                    onLoad?.invoke()
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    )
                }
            }
        }
    }
}

/**
 * Convenience overload for single URL string.
 */
@Composable
fun SeamlessImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    aspectRatio: Float? = null,
    priority: ImagePriority = ImagePriority.AUTO,
    contentScale: ContentScale = ContentScale.Crop,
    shape: Shape = RectangleShape,
    loadTier: FeedMediaTier = FeedMediaTier.FEED,
    onLoad: (() -> Unit)? = null,
    onAspectRatioDetected: ((Float) -> Unit)? = null
) {
    SeamlessImage(
        urls = ImageVersions.fromUrl(url),
        contentDescription = contentDescription,
        modifier = modifier,
        aspectRatio = aspectRatio,
        priority = priority,
        contentScale = contentScale,
        shape = shape,
        loadTier = loadTier,
        onLoad = onLoad,
        onAspectRatioDetected = onAspectRatioDetected
    )
}
