package com.unera.social.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.unera.social.data.LinkPreviewService
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

/**
 * Root CompositionLocal provided by MainActivity so every clicked link card and post URL
 * opens in FEATHERED's Direct In-App Browser with zero HTTP Referer / empty document.referrer,
 * ensuring Google Analytics on destination websites records visits as Direct (never Referral or Social).
 */
val LocalDirectUrlOpener = compositionLocalOf<((String) -> Unit)?> { null }

/**
 * Normalizes the Android WebView User-Agent into a clean standard Mobile Chrome User-Agent
 * (removing the `; wv` WebView marker and any app name) so destination websites render normally
 * and Google Analytics never classifies the session as an in-app social referral.
 */
internal fun buildDirectMobileUserAgent(defaultUa: String?): String {
    val fallback =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    if (defaultUa.isNullOrBlank()) return fallback
    val cleaned = defaultUa
        .replace("; wv)", ")")
        .replace("; wv;", ";")
        .replace(Regex("""\bVersion/\d+\.\d+\s*"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    return cleaned.ifBlank { fallback }
}

/**
 * Full-screen Direct In-App Browser overlay.
 *
 * Why this guarantees Google Analytics = Direct ((direct) / (none)):
 * 1. Top-level `webView.loadUrl(directUrl)` sends NO `Referer` HTTP header and sets
 *    `document.referrer === ""` (unlike `Intent.ACTION_VIEW` to Chrome, where Android OS
 *    automatically injects `android-app://co.feathered.ap` as the referrer, causing GA4 Referral).
 * 2. Strips social/referral attribution params (`utm_*`, `fbclid`, `igshid`, `twclid`) while
 *    preserving all normal URL query parameters and fragments.
 * 3. Uses a standard Mobile Chrome User-Agent without `; wv` or app-specific identifiers.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DirectInAppBrowserOverlay(
    initialUrl: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val directInitialUrl = remember(initialUrl) {
        LinkPreviewService.prepareDirectAnalyticsUrl(initialUrl)
    }

    var currentUrl by remember(directInitialUrl) { mutableStateOf(directInitialUrl) }
    var pageTitle by remember(directInitialUrl) {
        mutableStateOf(LinkPreviewService.extractDisplayDomain(directInitialUrl).ifBlank { "Web" })
    }
    var loadProgress by remember { mutableIntStateOf(15) }
    var canGoBack by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val displayDomain = remember(currentUrl) {
        LinkPreviewService.extractDisplayDomain(currentUrl).ifBlank { currentUrl }
    }
    val isHttps = currentUrl.startsWith("https://", ignoreCase = true)

    BackHandler(enabled = true) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.webChromeClient = null
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("direct_in_app_browser")
    ) {
        // Browser Top Bar
        Surface(
            color = AppColors.bgCard,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("direct_browser_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close browser",
                            tint = AppColors.textPrimary
                        )
                    }

                    if (canGoBack) {
                        IconButton(
                            onClick = { webViewRef?.goBack() },
                            modifier = Modifier.testTag("direct_browser_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Go back",
                                tint = AppColors.textPrimary
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = pageTitle.ifBlank { displayDomain },
                            fontSize = 14.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isHttps) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Secure HTTPS connection",
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Text(
                                text = displayDomain,
                                fontSize = 11.5.sp,
                                fontFamily = InterFontFamily,
                                color = AppColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.testTag("direct_browser_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reload page",
                            tint = AppColors.textPrimary
                        )
                    }

                    IconButton(
                        onClick = {
                            val target = LinkPreviewService.prepareDirectAnalyticsUrl(currentUrl)
                            if (LinkPreviewService.isSafePublicHttpUrl(target)) {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    Toast.makeText(context, "Unable to open external browser", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.testTag("direct_browser_open_external_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open in external browser",
                            tint = AppColors.textPrimary
                        )
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        color = AppColors.primaryBlue,
                        trackColor = AppColors.border.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                    )
                } else {
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.border)
                }
            }
        }

        // Direct No-Referrer WebView
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.setSupportZoom(true)
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.userAgentString = buildDirectMobileUserAgent(settings.userAgentString)

                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            if (!title.isNullOrBlank() && !title.startsWith("http", ignoreCase = true)) {
                                pageTitle = title.trim()
                            }
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (!url.isNullOrBlank()) currentUrl = url
                            canGoBack = view?.canGoBack() == true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) currentUrl = url
                            canGoBack = view?.canGoBack() == true
                            loadProgress = 100
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val targetUri = request?.url ?: return false
                            val scheme = targetUri.scheme?.lowercase() ?: return true
                            if (scheme == "http" || scheme == "https") {
                                // Keep navigation inside WebView so Direct session stays seamless
                                return false
                            }
                            if (scheme == "tel" || scheme == "mailto" || scheme == "sms") {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, targetUri).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                                return true
                            }
                            // Block unsafe schemes (javascript:, file:, content:, data:, etc.)
                            return true
                        }
                    }

                    // Top-level loadUrl without any Referer header -> document.referrer == "" -> GA4 Direct
                    if (LinkPreviewService.isSafePublicHttpUrl(directInitialUrl)) {
                        loadUrl(directInitialUrl)
                    }
                }
            },
            update = { wv ->
                canGoBack = wv.canGoBack()
            }
        )
    }
}
