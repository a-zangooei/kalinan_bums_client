package com.example.ui.screens.menu

import android.app.Activity
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.logger.AppLogger
import com.example.data.network.CullinanHttpClient
import com.example.ui.components.PersianRtlLayout
import com.example.ui.theme.CullinanTheme
import com.example.ui.theme.TealPrimary
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayInputStream

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SurveyWebViewScreen(
    surveyUrl: String,
    onCloseAndRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isCompatibilityModeActive by CullinanHttpClient.isCompatibilityModeActive.collectAsStateWithLifecycle()
    val currentCompatibilityMode by rememberUpdatedState(isCompatibilityModeActive)

    val effectiveUrl = remember(surveyUrl) {
        SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
            rawSurveyUrl = surveyUrl,
            fallbackUrl = CullinanHttpClient.SURVEY_URL,
            basePortalUrl = CullinanHttpClient.BASE_URL
        )
    }
    val portalHost = remember(effectiveUrl) {
        effectiveUrl.toHttpUrlOrNull()?.host ?: "jeton.bums.ac.ir"
    }

    var pageProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var isSurveyCompletedDetected by remember { mutableStateOf(false) }
    var sslBlockedError by remember { mutableStateOf(false) }
    var webViewInitError by remember { mutableStateOf(false) }
    val webViewController = remember { SurveyWebViewLifecycleController() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun postUiUpdateIfActive(targetView: WebView, update: () -> Unit) {
        if (!webViewController.isActiveWebView(targetView)) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (webViewController.isActiveWebView(targetView)) {
                update()
            }
        } else {
            mainHandler.post {
                if (webViewController.isActiveWebView(targetView)) {
                    update()
                }
            }
        }
    }

    LaunchedEffect(isCompatibilityModeActive) {
        if (isCompatibilityModeActive && sslBlockedError) {
            sslBlockedError = false
            isPageLoading = true
            pageProgress = 0
        }
    }

    BackHandler {
        if (!sslBlockedError && !webViewInitError && webViewController.goBackIfPossible()) {
            // Handled via WebView back navigation
        } else {
            onCloseAndRefresh()
        }
    }

    DisposableEffect(webViewController) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            clearWebViewSessionCookiesSafely()
            webViewController.releaseCurrent()
        }
    }

    val launchExternalBrowser: (String) -> Unit = { target ->
        if (SurveyWebViewSecurityPolicy.isAllowedWebScheme(target)) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(intent)
            }
        }
    }

    SurveyWebViewScreenContent(
        portalHost = portalHost,
        pageProgress = pageProgress,
        isPageLoading = isPageLoading,
        isSurveyCompletedDetected = isSurveyCompletedDetected,
        isCompatibilityModeActive = isCompatibilityModeActive,
        sslBlockedError = sslBlockedError,
        webViewInitError = webViewInitError,
        onCloseAndRefresh = onCloseAndRefresh,
        onRefresh = {
            if (sslBlockedError || webViewInitError) {
                sslBlockedError = false
                webViewInitError = false
                isPageLoading = true
                pageProgress = 0
            } else {
                syncSessionCookiesToWebView(effectiveUrl, portalHost)
                webViewController.reloadIfActive()
            }
        },
        onOpenExternalBrowser = { launchExternalBrowser(effectiveUrl) },
        modifier = modifier,
        webViewContent = {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("survey_webview_container"),
                factory = { ctx ->
                    syncSessionCookiesToWebView(effectiveUrl, portalHost)
                    val webView = try {
                        WebView(ctx)
                    } catch (e: Exception) {
                        AppLogger.logError(
                            tag = "SurveyWebView",
                            message = "Failed to create SurveyWebView: ${e.message}",
                            throwable = e,
                            operation = "WebViewCreateFailed",
                            errorCategory = "WEBVIEW_INIT_ERROR"
                        )
                        mainHandler.post {
                            isPageLoading = false
                            webViewInitError = true
                        }
                        null
                    }

                    if (webView == null) {
                        View(ctx)
                    } else {
                        webView.apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        runCatching {
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        }.onFailure { err ->
                            AppLogger.logWarn(
                                component = "SurveyWebView",
                                operation = "ThirdPartyCookieConfigFailed",
                                message = "Failed to configure third-party cookies on SurveyWebView: ${err.message}",
                                throwable = err,
                                errorCategory = "COOKIE_SYNC_WARN"
                            )
                        }
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        @Suppress("DEPRECATION")
                        settings.saveFormData = false
                        @Suppress("DEPRECATION")
                        settings.savePassword = false
                        settings.setGeolocationEnabled(false)
                        settings.setSupportMultipleWindows(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            settings.safeBrowsingEnabled = true
                        }
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.userAgentString = CullinanHttpClient.DEFAULT_USER_AGENT

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                val targetView = view ?: this@apply
                                postUiUpdateIfActive(targetView) {
                                    val bounded = newProgress.coerceIn(0, 100)
                                    pageProgress = bounded
                                    isPageLoading = bounded < 100
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url
                                if (reqUrl != null &&
                                    SurveyWebViewSecurityPolicy.isBlockedSubresourceScheme(reqUrl.scheme)
                                ) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetView = view ?: this@apply
                                if (!webViewController.isActiveWebView(targetView)) {
                                    return true
                                }
                                val dest = request?.url ?: return false
                                val destStr = dest.toString()
                                if (!SurveyWebViewSecurityPolicy.isAllowedWebScheme(destStr)) {
                                    AppLogger.logWarn(
                                        component = "SurveyWebView",
                                        operation = "UnsafeSchemeBlocked",
                                        message = "Blocked non-HTTPS or unsafe scheme navigation in SurveyWebView: ${dest.scheme}",
                                        errorCategory = "WEBVIEW_SCHEME_BLOCKED"
                                    )
                                    return true
                                }
                                if (!SurveyWebViewSecurityPolicy.isPortalHost(destStr, portalHost)) {
                                    launchExternalBrowser(destStr)
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                val targetView = view ?: this@apply
                                postUiUpdateIfActive(targetView) {
                                    isPageLoading = false
                                    if (url != null &&
                                        SurveyWebViewSecurityPolicy.isPortalHost(url, portalHost) &&
                                        (
                                            url.contains("Reservation/Reservation.aspx", ignoreCase = true) ||
                                                url.contains("/Master/Default.aspx", ignoreCase = true)
                                            )
                                    ) {
                                        isSurveyCompletedDetected = true
                                        AppLogger.logInfo(
                                            "SurveyWebView",
                                            "SurveyCompletionDetected",
                                            "WebView navigated to $url indicating survey completion"
                                        )
                                    }
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                val targetView = view ?: this@apply
                                if (!webViewController.isActiveWebView(targetView)) {
                                    handler?.cancel()
                                    return
                                }
                                val errorUrl = error?.url
                                val compatActive = currentCompatibilityMode
                                val shouldProceed = SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                                    isCompatibilityModeActive = compatActive,
                                    portalHost = portalHost,
                                    errorUrl = errorUrl
                                )
                                if (shouldProceed) {
                                    AppLogger.logInfo(
                                        component = "SurveyWebView",
                                        operation = "WebViewSslCompatibilityProceeded",
                                        message = "Proceeding in SurveyWebView under SSL compatibility mode for host=$portalHost (primaryError=${error?.primaryError})"
                                    )
                                    postUiUpdateIfActive(targetView) {
                                        sslBlockedError = false
                                    }
                                    handler?.proceed()
                                } else {
                                    AppLogger.logWarn(
                                        component = "SurveyWebView",
                                        operation = "WebViewSslBlocked",
                                        message = "SSL error blocked in SurveyWebView (compat=$compatActive, host=${errorUrl?.toHttpUrlOrNull()?.host ?: "unknown"}, primaryError=${error?.primaryError})",
                                        errorCategory = "WEBVIEW_SSL_ERROR"
                                    )
                                    handler?.cancel()
                                    if (SurveyWebViewSecurityPolicy.shouldBlockScreenOnSslError(
                                            isCompatibilityModeActive = compatActive,
                                            portalHost = portalHost,
                                            errorUrl = errorUrl
                                        )
                                    ) {
                                        postUiUpdateIfActive(targetView) {
                                            isPageLoading = false
                                            sslBlockedError = true
                                        }
                                    }
                                }
                            }
                        }

                        webViewController.attach(this)
                        AppLogger.logInfo(
                            "SurveyWebView",
                            "LoadSurveyUrl",
                            "Loading $effectiveUrl inside WebView (compatSsl=$currentCompatibilityMode)"
                        )
                        loadUrl(effectiveUrl)
                        }
                    }
                },
                onRelease = { releasedView ->
                    if (releasedView is WebView) {
                        webViewController.release(releasedView)
                    }
                }
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SurveyWebViewScreenContent(
    portalHost: String,
    pageProgress: Int,
    isPageLoading: Boolean,
    isSurveyCompletedDetected: Boolean,
    isCompatibilityModeActive: Boolean,
    sslBlockedError: Boolean,
    onCloseAndRefresh: () -> Unit,
    onRefresh: () -> Unit,
    onOpenExternalBrowser: () -> Unit,
    modifier: Modifier = Modifier,
    webViewInitError: Boolean = false,
    webViewContent: @Composable () -> Unit
) {
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bannerBg = if (isDarkSurface) Color(0xFF3E2723) else Color(0xFFFFF3E0)
    val bannerFg = if (isDarkSurface) Color(0xFFFFCC80) else Color(0xFFE65100)

    PersianRtlLayout {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "تکمیل نظرسنجی سامانه",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = if (isCompatibilityModeActive) {
                                    "$portalHost • سازگاری SSL"
                                } else {
                                    portalHost
                                },
                                fontSize = 11.sp,
                                color = if (isCompatibilityModeActive) {
                                    bannerFg
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onCloseAndRefresh,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("survey_webview_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "بازگشت و بررسی منو"
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("survey_webview_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "تازه‌سازی صفحه نظرسنجی"
                            )
                        }
                        IconButton(
                            onClick = onOpenExternalBrowser,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("survey_webview_external_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "باز کردن در مرورگر گوشی"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            bottomBar = {
                Surface(
                    tonalElevation = 3.dp,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onCloseAndRefresh,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("survey_webview_done_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TealPrimary,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isSurveyCompletedDetected) {
                                    "بازگشت و نمایش منوی رزرو"
                                } else {
                                    "تکمیل کردم؛ بررسی منوی رزرو"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (isPageLoading && pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = TealPrimary
                    )
                }

                AnimatedVisibility(visible = isCompatibilityModeActive) {
                    Surface(
                        color = bannerBg,
                        border = BorderStroke(1.dp, bannerFg.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("survey_webview_ssl_compatibility_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "هشدار سازگاری SSL",
                                tint = bannerFg,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "حالت سازگاری غیرامن SSL فعال است؛ مرورگر داخلی بدون نیاز به ورود مجدد، خطای گواهی دامنه سامانه و زیردامنه‌های دانشگاه را موقتاً می‌پذیرد.",
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = bannerFg
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = isSurveyCompletedDetected) {
                    Surface(
                        color = TealPrimary.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = TealPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "دسترسی به منوی رزرو فعال شده است. دکمه پایین را برای بازگشت بزنید.",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = TealPrimary
                            )
                        }
                    }
                }

                if (sslBlockedError || webViewInitError) {
                    val cardTitle = if (webViewInitError && !sslBlockedError) {
                        "مرورگر داخلی در این دستگاه در دسترس نیست"
                    } else {
                        "خطای گواهی امنیتی در بارگذاری صفحه"
                    }
                    val cardDescription = if (webViewInitError && !sslBlockedError) {
                        "راه‌اندازی مرورگر درون‌برنامه‌ای با خطا مواجه شد. می‌توانید صفحه نظرسنجی را مستقیماً در مرورگر گوشی باز کنید."
                    } else {
                        "مرورگر داخلی برای حفظ امنیت، بارگذاری با گواهی نامعتبر را متوقف کرد. می‌توانید صفحه نظرسنجی را در مرورگر گوشی باز کنید."
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.testTag("survey_webview_ssl_error_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = cardTitle,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = cardDescription,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                OutlinedButton(
                                    onClick = onOpenExternalBrowser,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("survey_webview_ssl_external_button")
                                ) {
                                    Text("باز کردن در مرورگر گوشی")
                                }
                            }
                        }
                    }
                } else {
                    webViewContent()
                }
            }
        }
    }
}

private fun syncSessionCookiesToWebView(targetUrl: String, portalHost: String) {
    try {
        val httpUrl = targetUrl.toHttpUrlOrNull() ?: return
        if (!httpUrl.scheme.equals("https", ignoreCase = true) ||
            !SurveyWebViewSecurityPolicy.isPortalHost(targetUrl, portalHost)
        ) {
            return
        }
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        val cookies = CullinanHttpClient.cookieJar.getCookiesForUrl(httpUrl)
        val portSuffix = if (httpUrl.port != 443) ":${httpUrl.port}" else ""
        val origin = "https://${httpUrl.host}$portSuffix"
        for (cookie in cookies) {
            val attr = buildString {
                append("${cookie.name}=${cookie.value}; path=${cookie.path}; Secure")
                if (cookie.httpOnly) append("; HttpOnly")
            }
            cookieManager.setCookie(origin, attr)
        }
        cookieManager.flush()
    } catch (e: Exception) {
        AppLogger.logWarn(
            component = "SurveyWebView",
            operation = "CookieSyncFailed",
            message = "Failed to sync session cookies to WebView: ${e.message}",
            throwable = e,
            errorCategory = "COOKIE_SYNC_WARN"
        )
    }
}

private fun clearWebViewSessionCookiesSafely() {
    try {
        CookieManager.getInstance()?.apply {
            removeSessionCookies(null)
            flush()
        }
    } catch (_: Throwable) {
        // Safe no-op in tests or environments without WebView
    }
}

@Preview(showBackground = true, name = "SurveyWebView Compat Banner - Light RTL")
@Composable
private fun SurveyWebViewCompatLightPreview() {
    CullinanTheme(darkTheme = false) {
        SurveyWebViewScreenContent(
            portalHost = "jeton.bums.ac.ir",
            pageProgress = 65,
            isPageLoading = true,
            isSurveyCompletedDetected = false,
            isCompatibilityModeActive = true,
            sslBlockedError = false,
            onCloseAndRefresh = {},
            onRefresh = {},
            onOpenExternalBrowser = {},
            webViewContent = {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "پیش‌نمایش صفحه نظرسنجی درون‌برنامه‌ای",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }
}

@Preview(showBackground = true, name = "SurveyWebView SSL Blocked - Dark RTL")
@Composable
private fun SurveyWebViewBlockedDarkPreview() {
    CullinanTheme(darkTheme = true) {
        SurveyWebViewScreenContent(
            portalHost = "jeton.bums.ac.ir",
            pageProgress = 0,
            isPageLoading = false,
            isSurveyCompletedDetected = false,
            isCompatibilityModeActive = false,
            sslBlockedError = true,
            onCloseAndRefresh = {},
            onRefresh = {},
            onOpenExternalBrowser = {},
            webViewContent = {}
        )
    }
}
