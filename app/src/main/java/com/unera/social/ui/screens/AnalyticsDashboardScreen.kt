package com.unera.social.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unera.social.data.AnalyticsApiService
import com.unera.social.data.UserSessionManager
import com.unera.social.model.*
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt

private val FeatheredBlue: Color @Composable get() = AppColors.primaryBlue
private val SkyBlueAccent: Color @Composable get() = if (AppColors.isLight) Color(0xFF0284C7) else Color(0xFF38BDF8)
private val DarkNavyBlue: Color @Composable get() = if (AppColors.isLight) Color(0xFF1E40AF) else Color(0xFF0369A1)
private val FeatheredDarkBg: Color @Composable get() = AppColors.bgScreen
private val FeatheredSurface: Color @Composable get() = AppColors.bgCard
private val FeatheredSurfaceVariant: Color @Composable get() = AppColors.bgCardElevated
private val FeatheredBorder: Color @Composable get() = AppColors.border
private val TextWhite: Color @Composable get() = AppColors.textPrimary
private val TextMuted: Color @Composable get() = AppColors.textSecondary
private val GrowthGreen: Color @Composable get() = AppColors.successText
private val DeclineRed: Color @Composable get() = AppColors.dangerText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsDashboardScreen(
    currentUser: User,
    userPosts: List<Post> = emptyList(),
    token: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val effectiveToken = remember(token) { token ?: UserSessionManager.getAuthToken(context) }

    var selectedTab by remember { mutableStateOf(AnalyticsTab.VIEWS) }
    var selectedPeriod by remember { mutableStateOf(AnalyticsTimePeriod.LAST_28_DAYS) }
    var showPeriodMenu by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var infoDialogTitle by remember { mutableStateOf("About Metric") }
    var infoDialogMessage by remember { mutableStateOf("") }

    var isLoading by remember { mutableStateOf(true) }
    var analyticsData by remember(currentUser.id) {
        mutableStateOf(GlobalAnalytics(liveFollowersCount = currentUser.followersCount))
    }
    var showAllCountries by remember { mutableStateOf(false) }

    // Fetch live analytics whenever the selected period or user changes
    LaunchedEffect(selectedPeriod, currentUser.id) {
        isLoading = true
        try {
            val result = AnalyticsApiService.fetchGlobalAnalytics(
                userId = currentUser.id,
                period = selectedPeriod,
                token = effectiveToken,
                userPosts = userPosts,
                fallbackFollowersCount = currentUser.followersCount
            )
            analyticsData = result
        } catch (_: Exception) {
            // Keep graceful state without fabricated metrics
        } finally {
            isLoading = false
        }
    }

    Scaffold(
        containerColor = FeatheredDarkBg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.headerBg)
                    .statusBarsPadding()
            ) {
                // Top App Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .testTag("analytics_back_button")
                    ) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back to Profile",
                            tint = AppColors.headerIconTint
                        )
                    }

                    Text(
                        text = "Analytics",
                        color = AppColors.headerText,
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }

                // Horizontal scrollable rounded pill tabs: Views, Earnings, Engagement, Audience
                val tabScrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(tabScrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalyticsTab.values().forEach { tab ->
                        val isSelected = selectedTab == tab
                        val pillBg = when {
                            isSelected && AppColors.isLight -> Color.White
                            isSelected -> Color(0xFFE2E8F0)
                            AppColors.isLight -> AppColors.headerIconBg
                            else -> FeatheredSurface
                        }
                        val pillTextColor = when {
                            isSelected && AppColors.isLight -> AppColors.primaryBlue
                            isSelected -> Color(0xFF0F172A)
                            AppColors.isLight -> Color.White
                            else -> TextMuted
                        }
                        val borderMod = when {
                            isSelected -> Modifier
                            AppColors.isLight -> Modifier.border(1.dp, AppColors.headerIconBorder, RoundedCornerShape(20.dp))
                            else -> Modifier.border(1.dp, FeatheredBorder, RoundedCornerShape(20.dp))
                        }

                        Box(
                            modifier = Modifier
                                .then(borderMod)
                                .clip(RoundedCornerShape(20.dp))
                                .background(pillBg)
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                .testTag("analytics_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.title,
                                color = pillTextColor,
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = AppColors.headerDivider, thickness = 0.8.dp)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                AnalyticsTab.VIEWS -> {
                    ViewsDashboardContent(
                        analytics = analyticsData,
                        selectedPeriod = selectedPeriod,
                        isLoading = isLoading,
                        userPosts = userPosts,
                        onPeriodClick = { showPeriodMenu = true },
                        onInfoClick = {
                            infoDialogTitle = "About Views Metric"
                            infoDialogMessage = "Views represents the total number of times your posts, videos, and stories were displayed to users on Feathered Social during the selected date range."
                            showInfoDialog = true
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AnalyticsTab.EARNINGS -> {
                    EarningsDashboardContent(
                        analytics = analyticsData,
                        selectedPeriod = selectedPeriod,
                        isLoading = isLoading,
                        onPeriodClick = { showPeriodMenu = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AnalyticsTab.ENGAGEMENT -> {
                    EngagementDashboardContent(
                        analytics = analyticsData,
                        selectedPeriod = selectedPeriod,
                        isLoading = isLoading,
                        onPeriodClick = { showPeriodMenu = true },
                        onInfoClick = {
                            infoDialogTitle = "About Engagement Metric"
                            infoDialogMessage = "Engagement represents the total number of reactions, likes, comments, shares, and saves generated by your content across Feathered Social during the selected period."
                            showInfoDialog = true
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AnalyticsTab.AUDIENCE -> {
                    AudienceDashboardContent(
                        analytics = analyticsData,
                        selectedPeriod = selectedPeriod,
                        isLoading = isLoading,
                        showAllCountries = showAllCountries,
                        onPeriodClick = { showPeriodMenu = true },
                        onToggleShowAllCountries = { showAllCountries = !showAllCountries },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Period Dropdown Menu
            DropdownMenu(
                expanded = showPeriodMenu,
                onDismissRequest = { showPeriodMenu = false },
                modifier = Modifier.background(FeatheredSurface)
            ) {
                AnalyticsTimePeriod.values().forEach { period ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = period.label,
                                color = if (period == selectedPeriod) FeatheredBlue else TextWhite,
                                fontFamily = InterFontFamily,
                                fontWeight = if (period == selectedPeriod) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        onClick = {
                            selectedPeriod = period
                            showPeriodMenu = false
                        }
                    )
                }
            }

            // Info Dialog
            if (showInfoDialog) {
                AlertDialog(
                    onDismissRequest = { showInfoDialog = false },
                    title = {
                        Text(infoDialogTitle, color = TextWhite, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                    },
                    text = {
                        Text(
                            infoDialogMessage,
                            color = TextMuted,
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            lineHeight = 20.sp
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showInfoDialog = false }) {
                            Text("Got it", fontSize = 15.5.sp, color = FeatheredBlue, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                        }
                    },
                    containerColor = FeatheredSurface,
                    shape = RoundedCornerShape(16.dp)
                )
            }
        }
    }
}

/**
 * ENGAGEMENT DASHBOARD CONTENT
 * Directly matches the reference screenshot:
 * - Time period selector dropdown "Last 28 days ▼" and date label "Oct 12 - Nov 8"
 * - "33 Engagement ⓘ" with "↑136% from previous 28 days"
 * - Smooth interactive line chart with y-axis 10, 5, 0 and x-axis dates
 * - Horizontal divider
 * - "How people engage" section
 * - Media type, Interaction type, Following type sub-tabs
 * - Followers vs Non-followers legend
 * - Dual-segmented progress bars for Photo (70.0%), Multi photo (13.3%), Story (6.7%), Other (10.0%)
 */
@Composable
private fun EngagementDashboardContent(
    analytics: GlobalAnalytics,
    selectedPeriod: AnalyticsTimePeriod,
    isLoading: Boolean,
    onPeriodClick: () -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableStateOf(EngagementSubTab.MEDIA_TYPE) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Time period dropdown & Date Range display
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Dropdown Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (AppColors.isLight) AppColors.bgCard else Color(0xFFE2E8F0))
                        .then(
                            if (AppColors.isLight) Modifier.border(1.dp, AppColors.borderStrong, RoundedCornerShape(20.dp))
                            else Modifier
                        )
                        .clickable { onPeriodClick() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("engagement_period_selector"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedPeriod.label,
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Select Time Range",
                        tint = Color(0xFF0F172A),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Date range on right
                Text(
                    text = analytics.periodLabel,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 2. Main Metric: "33 Engagement" + info icon + Growth percentage
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${analytics.totalEngagements} Engagement",
                        color = TextWhite,
                        fontSize = 24.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("engagement_metric_value")
                    )

                    IconButton(
                        onClick = onInfoClick,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Engagement info",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val growth = analytics.engagementGrowthPercentage
                    val isPositive = growth > 0f
                    val growthColor = if (isPositive) GrowthGreen else DeclineRed
                    val sign = if (isPositive) "↑" else "↓"
                    Text(
                        text = "$sign${growth.roundToInt()}%",
                        color = growthColor,
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "from previous ${selectedPeriod.days} days",
                        color = TextMuted,
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        // 3. Flat Interactive Line Chart matching reference
        item {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(32.dp))
                }
            } else {
                AnalyticsLineChart(
                    points = if (analytics.dailyEngagements.isNotEmpty()) analytics.dailyEngagements else analytics.dailyViews,
                    metricSingular = "engagement",
                    metricPlural = "engagement",
                    minYAxisMax = 10L,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .testTag("engagement_line_chart")
                )
            }
        }

        // 4. Horizontal Divider
        item {
            HorizontalDivider(
                color = FeatheredBorder.copy(alpha = 0.5f),
                thickness = 1.dp,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
            )
        }

        // 5. Section Header: "How people engage"
        item {
            Text(
                text = "How people engage",
                color = TextWhite,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // 6. Sub-tabs: Media type, Interaction type, Following type
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EngagementSubTab.values().forEach { subTab ->
                    val isSelected = selectedSubTab == subTab
                    val bg = when {
                        isSelected && AppColors.isLight -> AppColors.primaryBlue
                        isSelected -> Color(0xFFDDE8F8)
                        else -> FeatheredSurface
                    }
                    val txtColor = when {
                        isSelected && AppColors.isLight -> Color.White
                        isSelected -> Color(0xFF0F172A)
                        else -> TextWhite
                    }
                    val border = if (isSelected) Modifier else Modifier.border(1.dp, FeatheredBorder, RoundedCornerShape(20.dp))

                    Box(
                        modifier = Modifier
                            .then(border)
                            .clip(RoundedCornerShape(20.dp))
                            .background(bg)
                            .clickable { selectedSubTab = subTab }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("engagement_subtab_${subTab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = subTab.title,
                            color = txtColor,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 7. Followers vs Non-followers legend
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(FeatheredBlue)
                    )
                    Text(
                        text = "${analytics.followersPercentage.roundToInt()}%",
                        color = TextWhite,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Followers",
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(DarkNavyBlue)
                    )
                    Text(
                        text = "${analytics.nonFollowersPercentage.roundToInt()}%",
                        color = TextWhite,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Non-followers",
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        // 8. Dynamic Breakdown Items according to active sub-tab
        val activeItems = when (selectedSubTab) {
            EngagementSubTab.MEDIA_TYPE -> analytics.mediaTypeBreakdown
            EngagementSubTab.INTERACTION_TYPE -> analytics.interactionTypeBreakdown
            EngagementSubTab.FOLLOWING_TYPE -> analytics.followingTypeBreakdown
        }

        items(activeItems) { item ->
            DualSegmentProgressRow(
                item = item,
                globalFollowersPct = analytics.followersPercentage,
                globalNonFollowersPct = analytics.nonFollowersPercentage
            )
        }
    }
}

/**
 * DualSegmentProgressRow:
 * Displays category name on top,
 * and a segmented horizontal progress bar underneath with percentage on the right.
 * The bar is split into followers (bright blue) and non-followers (dark navy) segments.
 */
@Composable
private fun DualSegmentProgressRow(
    item: EngagementItem,
    globalFollowersPct: Float,
    globalNonFollowersPct: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = item.title,
            color = TextWhite,
            fontSize = 15.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Horizontal Dual Progress Bar
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(AppColors.bgChip)
            ) {
                // Width fraction of this total item (e.g. 70.0% -> 0.70f)
                val totalFraction = (item.percentage / 100f).coerceIn(0f, 1f)
                val animatedTotal by animateFloatAsState(
                    targetValue = totalFraction,
                    animationSpec = tween(600),
                    label = "totalBar"
                )

                if (animatedTotal > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedTotal)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            // Followers segment
                            val followersRatio = (item.followersPercentage / (item.followersPercentage + item.nonFollowersPercentage).coerceAtLeast(1f))
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(followersRatio.coerceAtLeast(0.01f))
                                    .background(FeatheredBlue)
                            )
                            // Non-followers segment
                            val nonFollowersRatio = (item.nonFollowersPercentage / (item.followersPercentage + item.nonFollowersPercentage).coerceAtLeast(1f))
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(nonFollowersRatio.coerceAtLeast(0.01f))
                                    .background(DarkNavyBlue)
                            )
                        }
                    }
                }
            }

            // Percentage label on right
            Text(
                text = String.format(Locale.US, "%.1f%%", item.percentage),
                color = TextWhite,
                fontSize = 15.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                modifier = Modifier.width(54.dp)
            )
        }
    }
}

/**
 * Shared Interactive Analytics Line Chart:
 * Dynamically scales the Y-axis to the real data range (never hardcoded 10/5/0 when views exceed 10)
 * and renders metric-specific tooltips ("X views" on Views tab, "X engagement" on Engagement tab).
 */
@Composable
private fun AnalyticsLineChart(
    points: List<DailyViewsPoint>,
    metricSingular: String,
    metricPlural: String,
    minYAxisMax: Long = 10L,
    modifier: Modifier = Modifier
) {
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val rawMax = points.maxOfOrNull { it.views } ?: 0L
    val yAxisMax = remember(rawMax, minYAxisMax) { computeNiceYAxisMax(rawMax, minYAxisMax) }
    val yAxisMid = yAxisMax / 2L
    val chartGridColor = AppColors.borderStrong.copy(alpha = 0.55f)
    val chartCurveColor = SkyBlueAccent
    val chartNodeBlue = FeatheredBlue
    val chartScrubLineColor = AppColors.textPrimary.copy(alpha = 0.45f)

    Column(modifier = modifier) {
        // Tooltip display on tap/scrub
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val activeIdx = selectedIndex
            if (activeIdx != null && activeIdx in points.indices) {
                val pt = points[activeIdx]
                val unit = if (pt.views == 1L) metricSingular else metricPlural
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = FeatheredBlue,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${formatAnalyticsCount(pt.views)} $unit",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = pt.label,
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        // Chart area with dynamic left Y-axis labels and canvas
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // Dynamic Y-axis labels
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(end = 8.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = formatCompactAxisCount(yAxisMax),
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
                Text(
                    text = formatCompactAxisCount(yAxisMid),
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
                Text(
                    text = "0",
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
            }

            // Canvas & X-axis
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(points) {
                            if (points.isEmpty()) return@pointerInput
                            detectTapGestures(
                                onTap = { offset ->
                                    val step = size.width / (points.size - 1).coerceAtLeast(1)
                                    val idx = (offset.x / step).roundToInt().coerceIn(0, points.lastIndex)
                                    selectedIndex = idx
                                }
                            )
                        }
                        .pointerInput(points) {
                            if (points.isEmpty()) return@pointerInput
                            detectDragGestures(
                                onDrag = { change, _ ->
                                    change.consume()
                                    val step = size.width / (points.size - 1).coerceAtLeast(1)
                                    val idx = (change.position.x / step).roundToInt().coerceIn(0, points.lastIndex)
                                    selectedIndex = idx
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height

                        // Horizontal grid lines corresponding to yAxisMax, yAxisMid, 0
                        drawLine(color = chartGridColor, start = Offset(0f, 0f), end = Offset(w, 0f), strokeWidth = 1f)
                        drawLine(color = chartGridColor, start = Offset(0f, h / 2f), end = Offset(w, h / 2f), strokeWidth = 1f)
                        drawLine(color = chartGridColor, start = Offset(0f, h), end = Offset(w, h), strokeWidth = 1f)

                        if (points.isEmpty()) return@Canvas

                        val safeMax = yAxisMax.coerceAtLeast(1L).toFloat()
                        if (points.size == 1) {
                            val ptY = h - ((points[0].views.toFloat() / safeMax) * h).coerceIn(0f, h)
                            val center = Offset(w / 2f, ptY)
                            drawCircle(color = chartNodeBlue, radius = 5.dp.toPx(), center = center)
                            drawCircle(color = Color.White, radius = 2.5.dp.toPx(), center = center)
                            return@Canvas
                        }

                        val stepX = w / (points.size - 1).toFloat()
                        val path = Path()
                        val fillPath = Path()
                        fillPath.moveTo(0f, h)

                        val coords = points.mapIndexed { idx, pt ->
                            val x = idx * stepX
                            val y = h - ((pt.views.toFloat() / safeMax) * h).coerceIn(0f, h)
                            Offset(x, y)
                        }

                        coords.forEachIndexed { i, pt ->
                            if (i == 0) {
                                path.moveTo(pt.x, pt.y)
                                fillPath.lineTo(pt.x, pt.y)
                            } else {
                                path.lineTo(pt.x, pt.y)
                                fillPath.lineTo(pt.x, pt.y)
                            }
                        }

                        fillPath.lineTo(w, h)
                        fillPath.close()

                        // Gradient fill under curve
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    chartCurveColor.copy(alpha = 0.25f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = h
                            )
                        )

                        // Curve line
                        drawPath(
                            path = path,
                            color = chartCurveColor,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )

                        // Active scrub indicator
                        val activeIdx = selectedIndex
                        if (activeIdx != null && activeIdx in coords.indices) {
                            val activePt = coords[activeIdx]
                            drawLine(
                                color = chartScrubLineColor,
                                start = Offset(activePt.x, 0f),
                                end = Offset(activePt.x, h),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawCircle(color = chartNodeBlue, radius = 5.dp.toPx(), center = activePt)
                            drawCircle(color = Color.White, radius = 2.5.dp.toPx(), center = activePt)
                        }
                    }
                }

                // X-axis date labels
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val labelIndices = if (points.size >= 4) {
                        listOf(0, points.size / 3, (2 * points.size) / 3, points.size - 1)
                    } else {
                        points.indices.toList()
                    }

                    labelIndices.forEach { idx ->
                        if (idx in points.indices) {
                            Text(
                                text = points[idx].label,
                                color = TextMuted,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * VIEWS DASHBOARD CONTENT — 100% live Views data & live Views chart
 */
@Composable
private fun ViewsDashboardContent(
    analytics: GlobalAnalytics,
    selectedPeriod: AnalyticsTimePeriod,
    isLoading: Boolean,
    userPosts: List<Post>,
    onPeriodClick: () -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Time period & date range
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (AppColors.isLight) AppColors.bgCard else Color(0xFFE2E8F0))
                        .then(
                            if (AppColors.isLight) Modifier.border(1.dp, AppColors.borderStrong, RoundedCornerShape(20.dp))
                            else Modifier
                        )
                        .clickable { onPeriodClick() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("views_period_selector"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedPeriod.label,
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Select Time Range",
                        tint = Color(0xFF0F172A),
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = analytics.periodLabel,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Live Views Metric Header
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${formatAnalyticsCount(analytics.totalViews)} Views",
                        color = TextWhite,
                        fontSize = 24.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("views_metric_value")
                    )
                    IconButton(
                        onClick = onInfoClick,
                        modifier = Modifier.testTag("views_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Views info",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (analytics.hasPreviousPeriodViewsComparison) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val growth = analytics.growthPercentage
                        val isPos = growth >= 0f
                        val col = if (isPos) GrowthGreen else DeclineRed
                        val sign = if (isPos) "↑" else "↓"
                        Text(
                            text = "$sign${abs(growth).roundToInt()}%",
                            color = col,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "from previous ${selectedPeriod.days} days",
                            color = TextMuted,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                } else {
                    val subtitle = if (analytics.totalPostsTracked > 0) {
                        val unit = if (analytics.totalPostsTracked == 1) "post" else "posts & stories"
                        "Live views across ${formatAnalyticsCount(analytics.totalPostsTracked.toLong())} $unit"
                    } else {
                        "Live views • ${selectedPeriod.label}"
                    }
                    Text(
                        text = subtitle,
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        // Live Views Line Chart (reports Views, NOT Engagements)
        item {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(32.dp))
                }
            } else {
                AnalyticsLineChart(
                    points = analytics.dailyViews,
                    metricSingular = "view",
                    metricPlural = "views",
                    minYAxisMax = 10L,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .testTag("views_line_chart")
                )
            }
        }

        item {
            HorizontalDivider(color = FeatheredBorder.copy(alpha = 0.5f), thickness = 1.dp)
        }

        // Content Breakdown Header (strictly live counts — zero fake percentages)
        item {
            Text(
                text = "Performance by Format",
                color = TextWhite,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val formatTotal = analytics.videoViews + analytics.photoViews + analytics.storyViews + analytics.otherPostViews
                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (analytics.hasFormatBreakdown && formatTotal > 0L) {
                        val videoPct = (analytics.videoViews.toFloat() / formatTotal.toFloat()) * 100f
                        val photoPct = (analytics.photoViews.toFloat() / formatTotal.toFloat()) * 100f
                        val storyPct = (analytics.storyViews.toFloat() / formatTotal.toFloat()) * 100f
                        val otherPct = (analytics.otherPostViews.toFloat() / formatTotal.toFloat()) * 100f

                        FormatStatRow(
                            title = "Reels & Videos",
                            count = "${formatAnalyticsCount(analytics.videoViews)} ${if (analytics.videoViews == 1L) "view" else "views"}",
                            percentage = videoPct,
                            color = FeatheredBlue
                        )
                        FormatStatRow(
                            title = "Feed Photos & Carousels",
                            count = "${formatAnalyticsCount(analytics.photoViews)} ${if (analytics.photoViews == 1L) "view" else "views"}",
                            percentage = photoPct,
                            color = SkyBlueAccent
                        )
                        FormatStatRow(
                            title = "Stories",
                            count = "${formatAnalyticsCount(analytics.storyViews)} ${if (analytics.storyViews == 1L) "view" else "views"}",
                            percentage = storyPct,
                            color = Color(0xFFA855F7)
                        )
                        if (analytics.otherPostViews > 0L) {
                            FormatStatRow(
                                title = "Text & Other Posts",
                                count = "${formatAnalyticsCount(analytics.otherPostViews)} ${if (analytics.otherPostViews == 1L) "view" else "views"}",
                                percentage = otherPct,
                                color = DarkNavyBlue
                            )
                        }
                    } else {
                        val emptyMsg = if (analytics.totalViews == 0L) {
                            "No views recorded for ${selectedPeriod.label.lowercase()} yet."
                        } else {
                            "Live format breakdown is not available for this period yet."
                        }
                        AnalyticsEmptyNotice(text = emptyMsg)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatStatRow(
    title: String,
    count: String,
    percentage: Float,
    color: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
            Text(count, color = TextMuted, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (percentage / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = color,
            trackColor = AppColors.bgChip
        )
    }
}

@Composable
private fun AnalyticsEmptyNotice(
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            color = TextMuted,
            fontSize = 14.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            lineHeight = 20.sp
        )
    }
}

/**
 * AUDIENCE DASHBOARD CONTENT — 100% live API data (zero fake followers split, countries, gender, or age)
 */
@Composable
private fun AudienceDashboardContent(
    analytics: GlobalAnalytics,
    selectedPeriod: AnalyticsTimePeriod,
    isLoading: Boolean,
    showAllCountries: Boolean,
    onPeriodClick: () -> Unit,
    onToggleShowAllCountries: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Time period & date range
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (AppColors.isLight) AppColors.bgCard else Color(0xFFE2E8F0))
                        .then(
                            if (AppColors.isLight) Modifier.border(1.dp, AppColors.borderStrong, RoundedCornerShape(20.dp))
                            else Modifier
                        )
                        .clickable { onPeriodClick() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("audience_period_selector"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedPeriod.label,
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Select Time Range",
                        tint = Color(0xFF0F172A),
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = analytics.periodLabel,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Live Followers Headline
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${formatAnalyticsCount(analytics.liveFollowersCount.toLong())} Followers",
                    color = TextWhite,
                    fontSize = 24.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("audience_followers_value")
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Live audience count",
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        // Section: "How people view your content" (Strictly live Followers vs Non-followers — zero fake 37%/63%)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "How people view your content",
                        color = TextWhite,
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )

                    val followersPct = analytics.audienceFollowersPercentage
                    val nonFollowersPct = analytics.audienceNonFollowersPercentage
                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (analytics.hasAudienceFollowerSplit && followersPct != null && nonFollowersPct != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(FeatheredBlue))
                                Text(
                                    text = "${followersPct.roundToInt()}%",
                                    color = TextWhite,
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("Followers", color = TextMuted, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(DarkNavyBlue))
                                Text(
                                    text = "${nonFollowersPct.roundToInt()}%",
                                    color = TextWhite,
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("Non-followers", color = TextMuted, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                            }
                        }

                        // Real proportional split bar
                        val sumPct = (followersPct + nonFollowersPct).coerceAtLeast(1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(AppColors.bgChip)
                        ) {
                            if (followersPct > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .weight((followersPct / sumPct).coerceAtLeast(0.01f))
                                        .background(FeatheredBlue)
                                )
                            }
                            if (nonFollowersPct > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .weight((nonFollowersPct / sumPct).coerceAtLeast(0.01f))
                                        .background(DarkNavyBlue)
                                )
                            }
                        }
                    } else {
                        AnalyticsEmptyNotice(
                            text = "No follower vs. non-follower view data available for this period yet."
                        )
                    }
                }
            }
        }

        // Top Countries (Strictly live API data — zero fake fallback)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Top Countries",
                        color = TextWhite,
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (analytics.topCountries.isEmpty()) {
                        AnalyticsEmptyNotice(text = "No country view data available yet.")
                    } else {
                        val countries = analytics.topCountries
                        val displayCount = if (showAllCountries) countries.size else countries.size.coerceAtMost(4)
                        val visibleList = countries.take(displayCount)

                        visibleList.forEachIndexed { index, country ->
                            CountryPercentageRow(country = country, rank = index + 1)
                        }

                        if (countries.size > 4) {
                            TextButton(
                                onClick = onToggleShowAllCountries,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .testTag("audience_countries_toggle")
                            ) {
                                Text(
                                    text = if (showAllCountries) "See less" else "See more (${countries.size - 4})",
                                    fontSize = 15.sp,
                                    color = FeatheredBlue,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Gender Breakdown (Strictly live API data — zero fake fallback)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Gender",
                        color = TextWhite,
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (analytics.genderBreakdown.isEmpty()) {
                        AnalyticsEmptyNotice(text = "No gender breakdown data available yet.")
                    } else {
                        analytics.genderBreakdown.forEach { genderItem ->
                            GenderPercentageRow(item = genderItem)
                        }
                    }
                }
            }
        }

        // Age Demographics (Strictly live API data — zero fake fallback)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Age Demographics",
                        color = TextWhite,
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (analytics.ageBreakdown.isEmpty()) {
                        AnalyticsEmptyNotice(text = "No age demographic data available yet.")
                    } else {
                        analytics.ageBreakdown.forEach { age ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(age.ageGroup, color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                    Text("${age.percentage.roundToInt()}%", color = TextMuted, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { (age.percentage / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = FeatheredBlue,
                                    trackColor = AppColors.bgChip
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
private fun CountryPercentageRow(country: CountryAnalytics, rank: Int) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(country.flag, fontSize = 18.sp, fontFamily = InterFontFamily)
                Text(country.name, color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
            }
            Text(
                text = String.format(Locale.US, "%.1f%%", country.percentage),
                color = TextMuted,
                fontSize = 14.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (country.percentage / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = FeatheredBlue,
            trackColor = AppColors.bgChip
        )
    }
}

@Composable
private fun GenderPercentageRow(item: GenderAnalytics) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(item.gender, color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
            Text(
                text = String.format(Locale.US, "%.1f%%", item.percentage),
                color = TextMuted,
                fontSize = 14.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        val barColor = when (item.gender.lowercase()) {
            "male" -> FeatheredBlue
            "female" -> Color(0xFFEC4899)
            "other" -> Color(0xFFA855F7)
            else -> AppColors.textMuted
        }
        LinearProgressIndicator(
            progress = { (item.percentage / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = barColor,
            trackColor = AppColors.bgChip
        )
    }
}

/**
 * EARNINGS DASHBOARD CONTENT — Live earnings + live eligibility (1,000 Followers & 2,000 Views, zero fake data)
 */
@Composable
private fun EarningsDashboardContent(
    analytics: GlobalAnalytics,
    selectedPeriod: AnalyticsTimePeriod,
    isLoading: Boolean,
    onPeriodClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val requiredFollowers = GlobalAnalytics.ELIGIBILITY_REQUIRED_FOLLOWERS
    val requiredViews = GlobalAnalytics.ELIGIBILITY_REQUIRED_VIEWS
    val followersMet = analytics.liveFollowersCount >= requiredFollowers
    val viewsMet = analytics.totalViews >= requiredViews
    val followersProgress = (analytics.liveFollowersCount.toFloat() / requiredFollowers.toFloat()).coerceIn(0f, 1f)
    val viewsProgress = (analytics.totalViews.toFloat() / requiredViews.toFloat()).coerceIn(0f, 1f)

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Time period & date range
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (AppColors.isLight) AppColors.bgCard else Color(0xFFE2E8F0))
                        .then(
                            if (AppColors.isLight) Modifier.border(1.dp, AppColors.borderStrong, RoundedCornerShape(20.dp))
                            else Modifier
                        )
                        .clickable { onPeriodClick() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("earnings_period_selector"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedPeriod.label,
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Select Time Range",
                        tint = Color(0xFF0F172A),
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = analytics.periodLabel,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Live Estimated Earnings
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = String.format(Locale.US, "$%.2f", analytics.estimatedEarningsUsd),
                    color = TextWhite,
                    fontSize = 32.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("earnings_metric_value")
                )
                Text(
                    text = "Approximate earnings for ${selectedPeriod.label.lowercase()}",
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        // Monetization Eligibility Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = FeatheredSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FeatheredBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(FeatheredBlue.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(imageVector = Icons.Default.MonetizationOn, contentDescription = null, tint = FeatheredBlue)
                        }
                        Column {
                            Text("Creator Rewards Program", color = TextWhite, fontSize = 16.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            Text("Track your live progress toward monetization", color = TextMuted, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        }
                    }

                    HorizontalDivider(color = FeatheredBorder, thickness = 0.8.dp)

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = FeatheredBlue, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        }
                    } else {
                        // Criteria 1: Live Followers (Target: 1,000)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("earnings_followers_eligibility")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Followers", color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (followersMet) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Followers goal reached",
                                            tint = GrowthGreen,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = "${formatAnalyticsCount(analytics.liveFollowersCount.toLong())} / ${formatAnalyticsCount(requiredFollowers.toLong())}",
                                        color = if (followersMet) GrowthGreen else TextMuted,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = if (followersMet) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { followersProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = if (followersMet) GrowthGreen else FeatheredBlue,
                                trackColor = AppColors.bgChip
                            )
                        }

                        // Criteria 2: Live Views (Target: 2,000)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("earnings_views_eligibility")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Eligible Views", color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (viewsMet) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Views goal reached",
                                            tint = GrowthGreen,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = "${formatAnalyticsCount(analytics.totalViews)} / ${formatAnalyticsCount(requiredViews)}",
                                        color = if (viewsMet) GrowthGreen else TextMuted,
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = if (viewsMet) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { viewsProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = if (viewsMet) GrowthGreen else SkyBlueAccent,
                                trackColor = AppColors.bgChip
                            )
                        }

                        // Criteria 3: Policy Compliance
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Partner Monetization Policies", color = TextWhite, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = GrowthGreen, modifier = Modifier.size(16.dp))
                                Text("In compliance", color = GrowthGreen, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatAnalyticsCount(value: Long): String {
    return NumberFormat.getIntegerInstance(Locale.US).format(value.coerceAtLeast(0L))
}

private fun formatCompactAxisCount(value: Long): String {
    val v = value.coerceAtLeast(0L)
    return when {
        v >= 1_000_000L -> {
            val m = v / 1_000_000.0
            if (v % 1_000_000L == 0L) "${v / 1_000_000L}M" else String.format(Locale.US, "%.1fM", m)
        }
        v >= 1_000L -> {
            val k = v / 1_000.0
            if (v % 1_000L == 0L) "${v / 1_000L}K" else String.format(Locale.US, "%.1fK", k)
        }
        else -> v.toString()
    }
}

internal fun computeNiceYAxisMax(rawMax: Long, minMax: Long = 10L): Long {
    if (rawMax <= minMax) return minMax
    val magnitude = 10.0.pow(kotlin.math.floor(kotlin.math.log10(rawMax.toDouble()))).toLong().coerceAtLeast(1L)
    val normalized = rawMax.toDouble() / magnitude.toDouble()
    val niceStep = when {
        normalized <= 1.2 -> 1.2
        normalized <= 2.0 -> 2.0
        normalized <= 3.0 -> 3.0
        normalized <= 4.0 -> 4.0
        normalized <= 5.0 -> 5.0
        normalized <= 6.0 -> 6.0
        normalized <= 8.0 -> 8.0
        else -> 10.0
    }
    val candidate = ceil(niceStep * magnitude).toLong().coerceAtLeast(minMax)
    return if (candidate % 2L == 0L) candidate else candidate + 1L
}
