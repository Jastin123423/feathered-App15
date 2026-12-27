package com.unera.social.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.data.EventsApiService
import com.unera.social.data.GroupsApiService
import com.unera.social.data.MarketplaceApiService
import com.unera.social.data.MediaUploadHelper
import com.unera.social.data.PostsApiService
import com.unera.social.data.UserSessionManager
import com.unera.social.model.MediaMetaItem
import com.unera.social.model.Post
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private data class EditableMediaItem(
    val url: String,
    val type: String,
    val thumb: String? = null,
    val feed: String? = null,
    val full: String? = null
)

private val POST_VISIBILITY_OPTIONS = listOf("Public", "Friends", "Private", "Group")

/**
 * Full typed Edit modal matching the exact Feathered web backend contracts:
 * - Post / Video: PATCH /api/posts/:id
 * - Event: PATCH /api/events/:id (visibility strictly "worldwide" | "targeted")
 * - Product: PATCH /api/products?id=<productId> (images + image_variants synced together)
 */
@Composable
fun EditPostModal(
    post: Post,
    currentUser: User?,
    onClose: () -> Unit,
    onSaveSuccess: (Post) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val isEvent = post.postType == "event" || post.event != null
    val isProduct = post.postType == "product" || post.product != null
    val isGroupPost = post.postType == "group_post"
    val isPost = !isEvent && !isProduct

    val resolvedUserId: Long = remember(currentUser?.id, post) {
        currentUser?.id?.takeIf { it > 0L }
            ?: UserSessionManager.getUserId(context).takeIf { it > 0L }
            ?: 0L
    }
    val authToken = remember { UserSessionManager.getAuthToken(context) }

    // Shared status state
    var isSaving by remember { mutableStateOf(false) }
    var isUploadingMedia by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // ---------- POST / VIDEO STATE ----------
    var postContent by remember { mutableStateOf(post.content) }
    var postVisibility by remember {
        mutableStateOf(
            when {
                post.groupId != null && post.groupId > 0L -> "Group"
                else -> "Public"
            }
        )
    }
    val initialPostMedia = remember(post.id) {
        val list = mutableListOf<EditableMediaItem>()
        if (post.mediaMeta.isNotEmpty()) {
            post.mediaMeta.forEachIndexed { idx, meta ->
                val rawUrl = meta.full ?: meta.feed ?: meta.original
                    ?: post.mediaUrls.getOrNull(idx) ?: post.mediaUrl
                if (!rawUrl.isNullOrBlank()) {
                    val mType = meta.type?.takeIf { it.isNotBlank() }
                        ?: post.mediaTypes.getOrNull(idx)
                        ?: if (PostsApiService.isValidVideoUrl(rawUrl)) "video" else "image"
                    list.add(
                        EditableMediaItem(
                            url = rawUrl,
                            type = mType,
                            thumb = meta.thumb ?: meta.thumbnailUrl ?: rawUrl,
                            feed = meta.feed ?: meta.resolution720 ?: rawUrl,
                            full = meta.full ?: meta.resolution1080 ?: rawUrl
                        )
                    )
                }
            }
        } else if (post.mediaUrls.isNotEmpty()) {
            post.mediaUrls.forEachIndexed { idx, u ->
                if (u.isNotBlank()) {
                    val mType = post.mediaTypes.getOrNull(idx)
                        ?: if (PostsApiService.isValidVideoUrl(u)) "video" else "image"
                    list.add(EditableMediaItem(url = u, type = mType, thumb = u, feed = u, full = u))
                }
            }
        } else if (!post.mediaUrl.isNullOrBlank()) {
            val u = post.mediaUrl
            val mType = post.mediaType?.takeIf { it.isNotBlank() }
                ?: if (PostsApiService.isValidVideoUrl(u)) "video" else "image"
            list.add(EditableMediaItem(url = u, type = mType, thumb = u, feed = u, full = u))
        }
        list
    }
    val postMediaItems = remember { mutableStateListOf<EditableMediaItem>().apply { addAll(initialPostMedia) } }

    // Preserve & update link preview cleanly when editing a post
    val detectedEditUrl = remember(postContent) {
        if (isPost) com.unera.social.data.LinkPreviewService.extractFirstValidUrl(postContent) else null
    }
    var editLinkPreview by remember(post.id) { mutableStateOf(post.linkPreview) }
    var isFetchingEditLinkPreview by remember(post.id) { mutableStateOf(false) }
    var dismissedEditPreviewUrl by remember(post.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(detectedEditUrl, dismissedEditPreviewUrl, postMediaItems.size) {
        if (!isPost || postMediaItems.isNotEmpty()) {
            isFetchingEditLinkPreview = false
            return@LaunchedEffect
        }
        val url = detectedEditUrl
        if (url == null) {
            // Keep existing linkPreview ONLY if no URL is present? If user removed the link text, clear preview.
            editLinkPreview = null
            isFetchingEditLinkPreview = false
            dismissedEditPreviewUrl = null
            return@LaunchedEffect
        }
        if (url == dismissedEditPreviewUrl) {
            editLinkPreview = null
            isFetchingEditLinkPreview = false
            return@LaunchedEffect
        }
        if (editLinkPreview?.url == url) {
            isFetchingEditLinkPreview = false
            return@LaunchedEffect
        }
        val cached = com.unera.social.data.LinkPreviewService.getCachedPreview(url)
        if (cached != null) {
            editLinkPreview = cached
            isFetchingEditLinkPreview = false
            return@LaunchedEffect
        }
        isFetchingEditLinkPreview = true
        kotlinx.coroutines.delay(450L)
        editLinkPreview = com.unera.social.data.LinkPreviewService.fetchPreview(url)
        isFetchingEditLinkPreview = false
    }

    // ---------- EVENT STATE ----------
    val ev = post.event
    var eventTitle by remember { mutableStateOf(ev?.title ?: "") }
    var eventDescription by remember { mutableStateOf(ev?.description ?: post.content) }
    var eventDate by remember { mutableStateOf(ev?.date ?: "") }
    var eventLocation by remember { mutableStateOf(ev?.location ?: post.location.orEmpty()) }
    var eventCoverUrl by remember { mutableStateOf(ev?.imageUrl ?: post.mediaUrl.orEmpty()) }
    var eventVisibility by remember {
        mutableStateOf(
            if (ev?.visibility.equals("targeted", ignoreCase = true)) "targeted" else "worldwide"
        )
    }

    // ---------- PRODUCT STATE ----------
    val prod = post.product
    var prodTitle by remember { mutableStateOf(prod?.title ?: "") }
    var prodCategory by remember { mutableStateOf(prod?.category ?: "") }
    var prodDescription by remember { mutableStateOf(prod?.description ?: post.content) }
    var prodCountry by remember { mutableStateOf(prod?.country ?: "TZ") }
    var prodAddress by remember { mutableStateOf(prod?.location ?: post.location.orEmpty()) }
    var prodMainPrice by remember {
        mutableStateOf(
            prod?.price?.let { p -> if (p % 1.0 == 0.0) p.toLong().toString() else p.toString() } ?: ""
        )
    }
    var prodDiscountPrice by remember {
        mutableStateOf(
            prod?.discountPrice?.let { p -> if (p % 1.0 == 0.0) p.toLong().toString() else p.toString() } ?: ""
        )
    }
    var prodQuantity by remember { mutableStateOf((prod?.quantity ?: 1).toString()) }
    var prodPhone by remember { mutableStateOf(prod?.phoneNumber ?: "") }
    val prodMediaItems = remember {
        mutableStateListOf<EditableMediaItem>().apply {
            val urls = prod?.images?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(prod?.imageUrl?.takeIf { it.isNotBlank() } ?: post.mediaUrl?.takeIf { it.isNotBlank() })
            urls.forEach { u ->
                add(EditableMediaItem(url = u, type = "image", thumb = u, feed = u, full = u))
            }
        }
    }

    // Android Photo Picker (zero broad storage permissions)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            isUploadingMedia = true
            errorMessage = null
            val bundle = MediaUploadHelper.buildImageBundleAndUpload(context, uri)
            isUploadingMedia = false
            if (bundle == null) {
                errorMessage = "Image upload failed. Please try another photo."
                return@launch
            }
            when {
                isEvent -> {
                    eventCoverUrl = bundle.originalUrl
                }
                isProduct -> {
                    prodMediaItems.add(
                        EditableMediaItem(
                            url = bundle.originalUrl,
                            type = "image",
                            thumb = bundle.thumbUrl,
                            feed = bundle.feedUrl,
                            full = bundle.originalUrl
                        )
                    )
                }
                else -> {
                    postMediaItems.add(
                        EditableMediaItem(
                            url = bundle.originalUrl,
                            type = "image",
                            thumb = bundle.thumbUrl,
                            feed = bundle.feedUrl,
                            full = bundle.originalUrl
                        )
                    )
                }
            }
        }
    }

    val modalTitle = when {
        isEvent -> "Edit Event"
        isProduct -> "Edit Product"
        isGroupPost -> "Edit Group Post"
        else -> "Edit Post"
    }

    val canSubmit = !isSaving && !isUploadingMedia && when {
        isEvent -> eventTitle.trim().isNotEmpty()
        isProduct -> prodTitle.trim().isNotEmpty() && prodDescription.trim().isNotEmpty()
        else -> postContent.trim().isNotEmpty() || postMediaItems.isNotEmpty()
    }

    fun performSave() {
        if (!canSubmit) return
        if (resolvedUserId <= 0L) {
            errorMessage = "Please sign in to save your changes."
            return
        }
        errorMessage = null
        isSaving = true

        coroutineScope.launch {
            when {
                isEvent && ev != null -> {
                    val trimmedTitle = eventTitle.trim()
                    if (trimmedTitle.isEmpty()) {
                        errorMessage = "Event title is required."
                        isSaving = false
                        return@launch
                    }
                    val normalizedVisibility = if (eventVisibility.equals("targeted", true)) "targeted" else "worldwide"
                    val payload = JSONObject().apply {
                        put("user_id", resolvedUserId)
                        put("title", trimmedTitle)
                        put("description", eventDescription.trim())
                        if (eventDate.isNotBlank()) put("event_date", eventDate.trim())
                        put("location", eventLocation.trim())
                        put("cover_url", eventCoverUrl.trim())
                        put("visibility", normalizedVisibility)
                    }
                    val result = EventsApiService.updateEvent(
                        eventId = ev.id,
                        userId = resolvedUserId,
                        payload = payload,
                        token = authToken
                    )
                    isSaving = false
                    if (!result.success) {
                        errorMessage = result.error ?: "Failed to update event."
                        return@launch
                    }
                    val updatedEvent = ev.copy(
                        title = trimmedTitle,
                        description = eventDescription.trim(),
                        date = eventDate.trim().ifBlank { ev.date },
                        location = eventLocation.trim(),
                        imageUrl = eventCoverUrl.trim(),
                        visibility = normalizedVisibility
                    )
                    val updatedPost = post.copy(
                        content = updatedEvent.description.ifBlank { updatedEvent.title },
                        location = updatedEvent.location,
                        mediaUrl = updatedEvent.imageUrl.takeIf { it.isNotBlank() },
                        mediaUrls = if (updatedEvent.imageUrl.isNotBlank()) listOf(updatedEvent.imageUrl) else emptyList(),
                        event = updatedEvent
                    )
                    Toast.makeText(context, "Event updated successfully", Toast.LENGTH_SHORT).show()
                    onSaveSuccess(updatedPost)
                }

                isProduct && prod != null -> {
                    val trimmedTitle = prodTitle.trim()
                    val trimmedDesc = prodDescription.trim()
                    val trimmedCat = prodCategory.trim()
                    val parsedPrice = prodMainPrice.trim().toDoubleOrNull()
                    val parsedDiscount = prodDiscountPrice.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                    val parsedQty = prodQuantity.trim().toIntOrNull()

                    if (trimmedTitle.isEmpty()) {
                        errorMessage = "Product title is required."
                        isSaving = false
                        return@launch
                    }
                    if (trimmedDesc.isEmpty()) {
                        errorMessage = "Product description is required."
                        isSaving = false
                        return@launch
                    }
                    if (parsedPrice == null || parsedPrice < 0.0) {
                        errorMessage = "Enter a valid main price."
                        isSaving = false
                        return@launch
                    }
                    if (parsedQty == null || parsedQty < 0) {
                        errorMessage = "Quantity must be 0 or greater."
                        isSaving = false
                        return@launch
                    }

                    val imagesArr = JSONArray()
                    val variantsArr = JSONArray()
                    prodMediaItems.forEach { m ->
                        imagesArr.put(m.url)
                        variantsArr.put(
                            JSONObject().apply {
                                put("thumb", m.thumb ?: m.url)
                                put("feed", m.feed ?: m.url)
                                put("full", m.full ?: m.url)
                                put("type", "image")
                            }
                        )
                    }

                    val payload = JSONObject().apply {
                        put("user_id", resolvedUserId)
                        put("seller_id", resolvedUserId)
                        put("title", trimmedTitle)
                        if (trimmedCat.isNotEmpty()) put("category", trimmedCat)
                        put("description", trimmedDesc)
                        if (prodCountry.isNotBlank()) put("country", prodCountry.trim())
                        if (prodAddress.isNotBlank()) put("address", prodAddress.trim())
                        put("main_price", parsedPrice)
                        if (prodDiscountPrice.trim().isEmpty()) {
                            put("discount_price", JSONObject.NULL)
                        } else if (parsedDiscount != null) {
                            put("discount_price", parsedDiscount)
                        }
                        put("quantity", parsedQty)
                        put("phone_number", prodPhone.trim())
                        put("images", imagesArr)
                        put("image_variants", variantsArr)
                    }

                    val result = MarketplaceApiService.updateProductWithResult(
                        productId = prod.id,
                        userId = resolvedUserId,
                        payload = payload,
                        token = authToken
                    )
                    isSaving = false
                    if (!result.success) {
                        errorMessage = result.error ?: "Failed to update product."
                        return@launch
                    }
                    val updatedUrls = prodMediaItems.map { it.url }
                    val updatedProduct = prod.copy(
                        title = trimmedTitle,
                        category = trimmedCat.ifBlank { prod.category },
                        description = trimmedDesc,
                        country = prodCountry.trim().ifBlank { prod.country },
                        location = prodAddress.trim().ifBlank { prod.location },
                        price = parsedPrice,
                        discountPrice = if (prodDiscountPrice.trim().isEmpty()) null else parsedDiscount,
                        quantity = parsedQty,
                        phoneNumber = prodPhone.trim(),
                        images = updatedUrls,
                        imageUrl = updatedUrls.firstOrNull().orEmpty()
                    )
                    val updatedPost = post.copy(
                        content = updatedProduct.description.ifBlank { updatedProduct.title },
                        location = updatedProduct.location,
                        mediaUrl = updatedProduct.imageUrl.takeIf { it.isNotBlank() },
                        mediaUrls = updatedUrls,
                        product = updatedProduct
                    )
                    Toast.makeText(context, "Product updated successfully", Toast.LENGTH_SHORT).show()
                    onSaveSuccess(updatedPost)
                }

                isGroupPost -> {
                    val trimmedContent = postContent.trim()
                    val cleanItems = postMediaItems.filter {
                        it.url.isNotBlank() && !it.url.startsWith("data:", ignoreCase = true) && it.url.length <= 4000
                    }
                    if (trimmedContent.isEmpty() && cleanItems.isEmpty()) {
                        errorMessage = "Post text or media is required."
                        isSaving = false
                        return@launch
                    }
                    val groupVis = if (postVisibility.equals("Private", ignoreCase = true)) "private" else "public"
                    val mediaUrlsArr = JSONArray()
                    val mediaTypesArr = JSONArray()
                    val mediaMetaArr = JSONArray()
                    cleanItems.forEach { m ->
                        mediaUrlsArr.put(m.url)
                        mediaTypesArr.put(m.type)
                        mediaMetaArr.put(
                            JSONObject().apply {
                                put("thumb", m.thumb ?: m.url)
                                put("feed", m.feed ?: m.url)
                                put("full", m.full ?: m.url)
                                put("type", m.type)
                            }
                        )
                    }
                    val inferredAppType = when {
                        post.applicationValue.isNullOrBlank() -> null
                        post.applicationValue.contains("@") -> "email"
                        post.applicationValue.startsWith("http", ignoreCase = true) -> "link"
                        else -> null
                    }
                    val metadataObj = JSONObject().apply {
                        // Always resend all 12 SQL-overwritten fields
                        put("job_title", post.jobTitle?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("company", post.company?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("job_type", post.jobType?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("salary", post.salary?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("street", JSONObject.NULL)
                        put("district", JSONObject.NULL)
                        put("region", JSONObject.NULL)
                        put("country", JSONObject.NULL)
                        put("location", post.location?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("application_type", inferredAppType ?: JSONObject.NULL)
                        put("application_value", post.applicationValue?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                        put("expiry_date", JSONObject.NULL)
                    }
                    val payload = JSONObject().apply {
                        put("user_id", resolvedUserId)
                        put("content", trimmedContent)
                        put("visibility", groupVis)
                        put("media_url", cleanItems.firstOrNull()?.url ?: JSONObject.NULL)
                        put("media_urls", mediaUrlsArr)
                        put("media_types", mediaTypesArr)
                        put("media_meta", mediaMetaArr)
                        put("metadata", metadataObj)
                    }
                    val result = GroupsApiService.updateGroupPost(
                        postId = post.id,
                        userId = resolvedUserId,
                        payload = payload,
                        token = authToken
                    )
                    isSaving = false
                    if (!result.success) {
                        errorMessage = result.error ?: "Failed to update group post."
                        return@launch
                    }
                    val updatedMetaList = cleanItems.map { m ->
                        MediaMetaItem(thumb = m.thumb, feed = m.feed, full = m.full, type = m.type)
                    }
                    val updatedPost = post.copy(
                        content = trimmedContent,
                        mediaUrls = cleanItems.map { it.url },
                        mediaTypes = cleanItems.map { it.type },
                        mediaMeta = updatedMetaList,
                        mediaUrl = cleanItems.firstOrNull()?.url,
                        mediaType = cleanItems.firstOrNull()?.type
                    )
                    Toast.makeText(context, "Group post updated", Toast.LENGTH_SHORT).show()
                    onSaveSuccess(updatedPost)
                }

                else -> {
                    val trimmedContent = postContent.trim()
                    if (trimmedContent.length > 5000) {
                        errorMessage = "Post text must be 5000 characters or fewer."
                        isSaving = false
                        return@launch
                    }
                    val safeVisibility = if (postVisibility in POST_VISIBILITY_OPTIONS) postVisibility else "Public"
                    val mediaUrlsArr = JSONArray()
                    val mediaTypesArr = JSONArray()
                    val mediaMetaArr = JSONArray()
                    postMediaItems.forEach { m ->
                        mediaUrlsArr.put(m.url)
                        mediaTypesArr.put(m.type)
                        mediaMetaArr.put(
                            JSONObject().apply {
                                put("thumb", m.thumb ?: m.url)
                                put("feed", m.feed ?: m.url)
                                put("full", m.full ?: m.url)
                                put("url", m.url)
                                put("type", m.type)
                            }
                        )
                    }
                    val finalLinkPreview = if (postMediaItems.isEmpty() && detectedEditUrl != null && detectedEditUrl != dismissedEditPreviewUrl) {
                        editLinkPreview
                    } else null
                    val payload = JSONObject().apply {
                        put("user_id", resolvedUserId)
                        put("content", trimmedContent)
                        put("visibility", safeVisibility)
                        put("media_urls", mediaUrlsArr)
                        put("media_types", mediaTypesArr)
                        put("media_meta", mediaMetaArr)
                        put("media_url", postMediaItems.firstOrNull()?.url ?: JSONObject.NULL)
                        put("media_type", postMediaItems.firstOrNull()?.type ?: JSONObject.NULL)
                        if (finalLinkPreview != null) {
                            put("link_preview", com.unera.social.data.LinkPreviewService.toJsonObject(finalLinkPreview))
                            put("link_url", finalLinkPreview.url)
                            put("link_title", finalLinkPreview.title)
                            put("link_description", finalLinkPreview.description)
                            if (!finalLinkPreview.image.isNullOrBlank()) put("link_image", finalLinkPreview.image)
                            put("link_domain", finalLinkPreview.domain)
                        } else if (post.linkPreview != null) {
                            put("link_preview", JSONObject.NULL)
                        }
                    }
                    val result = PostsApiService.updatePost(
                        postId = post.id,
                        userId = resolvedUserId,
                        payload = payload,
                        token = authToken
                    )
                    isSaving = false
                    if (!result.success) {
                        errorMessage = result.error ?: "Failed to update post."
                        return@launch
                    }
                    val updatedMetaList = postMediaItems.map { m ->
                        MediaMetaItem(
                            thumb = m.thumb,
                            feed = m.feed,
                            full = m.full,
                            type = m.type
                        )
                    }
                    val updatedPost = post.copy(
                        content = trimmedContent,
                        mediaUrls = postMediaItems.map { it.url },
                        mediaTypes = postMediaItems.map { it.type },
                        mediaMeta = updatedMetaList,
                        mediaUrl = postMediaItems.firstOrNull()?.url,
                        mediaType = postMediaItems.firstOrNull()?.type,
                        linkPreview = finalLinkPreview
                    )
                    Toast.makeText(context, "Post updated successfully", Toast.LENGTH_SHORT).show()
                    onSaveSuccess(updatedPost)
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving && !isUploadingMedia) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.scrim)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AppColors.bgCard,
                border = BorderStroke(1.dp, AppColors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .heightIn(max = 720.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = modalTitle,
                            fontSize = 18.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary
                        )
                        IconButton(
                            onClick = onClose,
                            enabled = !isSaving && !isUploadingMedia,
                            modifier = Modifier.testTag("close_edit_modal_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = AppColors.border)

                    // Scrollable Form Body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Error Banner
                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFFFB7185).copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, Color(0xFFFB7185).copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_modal_error_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color(0xFFE11D48),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = errorMessage.orEmpty(),
                                        color = AppColors.textPrimary,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily
                                    )
                                }
                            }
                        }

                        when {
                            isPost -> {
                                // Author row + visibility selector
                                val user = currentUser ?: post.author
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AsyncImage(
                                        model = user.profileImageUrl,
                                        contentDescription = user.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, AppColors.border, CircleShape)
                                    )
                                    Text(
                                        text = user.name,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = AppColors.textPrimary
                                    )
                                }

                                // Visibility chips (exact case-sensitive allow-list)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    POST_VISIBILITY_OPTIONS.forEach { vis ->
                                        val selected = postVisibility == vis
                                        FilterChip(
                                            selected = selected,
                                            onClick = { postVisibility = vis },
                                            label = {
                                                Text(
                                                    text = vis,
                                                    fontFamily = InterFontFamily,
                                                    fontSize = 13.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = visibilityIcon(vis),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            },
                                            modifier = Modifier.testTag("edit_visibility_${vis.lowercase(Locale.ROOT)}")
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = postContent,
                                    onValueChange = { if (it.length <= 5000) postContent = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 130.dp, max = 240.dp)
                                        .testTag("edit_post_text_field"),
                                    placeholder = {
                                        Text(
                                            "What's on your mind?",
                                            color = AppColors.textMuted,
                                            fontFamily = InterFontFamily
                                        )
                                    },
                                    supportingText = {
                                        Text(
                                            "${postContent.length}/5000",
                                            color = AppColors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )

                                if (postMediaItems.isEmpty() && detectedEditUrl != null && detectedEditUrl != dismissedEditPreviewUrl) {
                                    val activeEditPreview = editLinkPreview
                                    if (isFetchingEditLinkPreview) {
                                        LinkPreviewLoadingCard(
                                            url = detectedEditUrl,
                                            onDismiss = {
                                                dismissedEditPreviewUrl = detectedEditUrl
                                                editLinkPreview = null
                                                isFetchingEditLinkPreview = false
                                            }
                                        )
                                    } else if (activeEditPreview != null) {
                                        FacebookLinkPreviewCard(
                                            preview = activeEditPreview,
                                            isComposerMode = true,
                                            onRemove = {
                                                dismissedEditPreviewUrl = detectedEditUrl
                                                editLinkPreview = null
                                            }
                                        )
                                    }
                                }

                                EditableMediaStrip(
                                    items = postMediaItems,
                                    isUploading = isUploadingMedia,
                                    onRemove = { idx -> postMediaItems.removeAt(idx) },
                                    onAddPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }

                            isEvent -> {
                                OutlinedTextField(
                                    value = eventTitle,
                                    onValueChange = { eventTitle = it },
                                    label = { Text("Event Title") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("edit_event_title_field"),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = eventDescription,
                                    onValueChange = { eventDescription = it },
                                    label = { Text("Description") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 96.dp, max = 180.dp)
                                        .testTag("edit_event_desc_field"),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = eventDate,
                                    onValueChange = { eventDate = it },
                                    label = { Text("Date & Time (e.g. 2026-12-30T18:00)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = eventLocation,
                                    onValueChange = { eventLocation = it },
                                    label = { Text("Location / Venue") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )

                                Text(
                                    text = "Event Visibility",
                                    fontSize = 13.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.textSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("worldwide" to "Worldwide", "targeted" to "Targeted").forEach { (value, label) ->
                                        FilterChip(
                                            selected = eventVisibility == value,
                                            onClick = { eventVisibility = value },
                                            label = { Text(label, fontFamily = InterFontFamily, fontSize = 13.sp) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (value == "worldwide") Icons.Default.Public else Icons.Default.TrackChanges,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            },
                                            modifier = Modifier.testTag("edit_event_vis_$value")
                                        )
                                    }
                                }

                                // Event cover image picker
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Cover Image",
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = AppColors.textSecondary
                                    )
                                    TextButton(
                                        onClick = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        enabled = !isUploadingMedia && !isSaving
                                    ) {
                                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (eventCoverUrl.isBlank()) "Add Cover" else "Change Cover")
                                    }
                                }
                                if (isUploadingMedia) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                if (eventCoverUrl.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(140.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                                    ) {
                                        AsyncImage(
                                            model = eventCoverUrl,
                                            contentDescription = "Event cover",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        IconButton(
                                            onClick = { eventCoverUrl = "" },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Remove cover",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            isProduct -> {
                                OutlinedTextField(
                                    value = prodTitle,
                                    onValueChange = { prodTitle = it },
                                    label = { Text("Product Title") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("edit_product_title_field"),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = prodCategory,
                                    onValueChange = { prodCategory = it },
                                    label = { Text("Category") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = prodDescription,
                                    onValueChange = { prodDescription = it },
                                    label = { Text("Description") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 90.dp, max = 160.dp)
                                        .testTag("edit_product_desc_field"),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = prodMainPrice,
                                        onValueChange = { prodMainPrice = it },
                                        label = { Text("Main Price") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        colors = editFieldColors(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = prodDiscountPrice,
                                        onValueChange = { prodDiscountPrice = it },
                                        label = { Text("Discount (opt)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        colors = editFieldColors(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = prodQuantity,
                                        onValueChange = { prodQuantity = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Quantity") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        colors = editFieldColors(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = prodCountry,
                                        onValueChange = { prodCountry = it },
                                        label = { Text("Country") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        colors = editFieldColors(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                                OutlinedTextField(
                                    value = prodAddress,
                                    onValueChange = { prodAddress = it },
                                    label = { Text("Address / Location") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = prodPhone,
                                    onValueChange = { prodPhone = it },
                                    label = { Text("Phone Number") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = editFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )

                                EditableMediaStrip(
                                    items = prodMediaItems,
                                    isUploading = isUploadingMedia,
                                    onRemove = { idx -> prodMediaItems.removeAt(idx) },
                                    onAddPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = AppColors.border)

                    // Footer Action Buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onClose,
                            enabled = !isSaving && !isUploadingMedia,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AppColors.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.textBody)
                        ) {
                            Text(
                                "Cancel",
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = { performSave() },
                            enabled = canSubmit,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_edit_post_btn"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.primaryBlue,
                                contentColor = Color.White,
                                disabledContainerColor = AppColors.bgChip,
                                disabledContentColor = AppColors.textMuted
                            )
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    "Save Changes",
                                    fontSize = 14.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditableMediaStrip(
    items: List<EditableMediaItem>,
    isUploading: Boolean,
    onRemove: (Int) -> Unit,
    onAddPhoto: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Photos / Media (${items.size})",
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                color = AppColors.textSecondary
            )
            TextButton(
                onClick = onAddPhoto,
                enabled = !isUploading
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Photo")
            }
        }
        if (isUploading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items.forEachIndexed { index, media ->
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                    ) {
                        AsyncImage(
                            model = media.thumb ?: media.feed ?: media.url,
                            contentDescription = "Media ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        IconButton(
                            onClick = { onRemove(index) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .testTag("remove_edit_media_$index")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove media",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun visibilityIcon(vis: String): ImageVector = when (vis) {
    "Private" -> Icons.Default.Lock
    "Friends" -> Icons.Default.People
    "Group" -> Icons.Default.Group
    else -> Icons.Default.Public
}

@Composable
private fun editFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AppColors.textPrimary,
    unfocusedTextColor = AppColors.textPrimary,
    focusedContainerColor = AppColors.bgInput,
    unfocusedContainerColor = AppColors.bgInput,
    focusedBorderColor = AppColors.primaryBlue,
    unfocusedBorderColor = AppColors.border,
    focusedLabelColor = AppColors.primaryBlue,
    unfocusedLabelColor = AppColors.textSecondary
)
