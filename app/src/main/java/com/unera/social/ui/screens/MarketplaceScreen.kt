package com.unera.social.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.FeedMediaTier
import com.unera.social.model.Product
import com.unera.social.model.User
import com.unera.social.ui.components.ImageVersions
import com.unera.social.ui.components.ProvideScrollGestureGuard
import com.unera.social.ui.components.SeamlessImage
import com.unera.social.ui.components.rememberRestoredLazyGridState
import com.unera.social.ui.components.scrollSafeClickable
import com.unera.social.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

// Data structures matching constants.ts on web
data class MarketCategoryItem(val id: String, val name: String)
data class MarketCountryItem(val code: String, val name: String, val currency: String, val symbol: String, val flag: String)

val WEB_MARKETPLACE_CATEGORIES = listOf(
    MarketCategoryItem("all", "All Products"),
    MarketCategoryItem("electronics", "Electronics"),
    MarketCategoryItem("books", "Books"),
    MarketCategoryItem("services", "Services"),
    MarketCategoryItem("real_estate", "Real Estate"),
    MarketCategoryItem("vehicles", "Vehicles"),
    MarketCategoryItem("furniture", "Furniture"),
    MarketCategoryItem("clothing", "Clothing"),
    MarketCategoryItem("sports", "Sports & Fitness"),
    MarketCategoryItem("home_garden", "Home & Garden"),
    MarketCategoryItem("business", "Business & Industrial")
)

val WEB_MARKETPLACE_COUNTRIES = listOf(
    MarketCountryItem("all", "All Countries", "", "$", "🌍"),
    MarketCountryItem("TZ", "Tanzania", "TZS", "TSh", "🇹🇿"),
    MarketCountryItem("KE", "Kenya", "KES", "KSh", "🇰🇪"),
    MarketCountryItem("UG", "Uganda", "UGX", "USh", "🇺🇬"),
    MarketCountryItem("NG", "Nigeria", "NGN", "₦", "🇳🇬"),
    MarketCountryItem("ZA", "South Africa", "ZAR", "R", "🇿🇦"),
    MarketCountryItem("ET", "Ethiopia", "ETB", "Br", "🇪🇹"),
    MarketCountryItem("EG", "Egypt", "EGP", "E£", "🇪🇬"),
    MarketCountryItem("GH", "Ghana", "GHS", "GH₵", "🇬🇭"),
    MarketCountryItem("US", "United States", "USD", "$", "🇺🇸"),
    MarketCountryItem("GB", "United Kingdom", "GBP", "£", "🇬🇧"),
    MarketCountryItem("CN", "China", "CNY", "¥", "🇨🇳"),
    MarketCountryItem("IN", "India", "INR", "₹", "🇮🇳"),
    MarketCountryItem("AE", "UAE", "AED", "AED", "🇦🇪")
)

/**
 * Auto-detect user's country from profile location string (e.g. "Dar es Salaam, Tanzania", "Nairobi, Kenya")
 */
fun resolveUserCountry(location: String?): MarketCountryItem {
    val loc = location?.trim().orEmpty()
    if (loc.isBlank()) return WEB_MARKETPLACE_COUNTRIES.first { it.code == "TZ" }

    // Direct code matching
    val byCode = WEB_MARKETPLACE_COUNTRIES.firstOrNull { it.code != "all" && it.code.equals(loc, ignoreCase = true) }
    if (byCode != null) return byCode

    // Country name matching
    val byName = WEB_MARKETPLACE_COUNTRIES.firstOrNull { it.code != "all" && loc.contains(it.name, ignoreCase = true) }
    if (byName != null) return byName

    // Common city / region mappings
    if (loc.contains("Tanzania", ignoreCase = true) || loc.contains("Dar es Salaam", ignoreCase = true) || loc.contains("Zanzibar", ignoreCase = true) || loc.contains("Arusha", ignoreCase = true) || loc.contains("Mwanza", ignoreCase = true) || loc.contains("Dodoma", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "TZ" }
    }
    if (loc.contains("Kenya", ignoreCase = true) || loc.contains("Nairobi", ignoreCase = true) || loc.contains("Mombasa", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "KE" }
    }
    if (loc.contains("Uganda", ignoreCase = true) || loc.contains("Kampala", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "UG" }
    }
    if (loc.contains("Nigeria", ignoreCase = true) || loc.contains("Lagos", ignoreCase = true) || loc.contains("Abuja", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "NG" }
    }
    if (loc.contains("South Africa", ignoreCase = true) || loc.contains("Cape Town", ignoreCase = true) || loc.contains("Johannesburg", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "ZA" }
    }
    if (loc.contains("USA", ignoreCase = true) || loc.contains("United States", ignoreCase = true) || loc.contains("America", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "US" }
    }
    if (loc.contains("UK", ignoreCase = true) || loc.contains("United Kingdom", ignoreCase = true) || loc.contains("London", ignoreCase = true) || loc.contains("Britain", ignoreCase = true)) {
        return WEB_MARKETPLACE_COUNTRIES.first { it.code == "GB" }
    }

    return WEB_MARKETPLACE_COUNTRIES.first { it.code == "TZ" }
}

fun getCurrencyLabel(countryCode: String): String {
    return when (countryCode.uppercase()) {
        "TZ", "TZS" -> "TSh"
        "KE", "KES" -> "KSh"
        "UG", "UGX" -> "USh"
        "NG", "NGN" -> "₦"
        "ZA", "ZAR" -> "R"
        "ET", "ETB" -> "Br"
        "EG", "EGP" -> "E£"
        "GH", "GHS" -> "GH₵"
        "US", "USD" -> "$"
        "GB", "GBP" -> "£"
        "EU", "EUR" -> "€"
        "CN", "CNY" -> "¥"
        "IN", "INR" -> "₹"
        "AE", "AED" -> "AED"
        else -> "$"
    }
}

fun formatMarketPrice(value: Double, countryCode: String): String {
    val symbol = getCurrencyLabel(countryCode)
    val isZeroDecimal = countryCode.uppercase() in listOf("TZ", "TZS", "KE", "KES", "UG", "UGX", "RW", "RWF", "BI", "BIF")
    val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
        maximumFractionDigits = if (isZeroDecimal) 0 else 2
        minimumFractionDigits = if (isZeroDecimal) 0 else 0
    }
    return "$symbol${formatter.format(value)}"
}

@Composable
fun MarketplaceScreen(
    products: List<Product>,
    selectedCategory: String,
    selectedCountry: String,
    marketMode: String,
    isLoading: Boolean,
    onCategorySelected: (String) -> Unit,
    onCountrySelected: (String) -> Unit,
    onMarketModeSelected: (String) -> Unit,
    onProductClick: (Product) -> Unit,
    onOpenCreateProduct: () -> Unit,
    onToggleSaveProduct: (Long) -> Unit,
    onRefresh: () -> Unit,
    onNavigateBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showSearchOverlay by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCountryDialog by remember { mutableStateOf(false) }

    val activeCountry = WEB_MARKETPLACE_COUNTRIES.find { it.code.equals(selectedCountry, ignoreCase = true) }
        ?: WEB_MARKETPLACE_COUNTRIES[0]

    // Filter products matching web logic
    val filteredProducts = remember(products, selectedCategory, selectedCountry, marketMode, searchQuery) {
        products.filter { p ->
            // Category filter
            if (selectedCategory != "all") {
                val catMatches = p.category.equals(selectedCategory, ignoreCase = true) ||
                                 p.category.replace(" ", "_").equals(selectedCategory, ignoreCase = true)
                if (!catMatches) return@filter false
            }

            // Country filter
            if (selectedCountry != "all") {
                if (!p.country.equals(selectedCountry, ignoreCase = true)) return@filter false
            }

            // Market mode
            if (marketMode == "local" && selectedCountry != "all") {
                if (!p.country.equals(selectedCountry, ignoreCase = true)) return@filter false
            }

            // Search query
            if (searchQuery.isNotBlank()) {
                val q = searchQuery.trim().lowercase()
                val match = p.title.lowercase().contains(q) ||
                            p.description.lowercase().contains(q) ||
                            p.location.lowercase().contains(q)
                if (!match) return@filter false
            }

            true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("marketplace_screen")
    ) {
        // Sticky Header
        Surface(
            color = AppColors.headerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Back button + Title "MarketPoint"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerText
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Text(
                            text = "MarketPoint",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = InterFontFamily,
                            color = AppColors.headerText
                        )
                    }

                    // Right: Refresh button, Search button, Country flag button, Sell button
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Refresh Live Data Button
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) AppColors.headerIconBg else AppColors.bgChip)
                                .testTag("marketplace_refresh_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh live listings",
                                tint = if (isLoading) {
                                    if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                } else AppColors.headerIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Search Button
                        IconButton(
                            onClick = { showSearchOverlay = true },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.isLight) AppColors.headerIconBg else AppColors.bgChip)
                                .testTag("marketplace_search_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Country Flag button (cycles or opens selector)
                        Surface(
                            onClick = { showCountryDialog = true },
                            shape = RoundedCornerShape(20.dp),
                            color = if (AppColors.isLight) AppColors.headerIconBg else AppColors.bgChip,
                            modifier = Modifier
                                .height(40.dp)
                                .testTag("marketplace_country_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeCountry.flag,
                                    fontSize = 18.sp,
                                    fontFamily = InterFontFamily
                                )
                            }
                        }

                        // Sell Button (White pill with blue text on blue header in Light Mode; blue pill in Dark Mode)
                        Button(
                            onClick = onOpenCreateProduct,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue
                            ),
                            shape = RoundedCornerShape(22.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("sell_product_btn")
                        ) {
                            Text(
                                text = "Sell",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily,
                                color = if (AppColors.isLight) AppColors.primaryBlue else Color.White
                            )
                        }
                    }
                }

                // Mode switch pills: "For You", "Local", "Worldwide"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf(
                        "for_you" to "For You",
                        "local" to "Local",
                        "worldwide" to "Worldwide"
                    )
                    modes.forEach { (modeId, label) ->
                        val active = marketMode == modeId
                        Surface(
                            onClick = { onMarketModeSelected(modeId) },
                            shape = RoundedCornerShape(18.dp),
                            color = if (AppColors.isLight) {
                                if (active) Color.White else AppColors.headerIconBg
                            } else {
                                if (active) Color(0xFFE7F3FF) else AppColors.bgChip
                            },
                            modifier = Modifier.height(36.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = InterFontFamily,
                                    color = if (AppColors.isLight) {
                                        if (active) AppColors.primaryBlue else Color.White
                                    } else {
                                        if (active) Color(0xFF1877F2) else AppColors.textPrimary
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Categories Row
        Surface(
            color = AppColors.bgSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(WEB_MARKETPLACE_CATEGORIES) { cat ->
                        val active = selectedCategory.equals(cat.id, ignoreCase = true)
                        Surface(
                            onClick = { onCategorySelected(cat.id) },
                            shape = RoundedCornerShape(18.dp),
                            color = if (active) AppColors.primaryBlue else AppColors.bgChip,
                            modifier = Modifier.height(36.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = cat.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = InterFontFamily,
                                    color = if (active) Color.White else AppColors.textPrimary
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = AppColors.border, thickness = 1.dp)
            }
        }

        // Live syncing / Loading indicator
        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = AppColors.primaryBlue,
                trackColor = AppColors.bgSurface
            )
        }

        val gridState = rememberRestoredLazyGridState(key = "MARKETPLACE")
        val marketContext = LocalContext.current
        val marketScope = rememberCoroutineScope()

        // Zero-Jolt scroll stability: when the user has scrolled down the grid and
        // background refresh arrives with new listings, keep current items locked in place
        // (while still applying in-place edits/deletions) and offer a "New listings" pill.
        var stableProducts by remember { mutableStateOf(filteredProducts) }
        var pendingFreshProducts by remember { mutableStateOf<List<Product>?>(null) }
        var lastFilterSignature by remember {
            mutableStateOf("$selectedCategory|$selectedCountry|$marketMode|${searchQuery.trim()}")
        }

        LaunchedEffect(filteredProducts, selectedCategory, selectedCountry, marketMode, searchQuery) {
            val currentSig = "$selectedCategory|$selectedCountry|$marketMode|${searchQuery.trim()}"
            val filterChanged = currentSig != lastFilterSignature
            if (filterChanged) {
                lastFilterSignature = currentSig
                stableProducts = filteredProducts
                pendingFreshProducts = null
                return@LaunchedEffect
            }
            if (stableProducts.isEmpty() || filteredProducts.isEmpty()) {
                stableProducts = filteredProducts
                pendingFreshProducts = null
                return@LaunchedEffect
            }
            val isNearTop = gridState.firstVisibleItemIndex <= 1 && gridState.firstVisibleItemScrollOffset < 80
            val existingById = filteredProducts.associateBy { it.id }
            val currentIds = stableProducts.map { it.id }.toSet()
            val hasNewPrepended = filteredProducts.any { it.id !in currentIds }

            if (isNearTop || !hasNewPrepended) {
                stableProducts = filteredProducts
                pendingFreshProducts = null
            } else {
                // Keep scrolled viewport anchored while reflecting edits/deletions in-place
                stableProducts = stableProducts.mapNotNull { existingById[it.id] }
                pendingFreshProducts = filteredProducts
            }
        }

        val productIndexByKey = remember(stableProducts) {
            buildMap(stableProducts.size) {
                stableProducts.forEachIndexed { idx, prod -> put("product_${prod.id}", idx) }
            }
        }

        val visibleProductRange by remember(gridState, stableProducts.size, productIndexByKey) {
            derivedStateOf {
                if (stableProducts.isEmpty()) return@derivedStateOf 0 to -1
                val indices = gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                    val k = info.key as? String ?: return@mapNotNull null
                    productIndexByKey[k]
                }
                if (indices.isNotEmpty()) {
                    indices.min() to indices.max()
                } else {
                    val approx = gridState.firstVisibleItemIndex.coerceIn(0, stableProducts.lastIndex)
                    approx to (approx + 5).coerceAtMost(stableProducts.lastIndex)
                }
            }
        }

        // Strict 0 KB unseen MarketPoint prefetcher (2-column grid):
        // - Visible + next 2 rows (distance 0..4 items): FEED image immediately
        // - 45ms velocity-aware fling debounce so fast scrolling skips intermediate tiles
        // - Rows 3..4 toward viewport (distance 5..8 items): THUMB_ONLY preview
        // - Beyond 4 rows (distance > 8): strictly 0 KB (never touched)
        LaunchedEffect(gridState, stableProducts) {
            snapshotFlow { visibleProductRange }
                .collectLatest { (firstVis, lastVis) ->
                    if (stableProducts.isEmpty() || lastVis < firstVis) return@collectLatest

                    val feedStart = (firstVis - 2).coerceAtLeast(0)
                    val feedEnd = (lastVis + 4).coerceAtMost(stableProducts.lastIndex)
                    for (i in feedStart..feedEnd) {
                        FeatheredMediaCache.prefetchProductTileForTier(
                            context = marketContext,
                            product = stableProducts[i],
                            tier = FeedMediaTier.FEED
                        )
                    }

                    delay(45L)

                    val thumbAheadStart = (feedEnd + 1).coerceAtLeast(0)
                    val thumbAheadEnd = (lastVis + 8).coerceAtMost(stableProducts.lastIndex)
                    if (thumbAheadStart <= thumbAheadEnd) {
                        for (i in thumbAheadStart..thumbAheadEnd) {
                            FeatheredMediaCache.prefetchProductTileForTier(
                                context = marketContext,
                                product = stableProducts[i],
                                tier = FeedMediaTier.THUMB_ONLY
                            )
                        }
                    }

                    val thumbBehindStart = (firstVis - 6).coerceAtLeast(0)
                    val thumbBehindEnd = (feedStart - 1).coerceAtLeast(-1)
                    if (thumbBehindStart <= thumbBehindEnd) {
                        for (i in thumbBehindStart..thumbBehindEnd) {
                            FeatheredMediaCache.prefetchProductTileForTier(
                                context = marketContext,
                                product = stableProducts[i],
                                tier = FeedMediaTier.THUMB_ONLY
                            )
                        }
                    }
                }
        }

        // Main 2-Column Product Grid matching web `grid grid-cols-2 gap-[2px] px-[2px] pt-[2px]`
        if (stableProducts.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                ProvideScrollGestureGuard(gridState) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("marketplace_product_grid")
                ) {
                    itemsIndexed(
                        items = stableProducts,
                        key = { _, p -> "product_${p.id}" },
                        contentType = { _, _ -> "market_product_tile" }
                    ) { index, product ->
                        val (firstVis, lastVis) = visibleProductRange
                        val distance = when {
                            lastVis < firstVis -> if (index <= 5) 0 else if (index <= 9) 6 else 12
                            index in firstVis..lastVis -> 0
                            index < firstVis -> firstVis - index
                            else -> index - lastVis
                        }
                        val tileMediaTier = when {
                            distance <= 4 -> FeedMediaTier.FEED
                            distance <= 8 -> FeedMediaTier.THUMB_ONLY
                            else -> FeedMediaTier.NONE
                        }
                        WebMarketProductCard(
                            product = product,
                            mediaTier = tileMediaTier,
                            onClick = { onProductClick(product) }
                        )
                    }
                }
                }

                // Floating "New listings" pill when new products arrived while user is scrolled down
                androidx.compose.animation.AnimatedVisibility(
                    visible = pendingFreshProducts != null,
                    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Surface(
                        onClick = {
                            val fresh = pendingFreshProducts
                            if (fresh != null) {
                                stableProducts = fresh
                                pendingFreshProducts = null
                                marketScope.launch { gridState.animateScrollToItem(0) }
                            }
                        },
                        shape = RoundedCornerShape(24.dp),
                        color = AppColors.primaryBlue,
                        shadowElevation = 6.dp,
                        modifier = Modifier.testTag("marketplace_new_listings_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "New listings",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = InterFontFamily,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        } else {
            // Empty State matching web
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(AppColors.bgCard)
                            .border(1.dp, AppColors.border, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storefront,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "No items found",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Try changing your category, market view, or search.",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        color = AppColors.textSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = {
                            onCategorySelected("all")
                            onCountrySelected("all")
                            onMarketModeSelected("for_you")
                            searchQuery = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryBlue),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Reset",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = InterFontFamily,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }

    // Search Overlay Dialog
    if (showSearchOverlay) {
        Dialog(
            onDismissRequest = { showSearchOverlay = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.scrim)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.headerBg)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showSearchOverlay = false },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AppColors.headerIconBg)
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerText
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = { Text("Search MarketPoint…", color = AppColors.textSecondary, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Cancel,
                                            contentDescription = "Clear",
                                            tint = AppColors.textSecondary
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = if (AppColors.isLight) Color.White else AppColors.bgCard,
                                unfocusedContainerColor = if (AppColors.isLight) Color.White else AppColors.bgCard,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.border,
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("market_search_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = if (searchQuery.isNotBlank()) "${filteredProducts.size} results found" else "Type to search products",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = InterFontFamily,
                        color = AppColors.headerSubtext,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }
    }

    // Country Picker Dialog
    if (showCountryDialog) {
        Dialog(onDismissRequest = { showCountryDialog = false }) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.bgCard),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Select Country",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        fontFamily = InterFontFamily,
                        color = AppColors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    WEB_MARKETPLACE_COUNTRIES.forEach { item ->
                        val isSelected = selectedCountry.equals(item.code, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onCountrySelected(item.code)
                                    showCountryDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = item.flag, fontSize = 20.sp, fontFamily = InterFontFamily)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = item.name,
                                color = if (isSelected) AppColors.primaryBlue else AppColors.textPrimary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 14.sp,
                                fontFamily = InterFontFamily
                            )
                        }
                    }
                }
            }
        }
    }
}

// Exactly matching Web Marketplace Card: aspect-[0.86] with bottom gradient overlay
@Composable
fun WebMarketProductCard(
    product: Product,
    mediaTier: FeedMediaTier = FeedMediaTier.FEED,
    onClick: () -> Unit
) {
    val displayPrice = product.discountPrice ?: product.price
    val formattedPrice = formatMarketPrice(displayPrice, product.country)
    val feedUrl = remember(product.id, product.imageUrl, product.images) {
        product.images.firstOrNull()?.takeIf { it.isNotBlank() } ?: product.imageUrl
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.86f)
            .background(AppColors.bgCard)
            .scrollSafeClickable(onClick = onClick)
            .testTag("product_card_${product.id}")
    ) {
        // Zero-KB gated, permanent-cached progressive image (thumb -> feed seamlessly)
        SeamlessImage(
            urls = ImageVersions(
                original = feedUrl,
                high = feedUrl,
                medium = feedUrl,
                low = product.thumbnailUrl
            ),
            contentDescription = product.title,
            contentScale = ContentScale.Crop,
            loadTier = mediaTier,
            modifier = Modifier.fillMaxSize()
        )

        // Bottom gradient overlay: from black/75 via black/20 to transparent
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x33000000),
                            Color(0xBF000000)
                        ),
                        startY = 140f
                    )
                )
        )

        // Price text at bottom left
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
        ) {
            Text(
                text = formattedPrice,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = InterFontFamily,
                color = Color.White
            )
        }

        // Sponsored "Ad" Badge top-left: bg-[#F97316] text-white text-[11px] font-bold px-2.5 py-0.5 rounded shadow-md
        if (product.isSponsored) {
            Surface(
                color = Color(0xFFF97316),
                shape = RoundedCornerShape(4.dp),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = "Ad",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = InterFontFamily,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        // "New" Badge top-right: bg-[#1877F2] text-white text-[10px] font-bold px-2 py-1 rounded-full
        if (product.isFresh && !product.isSponsored) {
            Surface(
                color = Color(0xFF1877F2),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                Text(
                    text = "New",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = InterFontFamily,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
