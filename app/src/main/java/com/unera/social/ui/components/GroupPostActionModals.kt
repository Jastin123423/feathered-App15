package com.unera.social.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.data.GroupsApiService
import com.unera.social.data.MediaUploadHelper
import com.unera.social.data.UserSessionManager
import com.unera.social.model.Group
import com.unera.social.model.GroupPost
import com.unera.social.model.MediaMetaItem
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.launch
import java.util.Locale

private data class GroupEditMedia(
    val url: String,
    val type: String,
    val thumb: String? = null,
    val feed: String? = null,
    val full: String? = null
)

/**
 * Full Edit Group Post modal calling PUT /api/group-posts?post_id=<postId>
 * with user_id in body and ALWAYS resending all 12 SQL-overwritten job/location fields.
 */
@Composable
fun EditGroupPostModal(
    post: GroupPost,
    group: Group,
    currentUser: User,
    onDismiss: () -> Unit,
    onSaved: (GroupPost) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val resolvedUserId = remember(currentUser.id) {
        currentUser.id.takeIf { it > 0L } ?: UserSessionManager.getUserId(context)
    }
    val authToken = remember { UserSessionManager.getAuthToken(context) }

    val isCareer = group.category == "recruitment" || !post.jobTitle.isNullOrBlank()
    val isBuySell = group.category == "buy_sell" || post.price != null

    var content by remember { mutableStateOf(post.content) }
    var visibility by remember {
        mutableStateOf(if (post.visibility.equals("private", ignoreCase = true)) "private" else "public")
    }
    var location by remember { mutableStateOf(post.location.orEmpty()) }

    // Buy & Sell fields
    var priceText by remember {
        mutableStateOf(
            post.price?.let { p -> if (p % 1.0 == 0.0) p.toLong().toString() else p.toString() } ?: ""
        )
    }
    var currency by remember { mutableStateOf(post.currency.ifBlank { "USD" }) }
    var condition by remember { mutableStateOf(post.condition.orEmpty()) }
    var status by remember {
        mutableStateOf(
            when (post.status.lowercase(Locale.ROOT)) {
                "pending" -> "pending"
                "sold" -> "sold"
                else -> "available"
            }
        )
    }

    // Career / Job fields
    var jobTitle by remember { mutableStateOf(post.jobTitle.orEmpty()) }
    var company by remember { mutableStateOf(post.company.orEmpty()) }
    var jobType by remember { mutableStateOf(post.jobType.orEmpty()) }
    var salary by remember { mutableStateOf(post.salary.orEmpty()) }
    var applicationType by remember {
        mutableStateOf(
            when (post.applicationType?.lowercase(Locale.ROOT)) {
                "email" -> "email"
                "link" -> "link"
                else -> ""
            }
        )
    }
    var applicationValue by remember { mutableStateOf(post.applicationValue.orEmpty()) }
    var expiryDate by remember { mutableStateOf(post.expiryDate.orEmpty()) }

    val mediaItems = remember(post.id) {
        mutableStateListOf<GroupEditMedia>().apply {
            post.imageUrls.forEachIndexed { idx, u ->
                if (u.isNotBlank() && !u.startsWith("data:", ignoreCase = true) && u.length <= 4000) {
                    val meta = post.mediaMeta.getOrNull(idx)
                    val mType = post.mediaTypes.getOrNull(idx) ?: meta?.type ?: "image"
                    add(
                        GroupEditMedia(
                            url = u,
                            type = mType,
                            thumb = meta?.thumb ?: meta?.thumbnailUrl ?: u,
                            feed = meta?.feed ?: u,
                            full = meta?.full ?: u
                        )
                    )
                }
            }
        }
    }

    var isUploading by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            isUploading = true
            errorMessage = null
            val bundle = MediaUploadHelper.buildImageBundleAndUpload(context, uri)
            isUploading = false
            if (bundle == null) {
                errorMessage = "Photo upload failed. Please try again."
                return@launch
            }
            mediaItems.add(
                GroupEditMedia(
                    url = bundle.originalUrl,
                    type = "image",
                    thumb = bundle.thumbUrl,
                    feed = bundle.feedUrl,
                    full = bundle.originalUrl
                )
            )
        }
    }

    val canSave = !isSaving && !isUploading && (content.trim().isNotEmpty() || mediaItems.isNotEmpty())

    fun saveChanges() {
        val cleanContent = content.trim()
        if (cleanContent.isEmpty() && mediaItems.isEmpty()) {
            errorMessage = "Post text or at least one photo is required."
            return
        }
        if (resolvedUserId <= 0L) {
            errorMessage = "Please sign in to edit this group post."
            return
        }
        val parsedPrice = if (isBuySell && priceText.isNotBlank()) {
            priceText.trim().toDoubleOrNull() ?: run {
                errorMessage = "Enter a valid price."
                return
            }
        } else if (isBuySell) null else post.price

        errorMessage = null
        isSaving = true

        val updatedPost = post.copy(
            content = cleanContent,
            visibility = if (visibility == "private") "private" else "public",
            imageUrls = mediaItems.map { it.url },
            mediaTypes = mediaItems.map { it.type },
            mediaMeta = mediaItems.map {
                MediaMetaItem(
                    thumb = it.thumb,
                    feed = it.feed,
                    full = it.full,
                    type = it.type
                )
            },
            location = location.trim().takeIf { it.isNotBlank() },
            price = parsedPrice,
            currency = currency.trim().ifBlank { "USD" },
            condition = if (isBuySell) condition.trim().takeIf { it.isNotBlank() } else post.condition,
            status = if (isBuySell) status else post.status,
            jobTitle = if (isCareer) jobTitle.trim().takeIf { it.isNotBlank() } else post.jobTitle,
            company = if (isCareer) company.trim().takeIf { it.isNotBlank() } else post.company,
            jobType = if (isCareer) jobType.trim().takeIf { it.isNotBlank() } else post.jobType,
            salary = if (isCareer) salary.trim().takeIf { it.isNotBlank() } else post.salary,
            applicationType = if (isCareer) applicationType.takeIf { it == "email" || it == "link" } else post.applicationType,
            applicationValue = if (isCareer) applicationValue.trim().takeIf { it.isNotBlank() } else post.applicationValue,
            expiryDate = if (isCareer) expiryDate.trim().takeIf { it.isNotBlank() } else post.expiryDate
        )

        coroutineScope.launch {
            val payload = GroupsApiService.buildGroupPostUpdatePayload(resolvedUserId, updatedPost)
            val result = GroupsApiService.updateGroupPost(
                postId = post.id,
                userId = resolvedUserId,
                payload = payload,
                token = authToken
            )
            isSaving = false
            if (result.success) {
                Toast.makeText(context, "Group post updated", Toast.LENGTH_SHORT).show()
                onSaved(updatedPost)
            } else {
                errorMessage = result.error ?: "Failed to update group post"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving && !isUploading) onDismiss() },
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Edit Group Post",
                            fontSize = 18.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary
                        )
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isSaving && !isUploading,
                            modifier = Modifier.testTag("close_edit_group_post_btn")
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

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFFFB7185).copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, Color(0xFFFB7185).copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_group_post_error_banner")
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

                        // Visibility selector ("public" | "private")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("public" to "Public", "private" to "Private").forEach { (valKey, label) ->
                                FilterChip(
                                    selected = visibility == valKey,
                                    onClick = { visibility = valKey },
                                    label = { Text(label, fontFamily = InterFontFamily, fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (valKey == "public") Icons.Default.Public else Icons.Default.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("edit_group_post_vis_$valKey")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = content,
                            onValueChange = { content = it },
                            label = { Text("Post Content") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp)
                                .testTag("edit_group_post_content_field"),
                            colors = groupFieldColors(),
                            shape = RoundedCornerShape(12.dp)
                        )

                        if (isBuySell) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = priceText,
                                    onValueChange = { priceText = it },
                                    label = { Text("Price") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = currency,
                                    onValueChange = { currency = it.uppercase(Locale.ROOT) },
                                    label = { Text("Currency") },
                                    singleLine = true,
                                    modifier = Modifier.width(110.dp),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            OutlinedTextField(
                                value = condition,
                                onValueChange = { condition = it },
                                label = { Text("Condition (e.g. New, Used)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = groupFieldColors(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("available" to "Available", "pending" to "Pending", "sold" to "Sold").forEach { (k, label) ->
                                    FilterChip(
                                        selected = status == k,
                                        onClick = { status = k },
                                        label = { Text(label, fontFamily = InterFontFamily, fontSize = 13.sp) }
                                    )
                                }
                            }
                        }

                        if (isCareer) {
                            OutlinedTextField(
                                value = jobTitle,
                                onValueChange = { jobTitle = it },
                                label = { Text("Job Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = groupFieldColors(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = company,
                                    onValueChange = { company = it },
                                    label = { Text("Company") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = jobType,
                                    onValueChange = { jobType = it },
                                    label = { Text("Job Type") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = salary,
                                    onValueChange = { salary = it },
                                    label = { Text("Salary") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = expiryDate,
                                    onValueChange = { expiryDate = it },
                                    label = { Text("Expiry Date") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    colors = groupFieldColors(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("email" to "Apply by Email", "link" to "Apply by Link").forEach { (k, label) ->
                                    FilterChip(
                                        selected = applicationType == k,
                                        onClick = { applicationType = if (applicationType == k) "" else k },
                                        label = { Text(label, fontFamily = InterFontFamily, fontSize = 13.sp) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = applicationValue,
                                onValueChange = { applicationValue = it },
                                label = { Text("Application Email or Link") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = groupFieldColors(),
                                shape = RoundedCornerShape(12.dp)
                            )
                        }

                        if (isBuySell || isCareer || !post.location.isNullOrBlank()) {
                            OutlinedTextField(
                                value = location,
                                onValueChange = { location = it },
                                label = { Text("Location") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = groupFieldColors(),
                                shape = RoundedCornerShape(12.dp)
                            )
                        }

                        // Photos strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Photos (${mediaItems.size})",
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
                                enabled = !isUploading && !isSaving
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Photo")
                            }
                        }
                        if (isUploading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (mediaItems.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                mediaItems.forEachIndexed { idx, media ->
                                    Box(
                                        modifier = Modifier
                                            .size(92.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                                    ) {
                                        AsyncImage(
                                            model = media.thumb ?: media.feed ?: media.url,
                                            contentDescription = "Photo ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        IconButton(
                                            onClick = { mediaItems.removeAt(idx) },
                                            modifier = Modifier.align(Alignment.TopEnd)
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
                                                    contentDescription = "Remove photo",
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

                    HorizontalDivider(color = AppColors.border)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isSaving && !isUploading,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AppColors.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.textBody)
                        ) {
                            Text("Cancel", fontSize = 15.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { saveChanges() },
                            enabled = canSave,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_edit_group_post_btn"),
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
                                Text("Save Changes", fontSize = 14.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Confirmation dialog for deleting a Group Post via DELETE /api/group-posts?post_id=&user_id=
 */
@Composable
fun DeleteGroupPostConfirmDialog(
    post: GroupPost,
    currentUser: User,
    onDismiss: () -> Unit,
    onDeleted: (Long) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val resolvedUserId = remember(currentUser.id) {
        currentUser.id.takeIf { it > 0L } ?: UserSessionManager.getUserId(context)
    }
    val authToken = remember { UserSessionManager.getAuthToken(context) }

    var isDeleting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        containerColor = AppColors.bgCard,
        icon = {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = null,
                tint = Color(0xFFE11D48),
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "Delete Group Post?",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                color = AppColors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "This post will be permanently deleted from the group. This action cannot be undone.",
                    fontFamily = InterFontFamily,
                    color = AppColors.textSecondary,
                    fontSize = 14.sp
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        fontFamily = InterFontFamily,
                        color = Color(0xFFE11D48),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isDeleting) return@Button
                    errorMessage = null
                    isDeleting = true
                    coroutineScope.launch {
                        val result = GroupsApiService.deleteGroupPostWithResult(
                            postId = post.id,
                            userId = resolvedUserId,
                            token = authToken
                        )
                        isDeleting = false
                        if (result.success) {
                            Toast.makeText(context, "Group post deleted", Toast.LENGTH_SHORT).show()
                            onDeleted(post.id)
                        } else {
                            errorMessage = result.error ?: "Failed to delete group post"
                        }
                    }
                },
                enabled = !isDeleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE11D48),
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_delete_group_post_btn")
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Delete", fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting
            ) {
                Text("Cancel", fontFamily = InterFontFamily, color = AppColors.textSecondary)
            }
        }
    )
}

@Composable
private fun groupFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AppColors.textPrimary,
    unfocusedTextColor = AppColors.textPrimary,
    focusedContainerColor = AppColors.bgInput,
    unfocusedContainerColor = AppColors.bgInput,
    focusedBorderColor = AppColors.primaryBlue,
    unfocusedBorderColor = AppColors.border,
    focusedLabelColor = AppColors.primaryBlue,
    unfocusedLabelColor = AppColors.textSecondary
)
