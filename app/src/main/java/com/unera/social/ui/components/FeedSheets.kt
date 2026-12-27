package com.unera.social.ui.components

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unera.social.data.FeedInteractionApiService
import com.unera.social.model.Comment
import com.unera.social.model.Post
import com.unera.social.model.User
import com.unera.social.model.UserReaction
import com.unera.social.ui.navigation.CoordinatedDestinationReveal
import com.unera.social.ui.navigation.DestinationType
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.unera.social.model.Product
import com.unera.social.model.Event
import com.unera.social.model.NotificationPostMode
import com.unera.social.model.NotificationPostTarget
import com.unera.social.model.Song
import com.unera.social.model.Story
import com.unera.social.model.StoryComment
import com.unera.social.ui.screens.WebPostCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.automirrored.filled.Reply
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

private fun formatCount(count: Int): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fk", count / 1_000.0)
        else -> count.toString()
    }
}

// Reaction Emojis
val REACTION_EMOJIS = listOf(
    "like" to "👍",
    "love" to "❤️",
    "care" to "🥰",
    "haha" to "😂",
    "wow" to "😮",
    "sad" to "😢",
    "angry" to "😡",
    "fire" to "🔥",
    "party" to "🎉",
    "clap" to "👏",
    "star" to "⭐"
)

fun getReactionEmoji(type: String): String {
    return REACTION_EMOJIS.find { it.first == type }?.second ?: "👍"
}

private fun inferImageExtensionAndMime(imageUrl: String, contentType: String?): Pair<String, String> {
    val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    val urlLower = imageUrl.substringBefore('?').lowercase()
    return when {
        ct == "image/png" || urlLower.endsWith(".png") -> "png" to "image/png"
        ct == "image/webp" || urlLower.endsWith(".webp") -> "webp" to "image/webp"
        ct == "image/gif" || urlLower.endsWith(".gif") -> "gif" to "image/gif"
        else -> "jpg" to "image/jpeg"
    }
}

private suspend fun saveImageToPhoneGallery(context: Context, imageUrl: String): Result<String> = withContext(Dispatchers.IO) {
    val cleanUrl = imageUrl.trim()
    if (cleanUrl.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Image link unavailable"))
    }
    try {
        var connection: HttpURLConnection? = null
        var detectedContentType: String? = null
        val inputStream: InputStream = when {
            cleanUrl.startsWith("data:image/", ignoreCase = true) && cleanUrl.contains(",") -> {
                val header = cleanUrl.substringBefore(",")
                detectedContentType = header.substringAfter("data:").substringBefore(";")
                val base64Data = cleanUrl.substringAfter(",")
                ByteArrayInputStream(Base64.decode(base64Data, Base64.DEFAULT))
            }
            cleanUrl.startsWith("content://") || cleanUrl.startsWith("file://") -> {
                val uri = Uri.parse(cleanUrl)
                detectedContentType = context.contentResolver.getType(uri)
                context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to read image"))
            }
            else -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    (cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true))
                ) {
                    val (ext, mime) = inferImageExtensionAndMime(cleanUrl, null)
                    val fileName = "Feathered_${System.currentTimeMillis()}.$ext"
                    val req = DownloadManager.Request(Uri.parse(cleanUrl))
                        .setTitle(fileName)
                        .setDescription("Saving picture to your phone")
                        .setMimeType(mime)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_PICTURES, "Feathered/$fileName")
                        .setAllowedOverMetered(true)
                        .setAllowedOverRoaming(true)
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    dm.enqueue(req)
                    return@withContext Result.success(fileName)
                }
                val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty("User-Agent", "FeatheredAndroid/1.0 (Linux; Android)")
                }
                connection = conn
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    return@withContext Result.failure(IllegalStateException("Download failed ($code)"))
                }
                detectedContentType = conn.contentType
                conn.inputStream
            }
        }

        val (ext, mimeType) = inferImageExtensionAndMime(cleanUrl, detectedContentType)
        val fileName = "Feathered_${System.currentTimeMillis()}.$ext"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Feathered")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: run {
                inputStream.close()
                connection?.disconnect()
                return@withContext Result.failure(IllegalStateException("Could not create gallery file"))
            }

        try {
            resolver.openOutputStream(imageUri)?.use { out ->
                inputStream.use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Could not open gallery output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(imageUri, doneValues, null, null)
            }
            connection?.disconnect()
            Result.success(fileName)
        } catch (e: Exception) {
            resolver.delete(imageUri, null, null)
            connection?.disconnect()
            Result.failure(e)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }
}

private fun inferVideoExtensionAndMime(videoUrl: String, contentType: String?): Pair<String, String> {
    val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    val urlLower = videoUrl.substringBefore('?').lowercase()
    return when {
        ct == "video/webm" || urlLower.endsWith(".webm") -> "webm" to "video/webm"
        ct == "video/quicktime" || urlLower.endsWith(".mov") -> "mov" to "video/quicktime"
        ct == "video/x-matroska" || urlLower.endsWith(".mkv") -> "mkv" to "video/x-matroska"
        else -> "mp4" to "video/mp4"
    }
}

/**
 * Saves a Story's image or video media professionally to the phone's gallery under the
 * "Feathered" album (Pictures/Feathered for photos, Movies/Feathered for videos),
 * matching post image saving and requiring zero storage permissions on Android 10+.
 */
internal suspend fun saveStoryMediaToPhone(
    context: Context,
    mediaUrl: String,
    isVideo: Boolean
): Result<String> = withContext(Dispatchers.IO) {
    val raw = mediaUrl.trim()
    if (raw.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Story media unavailable"))
    }
    val resolvedUrl = when {
        raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("content://", ignoreCase = true) ||
            raw.startsWith("file://", ignoreCase = true) ||
            raw.startsWith("data:", ignoreCase = true) -> raw
        raw.startsWith("/") -> "https://featheredsocial.site$raw"
        else -> "https://featheredsocial.site/$raw"
    }
    if (!isVideo) {
        return@withContext saveImageToPhoneGallery(context, resolvedUrl)
    }
    try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            (resolvedUrl.startsWith("http://", true) || resolvedUrl.startsWith("https://", true))
        ) {
            val (ext, mime) = inferVideoExtensionAndMime(resolvedUrl, null)
            val fileName = "Feathered_Story_${System.currentTimeMillis()}.$ext"
            val req = DownloadManager.Request(Uri.parse(resolvedUrl))
                .setTitle(fileName)
                .setDescription("Saving story to your phone")
                .setMimeType(mime)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "Feathered/$fileName")
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            return@withContext Result.success(fileName)
        }

        var connection: HttpURLConnection? = null
        var detectedContentType: String? = null
        val inputStream: InputStream = when {
            resolvedUrl.startsWith("content://") || resolvedUrl.startsWith("file://") -> {
                val uri = Uri.parse(resolvedUrl)
                detectedContentType = context.contentResolver.getType(uri)
                context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to read story video"))
            }
            else -> {
                val conn = (URL(resolvedUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 20000
                    readTimeout = 45000
                    setRequestProperty("User-Agent", "FeatheredAndroid/1.0 (Linux; Android)")
                }
                connection = conn
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    return@withContext Result.failure(IllegalStateException("Download failed ($code)"))
                }
                detectedContentType = conn.contentType
                conn.inputStream
            }
        }

        val (ext, mimeType) = inferVideoExtensionAndMime(resolvedUrl, detectedContentType)
        val fileName = "Feathered_Story_${System.currentTimeMillis()}.$ext"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Feathered")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val videoUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: run {
                inputStream.close()
                connection?.disconnect()
                return@withContext Result.failure(IllegalStateException("Could not create gallery file"))
            }

        try {
            resolver.openOutputStream(videoUri)?.use { out ->
                inputStream.use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Could not open gallery output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(videoUri, doneValues, null, null)
            }
            connection?.disconnect()
            Result.success(fileName)
        } catch (e: Exception) {
            resolver.delete(videoUri, null, null)
            connection?.disconnect()
            Result.failure(e)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * Fullscreen Gallery Viewer matching web GalleryViewer
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GalleryViewerDialog(
    images: List<String>,
    initialIndex: Int = 0,
    post: Post,
    onDismiss: () -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onReact: ((String) -> Unit)? = null,
    onReportPost: ((Long, String) -> Unit)? = null
) {
    if (images.isEmpty()) return

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val safeInitialIndex = initialIndex.coerceIn(0, images.size - 1)
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { images.size }
    )
    var showReactionDock by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var isSavingImage by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF050B18))
                .testTag("gallery_viewer_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Bar - Solid Opaque (#0B1120): Story-style unshaded X on left (sized to match 3-dot stack), Vertical 3 bold dots on right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1120))
                        .statusBarsPadding()
                        .height(58.dp)
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Close (X) sized to match reaction, comment, and share icons (22dp inside 48dp touch target)
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gallery_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Right: Vertical Three Dots Menu (Save & Report Post) matched to 22dp icon size
                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("gallery_more_menu_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = Color(0xFF18181B),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (isSavingImage) "Saving..." else "Save",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                },
                                enabled = !isSavingImage,
                                onClick = {
                                    showMoreMenu = false
                                    val targetUrl = images.getOrNull(pagerState.currentPage).orEmpty()
                                    isSavingImage = true
                                    Toast.makeText(context, "Saving picture to your phone...", Toast.LENGTH_SHORT).show()
                                    coroutineScope.launch {
                                        val result = saveImageToPhoneGallery(context, targetUrl)
                                        isSavingImage = false
                                        result.onSuccess {
                                            Toast.makeText(context, "Picture saved to your phone!", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(
                                                context,
                                                err.message ?: "Could not save picture",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("gallery_menu_save")
                            )

                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Flag,
                                            contentDescription = null,
                                            tint = Color(0xFFFBBF24),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Report Post",
                                            color = Color(0xFFFBBF24),
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onReportPost?.invoke(post.id, "Inappropriate content")
                                    Toast.makeText(
                                        context,
                                        "Thank you. This report has been submitted to moderators.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                },
                                modifier = Modifier.testTag("gallery_menu_report")
                            )
                        }
                    }
                }

                // Middle Swipeable Image Area (Facebook-style HorizontalPager, no manual arrows)
                var currentPageZoomed by remember { mutableStateOf(false) }
                LaunchedEffect(pagerState.currentPage) {
                    currentPageZoomed = false
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF050B18))
                ) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !currentPageZoomed,
                        beyondViewportPageCount = 1,
                        pageSpacing = 12.dp,
                        key = { idx -> "${idx}_${images[idx]}" },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("gallery_horizontal_pager")
                    ) { page ->
                        var scale by remember(page) { mutableFloatStateOf(1f) }
                        var offsetX by remember(page) { mutableFloatStateOf(0f) }
                        var offsetY by remember(page) { mutableFloatStateOf(0f) }
                        val isZoomed = scale > 1.05f

                        LaunchedEffect(pagerState.currentPage) {
                            if (pagerState.currentPage != page) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }

                        LaunchedEffect(isZoomed, pagerState.currentPage) {
                            if (pagerState.currentPage == page) {
                                currentPageZoomed = isZoomed
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(page) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (scale > 1.15f) {
                                                scale = 1f
                                                offsetX = 0f
                                                offsetY = 0f
                                            } else {
                                                scale = 2.25f
                                            }
                                        }
                                    )
                                }
                                .pointerInput(page, isZoomed) {
                                    if (isZoomed) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                            scale = nextScale
                                            if (nextScale > 1.05f) {
                                                val maxPanX = (size.width * (nextScale - 1f)) / 2f
                                                val maxPanY = (size.height * (nextScale - 1f)) / 2f
                                                offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                                                offsetY = (offsetY + pan.y).coerceIn(-maxPanY, maxPanY)
                                            } else {
                                                scale = 1f
                                                offsetX = 0f
                                                offsetY = 0f
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = images[page],
                                contentDescription = "Gallery photo ${page + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offsetX
                                        translationY = offsetY
                                    }
                            )
                        }
                    }

                    if (images.size in 2..10) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(images.size) { idx ->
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

                // Bottom Engagement Bar (#0B1120)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1120))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatCount(post.likesCount)} React..",
                            color = Color(0xFFF8FAFC),
                            fontSize = 19.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${formatCount(post.commentsCount)} Discuss..",
                                color = Color(0xFF94A3B8),
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "•",
                                color = Color(0xFF94A3B8),
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                            Text(
                                text = "${formatCount(post.sharesCount)} Shares",
                                color = Color(0xFF94A3B8),
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFF1E293B), thickness = 1.dp)
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // React Button: 3D animated Facebook reactions dock on hold/long-press
                            FacebookReactionButton(
                                isLiked = post.isLiked,
                                myReaction = post.myReaction,
                                likesCount = post.likesCount,
                                onLike = onLike,
                                onReact = { reaction -> onReact?.invoke(reaction) ?: onLike() },
                                showReactionDock = showReactionDock,
                                onToggleReactionDock = { showReactionDock = it },
                                fontSize = 19.sp,
                                fontFamily = InterFontFamily,
                                modifier = Modifier.testTag("gallery_like_post_btn_${post.id}")
                            )

                            // Discuss Button (Exact Web: far fa-comment 22px #F8FAFC, hover #38BDF8)
                            DiscussButton(
                                commentCount = post.commentsCount,
                                onClick = onComment,
                                testTag = "gallery_comment_post_btn_${post.id}",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily
                            )

                            // Share Button (Facing Northeast: ↗, Send icon rotated -35deg)
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFF1E293B).copy(alpha = 0.72f))
                                    .clickable(onClick = onShare)
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("gallery_share_post_btn_${post.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Send,
                                    contentDescription = "Share",
                                    tint = Color(0xFFF8FAFC),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer(rotationZ = -35f)
                                )
                                if (post.sharesCount > 0) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = formatCount(post.sharesCount),
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 19.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xFF1E293B).copy(alpha = 0.72f))
                                .clickable(onClick = onSave)
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                                .testTag("gallery_save_post_btn_${post.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (post.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Save",
                                tint = if (post.isSaved) Color(0xFF1877F2) else Color(0xFF94A3B8),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reactions Sheet Dialog matching web ReactionsSheet
 */
@Composable
fun ReactionsSheetDialog(
    post: Post,
    allUsers: List<User>,
    viewerId: Long = com.unera.social.data.UserSessionManager.getCurrentUser()?.id ?: 0L,
    onDismiss: () -> Unit,
    onUserClick: (User) -> Unit
) {
    var liveReactions by remember(post.id) { mutableStateOf(post.reactions) }
    var selectedTab by remember { mutableStateOf("all") }

    LaunchedEffect(post.id, viewerId) {
        val result = FeedInteractionApiService.fetchReactionsDetailed(post, viewerId)
        if (result.success) {
            liveReactions = result.reactions
        }
    }

    val reactionTypes = remember(liveReactions) {
        liveReactions.map { it.type }.distinct()
    }

    val filteredReactions = remember(selectedTab, liveReactions) {
        if (selectedTab == "all") liveReactions
        else liveReactions.filter { it.type == selectedTab }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bgScreen)
                .testTag("reactions_sheet_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(AppColors.headerBg)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back",
                            tint = AppColors.headerIconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "People who reacted",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.headerText
                    )
                }

                // Filter Tabs Row (with animated 3D reaction icons)
                val reactionsGifLoader = rememberReactionGifLoader()
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.bgSurface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedTab == "all",
                            onClick = { selectedTab = "all" },
                            label = { Text("All ${liveReactions.size}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.primaryBlue,
                                selectedLabelColor = Color.White,
                                containerColor = AppColors.bgChip,
                                labelColor = AppColors.textSecondary
                            )
                        )
                    }

                    items(reactionTypes) { type ->
                        val count = liveReactions.count { it.type == type }
                        FilterChip(
                            selected = selectedTab == type,
                            onClick = { selectedTab = type },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Reaction3DIcon(
                                        type = type,
                                        size = 18.dp,
                                        gifLoader = reactionsGifLoader
                                    )
                                    Text("$count")
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.primaryBlue,
                                selectedLabelColor = Color.White,
                                containerColor = AppColors.bgChip,
                                labelColor = AppColors.textSecondary
                            )
                        )
                    }
                }

                HorizontalDivider(color = AppColors.border, thickness = 1.dp)

                // List of reactors
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    if (filteredReactions.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No reactions yet.",
                                    color = AppColors.textSecondary,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    } else {
                        items(filteredReactions, key = { it.userId }) { reaction ->
                            val reactorUser = allUsers.find { it.id == reaction.userId }
                            val resolvedName = when {
                                reaction.userName.isNotBlank() && !reaction.userName.equals("User", ignoreCase = true) && !reaction.userName.startsWith("User ", ignoreCase = true) -> reaction.userName
                                reactorUser != null && reactorUser.name.isNotBlank() && !reactorUser.name.equals("User", ignoreCase = true) && !reactorUser.name.startsWith("User ", ignoreCase = true) -> reactorUser.name
                                reaction.username.isNotBlank() -> reaction.username.removePrefix("@")
                                reactorUser?.username?.isNotBlank() == true -> reactorUser.username.removePrefix("@")
                                reaction.userName.isNotBlank() -> reaction.userName
                                else -> reactorUser?.name?.takeIf { it.isNotBlank() } ?: "Member"
                            }
                            val resolvedAvatar = reaction.userAvatar.ifBlank { reactorUser?.profileImageUrl ?: "" }
                            val resolvedUsername = reaction.username.ifBlank { reactorUser?.username ?: "" }
                            val isVerified = reaction.isVerified || (reactorUser?.isVerified == true)
                            val finalUser = reactorUser ?: User(
                                id = reaction.userId,
                                name = resolvedName,
                                username = resolvedUsername,
                                profileImageUrl = resolvedAvatar,
                                isVerified = isVerified
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onUserClick(finalUser) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    FeatheredAvatar(
                                        name = resolvedName,
                                        imageUrl = resolvedAvatar,
                                        username = resolvedUsername,
                                        size = 46.dp
                                    )
                                    // Mini animated 3D reaction emoji badge
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .align(Alignment.BottomEnd)
                                            .clip(CircleShape)
                                            .background(AppColors.bgCard)
                                            .border(1.dp, AppColors.border, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Reaction3DIcon(
                                            type = reaction.type,
                                            size = 18.dp,
                                            gifLoader = reactionsGifLoader
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = resolvedName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = AppColors.textPrimary
                                        )
                                        if (isVerified) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            VerifiedBadge(size = 14.dp)
                                        }
                                    }
                                    if (resolvedUsername.isNotBlank()) {
                                        Text(
                                            text = if (resolvedUsername.startsWith("@")) resolvedUsername else "@$resolvedUsername",
                                            fontSize = 13.sp,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Share Bottom Sheet Dialog matching web ShareBottomSheet
 */
@Composable
fun ShareBottomSheetDialog(
    post: Post,
    onDismiss: () -> Unit,
    onShareToFeed: () -> Unit,
    onShareToGroup: () -> Unit,
    onSendMessage: () -> Unit,
    onCopyLink: () -> Unit
) {
    val context = LocalContext.current
    val isVideo = post.postType == "video" || post.mediaType == "video" || !post.videoUrl.isNullOrBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // Scrim over the whole screen (covers bottom navigation and status/nav bars), clicking outside dismisses
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            // Floating bottom sheet Card occupying 100% width and ~42-52% height
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(if (isVideo) 0.54f else 0.48f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* intercept clicks inside card to prevent dismiss */ }
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .testTag("share_bottom_sheet_dialog"),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    // Drag handle bar
                    Box(
                        modifier = Modifier
                            .size(44.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AppColors.borderStrong)
                            .align(Alignment.CenterHorizontally)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Header with title and close button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Share",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = AppColors.textPrimary
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Scrollable container for post preview & options
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        val isEventShareItem = post.event != null || post.postType == "event" || post.postType == "event_share"
                        val previewImageUrl = remember(post.mediaUrl, post.event?.imageUrl) {
                            listOfNotNull(
                                post.mediaUrl?.takeIf { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) },
                                post.event?.imageUrl?.takeIf { com.unera.social.data.FeatheredMediaCache.isSafeImageUrl(it) }
                            ).firstOrNull()
                        }
                        val previewTitle = remember(post.content, post.event?.title, isEventShareItem) {
                            when {
                                isEventShareItem && !post.event?.title.isNullOrBlank() -> post.event!!.title
                                post.content.isNotBlank() -> post.content
                                isEventShareItem -> "Shared event"
                                else -> "Shared post"
                            }
                        }

                        // Post / Event Mini Preview Card
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.bgInput)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (previewImageUrl != null) {
                                val previewReq = remember(previewImageUrl) {
                                    com.unera.social.data.FeatheredMediaCache.buildFeedRequest(context, previewImageUrl)
                                }
                                AsyncImage(
                                    model = previewReq,
                                    contentDescription = "Post preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            } else {
                                FeatheredAvatar(
                                    name = post.author.name,
                                    imageUrl = post.author.profileImageUrl,
                                    size = 44.dp,
                                    username = post.author.username
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = post.author.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = AppColors.textPrimary
                                )
                                Text(
                                    text = previewTitle,
                                    fontSize = 12.sp,
                                    color = AppColors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Option: Share to Feed
                        ShareOptionRow(
                            icon = Icons.Default.Newspaper,
                            iconTint = Color(0xFF1877F2),
                            iconBg = Color(0xFF1877F2).copy(alpha = 0.15f),
                            title = "Share to Feed / Profile",
                            subtitle = "Share to your profile & public feed",
                            onClick = onShareToFeed
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Option: Share to Groups
                        ShareOptionRow(
                            icon = Icons.Default.Groups,
                            iconTint = Color(0xFF45BD62),
                            iconBg = Color(0xFF45BD62).copy(alpha = 0.15f),
                            title = "Share to Groups & Brands",
                            subtitle = "Share with your groups & communities",
                            onClick = onShareToGroup
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Option: Send as Message
                        ShareOptionRow(
                            icon = Icons.Default.ChatBubble,
                            iconTint = Color(0xFF1877F2),
                            iconBg = Color(0xFF1877F2).copy(alpha = 0.15f),
                            title = "Send as a Message",
                            subtitle = "Share via direct message",
                            onClick = onSendMessage
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Option: Copy Post / Event Link
                        val shareUrl = if (isEventShareItem) {
                            "https://featheredsocial.site/events/${post.event?.id ?: post.id}"
                        } else {
                            "https://featheredsocial.site/post/${post.id}"
                        }
                        ShareOptionRow(
                            icon = Icons.Default.Link,
                            iconTint = Color(0xFF1877F2),
                            iconBg = Color(0xFF1877F2).copy(alpha = 0.15f),
                            title = if (isEventShareItem) "Copy Event Link" else "Copy Post Link",
                            subtitle = shareUrl,
                            onClick = {
                                try {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Feathered Link", shareUrl))
                                    Toast.makeText(context, "Link copied!", Toast.LENGTH_SHORT).show()
                                } catch (_: Exception) {
                                }
                                onCopyLink()
                            }
                        )

                        // Option: Download Original (Slot 0 untouch upload for videos)
                        if (isVideo) {
                            Spacer(modifier = Modifier.height(10.dp))
                            ShareOptionRow(
                                icon = Icons.Default.Download,
                                iconTint = Color(0xFF38BDF8),
                                iconBg = Color(0xFF38BDF8).copy(alpha = 0.15f),
                                title = "Download Original Video",
                                subtitle = "Full untouched original upload",
                                onClick = {
                                    val downloadUrl = post.getOriginalDownloadUrl()
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl))
                                        context.startActivity(intent)
                                        Toast.makeText(context, "Opening original download...", Toast.LENGTH_SHORT).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Unable to open download", Toast.LENGTH_SHORT).show()
                                    }
                                    onDismiss()
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.bgChip)
                    ) {
                        Text(text = "Cancel", color = AppColors.textPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AppColors.textPrimary)
            Text(text = subtitle, fontSize = 12.sp, color = AppColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = AppColors.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Discussions & Comments Sheet Dialog matching web CommentsSheet
 */
@Composable
fun DiscussionsSheetDialog(
    post: Post,
    currentUser: User,
    onDismiss: () -> Unit,
    onAddComment: (String) -> Unit,
    onAddReply: ((Long, String) -> Unit)? = null,
    onLikeComment: (Long) -> Unit,
    onDeleteComment: ((Long) -> Unit)? = null,
    onToggleHideComment: ((Long, Boolean) -> Unit)? = null,
    onProfileClick: ((User) -> Unit)? = null,
    onLikePost: (() -> Unit)? = null,
    onReactPost: ((String) -> Unit)? = null,
    onSharePost: (() -> Unit)? = null,
    onSharePostWithDestination: ((String) -> Unit)? = null,
    onSavePost: (() -> Unit)? = null,
    onOpenGallery: ((List<String>, Int) -> Unit)? = null,
    onOpenProduct: ((Product) -> Unit)? = null,
    onOpenEvent: ((Event) -> Unit)? = null,
    onOpenGroup: ((Long) -> Unit)? = null,
    onPlayMusic: ((Song) -> Unit)? = null,
    isFollowing: Boolean = false,
    onFollowToggle: (() -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    postTarget: NotificationPostTarget? = null,
    onSyncCommentLike: ((commentId: Long, isLiked: Boolean, likesCount: Int, reactionType: String?) -> Unit)? = null,
    onSyncReplyAdded: ((parentId: Long, confirmedReply: Comment) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequestAuth: (() -> Unit)? = null
) {
    val effectiveIsGuest = isGuest || currentUser.id <= 0L || currentUser.role.equals("guest", ignoreCase = true)
    val coroutineScope = rememberCoroutineScope()
    val dialogContext = LocalContext.current
    val parentSocialActions = LocalSocialTextActions.current
    val resolvedAuthor = remember(post.author, allUsers, currentUser) {
        val uId = if (post.userId > 0L) post.userId else post.author.id
        val matched = allUsers.find { it.id == uId }
            ?: if (currentUser.id == uId && currentUser.id > 0) currentUser else null
        if (matched != null) {
            val realName = matched.name.ifBlank { matched.username.removePrefix("@") }
            post.author.copy(
                id = matched.id,
                name = if (realName.isNotBlank() && !realName.startsWith("User")) realName else post.author.name.ifBlank { realName },
                username = matched.username.ifBlank { post.author.username },
                profileImageUrl = matched.profileImageUrl.ifBlank { post.author.profileImageUrl },
                isVerified = matched.isVerified || post.author.isVerified
            )
        } else post.author
    }
    var postState by remember(post, resolvedAuthor) {
        mutableStateOf(post.copy(author = resolvedAuthor))
    }
    var localIsFollowing by remember(post.author.id, post.author.isFollowing, isFollowing) {
        mutableStateOf(isFollowing || post.author.isFollowing)
    }
    LaunchedEffect(post.author.isFollowing, isFollowing) {
        localIsFollowing = isFollowing || post.author.isFollowing
    }
    var newCommentText by remember { mutableStateOf("") }
    var commentSelection by remember { mutableStateOf(androidx.compose.ui.text.TextRange(0)) }
    var selectedMentionMap by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var replyingToComment by remember { mutableStateOf<Comment?>(null) }
    var replyingToAuthor by remember { mutableStateOf<String?>(null) }
    var expandedCommentIds by remember { mutableStateOf(setOf<Long>()) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showReactionsSheet by remember { mutableStateOf(false) }
    var selectedCommentForActions by remember { mutableStateOf<Comment?>(null) }
    var isActionLoading by remember { mutableStateOf(false) }
    var actionLoaderJob by remember { mutableStateOf<Job?>(null) }
    val commentInputFocusRequester = remember { FocusRequester() }
    DisposableEffect(Unit) {
        onDispose { actionLoaderJob?.cancel() }
    }
    fun runWithCommentActionLoader(action: () -> Unit) {
        actionLoaderJob?.cancel()
        actionLoaderJob = coroutineScope.launch {
            isActionLoading = true
            try {
                delay(200)
                action()
            } finally {
                isActionLoading = false
            }
        }
    }
    val scrollController = LocalScrollRestoration.current
    val savedCommentPosition = remember(post.id) { scrollController.getSavedListPosition("COMMENTS_${post.id}") }
    val listState = rememberRestoredLazyListState(key = "COMMENTS_${post.id}")

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        selectedImageUri = uri
    }

    var liveComments by remember(post.id) {
        mutableStateOf(FeedInteractionApiService.organizeCommentsIntoThreads(post.comments))
    }
    var isLoadingComments by remember(post.id) { mutableStateOf(post.comments.isEmpty()) }
    var highlightedCommentId by remember(post.id, postTarget) { mutableStateOf<Long?>(null) }
    var hasAutoScrolledToTarget by remember(post.id, postTarget) { mutableStateOf(false) }

    val showNotificationContextBanner = postTarget != null &&
        postTarget.mode == NotificationPostMode.VIEW_POST_TOP &&
        !postTarget.actorName.isNullOrBlank()
    val commentStartIndex = if (showNotificationContextBanner) 3 else 2

    LaunchedEffect(post.id) {
        val fetched = FeedInteractionApiService.fetchComments(post, currentUser.id)
        if (fetched.isNotEmpty() || post.comments.isEmpty()) {
            val confirmed = fetched.filter { it.id > 0 }
            val pending = liveComments.filter { it.id < 0 }.filterNot { pend ->
                confirmed.any { conf ->
                    conf.author.id == pend.author.id && conf.text.trim() == pend.text.trim()
                }
            }.distinctBy { "${it.author.id}_${it.text.trim()}" }
            val allMerged = (confirmed + pending).distinctBy { it.id }
            liveComments = FeedInteractionApiService.organizeCommentsIntoThreads(allMerged)
        }
        isLoadingComments = false
    }

    LaunchedEffect(post.comments) {
        if (post.comments.isNotEmpty() && liveComments.isEmpty()) {
            liveComments = FeedInteractionApiService.organizeCommentsIntoThreads(post.comments)
        } else if (post.comments.isNotEmpty()) {
            // Only merge brand-new confirmed comments from parent state without discarding live reply threads
            val existingIds = liveComments.flatMap { c -> listOf(c.id) + c.replies.map { it.id } }.toSet()
            val incoming = post.comments.filter { it.id > 0L && !existingIds.contains(it.id) }
            if (incoming.isNotEmpty()) {
                val pending = liveComments.filter { it.id < 0 }.filterNot { pend ->
                    incoming.any { conf ->
                        conf.author.id == pend.author.id && conf.text.trim() == pend.text.trim()
                    }
                }
                liveComments = FeedInteractionApiService.organizeCommentsIntoThreads(
                    liveComments.filter { it.id > 0L } + incoming + pending
                )
            }
        }
    }

    // Facebook-style scroll behavior:
    // - VIEW_POST_TOP (reaction/like/share notification): keep view at top of post (index 0)
    // - FOCUS_COMMENT (discuss/comment/reply notification): scroll to and highlight the discussed comment
    // - Default: scroll to latest discussion
    LaunchedEffect(liveComments.size, isLoadingComments, postTarget) {
        if (!isLoadingComments && !hasAutoScrolledToTarget) {
            if (postTarget == null && (savedCommentPosition.index > 0 || savedCommentPosition.offset > 0)) {
                hasAutoScrolledToTarget = true
            } else if (postTarget?.mode == NotificationPostMode.VIEW_POST_TOP) {
                hasAutoScrolledToTarget = true
                listState.scrollToItem(0)
            } else if (liveComments.isNotEmpty()) {
                hasAutoScrolledToTarget = true
                delay(160)
                if (postTarget?.mode == NotificationPostMode.FOCUS_COMMENT) {
                    val targetCid = postTarget.commentId
                    val targetActorId = postTarget.actorId
                    val previewNeedle = postTarget.commentPreview?.trim()?.lowercase()?.take(60)
                    var matchedIndex = -1
                    var matchedHighlightId: Long? = null
                    var parentToExpandId: Long? = null

                    if (targetCid != null && targetCid > 0L) {
                        liveComments.forEachIndexed { idx, c ->
                            if (c.id == targetCid) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                            } else if (c.replies.any { it.id == targetCid }) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                                parentToExpandId = c.id
                            }
                        }
                    }

                    if (matchedIndex < 0 && targetActorId != null && !previewNeedle.isNullOrBlank()) {
                        liveComments.forEachIndexed { idx, c ->
                            val cUid = if (c.userId > 0L) c.userId else c.author.id
                            if (cUid == targetActorId && c.text.lowercase().contains(previewNeedle)) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                            } else if (c.replies.any { r ->
                                    val rUid = if (r.userId > 0L) r.userId else r.author.id
                                    rUid == targetActorId && r.text.lowercase().contains(previewNeedle)
                                }
                            ) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                                parentToExpandId = c.id
                            }
                        }
                    }

                    if (matchedIndex < 0 && targetActorId != null) {
                        for (idx in liveComments.indices.reversed()) {
                            val c = liveComments[idx]
                            val cUid = if (c.userId > 0L) c.userId else c.author.id
                            if (cUid == targetActorId) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                                break
                            }
                            if (c.replies.any { r ->
                                    val rUid = if (r.userId > 0L) r.userId else r.author.id
                                    rUid == targetActorId
                                }
                            ) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                                parentToExpandId = c.id
                                break
                            }
                        }
                    }

                    if (matchedIndex < 0 && !previewNeedle.isNullOrBlank()) {
                        liveComments.forEachIndexed { idx, c ->
                            if (c.text.lowercase().contains(previewNeedle)) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                            } else if (c.replies.any { it.text.lowercase().contains(previewNeedle) }) {
                                matchedIndex = idx
                                matchedHighlightId = c.id
                                parentToExpandId = c.id
                            }
                        }
                    }

                    if (parentToExpandId != null) {
                        expandedCommentIds = expandedCommentIds + parentToExpandId!!
                    }
                    if (matchedIndex >= 0) {
                        highlightedCommentId = matchedHighlightId
                        listState.animateScrollToItem(commentStartIndex + matchedIndex)
                    } else {
                        val fallbackIdx = (commentStartIndex + liveComments.size - 1).coerceAtLeast(commentStartIndex)
                        listState.animateScrollToItem(fallbackIdx)
                    }
                } else {
                    val target = (commentStartIndex + liveComments.size - 1).coerceAtLeast(0)
                    listState.animateScrollToItem(target)
                }
            }
        }
    }

    val quickEmojis = listOf("❤️", "🔥", "😂", "👏", "🙌", "😍", "✨", "💯", "🎉")
    val totalDiscussions = if (liveComments.isNotEmpty()) {
        liveComments.sumOf { 1 + it.replies.size }
    } else postState.commentsCount

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(
            LocalSocialTextActions provides parentSocialActions.copy(
                onMentionClick = { username, userId ->
                    onDismiss()
                    parentSocialActions.onMentionClick(username, userId)
                },
                onHashtagClick = { tag ->
                    onDismiss()
                    parentSocialActions.onHashtagClick(tag)
                }
            )
        ) {
        CoordinatedDestinationReveal(
            destinationType = if (postTarget?.mode == NotificationPostMode.VIEW_POST_TOP) DestinationType.POST else DestinationType.COMMENTS,
            key = post.id
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bgScreen)
                .testTag("discussions_sheet_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header (Blue in Light Mode, #0B1120 in Dark Mode)
                val isVideoPost = postState.postType == "video" || postState.postType == "reel" ||
                    postState.videoUrl != null || postState.mediaType == "video" ||
                    postState.mediaUrls.any { it.endsWith(".mp4") } || postState.mediaUrl?.endsWith(".mp4") == true

                val sheetTitle = when {
                    postState.postType == "event" || postState.event != null -> "Event Discussion"
                    isVideoPost -> "Video Discussion"
                    else -> "Post"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.headerBg)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Text(
                            text = sheetTitle,
                            fontSize = 19.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.headerText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${formatCount(totalDiscussions)} Discuss..",
                            color = if (AppColors.isLight) AppColors.headerSubtext else Color(0xFFCBD5E1),
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        TextButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "See less",
                                color = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)

                // Scrollable content: Optional Notification Banner + Full Original Post Preview + List of comments
                ProvideScrollGestureGuard(listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (showNotificationContextBanner) {
                        item(key = "notification_reaction_banner") {
                            val normalizedAction = postTarget?.reactionType?.lowercase()
                            val reactionEmoji = when (normalizedAction) {
                                "love", "heart" -> "❤️"
                                "haha", "laugh" -> "😂"
                                "wow" -> "😮"
                                "sad" -> "😢"
                                "angry" -> "😡"
                                "fire" -> "🔥"
                                "share" -> "🔁"
                                else -> "👍"
                            }
                            val bannerActionText = if (normalizedAction == "share") {
                                "shared this post"
                            } else {
                                "reacted to this post"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (AppColors.isLight) AppColors.bgBlueTint else Color(0xFF0F1E36))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(text = reactionEmoji, fontSize = 18.sp)
                                Text(
                                    text = "${postTarget?.actorName} $bannerActionText",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF93C5FD),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = AppColors.border, thickness = 1.dp)
                        }
                    }

                    // Full Original Post Card (Matching Web: <Post hideCommentPreview={true} ... />)
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(width = 1.dp, color = AppColors.border)
                        ) {
                            WebPostCard(
                                post = postState.copy(author = postState.author.copy(isFollowing = localIsFollowing)),
                                currentUser = currentUser,
                                isFollowing = localIsFollowing,
                                onFollowToggle = {
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onFollowToggle?.invoke()
                                    } else {
                                        localIsFollowing = !localIsFollowing
                                        postState = postState.copy(author = postState.author.copy(isFollowing = localIsFollowing))
                                        onFollowToggle?.invoke()
                                    }
                                },
                                onLike = {
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onLikePost?.invoke()
                                    } else {
                                        val newLiked = !postState.isLiked
                                        val newCount = if (newLiked) postState.likesCount + 1 else (postState.likesCount - 1).coerceAtLeast(0)
                                        postState = postState.copy(isLiked = newLiked, likesCount = newCount)
                                        onLikePost?.invoke()
                                    }
                                },
                                onReact = { type ->
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onReactPost?.invoke(type)
                                    } else {
                                        postState = postState.copy(myReaction = type)
                                        onReactPost?.invoke(type)
                                    }
                                },
                                onComment = { /* already viewing discussion */ },
                                onShare = {
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onSharePost?.invoke()
                                    } else {
                                        showShareSheet = true
                                    }
                                },
                                onSave = {
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onSavePost?.invoke()
                                    } else {
                                        postState = postState.copy(isSaved = !postState.isSaved)
                                        onSavePost?.invoke()
                                    }
                                },
                                onOpenReactions = { showReactionsSheet = true },
                                onUserClick = { onProfileClick?.invoke(postState.author) },
                                onOpenGallery = { urls, idx -> onOpenGallery?.invoke(urls, idx) },
                                onOpenProduct = { onOpenProduct?.invoke(it) },
                                onOpenEvent = { onOpenEvent?.invoke(it) },
                                onOpenGroup = { onOpenGroup?.invoke(it) },
                                onPlayMusic = { onPlayMusic?.invoke(it) },
                                onRequestAuth = {
                                    onDismiss()
                                    onRequestAuth?.invoke()
                                },
                                allUsers = allUsers,
                                hideCommentPreview = true
                            )
                        }
                    }

                    item {
                        HorizontalDivider(color = AppColors.border, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Comments list
                    if (isLoadingComments && liveComments.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = AppColors.primaryBlue,
                                    modifier = Modifier.size(32.dp),
                                    strokeWidth = 3.dp
                                )
                            }
                        }
                    } else if (liveComments.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "No discussions yet",
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.textPrimary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (effectiveIsGuest) "Sign in to start a discussion!" else "Be the first to start a discussion!",
                                        fontSize = 14.sp,
                                        color = AppColors.textSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        items(liveComments, key = { it.id }) { comment ->
                            val isExpanded = expandedCommentIds.contains(comment.id)
                            val itemType = when {
                                post.postType == "group_post" || post.groupId != null -> "group_post"
                                post.song != null || post.postType in listOf("song", "music") -> "song"
                                post.product != null || post.postType in listOf("product", "marketplace") -> "product"
                                post.event != null || post.postType == "event" -> "event"
                                post.story != null || post.postType == "story" -> "story"
                                else -> "post"
                            }
                            val updateCommentOrReply: (Long, (Comment) -> Comment) -> Unit = { targetId, transform ->
                                liveComments = liveComments.map { p ->
                                    when {
                                        p.id == targetId -> transform(p)
                                        p.replies.any { it.id == targetId } -> p.copy(
                                            replies = p.replies.map { r -> if (r.id == targetId) transform(r) else r }
                                        )
                                        else -> p
                                    }
                                }
                            }
                            val performCommentOrReplyLike: (Comment, String?) -> Unit = { target, explicitReaction ->
                                if (effectiveIsGuest) {
                                    onDismiss()
                                    onRequestAuth?.invoke() ?: onLikeComment(target.id)
                                } else if (target.id > 0L) {
                                    val prevLiked = target.isLiked
                                    val prevCount = target.likesCount
                                    val prevReaction = target.myReaction
                                    val newLiked = if (explicitReaction != null) true else !prevLiked
                                    val newCount = when {
                                        explicitReaction != null -> if (!prevLiked) prevCount + 1 else prevCount
                                        newLiked -> prevCount + 1
                                        else -> (prevCount - 1).coerceAtLeast(0)
                                    }
                                    val newReaction = if (newLiked) (explicitReaction ?: "like") else null
                                    val shouldCallToggleApi = explicitReaction == null || !prevLiked

                                    updateCommentOrReply(target.id) { c ->
                                        c.copy(isLiked = newLiked, myReaction = newReaction, likesCount = newCount)
                                    }
                                    com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                        c.copy(isLiked = newLiked, myReaction = newReaction, likesCount = newCount)
                                    }
                                    onSyncCommentLike?.invoke(target.id, newLiked, newCount, newReaction)

                                    if (shouldCallToggleApi) {
                                        coroutineScope.launch {
                                            val res = FeedInteractionApiService.likeCommentDetailed(
                                                itemType = itemType,
                                                commentId = target.id,
                                                userId = currentUser.id
                                            )
                                            if (res.success) {
                                                val finalLiked = res.isLiked ?: newLiked
                                                val finalCount = res.likesCount ?: newCount
                                                val finalReaction = if (finalLiked) (newReaction ?: "like") else null
                                                updateCommentOrReply(target.id) { c ->
                                                    c.copy(isLiked = finalLiked, myReaction = finalReaction, likesCount = finalCount)
                                                }
                                                com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                                    c.copy(isLiked = finalLiked, myReaction = finalReaction, likesCount = finalCount)
                                                }
                                                onSyncCommentLike?.invoke(target.id, finalLiked, finalCount, finalReaction)
                                            } else {
                                                // Roll back optimistic state on API error
                                                updateCommentOrReply(target.id) { c ->
                                                    c.copy(isLiked = prevLiked, myReaction = prevReaction, likesCount = prevCount)
                                                }
                                                com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                                    c.copy(isLiked = prevLiked, myReaction = prevReaction, likesCount = prevCount)
                                                }
                                                onSyncCommentLike?.invoke(target.id, prevLiked, prevCount, prevReaction)
                                            }
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                CommentItemRow(
                                    comment = comment,
                                    isExpanded = isExpanded,
                                    isHighlighted = highlightedCommentId == comment.id,
                                    onToggleExpand = {
                                        expandedCommentIds = if (isExpanded) {
                                            expandedCommentIds - comment.id
                                        } else {
                                            expandedCommentIds + comment.id
                                        }
                                    },
                                    onLike = { performCommentOrReplyLike(comment, null) },
                                    onReact = { reactionType -> performCommentOrReplyLike(comment, reactionType) },
                                    onReply = {
                                        if (effectiveIsGuest) {
                                            onDismiss()
                                            onRequestAuth?.invoke() ?: onAddComment("")
                                        } else {
                                            runWithCommentActionLoader {
                                                replyingToComment = comment
                                                replyingToAuthor = comment.author.name
                                                expandedCommentIds = expandedCommentIds + comment.id
                                                runCatching { commentInputFocusRequester.requestFocus() }
                                            }
                                        }
                                    },
                                    onLikeReply = { reply -> performCommentOrReplyLike(reply, null) },
                                    onReactReply = { reply, reactionType -> performCommentOrReplyLike(reply, reactionType) },
                                    onReplyToUser = { targetReply, targetName ->
                                        if (effectiveIsGuest) {
                                            onDismiss()
                                            onRequestAuth?.invoke() ?: onAddComment("")
                                        } else {
                                            runWithCommentActionLoader {
                                                replyingToComment = comment
                                                val targetUid = if (targetReply.userId > 0L) targetReply.userId else targetReply.author.id
                                                val resolvedUser = allUsers.find { it.id == targetUid }
                                                    ?: if (currentUser.id == targetUid && currentUser.id > 0L) currentUser else targetReply.author
                                                val displayName = targetName.takeIf { it.isNotBlank() && !it.equals("User", ignoreCase = true) }
                                                    ?: resolvedUser.name.ifBlank { targetReply.author.name }
                                                replyingToAuthor = displayName
                                                expandedCommentIds = expandedCommentIds + comment.id
                                                val mentionHandle = com.unera.social.data.SocialEntityParser.resolveMentionHandle(
                                                    resolvedUser.copy(name = displayName)
                                                )
                                                if (mentionHandle.isNotBlank()) {
                                                    val prefix = "@$mentionHandle "
                                                    if (!newCommentText.startsWith(prefix, ignoreCase = true)) {
                                                        val updated = prefix + newCommentText.trimStart()
                                                        newCommentText = updated
                                                        commentSelection = androidx.compose.ui.text.TextRange(updated.length)
                                                    }
                                                    if (targetUid > 0L) {
                                                        selectedMentionMap = selectedMentionMap + (mentionHandle.lowercase() to targetUid)
                                                    }
                                                }
                                                runCatching { commentInputFocusRequester.requestFocus() }
                                            }
                                        }
                                    },
                                    onMoreOptions = {
                                        runWithCommentActionLoader {
                                            selectedCommentForActions = comment
                                        }
                                    },
                                    onMoreOptionsReply = { reply ->
                                        runWithCommentActionLoader {
                                            selectedCommentForActions = reply
                                        }
                                    },
                                    onUserClick = { onProfileClick?.invoke(comment.author) },
                                    onUserClickReply = { replyAuthor -> onProfileClick?.invoke(replyAuthor) },
                                    allUsers = allUsers,
                                    currentUser = currentUser
                                )
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                }

                if (effectiveIsGuest) {
                    // Guests can read all discussions & reactions, but must log in to create comments or react
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgSurface)
                            .border(1.dp, AppColors.border)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Log in to join the discussion",
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                color = AppColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Button(
                            onClick = {
                                onDismiss()
                                onRequestAuth?.invoke() ?: onAddComment("")
                            },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.primaryBlue,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("discussions_guest_login_btn")
                        ) {
                            Text(
                                text = "Log in",
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                // Replying to banner if active
                if (replyingToAuthor != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgCardElevated)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Replying to ", fontSize = 12.sp, color = AppColors.textSecondary)
                            Text(text = replyingToAuthor ?: "", fontSize = 12.sp, color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = {
                                replyingToComment = null
                                replyingToAuthor = null
                            },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Cancel reply", tint = AppColors.textPrimary, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Selected image preview if chosen
                if (selectedImageUri != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgSurface)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Box(modifier = Modifier.wrapContentSize()) {
                            AsyncImage(
                                model = selectedImageUri,
                                contentDescription = "Selected comment attachment",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .height(72.dp)
                                    .widthIn(max = 100.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))
                            )
                            IconButton(
                                onClick = { selectedImageUri = null },
                                modifier = Modifier
                                    .size(22.dp)
                                    .align(Alignment.TopEnd)
                                    .offset(x = 6.dp, y = (-6).dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFEF4444))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove attachment",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                // Quick 3D Emojis Row (matching Feeds 3D reactions)
                if (showEmojiPicker) {
                    val emojiGifLoader = rememberReactionGifLoader()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgSurface)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FACEBOOK_REACTIONS.forEach { reaction ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        newCommentText += reaction.emoji
                                    }
                                    .padding(4.dp)
                            ) {
                                Reaction3DIcon(
                                    type = reaction.type,
                                    size = 30.dp,
                                    gifLoader = emojiGifLoader
                                )
                            }
                        }
                    }
                }

                // @Mention Autocomplete Panel directly above the comment input bar
                val commentFieldValue = remember(newCommentText, commentSelection) {
                    val safeStart = commentSelection.start.coerceIn(0, newCommentText.length)
                    val safeEnd = commentSelection.end.coerceIn(0, newCommentText.length)
                    androidx.compose.ui.text.input.TextFieldValue(
                        text = newCommentText,
                        selection = androidx.compose.ui.text.TextRange(safeStart, safeEnd)
                    )
                }
                val activeMention = remember(commentFieldValue.text, commentFieldValue.selection.end) {
                    com.unera.social.data.SocialEntityParser.detectActiveMentionQuery(
                        commentFieldValue.text,
                        commentFieldValue.selection.end
                    )
                }
                val socialActions = LocalSocialTextActions.current

                MentionAutocompletePanel(
                    activeMention = activeMention,
                    onSelectUser = { user ->
                        val token = activeMention ?: return@MentionAutocompletePanel
                        val (updatedText, newCursor) = com.unera.social.data.SocialEntityParser.insertMention(
                            commentFieldValue.text,
                            token,
                            user
                        )
                        val handleKey = com.unera.social.data.SocialEntityParser.resolveMentionHandle(user).lowercase()
                        selectedMentionMap = selectedMentionMap + (handleKey to user.id)
                        newCommentText = updatedText
                        commentSelection = androidx.compose.ui.text.TextRange(newCursor)
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    maxHeightDp = 190
                )

                // Sticky Bottom Input bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.bgSurface)
                        .border(1.dp, AppColors.border)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Image attachment button
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = "Attach image",
                            tint = if (selectedImageUri != null) AppColors.primaryBlue else AppColors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Emoji toggle button
                    IconButton(
                        onClick = { showEmojiPicker = !showEmojiPicker },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SentimentSatisfied,
                            contentDescription = "Emoji",
                            tint = if (showEmojiPicker) AppColors.primaryBlue else AppColors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    val mentionAccent = AppColors.primaryBlue
                    val commentVisualTransformation = remember(mentionAccent) {
                        SocialTextVisualTransformation(mentionAccent)
                    }

                    // Input Text Field
                    OutlinedTextField(
                        value = commentFieldValue,
                        onValueChange = { updated ->
                            newCommentText = updated.text
                            commentSelection = updated.selection
                        },
                        visualTransformation = commentVisualTransformation,
                        placeholder = {
                            Text(
                                text = if (replyingToAuthor != null) "Reply to $replyingToAuthor..." else "Comment as ${currentUser.name.split(" ").firstOrNull() ?: "you"}...",
                                color = AppColors.textMuted,
                                fontSize = 14.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AppColors.bgInput,
                            unfocusedContainerColor = AppColors.bgInput,
                            focusedTextColor = AppColors.textPrimary,
                            unfocusedTextColor = AppColors.textPrimary,
                            focusedBorderColor = AppColors.primaryBlue,
                            unfocusedBorderColor = AppColors.border
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(commentInputFocusRequester)
                            .padding(horizontal = 6.dp),
                        singleLine = true
                    )

                    // Send Button
                    val canSend = newCommentText.isNotBlank() || selectedImageUri != null
                    IconButton(
                        onClick = {
                            if (canSend) {
                                val trimmedText = newCommentText.trim()
                                val resolvedMentions = com.unera.social.data.SocialEntityParser.resolveMentionedUserIds(
                                    text = trimmedText,
                                    knownUsers = socialActions.knownUsers,
                                    selectedHandleToUserId = selectedMentionMap,
                                    excludeUserId = currentUser.id
                                )
                                val tempId = -System.currentTimeMillis()
                                if (replyingToComment != null) {
                                    val parentId = replyingToComment!!.id
                                    val targetAuthorName = replyingToAuthor ?: replyingToComment!!.author.name
                                    if (currentUser.id <= 0L) {
                                        onAddReply?.invoke(parentId, trimmedText)
                                    } else {
                                        val attachmentUriStr = selectedImageUri?.toString()
                                        val optimisticReply = Comment(
                                            id = tempId,
                                            author = currentUser,
                                            text = trimmedText,
                                            timestamp = "Just now",
                                            parentCommentId = parentId,
                                            replyToAuthorName = if (!targetAuthorName.equals(replyingToComment!!.author.name, ignoreCase = true)) targetAuthorName else null,
                                            imageUrl = attachmentUriStr,
                                            userId = currentUser.id
                                        )
                                        // Add reply at the bottom of parent comment's replies
                                        liveComments = liveComments.map { p ->
                                            if (p.id == parentId) {
                                                p.copy(replies = (p.replies.filter { it.id != tempId } + optimisticReply).distinctBy { it.id })
                                            } else p
                                        }
                                        expandedCommentIds = expandedCommentIds + parentId
                                        postState = postState.copy(commentsCount = postState.commentsCount + 1)
                                        coroutineScope.launch {
                                            val result = FeedInteractionApiService.addComment(
                                                post = post,
                                                userId = currentUser.id,
                                                text = trimmedText,
                                                parentCommentId = parentId,
                                                imageUrl = attachmentUriStr,
                                                mentionedUserIds = resolvedMentions
                                            )
                                            if (result?.comment != null) {
                                                val serverComment = result.comment.copy(
                                                    parentCommentId = parentId,
                                                    replyToAuthorName = result.comment.replyToAuthorName ?: optimisticReply.replyToAuthorName
                                                )
                                                liveComments = liveComments.map { p ->
                                                    if (p.id == parentId) {
                                                        val updatedReplies = p.replies.map { r ->
                                                            if (r.id == tempId) serverComment else r
                                                        }.distinctBy { it.id }
                                                        p.copy(replies = updatedReplies)
                                                    } else p
                                                }
                                                onSyncReplyAdded?.invoke(parentId, serverComment)
                                                if (resolvedMentions.isNotEmpty()) {
                                                    com.unera.social.data.NotificationsApiService.sendMentionNotifications(
                                                        actorId = currentUser.id,
                                                        mentionedUserIds = resolvedMentions,
                                                        entityType = "reply",
                                                        entityId = post.id,
                                                        commentId = serverComment.id,
                                                        groupId = post.groupId,
                                                        previewText = trimmedText
                                                    )
                                                }
                                            } else {
                                                // Roll back failed optimistic reply
                                                liveComments = liveComments.map { p ->
                                                    if (p.id == parentId) {
                                                        p.copy(replies = p.replies.filter { it.id != tempId })
                                                    } else p
                                                }
                                                postState = postState.copy(commentsCount = (postState.commentsCount - 1).coerceAtLeast(0))
                                                android.widget.Toast.makeText(
                                                    dialogContext,
                                                    "Could not post reply. Please try again.",
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    }
                                } else {
                                    val optimistic = Comment(
                                        id = tempId,
                                        author = currentUser,
                                        text = trimmedText,
                                        timestamp = "Just now",
                                        imageUrl = selectedImageUri?.toString()
                                    )
                                    // Prevent adding duplicate pending comments with identical text and author
                                    val withoutDuplicates = liveComments.filterNot { it.id < 0 && it.text.trim() == trimmedText && it.author.id == currentUser.id }
                                    liveComments = withoutDuplicates.filter { it.id != tempId } + optimistic
                                    onAddComment(trimmedText)
                                    coroutineScope.launch {
                                        delay(100)
                                        val target = (liveComments.size + 1).coerceAtLeast(0)
                                        listState.animateScrollToItem(target)
                                    }
                                }
                                newCommentText = ""
                                commentSelection = androidx.compose.ui.text.TextRange(0)
                                selectedMentionMap = emptyMap()
                                selectedImageUri = null
                                replyingToComment = null
                                replyingToAuthor = null
                                showEmojiPicker = false
                            }
                        },
                        enabled = canSend,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (canSend) AppColors.primaryBlue else AppColors.bgChip)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = if (canSend) Color.White else AppColors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                }
            }

            CommentActionLoaderOverlay(visible = isActionLoading)
        }

        // Comment Action Modal
        selectedCommentForActions?.let { c ->
            val itemType = when {
                post.postType == "group_post" || post.groupId != null -> "group_post"
                post.song != null || post.postType in listOf("song", "music") -> "song"
                post.product != null || post.postType in listOf("product", "marketplace") -> "product"
                post.event != null || post.postType == "event" -> "event"
                post.story != null || post.postType == "story" -> "story"
                else -> "post"
            }
            CommentActionModal(
                isOpen = true,
                onClose = { selectedCommentForActions = null },
                comment = c,
                currentUserId = currentUser.id,
                isAdmin = !effectiveIsGuest && currentUser.role in listOf("admin", "moderator"),
                onToggleHide = if (effectiveIsGuest) null else { commentId ->
                    val newHidden = !c.isHidden
                    liveComments = liveComments.map { p ->
                        when {
                            p.id == commentId -> p.copy(isHidden = newHidden)
                            p.replies.any { it.id == commentId } -> p.copy(
                                replies = p.replies.map { r -> if (r.id == commentId) r.copy(isHidden = newHidden) else r }
                            )
                            else -> p
                        }
                    }
                    coroutineScope.launch {
                        FeedInteractionApiService.hideComment(
                            itemType = itemType,
                            commentId = commentId,
                            userId = currentUser.id,
                            parentId = post.id,
                            action = if (newHidden) "hide" else "unhide"
                        )
                    }
                    onToggleHideComment?.invoke(commentId, newHidden)
                    selectedCommentForActions = null
                },
                onDelete = if (effectiveIsGuest) null else { commentId ->
                    liveComments = liveComments
                        .filter { it.id != commentId }
                        .map { p -> p.copy(replies = p.replies.filter { it.id != commentId }) }
                    coroutineScope.launch {
                        FeedInteractionApiService.deleteComment(
                            itemType = itemType,
                            commentId = commentId,
                            userId = currentUser.id,
                            parentId = post.id
                        )
                    }
                    onDeleteComment?.invoke(commentId)
                    selectedCommentForActions = null
                },
                onReply = if (effectiveIsGuest) null else { comment ->
                    val rootParent = if (comment.parentCommentId != null && comment.parentCommentId > 0L) {
                        liveComments.find { it.id == comment.parentCommentId } ?: comment
                    } else comment
                    replyingToComment = rootParent
                    replyingToAuthor = comment.author.name
                    expandedCommentIds = expandedCommentIds + rootParent.id
                    runCatching { commentInputFocusRequester.requestFocus() }
                }
            )
        }

        if (showReactionsSheet) {
            ReactionsSheetDialog(
                post = postState,
                allUsers = allUsers,
                viewerId = currentUser.id,
                onDismiss = { showReactionsSheet = false },
                onUserClick = { user ->
                    showReactionsSheet = false
                    onProfileClick?.invoke(user)
                }
            )
        }

        // Share Destination Bottom Sheet inside Discussion (so Share lets user pick where to share instead of auto-counting)
        if (showShareSheet) {
            val dispatchShare: (String) -> Unit = { dest ->
                showShareSheet = false
                if (currentUser.id > 0L) {
                    postState = postState.copy(sharesCount = postState.sharesCount + 1)
                }
                if (onSharePostWithDestination != null) {
                    onSharePostWithDestination(dest)
                } else {
                    onSharePost?.invoke()
                }
            }
            ShareBottomSheetDialog(
                post = postState,
                onDismiss = { showShareSheet = false },
                onShareToFeed = { dispatchShare("feed") },
                onShareToGroup = { dispatchShare("group") },
                onSendMessage = { dispatchShare("message") },
                onCopyLink = { dispatchShare("copy") }
            )
        }
        }
        }
    }
}

/**
 * Facebook Reel Comments Bottom Sheet Dialog:
 * Half-screen sliding bottom sheet panel displaying all discussions/comments for the reel.
 * Uses the exact same comment text sizes (20.sp for comment body, 19.sp for author name),
 * thread lines, replies, likes/reactions dock, image attachments, emoji picker, and full feature set
 * as Feedscreen, presented as a Facebook Reel bottom panel over the playing video.
 */
@Composable
fun ReelCommentsBottomSheetDialog(
    post: Post,
    currentUser: User,
    onDismiss: () -> Unit,
    onAddComment: (String) -> Unit = {},
    onAddReply: ((Long, String) -> Unit)? = null,
    onLikeComment: (Long) -> Unit = {},
    onDeleteComment: ((Long) -> Unit)? = null,
    onToggleHideComment: ((Long, Boolean) -> Unit)? = null,
    onProfileClick: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    onSyncCommentLike: ((commentId: Long, isLiked: Boolean, likesCount: Int, reactionType: String?) -> Unit)? = null,
    onSyncReplyAdded: ((parentId: Long, confirmedReply: Comment) -> Unit)? = null,
    isGuest: Boolean = false,
    onRequestAuth: (() -> Unit)? = null
) {
    val effectiveIsGuest = isGuest || currentUser.id <= 0L || currentUser.role.equals("guest", ignoreCase = true)
    val coroutineScope = rememberCoroutineScope()
    val dialogContext = LocalContext.current
    val parentSocialActions = LocalSocialTextActions.current
    var newCommentText by remember { mutableStateOf("") }
    var reelCommentSel by remember { mutableStateOf(androidx.compose.ui.text.TextRange(0)) }
    var selectedMentionMap by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var replyingToComment by remember { mutableStateOf<Comment?>(null) }
    var replyingToAuthor by remember { mutableStateOf<String?>(null) }
    var expandedCommentIds by remember { mutableStateOf(setOf<Long>()) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var selectedCommentForActions by remember { mutableStateOf<Comment?>(null) }
    var isActionLoading by remember { mutableStateOf(false) }
    var actionLoaderJob by remember { mutableStateOf<Job?>(null) }
    val commentInputFocusRequester = remember { FocusRequester() }
    DisposableEffect(Unit) {
        onDispose { actionLoaderJob?.cancel() }
    }
    fun runWithCommentActionLoader(action: () -> Unit) {
        actionLoaderJob?.cancel()
        actionLoaderJob = coroutineScope.launch {
            isActionLoading = true
            try {
                delay(200)
                action()
            } finally {
                isActionLoading = false
            }
        }
    }
    val listState = rememberLazyListState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        selectedImageUri = uri
    }

    var liveComments by remember(post.id) {
        mutableStateOf(FeedInteractionApiService.organizeCommentsIntoThreads(post.comments))
    }
    var isLoadingComments by remember(post.id) { mutableStateOf(post.comments.isEmpty()) }

    LaunchedEffect(post.id) {
        val fetched = FeedInteractionApiService.fetchComments(post, currentUser.id)
        if (fetched.isNotEmpty() || post.comments.isEmpty()) {
            val confirmed = fetched.filter { it.id > 0 }
            val pending = liveComments.filter { it.id < 0 }.filterNot { pend ->
                confirmed.any { conf ->
                    conf.author.id == pend.author.id && conf.text.trim() == pend.text.trim()
                }
            }.distinctBy { "${it.author.id}_${it.text.trim()}" }
            val allMerged = (confirmed + pending).distinctBy { it.id }
            liveComments = FeedInteractionApiService.organizeCommentsIntoThreads(allMerged)
        }
        isLoadingComments = false
    }

    val quickEmojis = listOf("❤️", "🔥", "😂", "👏", "🙌", "😍", "✨", "💯", "🎉")
    val totalDiscussions = if (liveComments.isNotEmpty()) {
        liveComments.sumOf { 1 + it.replies.size }
    } else post.commentsCount

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        CompositionLocalProvider(
            LocalSocialTextActions provides parentSocialActions.copy(
                onMentionClick = { username, userId ->
                    onDismiss()
                    parentSocialActions.onMentionClick(username, userId)
                },
                onHashtagClick = { tag ->
                    onDismiss()
                    parentSocialActions.onHashtagClick(tag)
                }
            )
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.68f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* prevent dismiss when clicking panel */ }
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .testTag("reel_comments_bottom_sheet_dialog"),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Top drag handle bar (Facebook Reel style)
                    Box(
                        modifier = Modifier
                            .padding(top = 10.dp, bottom = 4.dp)
                            .size(44.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AppColors.borderStrong)
                            .align(Alignment.CenterHorizontally)
                    )

                    // Header row: Title with total discussions & Close X button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (totalDiscussions > 0) "${formatCount(totalDiscussions)} Discuss.." else "Discussions",
                            fontSize = 19.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(AppColors.bgChip)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close discussions",
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = AppColors.border, thickness = 1.dp)

                    // Scrollable list of comments & replies (same styling & text sizes as FeedScreen)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (isLoadingComments && liveComments.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = AppColors.primaryBlue,
                                        modifier = Modifier.size(32.dp),
                                        strokeWidth = 3.dp
                                    )
                                }
                            }
                        } else if (liveComments.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "No discussions yet",
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.textPrimary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (effectiveIsGuest) "Sign in to start a discussion!" else "Be the first to start a discussion!",
                                            fontSize = 14.sp,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }
                            }
                        } else {
                            items(liveComments, key = { it.id }) { comment ->
                                val isExpanded = expandedCommentIds.contains(comment.id)
                                val itemType = "post"

                                val updateCommentOrReply: (Long, (Comment) -> Comment) -> Unit = { targetId, transform ->
                                    liveComments = liveComments.map { p ->
                                        when {
                                            p.id == targetId -> transform(p)
                                            p.replies.any { it.id == targetId } -> p.copy(
                                                replies = p.replies.map { r -> if (r.id == targetId) transform(r) else r }
                                            )
                                            else -> p
                                        }
                                    }
                                }
                                val performCommentOrReplyLike: (Comment, String?) -> Unit = { target, explicitReaction ->
                                    if (effectiveIsGuest) {
                                        onDismiss()
                                        onRequestAuth?.invoke() ?: onLikeComment(target.id)
                                    } else if (target.id > 0L) {
                                        val prevLiked = target.isLiked
                                        val prevCount = target.likesCount
                                        val prevReaction = target.myReaction
                                        val newLiked = if (explicitReaction != null) true else !prevLiked
                                        val newCount = when {
                                            explicitReaction != null -> if (!prevLiked) prevCount + 1 else prevCount
                                            newLiked -> prevCount + 1
                                            else -> (prevCount - 1).coerceAtLeast(0)
                                        }
                                        val newReaction = if (newLiked) (explicitReaction ?: "like") else null
                                        val shouldCallToggleApi = explicitReaction == null || !prevLiked

                                        updateCommentOrReply(target.id) { c ->
                                            c.copy(isLiked = newLiked, myReaction = newReaction, likesCount = newCount)
                                        }
                                        com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                            c.copy(isLiked = newLiked, myReaction = newReaction, likesCount = newCount)
                                        }
                                        onSyncCommentLike?.invoke(target.id, newLiked, newCount, newReaction)

                                        if (shouldCallToggleApi) {
                                            coroutineScope.launch {
                                                val res = FeedInteractionApiService.likeCommentDetailed(
                                                    itemType = itemType,
                                                    commentId = target.id,
                                                    userId = currentUser.id
                                                )
                                                if (res.success) {
                                                    val finalLiked = res.isLiked ?: newLiked
                                                    val finalCount = res.likesCount ?: newCount
                                                    val finalReaction = if (finalLiked) (newReaction ?: "like") else null
                                                    updateCommentOrReply(target.id) { c ->
                                                        c.copy(isLiked = finalLiked, myReaction = finalReaction, likesCount = finalCount)
                                                    }
                                                    com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                                        c.copy(isLiked = finalLiked, myReaction = finalReaction, likesCount = finalCount)
                                                    }
                                                    onSyncCommentLike?.invoke(target.id, finalLiked, finalCount, finalReaction)
                                                } else {
                                                    updateCommentOrReply(target.id) { c ->
                                                        c.copy(isLiked = prevLiked, myReaction = prevReaction, likesCount = prevCount)
                                                    }
                                                    com.unera.social.data.CommentsCache.updateCachedComment(target.id) { c ->
                                                        c.copy(isLiked = prevLiked, myReaction = prevReaction, likesCount = prevCount)
                                                    }
                                                    onSyncCommentLike?.invoke(target.id, prevLiked, prevCount, prevReaction)
                                                }
                                            }
                                        }
                                    }
                                }

                                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                    CommentItemRow(
                                        comment = comment,
                                        isExpanded = isExpanded,
                                        onToggleExpand = {
                                            expandedCommentIds = if (isExpanded) {
                                                expandedCommentIds - comment.id
                                            } else {
                                                expandedCommentIds + comment.id
                                            }
                                        },
                                        onLike = { performCommentOrReplyLike(comment, null) },
                                        onReact = { reactionType -> performCommentOrReplyLike(comment, reactionType) },
                                        onReply = {
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequestAuth?.invoke() ?: onAddComment("")
                                            } else {
                                                runWithCommentActionLoader {
                                                    replyingToComment = comment
                                                    replyingToAuthor = comment.author.name
                                                    expandedCommentIds = expandedCommentIds + comment.id
                                                    runCatching { commentInputFocusRequester.requestFocus() }
                                                }
                                            }
                                        },
                                        onLikeReply = { reply -> performCommentOrReplyLike(reply, null) },
                                        onReactReply = { reply, reactionType -> performCommentOrReplyLike(reply, reactionType) },
                                        onReplyToUser = { targetReply, targetName ->
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequestAuth?.invoke() ?: onAddComment("")
                                            } else {
                                                runWithCommentActionLoader {
                                                    replyingToComment = comment
                                                    val targetUid = if (targetReply.userId > 0L) targetReply.userId else targetReply.author.id
                                                    val resolvedUser = allUsers.find { it.id == targetUid }
                                                        ?: if (currentUser.id == targetUid && currentUser.id > 0L) currentUser else targetReply.author
                                                    val displayName = targetName.takeIf { it.isNotBlank() && !it.equals("User", ignoreCase = true) }
                                                        ?: resolvedUser.name.ifBlank { targetReply.author.name }
                                                    replyingToAuthor = displayName
                                                    expandedCommentIds = expandedCommentIds + comment.id
                                                    val mentionHandle = com.unera.social.data.SocialEntityParser.resolveMentionHandle(
                                                        resolvedUser.copy(name = displayName)
                                                    )
                                                    if (mentionHandle.isNotBlank()) {
                                                        val prefix = "@$mentionHandle "
                                                        if (!newCommentText.startsWith(prefix, ignoreCase = true)) {
                                                            val updated = prefix + newCommentText.trimStart()
                                                            newCommentText = updated
                                                            reelCommentSel = androidx.compose.ui.text.TextRange(updated.length)
                                                        }
                                                        if (targetUid > 0L) {
                                                            selectedMentionMap = selectedMentionMap + (mentionHandle.lowercase() to targetUid)
                                                        }
                                                    }
                                                    runCatching { commentInputFocusRequester.requestFocus() }
                                                }
                                            }
                                        },
                                        onMoreOptions = {
                                            runWithCommentActionLoader {
                                                selectedCommentForActions = comment
                                            }
                                        },
                                        onMoreOptionsReply = { reply ->
                                            runWithCommentActionLoader {
                                                selectedCommentForActions = reply
                                            }
                                        },
                                        onUserClick = { onProfileClick?.invoke(comment.author) },
                                        onUserClickReply = { replyAuthor -> onProfileClick?.invoke(replyAuthor) },
                                        allUsers = allUsers,
                                        currentUser = currentUser
                                    )
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    if (effectiveIsGuest) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgSurface)
                                .border(1.dp, AppColors.border)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Log in to join the discussion",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Button(
                                onClick = {
                                    onDismiss()
                                    onRequestAuth?.invoke() ?: onAddComment("")
                                },
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.primaryBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(38.dp)
                                    .testTag("reel_discussions_guest_login_btn")
                            ) {
                                Text(
                                    text = "Log in",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                    // Replying to banner if active
                    if (replyingToAuthor != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCardElevated)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Reply,
                                    contentDescription = null,
                                    tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "Replying to ", fontSize = 12.sp, color = AppColors.textSecondary)
                                Text(text = replyingToAuthor ?: "", fontSize = 12.sp, color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = {
                                    replyingToComment = null
                                    replyingToAuthor = null
                                },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Cancel reply", tint = AppColors.textPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // Selected image preview if chosen
                    if (selectedImageUri != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgCard)
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Box(modifier = Modifier.size(60.dp)) {
                                AsyncImage(
                                    model = selectedImageUri,
                                    contentDescription = "Selected attachment",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, AppColors.borderStrong, RoundedCornerShape(8.dp))
                                )
                                IconButton(
                                    onClick = { selectedImageUri = null },
                                    modifier = Modifier
                                        .size(20.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.7f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove image",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Quick 3D emoji picker bar (matching Feeds 3D reactions)
                    if (showEmojiPicker) {
                        val reelEmojiGifLoader = rememberReactionGifLoader()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgSurface)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FACEBOOK_REACTIONS.forEach { reaction ->
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { newCommentText += reaction.emoji }
                                        .padding(4.dp)
                                ) {
                                    Reaction3DIcon(
                                        type = reaction.type,
                                        size = 30.dp,
                                        gifLoader = reelEmojiGifLoader
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Comment Input Box (Feedscreen matching)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bgSurface)
                            .border(1.dp, AppColors.border)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FeatheredAvatar(
                            name = currentUser.name,
                            imageUrl = currentUser.profileImageUrl,
                            size = 36.dp,
                            username = currentUser.username
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        // Image attachment button
                        IconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "Attach image",
                                tint = if (selectedImageUri != null) AppColors.primaryBlue else AppColors.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Emoji toggle button
                        IconButton(
                            onClick = { showEmojiPicker = !showEmojiPicker },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SentimentSatisfied,
                                contentDescription = "Emoji",
                                tint = if (showEmojiPicker) AppColors.primaryBlue else AppColors.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // @Mention autocomplete for Reel comments
                        val reelFieldVal = remember(newCommentText, reelCommentSel) {
                            val s = reelCommentSel.start.coerceIn(0, newCommentText.length)
                            val e = reelCommentSel.end.coerceIn(0, newCommentText.length)
                            androidx.compose.ui.text.input.TextFieldValue(
                                text = newCommentText,
                                selection = androidx.compose.ui.text.TextRange(s, e)
                            )
                        }
                        val reelActiveMention = remember(reelFieldVal.text, reelFieldVal.selection.end) {
                            com.unera.social.data.SocialEntityParser.detectActiveMentionQuery(
                                reelFieldVal.text,
                                reelFieldVal.selection.end
                            )
                        }
                        val reelAccent = AppColors.primaryBlue
                        val reelVisualTransformation = remember(reelAccent) {
                            SocialTextVisualTransformation(reelAccent)
                        }

                        // Text field
                        Column(modifier = Modifier.weight(1f)) {
                            MentionAutocompletePanel(
                                activeMention = reelActiveMention,
                                onSelectUser = { user ->
                                    val token = reelActiveMention ?: return@MentionAutocompletePanel
                                    val (updatedText, newCursor) = com.unera.social.data.SocialEntityParser.insertMention(
                                        reelFieldVal.text,
                                        token,
                                        user
                                    )
                                    newCommentText = updatedText
                                    reelCommentSel = androidx.compose.ui.text.TextRange(newCursor)
                                },
                                modifier = Modifier.padding(bottom = 6.dp),
                                maxHeightDp = 170
                            )
                            OutlinedTextField(
                                value = reelFieldVal,
                                onValueChange = { updated ->
                                    newCommentText = updated.text
                                    reelCommentSel = updated.selection
                                },
                                visualTransformation = reelVisualTransformation,
                                placeholder = {
                                    Text(
                                        text = if (replyingToAuthor != null) "Reply to $replyingToAuthor..." else "Comment as ${currentUser.name.split(" ").firstOrNull() ?: "you"}...",
                                        color = AppColors.textMuted,
                                        fontSize = 14.sp
                                    )
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = AppColors.bgInput,
                                    unfocusedContainerColor = AppColors.bgInput,
                                    focusedTextColor = AppColors.textPrimary,
                                    unfocusedTextColor = AppColors.textPrimary,
                                    focusedBorderColor = AppColors.primaryBlue,
                                    unfocusedBorderColor = AppColors.border
                                ),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(commentInputFocusRequester)
                                    .padding(horizontal = 4.dp),
                                singleLine = true
                            )
                        }

                        // Send Button
                        val canSend = newCommentText.isNotBlank() || selectedImageUri != null
                        IconButton(
                            onClick = {
                                if (canSend) {
                                    val trimmedText = newCommentText.trim()
                                    val resolvedMentions = com.unera.social.data.SocialEntityParser.resolveMentionedUserIds(
                                        text = trimmedText,
                                        knownUsers = parentSocialActions.knownUsers,
                                        selectedHandleToUserId = selectedMentionMap,
                                        excludeUserId = currentUser.id
                                    )
                                    val tempId = -System.currentTimeMillis()
                                    if (replyingToComment != null) {
                                        val parentId = replyingToComment!!.id
                                        val targetAuthorName = replyingToAuthor ?: replyingToComment!!.author.name
                                        if (currentUser.id <= 0L) {
                                            onAddReply?.invoke(parentId, trimmedText)
                                        } else {
                                            val attachmentUriStr = selectedImageUri?.toString()
                                            val optimisticReply = Comment(
                                                id = tempId,
                                                author = currentUser,
                                                text = trimmedText,
                                                timestamp = "Just now",
                                                parentCommentId = parentId,
                                                replyToAuthorName = if (!targetAuthorName.equals(replyingToComment!!.author.name, ignoreCase = true)) targetAuthorName else null,
                                                imageUrl = attachmentUriStr,
                                                userId = currentUser.id
                                            )
                                            liveComments = liveComments.map { p ->
                                                if (p.id == parentId) {
                                                    p.copy(replies = (p.replies.filter { it.id != tempId } + optimisticReply).distinctBy { it.id })
                                                } else p
                                            }
                                            expandedCommentIds = expandedCommentIds + parentId
                                            coroutineScope.launch {
                                                val result = FeedInteractionApiService.addComment(
                                                    post = post,
                                                    userId = currentUser.id,
                                                    text = trimmedText,
                                                    parentCommentId = parentId,
                                                    imageUrl = attachmentUriStr,
                                                    mentionedUserIds = resolvedMentions
                                                )
                                                if (result?.comment != null) {
                                                    val serverComment = result.comment.copy(
                                                        parentCommentId = parentId,
                                                        replyToAuthorName = result.comment.replyToAuthorName ?: optimisticReply.replyToAuthorName
                                                    )
                                                    liveComments = liveComments.map { p ->
                                                        if (p.id == parentId) {
                                                            val updatedReplies = p.replies.map { r ->
                                                                if (r.id == tempId) serverComment else r
                                                            }.distinctBy { it.id }
                                                            p.copy(replies = updatedReplies)
                                                        } else p
                                                    }
                                                    onSyncReplyAdded?.invoke(parentId, serverComment)
                                                    if (resolvedMentions.isNotEmpty()) {
                                                        com.unera.social.data.NotificationsApiService.sendMentionNotifications(
                                                            actorId = currentUser.id,
                                                            mentionedUserIds = resolvedMentions,
                                                            entityType = "reply",
                                                            entityId = post.id,
                                                            commentId = serverComment.id,
                                                            groupId = post.groupId,
                                                            previewText = trimmedText
                                                        )
                                                    }
                                                } else {
                                                    liveComments = liveComments.map { p ->
                                                        if (p.id == parentId) {
                                                            p.copy(replies = p.replies.filter { it.id != tempId })
                                                        } else p
                                                    }
                                                    android.widget.Toast.makeText(
                                                        dialogContext,
                                                        "Could not post reply. Please try again.",
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    } else {
                                        val optimistic = Comment(
                                            id = tempId,
                                            author = currentUser,
                                            text = trimmedText,
                                            timestamp = "Just now",
                                            imageUrl = selectedImageUri?.toString()
                                        )
                                        val withoutDuplicates = liveComments.filterNot { it.id < 0 && it.text.trim() == trimmedText && it.author.id == currentUser.id }
                                        liveComments = withoutDuplicates.filter { it.id != tempId } + optimistic
                                        onAddComment(trimmedText)
                                        coroutineScope.launch {
                                            delay(100)
                                            val target = (liveComments.size + 1).coerceAtLeast(0)
                                            listState.animateScrollToItem(target)
                                        }
                                    }
                                    newCommentText = ""
                                    reelCommentSel = androidx.compose.ui.text.TextRange(0)
                                    selectedMentionMap = emptyMap()
                                    selectedImageUri = null
                                    replyingToComment = null
                                    replyingToAuthor = null
                                    showEmojiPicker = false
                                }
                            },
                            enabled = canSend,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (canSend) AppColors.primaryBlue else AppColors.bgChip)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = if (canSend) Color.White else AppColors.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    }
                }
            }

            CommentActionLoaderOverlay(visible = isActionLoading)
        }

        // Comment Action Modal
        selectedCommentForActions?.let { c ->
            val itemType = "post"
            CommentActionModal(
                isOpen = true,
                onClose = { selectedCommentForActions = null },
                comment = c,
                currentUserId = currentUser.id,
                isAdmin = !effectiveIsGuest && currentUser.role in listOf("admin", "moderator"),
                onToggleHide = if (effectiveIsGuest) null else { commentId ->
                    val newHidden = !c.isHidden
                    liveComments = liveComments.map { p ->
                        when {
                            p.id == commentId -> p.copy(isHidden = newHidden)
                            p.replies.any { it.id == commentId } -> p.copy(
                                replies = p.replies.map { r -> if (r.id == commentId) r.copy(isHidden = newHidden) else r }
                            )
                            else -> p
                        }
                    }
                    coroutineScope.launch {
                        FeedInteractionApiService.hideComment(
                            itemType = itemType,
                            commentId = commentId,
                            userId = currentUser.id,
                            parentId = post.id,
                            action = if (newHidden) "hide" else "unhide"
                        )
                    }
                    onToggleHideComment?.invoke(commentId, newHidden)
                    selectedCommentForActions = null
                },
                onDelete = if (effectiveIsGuest) null else { commentId ->
                    liveComments = liveComments
                        .filter { it.id != commentId }
                        .map { p -> p.copy(replies = p.replies.filter { it.id != commentId }) }
                    coroutineScope.launch {
                        FeedInteractionApiService.deleteComment(
                            itemType = itemType,
                            commentId = commentId,
                            userId = currentUser.id,
                            parentId = post.id
                        )
                    }
                    onDeleteComment?.invoke(commentId)
                    selectedCommentForActions = null
                },
                onReply = if (effectiveIsGuest) null else { comment ->
                    val rootParent = if (comment.parentCommentId != null && comment.parentCommentId > 0L) {
                        liveComments.find { it.id == comment.parentCommentId } ?: comment
                    } else comment
                    replyingToComment = rootParent
                    replyingToAuthor = comment.author.name
                    expandedCommentIds = expandedCommentIds + rootParent.id
                    runCatching { commentInputFocusRequester.requestFocus() }
                }
            )
        }
        }
    }
}

/**
 * Story Comments / Discussions Bottom Sheet Dialog:
 * Exact same size, layout, typography (19.sp header, 19.sp author name, 20.sp comment body),
 * threaded replies, 7-reaction dock, image attachments, emoji picker, and hide/unhide/delete
 * action modal as ReelCommentsBottomSheetDialog, backed by live /api/stories/:id/comments endpoints.
 */
@Composable
fun StoryCommentsBottomSheetDialog(
    story: Story,
    currentUser: User,
    storyComments: List<StoryComment>,
    isLoading: Boolean = false,
    isGuest: Boolean = false,
    onRequireAuth: () -> Unit = {},
    onDismiss: () -> Unit,
    onRefreshComments: () -> Unit = {},
    onAddComment: (content: String, imageUrl: String?, parentId: Long?) -> Unit,
    onLikeComment: (Long) -> Unit,
    onReactComment: ((Long, String) -> Unit)? = null,
    onToggleHideComment: (Long, Boolean) -> Unit,
    onDeleteComment: (Long) -> Unit,
    onProfileClick: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList()
) {
    val coroutineScope = rememberCoroutineScope()
    val effectiveIsGuest = isGuest || currentUser.id <= 0L || currentUser.role.equals("guest", ignoreCase = true)
    val gifLoader = rememberReactionGifLoader()
    var newCommentText by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var replyingToComment by remember { mutableStateOf<Comment?>(null) }
    var replyingToAuthor by remember { mutableStateOf<String?>(null) }
    var expandedCommentIds by remember { mutableStateOf(setOf<Long>()) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var selectedCommentForActions by remember { mutableStateOf<Comment?>(null) }
    var isActionLoading by remember { mutableStateOf(false) }
    var actionLoaderJob by remember { mutableStateOf<Job?>(null) }
    val commentInputFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    DisposableEffect(Unit) {
        onDispose { actionLoaderJob?.cancel() }
    }

    fun runWithCommentActionLoader(action: () -> Unit) {
        actionLoaderJob?.cancel()
        actionLoaderJob = coroutineScope.launch {
            isActionLoading = true
            try {
                delay(200)
                action()
            } finally {
                isActionLoading = false
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        selectedImageUri = uri
    }

    // Fetch live comments via GET /api/stories/:id/comments?viewerId=X whenever sheet opens for a story
    LaunchedEffect(story.id) {
        onRefreshComments()
    }

    val threadedComments = remember(storyComments) {
        val mapped = storyComments.map { sc ->
            val resolvedName = sc.name.ifBlank { sc.username.removePrefix("@").ifBlank { "User" } }
            Comment(
                id = sc.id,
                userId = sc.userId,
                author = User(
                    id = sc.userId,
                    name = resolvedName,
                    username = sc.username,
                    profileImageUrl = sc.profileImageUrl,
                    isVerified = sc.isVerified
                ),
                text = sc.content,
                timestamp = sc.createdAt.ifBlank { "Just now" },
                likesCount = sc.likesCount,
                isLiked = sc.likedByMe,
                myReaction = sc.myReaction,
                imageUrl = sc.imageUrl,
                parentCommentId = sc.parentId,
                isHidden = sc.isHidden
            )
        }
        FeedInteractionApiService.organizeCommentsIntoThreads(mapped)
    }

    val totalDiscussions = if (threadedComments.isNotEmpty()) {
        threadedComments.sumOf { 1 + it.replies.size }
    } else story.commentsCount

    val canModerateStory = !effectiveIsGuest && (
        currentUser.role.lowercase() in listOf("admin", "moderator") ||
            (currentUser.id > 0L && currentUser.id == story.author.id)
        )

    val parentStorySocialActions = LocalSocialTextActions.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        CompositionLocalProvider(
            LocalSocialTextActions provides parentStorySocialActions.copy(
                onMentionClick = { username, userId ->
                    onDismiss()
                    parentStorySocialActions.onMentionClick(username, userId)
                },
                onHashtagClick = { tag ->
                    onDismiss()
                    parentStorySocialActions.onHashtagClick(tag)
                }
            )
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.68f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* prevent dismiss when clicking panel */ }
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .testTag("story_comments_bottom_sheet_dialog"),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    // Top drag handle bar (matching ReelCommentsBottomSheetDialog)
                    Box(
                        modifier = Modifier
                            .padding(top = 10.dp, bottom = 4.dp)
                            .size(44.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AppColors.borderStrong)
                            .align(Alignment.CenterHorizontally)
                    )

                    // Header row: Title with total discussions & Close X button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (totalDiscussions > 0) "${formatCount(totalDiscussions)} Discuss.." else "Discussions",
                            fontSize = 19.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(AppColors.bgChip)
                                .testTag("story_discussions_close_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close discussions",
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = AppColors.border, thickness = 1.dp)

                    // Scrollable list of live story discussions & replies (exact ReelVideo comment panel styling)
                    ProvideScrollGestureGuard(listState) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (isLoading && threadedComments.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = AppColors.primaryBlue,
                                        modifier = Modifier.size(32.dp),
                                        strokeWidth = 3.dp
                                    )
                                }
                            }
                        } else if (threadedComments.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "No discussions yet",
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.textPrimary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (effectiveIsGuest) "Sign in to start a discussion!" else "Be the first to start a discussion!",
                                            fontSize = 14.sp,
                                            color = AppColors.textSecondary
                                        )
                                    }
                                }
                            }
                        } else {
                            items(threadedComments, key = { it.id }) { comment ->
                                val isExpanded = expandedCommentIds.contains(comment.id)

                                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                    CommentItemRow(
                                        comment = comment,
                                        isExpanded = isExpanded,
                                        onToggleExpand = {
                                            expandedCommentIds = if (isExpanded) {
                                                expandedCommentIds - comment.id
                                            } else {
                                                expandedCommentIds + comment.id
                                            }
                                        },
                                        onLike = {
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                onLikeComment(comment.id)
                                            }
                                        },
                                        onReact = { reactionType ->
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                onReactComment?.invoke(comment.id, reactionType) ?: onLikeComment(comment.id)
                                            }
                                        },
                                        onReply = {
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                runWithCommentActionLoader {
                                                    replyingToComment = comment
                                                    replyingToAuthor = comment.author.name
                                                    runCatching { commentInputFocusRequester.requestFocus() }
                                                }
                                            }
                                        },
                                        onLikeReply = { reply ->
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                onLikeComment(reply.id)
                                            }
                                        },
                                        onReactReply = { reply, reactionType ->
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                onReactComment?.invoke(reply.id, reactionType) ?: onLikeComment(reply.id)
                                            }
                                        },
                                        onReplyToUser = { _, targetName ->
                                            if (effectiveIsGuest) {
                                                onDismiss()
                                                onRequireAuth()
                                            } else {
                                                runWithCommentActionLoader {
                                                    replyingToComment = comment
                                                    replyingToAuthor = targetName
                                                    runCatching { commentInputFocusRequester.requestFocus() }
                                                }
                                            }
                                        },
                                        onMoreOptions = {
                                            runWithCommentActionLoader {
                                                selectedCommentForActions = comment
                                            }
                                        },
                                        onMoreOptionsReply = { reply ->
                                            runWithCommentActionLoader {
                                                selectedCommentForActions = reply
                                            }
                                        },
                                        onUserClick = { onProfileClick?.invoke(comment.author) },
                                        allUsers = allUsers,
                                        currentUser = currentUser
                                    )
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                    }

                    if (effectiveIsGuest) {
                        // Guests can read all discussions, but must log in to add comments or react
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgSurface)
                                .border(1.dp, AppColors.border)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Log in to join the discussion",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Button(
                                onClick = {
                                    onDismiss()
                                    onRequireAuth()
                                },
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.primaryBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(38.dp)
                                    .testTag("story_discussions_guest_login_btn")
                            ) {
                                Text(
                                    text = "Log in",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                        // Replying to banner if active
                        if (replyingToAuthor != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCardElevated)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Reply,
                                        contentDescription = null,
                                        tint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(text = "Replying to ", fontSize = 12.sp, color = AppColors.textSecondary)
                                    Text(
                                        text = replyingToAuthor ?: "",
                                        fontSize = 12.sp,
                                        color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        replyingToComment = null
                                        replyingToAuthor = null
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Cancel reply",
                                        tint = AppColors.textPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        // Selected image preview if chosen
                        if (selectedImageUri != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgCard)
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Box(modifier = Modifier.size(60.dp)) {
                                    AsyncImage(
                                        model = selectedImageUri,
                                        contentDescription = "Selected attachment",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(1.dp, AppColors.borderStrong, RoundedCornerShape(8.dp))
                                    )
                                    IconButton(
                                        onClick = { selectedImageUri = null },
                                        modifier = Modifier
                                            .size(20.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.7f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Remove image",
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Quick 3D emoji picker bar (exact 3D reactions matching Feeds)
                        if (showEmojiPicker) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.bgSurface)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FACEBOOK_REACTIONS.forEach { reaction ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { newCommentText += reaction.emoji }
                                            .padding(4.dp)
                                            .testTag("story_discussion_3d_emoji_${reaction.type}")
                                    ) {
                                        Reaction3DIcon(
                                            type = reaction.type,
                                            size = 30.dp,
                                            gifLoader = gifLoader
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom Comment Input Box (matching ReelCommentsBottomSheetDialog exactly)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.bgSurface)
                                .border(1.dp, AppColors.border)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FeatheredAvatar(
                                name = currentUser.name,
                                imageUrl = currentUser.profileImageUrl,
                                size = 36.dp,
                                username = currentUser.username
                            )

                            Spacer(modifier = Modifier.width(6.dp))

                            // Image attachment button
                            IconButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = "Attach image",
                                    tint = if (selectedImageUri != null) AppColors.primaryBlue else AppColors.textSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // Emoji toggle button
                            IconButton(
                                onClick = { showEmojiPicker = !showEmojiPicker },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SentimentSatisfied,
                                    contentDescription = "3D Emojis",
                                    tint = if (showEmojiPicker) AppColors.primaryBlue else AppColors.textSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // @Mention autocomplete for Story comments
                            var storyCommentSel by remember { mutableStateOf(androidx.compose.ui.text.TextRange(newCommentText.length)) }
                            val storyFieldVal = remember(newCommentText, storyCommentSel) {
                                val s = storyCommentSel.start.coerceIn(0, newCommentText.length)
                                val e = storyCommentSel.end.coerceIn(0, newCommentText.length)
                                androidx.compose.ui.text.input.TextFieldValue(
                                    text = newCommentText,
                                    selection = androidx.compose.ui.text.TextRange(s, e)
                                )
                            }
                            val storyActiveMention = remember(storyFieldVal.text, storyFieldVal.selection.end) {
                                com.unera.social.data.SocialEntityParser.detectActiveMentionQuery(
                                    storyFieldVal.text,
                                    storyFieldVal.selection.end
                                )
                            }
                            val storyAccent = AppColors.primaryBlue
                            val storyVisualTransformation = remember(storyAccent) {
                                SocialTextVisualTransformation(storyAccent)
                            }

                            // Text field
                            Column(modifier = Modifier.weight(1f)) {
                                MentionAutocompletePanel(
                                    activeMention = storyActiveMention,
                                    onSelectUser = { user ->
                                        val token = storyActiveMention ?: return@MentionAutocompletePanel
                                        val (updatedText, newCursor) = com.unera.social.data.SocialEntityParser.insertMention(
                                            storyFieldVal.text,
                                            token,
                                            user
                                        )
                                        newCommentText = updatedText
                                        storyCommentSel = androidx.compose.ui.text.TextRange(newCursor)
                                    },
                                    modifier = Modifier.padding(bottom = 6.dp),
                                    maxHeightDp = 170
                                )
                                OutlinedTextField(
                                    value = storyFieldVal,
                                    onValueChange = { updated ->
                                        newCommentText = updated.text
                                        storyCommentSel = updated.selection
                                    },
                                    visualTransformation = storyVisualTransformation,
                                    placeholder = {
                                        Text(
                                            text = if (replyingToAuthor != null) "Reply to $replyingToAuthor..." else "Comment as ${currentUser.name.split(" ").firstOrNull() ?: "you"}...",
                                            color = AppColors.textMuted,
                                            fontSize = 14.sp
                                        )
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = AppColors.bgInput,
                                        unfocusedContainerColor = AppColors.bgInput,
                                        focusedTextColor = AppColors.textPrimary,
                                        unfocusedTextColor = AppColors.textPrimary,
                                        focusedBorderColor = AppColors.primaryBlue,
                                        unfocusedBorderColor = AppColors.border
                                    ),
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(commentInputFocusRequester)
                                        .padding(horizontal = 4.dp)
                                        .testTag("story_comment_input"),
                                    singleLine = true
                                )
                            }

                            // Send Button
                            val canSend = newCommentText.isNotBlank() || selectedImageUri != null
                            IconButton(
                                onClick = {
                                    if (canSend) {
                                        val trimmedText = newCommentText.trim()
                                        val imageToSend = selectedImageUri?.toString()
                                        val parentIdToSend = replyingToComment?.id
                                        if (parentIdToSend != null) {
                                            expandedCommentIds = expandedCommentIds + parentIdToSend
                                        }
                                        onAddComment(trimmedText, imageToSend, parentIdToSend)
                                        newCommentText = ""
                                        selectedImageUri = null
                                        replyingToComment = null
                                        replyingToAuthor = null
                                        showEmojiPicker = false
                                        if (parentIdToSend == null) {
                                            coroutineScope.launch {
                                                delay(120)
                                                val target = threadedComments.size.coerceAtLeast(0)
                                                listState.animateScrollToItem(target)
                                            }
                                        }
                                    }
                                },
                                enabled = canSend,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (canSend) AppColors.primaryBlue else AppColors.bgChip)
                                    .testTag("story_comment_send_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send",
                                    tint = if (canSend) Color.White else AppColors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            CommentActionLoaderOverlay(visible = isActionLoading)
        }

        // Comment Action Modal (Reply, Copy, Hide/Unhide via PATCH, Delete via DELETE; read-only Copy for guests)
        selectedCommentForActions?.let { c ->
            CommentActionModal(
                isOpen = true,
                onClose = { selectedCommentForActions = null },
                comment = c,
                currentUserId = currentUser.id,
                isAdmin = canModerateStory,
                onToggleHide = if (effectiveIsGuest) null else { commentId ->
                    onToggleHideComment(commentId, !c.isHidden)
                    selectedCommentForActions = null
                },
                onDelete = if (effectiveIsGuest) null else { commentId ->
                    onDeleteComment(commentId)
                    selectedCommentForActions = null
                },
                onReply = if (effectiveIsGuest) null else { comment ->
                    val rootParent = if (comment.parentCommentId != null) {
                        threadedComments.find { it.id == comment.parentCommentId } ?: comment
                    } else comment
                    replyingToComment = rootParent
                    replyingToAuthor = comment.author.name
                    runCatching { commentInputFocusRequester.requestFocus() }
                }
            )
        }
        }
    }
}

@Composable
private fun CommentItemRow(
    comment: Comment,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onLike: () -> Unit,
    onReact: (String) -> Unit = {},
    onReply: () -> Unit,
    onLikeReply: (Comment) -> Unit = {},
    onReactReply: ((Comment, String) -> Unit)? = null,
    onReplyToUser: (Comment, String) -> Unit = { _, _ -> },
    onMoreOptions: (() -> Unit)? = null,
    onMoreOptionsReply: ((Comment) -> Unit)? = null,
    onUserClick: (() -> Unit)? = null,
    onUserClickReply: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    currentUser: User? = null,
    isHighlighted: Boolean = false
) {
    var showReactionDock by remember { mutableStateOf(false) }
    val gifLoader = rememberReactionGifLoader()
    val currentReaction = getFacebookReaction(comment.myReaction)
        ?: if (comment.isLiked) getFacebookReaction("like") else null

    val authorUser = remember(comment.author, allUsers, currentUser) {
        val uId = if (comment.userId > 0L) comment.userId else comment.author.id
        val matched = allUsers.find { it.id == uId }
            ?: if (currentUser != null && currentUser.id == uId && currentUser.id > 0) currentUser else null
        if (matched != null) {
            val realName = matched.name.ifBlank { matched.username.removePrefix("@") }
            comment.author.copy(
                id = matched.id,
                name = if (realName.isNotBlank() && !realName.startsWith("User")) realName else comment.author.name.ifBlank { realName },
                username = matched.username.ifBlank { comment.author.username },
                profileImageUrl = matched.profileImageUrl.ifBlank { comment.author.profileImageUrl },
                isVerified = matched.isVerified || comment.author.isVerified
            )
        } else comment.author
    }

    val threadLineColor = if (AppColors.isLight) AppColors.borderStrong else Color(0xFF334155)
    val bubbleBg = commentBubbleBackgroundColor(isHighlighted = isHighlighted)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (comment.replies.isNotEmpty()) {
                        val startX = 18.dp.toPx()
                        val startY = 36.dp.toPx()
                        if (size.height > startY) {
                            drawLine(
                                color = threadLineColor,
                                start = androidx.compose.ui.geometry.Offset(startX, startY),
                                end = androidx.compose.ui.geometry.Offset(startX, size.height),
                                strokeWidth = 1.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
        ) {
            FeatheredAvatar(
                name = authorUser.name,
                imageUrl = authorUser.profileImageUrl,
                size = 36.dp,
                username = authorUser.username,
                onClick = onUserClick
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                // Bubble (highlighted with Feathered-blue glow when opened from comment notification)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(bubbleBg)
                        .then(
                            if (isHighlighted) {
                                Modifier.border(1.5.dp, AppColors.primaryBlue, RoundedCornerShape(18.dp))
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onMoreOptions?.invoke() }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.scrollSafeClickable(showIndication = false) { onUserClick?.invoke() }
                            ) {
                                Text(
                                    text = authorUser.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp,
                                    color = AppColors.textPrimary
                                )
                                if (authorUser.isVerified) {
                                    Spacer(modifier = Modifier.width(5.dp))
                                    VerifiedBadge(size = 17.dp)
                                }
                                if (comment.isHidden) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AppColors.bgChip)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text("Hidden", fontSize = 10.sp, color = AppColors.textSecondary, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            if (onMoreOptions != null) {
                                IconButton(
                                    onClick = onMoreOptions,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("comment_more_options_${comment.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreHoriz,
                                        contentDescription = "Options",
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        if (comment.text.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            SocialRichText(
                                text = comment.text,
                                fontSize = 20.sp,
                                color = AppColors.textBody,
                                accentColor = AppColors.primaryBlue,
                                lineHeight = 26.sp
                            )
                        }
                        if (!comment.imageUrl.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            AsyncImage(
                                model = comment.imageUrl,
                                contentDescription = "Comment attachment",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                            )
                        }
                    }
                }

                // Sub-bar: Time, Like (Tap / Hold for 7 3D Reactions Dock), Reply, Options, Count
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier
                        .padding(start = 8.dp, top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = comment.timestamp,
                        fontSize = 11.sp,
                        color = AppColors.textSecondary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )

                    // 7 3D Facebook Reaction dock & button on comment
                    Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                        if (showReactionDock) {
                            Box(
                                modifier = Modifier
                                    .offset(y = (-58).dp)
                                    .zIndex(30f)
                            ) {
                                FacebookReactionDock(
                                    onSelectReaction = { type ->
                                        onReact(type)
                                        showReactionDock = false
                                    },
                                    onDismiss = { showReactionDock = false }
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .scrollSafeTapGestures(
                                    comment.id,
                                    showReactionDock,
                                    onLongPress = { showReactionDock = true },
                                    onTap = {
                                        if (showReactionDock) showReactionDock = false
                                        else onLike()
                                    }
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (currentReaction != null) {
                                    Reaction3DIcon(
                                        type = currentReaction.type,
                                        size = 18.dp,
                                        gifLoader = gifLoader
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = currentReaction.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = currentReaction.color
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.FavoriteBorder,
                                        contentDescription = "Like",
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Like",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Reply",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.textSecondary,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .scrollSafeClickable(showIndication = false, onClick = onReply)
                    )

                    if (comment.likesCount > 0) {
                        Row(
                            modifier = Modifier.align(Alignment.CenterVertically),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Reaction3DIcon(
                                type = currentReaction?.type ?: "like",
                                size = 16.dp,
                                gifLoader = gifLoader
                            )
                            Text(
                                text = "${comment.likesCount}",
                                fontSize = 11.sp,
                                color = currentReaction?.color ?: Color(0xFF1877F2),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Facebook-Style Compact Threaded Replies
        if (comment.replies.isNotEmpty()) {
            CompactThreadedReplies(
                parentComment = comment,
                isExpanded = isExpanded,
                onToggleExpand = onToggleExpand,
                onLikeReply = onLikeReply,
                onReactReply = onReactReply,
                onReplyToUser = onReplyToUser,
                onMoreOptionsReply = onMoreOptionsReply,
                onUserClickReply = onUserClickReply,
                allUsers = allUsers,
                currentUser = currentUser
            )
        }
    }
}

@Composable
private fun CompactThreadedReplies(
    parentComment: Comment,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onLikeReply: (Comment) -> Unit,
    onReactReply: ((Comment, String) -> Unit)? = null,
    onReplyToUser: (Comment, String) -> Unit,
    onMoreOptionsReply: ((Comment) -> Unit)? = null,
    onUserClickReply: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    currentUser: User? = null
) {
    val totalReplies = parentComment.replies.size
    if (totalReplies == 0) return

    val threadLineColor = if (AppColors.isLight) AppColors.borderStrong else Color(0xFF334155)
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!isExpanded && totalReplies > 1) {
            // View previous replies row
            val hiddenCount = totalReplies - 1
            val label = if (hiddenCount == 1) "View previous reply" else "View previous $hiddenCount replies"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val startX = 18.dp.toPx()
                        val curveEndX = 38.dp.toPx()
                        val targetY = 16.dp.toPx()
                        val stroke = 1.5.dp.toPx()

                        // Vertical continuation line to next reply below
                        drawLine(
                            color = threadLineColor,
                            start = androidx.compose.ui.geometry.Offset(startX, 0f),
                            end = androidx.compose.ui.geometry.Offset(startX, size.height),
                            strokeWidth = stroke
                        )

                        // Curved branch to the right towards the text
                        val path = Path().apply {
                            moveTo(startX, 0f)
                            quadraticBezierTo(
                                startX, targetY,
                                curveEndX, targetY
                            )
                        }
                        drawPath(path, color = threadLineColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
                    }
                    .padding(start = 42.dp, top = 6.dp, bottom = 4.dp)
                    .scrollSafeClickable(showIndication = false, onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.textPrimary
                )
            }

            // Latest reply shown underneath
            val latestReply = parentComment.replies.last()
            CompactReplyItem(
                reply = latestReply,
                parentComment = parentComment,
                isLast = true,
                isExpanded = false,
                onLike = { onLikeReply(latestReply) },
                onReact = { reactionType -> onReactReply?.invoke(latestReply, reactionType) ?: onLikeReply(latestReply) },
                onReply = { resolvedName -> onReplyToUser(latestReply, resolvedName) },
                onMoreOptions = onMoreOptionsReply?.let { cb -> { cb(latestReply) } },
                onUserClick = onUserClickReply,
                allUsers = allUsers,
                currentUser = currentUser
            )
        } else {
            // Expanded: display all replies
            parentComment.replies.forEachIndexed { index, reply ->
                val isLastReply = (index == parentComment.replies.lastIndex)
                val isLastRow = isLastReply && (!isExpanded || totalReplies <= 1)

                CompactReplyItem(
                    reply = reply,
                    parentComment = parentComment,
                    isLast = isLastRow,
                    isExpanded = isExpanded,
                    onLike = { onLikeReply(reply) },
                    onReact = { reactionType -> onReactReply?.invoke(reply, reactionType) ?: onLikeReply(reply) },
                    onReply = { resolvedName -> onReplyToUser(reply, resolvedName) },
                    onMoreOptions = onMoreOptionsReply?.let { cb -> { cb(reply) } },
                    onUserClick = onUserClickReply,
                    allUsers = allUsers,
                    currentUser = currentUser
                )
            }

            if (isExpanded && totalReplies > 1) {
                // "Hide replies" button at the bottom
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val startX = 18.dp.toPx()
                            val curveEndX = 38.dp.toPx()
                            val targetY = 14.dp.toPx()
                            val stroke = 1.5.dp.toPx()

                            // Terminal branch for "Hide replies"
                            val path = Path().apply {
                                moveTo(startX, 0f)
                                quadraticBezierTo(
                                    startX, targetY,
                                    curveEndX, targetY
                                )
                            }
                            drawPath(path, color = threadLineColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
                        }
                        .padding(start = 42.dp, top = 4.dp, bottom = 6.dp)
                        .scrollSafeClickable(showIndication = false, onClick = onToggleExpand),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Hide replies",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactReplyItem(
    reply: Comment,
    parentComment: Comment,
    isLast: Boolean,
    isExpanded: Boolean,
    onLike: () -> Unit,
    onReact: (String) -> Unit = {},
    onReply: (String) -> Unit,
    onMoreOptions: (() -> Unit)? = null,
    onUserClick: ((User) -> Unit)? = null,
    allUsers: List<User> = emptyList(),
    currentUser: User? = null
) {
    val socialActions = LocalSocialTextActions.current
    var isTextExpanded by remember { mutableStateOf(false) }
    var hasOverflow by remember { mutableStateOf(false) }
    var showReactionDock by remember { mutableStateOf(false) }
    val gifLoader = rememberReactionGifLoader()
    val replyReaction = getFacebookReaction(reply.myReaction)
        ?: if (reply.isLiked) getFacebookReaction("like") else null

    val replyAuthorUser = remember(reply.author, allUsers, currentUser) {
        val uId = if (reply.userId > 0L) reply.userId else reply.author.id
        val matched = allUsers.find { it.id == uId }
            ?: if (currentUser != null && currentUser.id == uId && currentUser.id > 0) currentUser else null
        if (matched != null) {
            val realName = matched.name.ifBlank { matched.username.removePrefix("@") }
            reply.author.copy(
                id = matched.id,
                name = if (realName.isNotBlank() && !realName.startsWith("User")) realName else reply.author.name.ifBlank { realName },
                username = matched.username.ifBlank { reply.author.username },
                profileImageUrl = matched.profileImageUrl.ifBlank { reply.author.profileImageUrl },
                isVerified = matched.isVerified || reply.author.isVerified
            )
        } else reply.author
    }

    // Replying format:
    // Bold replyer's name, followed by the name of the person being replied to in normal text.
    // If the reply is long, truncate it with ellipsis and provide a 'v' chevron to expand.
    val targetUser = reply.replyToAuthorName ?: if (!reply.author.name.equals(parentComment.author.name, ignoreCase = true)) {
        parentComment.author.name
    } else null

    val cleanText = if (targetUser != null && reply.text.startsWith("@$targetUser", ignoreCase = true)) {
        reply.text.removePrefix("@$targetUser").trimStart()
    } else {
        reply.text
    }

    val isLongReply = cleanText.length > 50 || cleanText.contains("\n") || hasOverflow

    val threadLineColor = if (AppColors.isLight) AppColors.borderStrong else Color(0xFF334155)
    val replyBubbleBg = commentBubbleBackgroundColor()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val startX = 18.dp.toPx()
                val curveEndX = 38.dp.toPx()
                val targetY = 16.dp.toPx()
                val stroke = 1.5.dp.toPx()

                if (!isLast) {
                    drawLine(
                        color = threadLineColor,
                        start = androidx.compose.ui.geometry.Offset(startX, 0f),
                        end = androidx.compose.ui.geometry.Offset(startX, size.height),
                        strokeWidth = stroke
                    )
                } else {
                    drawLine(
                        color = threadLineColor,
                        start = androidx.compose.ui.geometry.Offset(startX, 0f),
                        end = androidx.compose.ui.geometry.Offset(startX, targetY - 6.dp.toPx()),
                        strokeWidth = stroke
                    )
                }

                val path = Path().apply {
                    moveTo(startX, if (isLast) targetY - 6.dp.toPx() else 0f)
                    quadraticBezierTo(
                        startX, targetY,
                        curveEndX, targetY
                    )
                }
                drawPath(path, color = threadLineColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
            }
            .padding(start = 42.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Replyer's profile picture (24.dp)
        FeatheredAvatar(
            name = replyAuthorUser.name,
            imageUrl = replyAuthorUser.profileImageUrl,
            size = 24.dp,
            username = replyAuthorUser.username,
            onClick = { onUserClick?.invoke(replyAuthorUser) }
        )

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            // Compact Bubble
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(replyBubbleBg)
                    .clickable {
                        if (isLongReply) {
                            isTextExpanded = !isTextExpanded
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Column {
                    // Author Row: Author name + VerifiedBadge (immediately next to name) + optional target user
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Text(
                                text = replyAuthorUser.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                color = AppColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.scrollSafeClickable(showIndication = false) {
                                    onUserClick?.invoke(replyAuthorUser)
                                }
                            )
                            // Verification tick appears right next to the user name
                            if (replyAuthorUser.isVerified) {
                                VerifiedBadge(size = 17.dp)
                            }
                            if (reply.isHidden) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AppColors.bgChip)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text("Hidden", fontSize = 10.sp, color = AppColors.textSecondary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (!targetUser.isNullOrBlank()) {
                                Text(
                                    text = "replied to",
                                    fontSize = 13.sp,
                                    color = AppColors.textMuted
                                )
                                Text(
                                    text = targetUser,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF93C5FD),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.scrollSafeClickable(showIndication = false) {
                                        val matched = com.unera.social.data.SocialEntityParser.findUserByMentionHandle(
                                            targetUser,
                                            allUsers
                                        )
                                        socialActions.onMentionClick(targetUser, matched?.id)
                                    }
                                )
                            }
                        }

                        if (onMoreOptions != null) {
                            IconButton(
                                onClick = onMoreOptions,
                                modifier = Modifier
                                    .size(26.dp)
                                    .testTag("reply_more_options_${reply.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreHoriz,
                                    contentDescription = "Reply options",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    if (cleanText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))

                        // Reply Text Row: 20sp text size matching comments with 'v' chevron to expand
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SocialRichText(
                                text = cleanText,
                                fontSize = 20.sp,
                                color = AppColors.textBody,
                                accentColor = AppColors.primaryBlue,
                                lineHeight = 26.sp,
                                maxLines = if (isTextExpanded) Int.MAX_VALUE else 1,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { textLayoutResult ->
                                    if (!isTextExpanded && textLayoutResult.hasVisualOverflow) {
                                        hasOverflow = true
                                    }
                                },
                                onPlainTextClick = if (isLongReply) {
                                    { isTextExpanded = !isTextExpanded }
                                } else null,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            if (isLongReply) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isTextExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (isTextExpanded) "Collapse reply" else "Expand reply",
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .scrollSafeClickable(showIndication = false) { isTextExpanded = !isTextExpanded }
                                )
                            }
                        }
                    }

                    if (!reply.imageUrl.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        AsyncImage(
                            model = reply.imageUrl,
                            contentDescription = "Reply attachment",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 150.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                        )
                    }
                }
            }

            // Sub-actions: Time, 3D Like/Reactions Dock, Reply, 3D Count
            Row(
                modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = reply.timestamp,
                    fontSize = 11.sp,
                    color = AppColors.textSecondary
                )

                Box {
                    if (showReactionDock) {
                        Box(
                            modifier = Modifier
                                .offset(y = (-58).dp)
                                .zIndex(30f)
                        ) {
                            FacebookReactionDock(
                                onSelectReaction = { type ->
                                    onReact(type)
                                    showReactionDock = false
                                },
                                onDismiss = { showReactionDock = false }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier.scrollSafeTapGestures(
                            reply.id,
                            showReactionDock,
                            onLongPress = { showReactionDock = true },
                            onTap = {
                                if (showReactionDock) showReactionDock = false
                                else onLike()
                            }
                        )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (replyReaction != null) {
                                Reaction3DIcon(
                                    type = replyReaction.type,
                                    size = 16.dp,
                                    gifLoader = gifLoader
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = replyReaction.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = replyReaction.color
                                )
                            } else {
                                Text(
                                    text = "Like",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.textSecondary
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Reply",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.textSecondary,
                    modifier = Modifier.scrollSafeClickable(showIndication = false) {
                        onReply(replyAuthorUser.name)
                    }
                )

                if (reply.likesCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Reaction3DIcon(
                            type = replyReaction?.type ?: "like",
                            size = 14.dp,
                            gifLoader = gifLoader
                        )
                        Text(
                            text = "${reply.likesCount}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = replyReaction?.color ?: Color(0xFF1877F2)
                        )
                    }
                }
            }
        }
    }
}

