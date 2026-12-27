package com.unera.social.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.model.User
import com.unera.social.ui.components.FeatheredIcons
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Color tokens reactive to Light / Dark theme
private val PageBackground: Color @Composable get() = AppColors.bgScreen
private val TopBarBackground: Color @Composable get() = AppColors.headerBg
private val SectionCardBg: Color @Composable get() = AppColors.bgCard
private val InputBackground: Color @Composable get() = if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B)
private val BorderColor: Color @Composable get() = AppColors.borderStrong
private val BrandBlue = Color(0xFF1877F2)
private val TextPrimary: Color @Composable get() = AppColors.textPrimary
private val TextSecondary: Color @Composable get() = AppColors.textSecondary

// Curated stock cover options for fast selection
private val PRESET_COVERS = listOf(
    "https://images.unsplash.com/photo-1540575467063-178a50c2df87?w=800" to "Tech Summit",
    "https://images.unsplash.com/photo-1501386761578-eac5c94b800a?w=800" to "Beach Bonfire",
    "https://images.unsplash.com/photo-1511795409834-ef04bbd61622?w=800" to "Gala & Party",
    "https://images.unsplash.com/photo-1492684223066-81342ee5ff30?w=800" to "Concert Stage",
    "https://images.unsplash.com/photo-1515187029135-18ee286d815b?w=800" to "Business Meet"
)

// Pre-seeded geographic venue suggestions (Tanzania, East Africa & Global)
private val DEFAULT_LOCATIONS = listOf(
    "Julius Nyerere Int'l Convention Centre, Dar es Salaam",
    "Mlimani City Conference Hall, Dar es Salaam",
    "Kendwa Rocks Beach, Zanzibar",
    "Arusha National Park Gate, Arusha",
    "Sarit Expo Centre, Westlands, Nairobi, Kenya",
    "Kigali Convention Centre, Rwanda",
    "Landmark Centre, Victoria Island, Lagos, Nigeria",
    "Cape Town International Convention Centre, South Africa",
    "Accra International Conference Centre, Ghana",
    "Times Square, New York, USA",
    "ExCeL London, United Kingdom"
)

private fun utcMidnightMillisForOffsetDays(offsetDays: Int): Long {
    val local = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, offsetDays)
    }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
    }.timeInMillis
}

private fun formatUtcMillisToIsoDate(utcMillis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return sdf.format(Date(utcMillis))
}

private fun formatUtcMillisToDisplayDate(utcMillis: Long): String {
    val sdf = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return sdf.format(Date(utcMillis))
}

private fun format24HourTime(hour: Int, minute: Int): String {
    return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}

private fun formatDisplayTime(hour: Int, minute: Int): String {
    val safeHour = hour.coerceIn(0, 23)
    val safeMinute = minute.coerceIn(0, 59)
    val amPm = if (safeHour >= 12) "PM" else "AM"
    val hour12 = when {
        safeHour == 0 -> 12
        safeHour > 12 -> safeHour - 12
        else -> safeHour
    }
    return String.format(Locale.US, "%d:%02d %s", hour12, safeMinute, amPm)
}

/**
 * Location search bar with suggestions dropdown.
 */
@Composable
fun LocationSearch(
    value: String,
    onChangeText: (String) -> Unit,
    onSelect: (String) -> Unit,
    userFallbackLocation: String = "",
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    val filteredSuggestions = remember(value) {
        val query = value.trim().lowercase()
        if (query.isEmpty()) {
            DEFAULT_LOCATIONS.take(5)
        } else {
            DEFAULT_LOCATIONS.filter { it.lowercase().contains(query) }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                onChangeText(it)
                expanded = true
            },
            textStyle = LocalTextStyle.current.copy(
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            placeholder = {
                Text(
                    text = if (userFallbackLocation.isNotEmpty() && value.isEmpty()) {
                        userFallbackLocation
                    } else {
                        "City, venue, or address"
                    },
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary.copy(alpha = 0.75f),
                    fontSize = 14.5.sp
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = "Location",
                    tint = BrandBlue,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (value.isNotEmpty()) {
                    IconButton(onClick = {
                        onChangeText("")
                        expanded = false
                    }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear location",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = InputBackground,
                unfocusedContainerColor = InputBackground,
                focusedBorderColor = BrandBlue,
                unfocusedBorderColor = BorderColor,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                cursorColor = BrandBlue
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("event_location_input")
        )

        AnimatedVisibility(
            visible = expanded && filteredSuggestions.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = SectionCardBg),
                border = BorderStroke(1.dp, BorderColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    filteredSuggestions.forEach { suggestion ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelect(suggestion)
                                    expanded = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = BrandBlue,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = suggestion,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-page Create Event Modal with native Material 3 Calendar & Time pickers,
 * crisp professional typography, and streamlined audience selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateEventModal(
    currentUser: User,
    onClose: () -> Unit,
    onCreate: (
        title: String,
        description: String,
        date: String,
        time: String,
        location: String,
        visibility: String,
        coverUrl: String,
        groupId: Long?,
        groupName: String?
    ) -> Unit,
    groupId: Long? = null,
    groupName: String? = null
) {
    val userCountry = remember(currentUser.location) { resolveUserCountry(currentUser.location) }
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    // Canonical date & time state (backed by Material 3 Calendar & Time pickers)
    var selectedDateMillis by remember { mutableStateOf<Long?>(null) }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    var selectedMinute by remember { mutableStateOf<Int?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var useKeyboardTimeInput by remember { mutableStateOf(false) }

    var location by remember { mutableStateOf(currentUser.location.ifBlank { "Dar es Salaam, Tanzania" }) }
    var visibility by remember { mutableStateOf(if (groupId != null) "group" else "targeted") }
    var imageUri by remember { mutableStateOf<String?>(null) }
    var isUploading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val dateDisplayText = remember(selectedDateMillis) {
        selectedDateMillis?.let { formatUtcMillisToDisplayDate(it) } ?: ""
    }
    val timeDisplayText = remember(selectedHour, selectedMinute) {
        if (selectedHour != null && selectedMinute != null) {
            formatDisplayTime(selectedHour!!, selectedMinute!!)
        } else ""
    }

    val quickDateOptions = remember {
        listOf(
            "Today" to utcMidnightMillisForOffsetDays(0),
            "Tomorrow" to utcMidnightMillisForOffsetDays(1),
            "In 3 Days" to utcMidnightMillisForOffsetDays(3),
            "Next Week" to utcMidnightMillisForOffsetDays(7)
        )
    }

    // Android Native Visual Media Picker (Zero-permission photo picker)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            imageUri = uri.toString()
            errorMessage = null
        }
    }

    val userFallbackLocation = remember(currentUser) {
        currentUser.location.ifBlank { "Dar es Salaam, Tanzania" }
    }

    val pageTitle = remember(groupId, groupName) {
        if (groupId != null) "Create Event in ${groupName ?: "Group"}" else "Create Event"
    }

    fun submitEvent() {
        errorMessage = null

        if (title.trim().isEmpty()) {
            errorMessage = "Event name is required"
            return
        }

        val pickedDateMillis = selectedDateMillis
        if (pickedDateMillis == null) {
            errorMessage = "Please select an event date"
            return
        }

        val pickedHour = selectedHour
        val pickedMinute = selectedMinute
        if (pickedHour == null || pickedMinute == null) {
            errorMessage = "Please select an event time"
            return
        }

        val finalLocation = location.trim().ifEmpty { userFallbackLocation }
        if (finalLocation.isEmpty()) {
            errorMessage = "Location is required"
            return
        }

        val isoDate = formatUtcMillisToIsoDate(pickedDateMillis)
        val formatted24hTime = format24HourTime(pickedHour, pickedMinute)

        isUploading = true
        coroutineScope.launch {
            delay(250)
            val finalCover = imageUri ?: "https://images.unsplash.com/photo-1501281668745-f7f57925c3b4?auto=format&fit=crop&w=1500&q=80"
            onCreate(
                title.trim(),
                desc.trim(),
                isoDate,
                formatted24hTime,
                finalLocation,
                if (groupId != null) "group" else visibility,
                finalCover,
                groupId,
                groupName
            )
            isUploading = false
            onClose()
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PageBackground)
                .testTag("create_event_modal")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Top Bar
                Surface(
                    color = TopBarBackground,
                    modifier = Modifier.fillMaxWidth(),
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(58.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onClose,
                            enabled = !isUploading,
                            modifier = Modifier.testTag("create_event_back_btn")
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Text(
                            text = pageTitle,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp,
                            letterSpacing = (-0.2).sp,
                            color = AppColors.headerText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        )

                        TextButton(
                            onClick = { submitEvent() },
                            enabled = !isUploading,
                            modifier = Modifier.testTag("create_event_submit_top_btn")
                        ) {
                            Text(
                                text = if (isUploading) "Creating..." else "Create",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = if (isUploading) Color.White.copy(alpha = 0.6f)
                                    else if (AppColors.isLight) Color.White
                                    else BrandBlue
                            )
                        }
                    }
                }

                HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)

                // Scrollable Form Content
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Error Banner
                    AnimatedVisibility(visible = errorMessage != null) {
                        Surface(
                            color = AppColors.dangerBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AppColors.dangerText.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Error",
                                    tint = AppColors.dangerText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = errorMessage ?: "",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.dangerText,
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }

                    // 1. Cover Photo Section
                    Column {
                        SectionLabel(text = "Cover Photo")

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, BorderColor, RoundedCornerShape(16.dp))
                                .background(SectionCardBg)
                                .clickable {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("event_cover_picker")
                        ) {
                            if (imageUri != null) {
                                AsyncImage(
                                    model = imageUri,
                                    contentDescription = "Event Cover",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.45f)
                                                )
                                            )
                                        )
                                )

                                Surface(
                                    color = Color.Black.copy(alpha = 0.68f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = "Change cover",
                                        fontFamily = InterFontFamily,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { imageUri = null },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(Color.Black.copy(alpha = 0.68f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Remove cover",
                                            tint = Color.White,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .background(AppColors.bgChip, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoCamera,
                                            contentDescription = null,
                                            tint = BrandBlue,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "Add Cover Photo",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }

                        // Presets Quick Selector
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                        ) {
                            Text(
                                text = "Themes",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(PRESET_COVERS) { (url, label) ->
                                    val selected = imageUri == url
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = if (selected) AppColors.bgBlueTint else SectionCardBg,
                                        border = BorderStroke(
                                            if (selected) 1.5.dp else 1.dp,
                                            if (selected) BrandBlue else AppColors.border
                                        ),
                                        modifier = Modifier.clickable {
                                            imageUri = url
                                            errorMessage = null
                                        }
                                    ) {
                                        Text(
                                            text = label,
                                            fontFamily = InterFontFamily,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) BrandBlue else TextPrimary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Group context pill (only shown when creating inside a Group)
                    if (groupId != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SectionCardBg,
                            border = BorderStroke(1.dp, BorderColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = null,
                                    tint = BrandBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = groupName ?: "Group Event",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    // 2. Event Name Input
                    Column {
                        SectionLabel(text = "Event Name")
                        OutlinedTextField(
                            value = title,
                            onValueChange = {
                                title = it
                                if (errorMessage != null) errorMessage = null
                            },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "Event title",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = TextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = InputBackground,
                                unfocusedContainerColor = InputBackground,
                                focusedBorderColor = BrandBlue,
                                unfocusedBorderColor = BorderColor,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = BrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("event_title_input")
                        )
                    }

                    // 3. Calendar Date & Time Selector
                    Column {
                        SectionLabel(text = "Date & Time")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Calendar Date Picker Trigger
                            Surface(
                                onClick = { showDatePicker = true },
                                shape = RoundedCornerShape(14.dp),
                                color = InputBackground,
                                border = BorderStroke(
                                    if (selectedDateMillis != null) 1.5.dp else 1.dp,
                                    if (selectedDateMillis != null) BrandBlue else BorderColor
                                ),
                                modifier = Modifier
                                    .weight(1.15f)
                                    .defaultMinSize(minHeight = 56.dp)
                                    .testTag("event_date_input")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarMonth,
                                        contentDescription = "Select date",
                                        tint = BrandBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Date",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.5.sp,
                                            color = TextSecondary
                                        )
                                        Text(
                                            text = dateDisplayText.ifBlank { "Select date" },
                                            fontFamily = InterFontFamily,
                                            fontWeight = if (dateDisplayText.isNotBlank()) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 14.5.sp,
                                            color = if (dateDisplayText.isNotBlank()) TextPrimary else TextSecondary.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Time Picker Trigger
                            Surface(
                                onClick = { showTimePicker = true },
                                shape = RoundedCornerShape(14.dp),
                                color = InputBackground,
                                border = BorderStroke(
                                    if (selectedHour != null) 1.5.dp else 1.dp,
                                    if (selectedHour != null) BrandBlue else BorderColor
                                ),
                                modifier = Modifier
                                    .weight(0.85f)
                                    .defaultMinSize(minHeight = 56.dp)
                                    .testTag("event_time_input")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = "Select time",
                                        tint = BrandBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Time",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.5.sp,
                                            color = TextSecondary
                                        )
                                        Text(
                                            text = timeDisplayText.ifBlank { "Select time" },
                                            fontFamily = InterFontFamily,
                                            fontWeight = if (timeDisplayText.isNotBlank()) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 14.5.sp,
                                            color = if (timeDisplayText.isNotBlank()) TextPrimary else TextSecondary.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Real quick-select calendar chips (store actual UTC calendar dates)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp)
                        ) {
                            items(quickDateOptions) { (label, utcMillis) ->
                                val isSelected = selectedDateMillis == utcMillis
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (isSelected) AppColors.bgBlueTint else SectionCardBg,
                                    border = BorderStroke(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) BrandBlue else AppColors.border
                                    ),
                                    modifier = Modifier.clickable {
                                        selectedDateMillis = utcMillis
                                        if (errorMessage != null) errorMessage = null
                                    }
                                ) {
                                    Text(
                                        text = label,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp,
                                        color = if (isSelected) BrandBlue else TextPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 4. Location
                    Column {
                        SectionLabel(text = "Location")
                        LocationSearch(
                            value = location,
                            onChangeText = { location = it },
                            onSelect = { location = it },
                            userFallbackLocation = userFallbackLocation
                        )
                    }

                    // 5. Where to Show (Public events only — clean selector, zero instructions)
                    if (groupId == null) {
                        Column {
                            SectionLabel(text = "Where to Show")

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val isCountrySelected = visibility == "targeted"
                                val isWorldwideSelected = visibility == "worldwide"

                                // Across User's Country
                                Surface(
                                    onClick = { visibility = "targeted" },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isCountrySelected) BrandBlue.copy(alpha = 0.12f) else SectionCardBg,
                                    border = BorderStroke(
                                        if (isCountrySelected) 1.5.dp else 1.dp,
                                        if (isCountrySelected) BrandBlue else BorderColor
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 56.dp)
                                        .testTag("audience_country_btn")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = userCountry.flag,
                                            fontSize = 18.sp
                                        )
                                        Text(
                                            text = "Across ${userCountry.name}",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            color = if (isCountrySelected) BrandBlue else TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isCountrySelected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = BrandBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                // Worldwide
                                Surface(
                                    onClick = { visibility = "worldwide" },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isWorldwideSelected) BrandBlue.copy(alpha = 0.12f) else SectionCardBg,
                                    border = BorderStroke(
                                        if (isWorldwideSelected) 1.5.dp else 1.dp,
                                        if (isWorldwideSelected) BrandBlue else BorderColor
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 56.dp)
                                        .testTag("audience_worldwide_btn")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Public,
                                            contentDescription = null,
                                            tint = if (isWorldwideSelected) BrandBlue else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Worldwide",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            color = if (isWorldwideSelected) BrandBlue else TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isWorldwideSelected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = BrandBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. Description
                    Column {
                        SectionLabel(text = "Description")
                        OutlinedTextField(
                            value = desc,
                            onValueChange = { desc = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "About this event",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = TextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            minLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = InputBackground,
                                unfocusedContainerColor = InputBackground,
                                focusedBorderColor = BrandBlue,
                                unfocusedBorderColor = BorderColor,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = BrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 116.dp)
                                .testTag("event_desc_input")
                        )
                    }

                    // 7. Organizer Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SectionCardBg,
                        border = BorderStroke(1.dp, BorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = currentUser.profileImageUrl.ifBlank {
                                    "https://ui-avatars.com/api/?name=${currentUser.name}&background=1877F2&color=fff&bold=true"
                                },
                                contentDescription = "Organizer",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(InputBackground)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = currentUser.name.ifBlank { "Feathered User" },
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Event Organizer",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    // 8. Bottom Submit Button
                    Button(
                        onClick = { submitEvent() },
                        enabled = !isUploading,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandBlue,
                            disabledContainerColor = AppColors.bgChip
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("create_event_bottom_btn")
                    ) {
                        if (isUploading) {
                            CircularProgressIndicator(
                                color = TextSecondary,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Creating...",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = "Create Event",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    // Native Material 3 Calendar Date Picker Dialog
    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDateMillis ?: utcMidnightMillisForOffsetDays(0)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { picked ->
                            selectedDateMillis = picked
                            if (errorMessage != null) errorMessage = null
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(
                        text = "Confirm",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(
                        text = "Cancel",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                showModeToggle = true
            )
        }
    }

    // Native Material 3 Time Picker Dialog (supports Dial + Keyboard Input toggle)
    if (showTimePicker) {
        val nowCal = remember { Calendar.getInstance() }
        val timePickerState = rememberTimePickerState(
            initialHour = selectedHour ?: nowCal.get(Calendar.HOUR_OF_DAY),
            initialMinute = selectedMinute ?: 0,
            is24Hour = false
        )
        Dialog(onDismissRequest = { showTimePicker = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = SectionCardBg,
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Select Time",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = TextPrimary
                        )
                        IconButton(onClick = { useKeyboardTimeInput = !useKeyboardTimeInput }) {
                            Icon(
                                imageVector = if (useKeyboardTimeInput) Icons.Default.Schedule else Icons.Default.Keyboard,
                                contentDescription = if (useKeyboardTimeInput) "Switch to clock dial" else "Switch to keyboard input",
                                tint = BrandBlue
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (useKeyboardTimeInput) {
                        TimeInput(state = timePickerState)
                    } else {
                        TimePicker(state = timePickerState)
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showTimePicker = false }) {
                            Text(
                                text = "Cancel",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                selectedHour = timePickerState.hour
                                selectedMinute = timePickerState.minute
                                if (errorMessage != null) errorMessage = null
                                showTimePicker = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                        ) {
                            Text(
                                text = "Confirm",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp,
        color = TextPrimary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}
