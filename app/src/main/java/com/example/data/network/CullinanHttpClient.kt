package com.example.data.network

import android.util.Log
import android.webkit.CookieManager
import com.example.data.logger.AppLogger
import com.example.data.logger.AspNetDiagnostics
import com.example.data.logger.HttpDiagnostics
import com.example.data.logger.LogContext
import com.example.data.logger.LogEntry
import com.example.data.logger.LogLevel
import com.example.data.logger.LogSanitizer
import com.example.data.logger.SnapshotDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

object CullinanHttpClient {

    private const val TAG = "CullinanHttpClient"

    const val DEFAULT_BASE_URL = "https://jeton.bums.ac.ir"

    @Volatile
    private var customBaseUrl: String? = null

    val BASE_URL: String get() = customBaseUrl ?: DEFAULT_BASE_URL
    val LOGIN_URL: String get() = "$BASE_URL/Login.aspx"
    val DEFAULT_PAGE_URL: String get() = "$BASE_URL/Master/Default.aspx"
    val RESERVATION_URL: String get() = "$BASE_URL/Reservation/Reservation.aspx"
    val DAILY_RESERVATION_URL: String get() = "$BASE_URL/Reservation/DailyReservation.aspx"
    val FOOD_BASKET_SALE_URL: String get() = "$BASE_URL/FoodBasket/FoodBasketSale.aspx"
    val MESSAGES_URL: String get() = "$BASE_URL/MyCullinan/MyMessage.aspx"
    val PROFILE_URL: String get() = "$BASE_URL/MyCullinan/MyProfile.aspx"
    val SURVEY_URL: String get() = "$BASE_URL/Survey/Survey_Answer.aspx"
    val USER_IMAGE_URL: String get() = "$BASE_URL/UserControls/UserImage.ashx"
    val CAPTCHA_URL: String get() = "$BASE_URL/UserControls/Captcha.ashx"

    fun setCustomBaseUrl(url: String) {
        customBaseUrl = url.trimEnd('/')
    }

    fun resetCustomBaseUrl() {
        customBaseUrl = null
    }

    val cookieJar = CullinanCookieJar()
    val masterPageTracker = MasterPageTracker()
    val portalSessionMutex = kotlinx.coroutines.sync.Mutex()

    fun attachSessionPersistence(store: com.example.data.local.CookiePersistenceStore?) {
        cookieJar.attachPersistentStore(store)
    }

    fun clearLocalSession() {
        masterPageTracker.clear("clear_local_session")
        cookieJar.clear()
        try {
            CookieManager.getInstance()?.apply {
                removeSessionCookies(null)
                flush()
            }
        } catch (_: Throwable) {
            // Safe no-op in pure JVM tests or devices without WebView provider
        }
    }

    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val _isCompatibilityModeActive = MutableStateFlow(false)
    val isCompatibilityModeActive: StateFlow<Boolean> = _isCompatibilityModeActive.asStateFlow()

    private val userAgentInterceptor: Interceptor by lazy {
        Interceptor { chain ->
            val original = chain.request()
            if (original.header("User-Agent") != null) {
                chain.proceed(original)
            } else {
                val updated = original.newBuilder()
                    .header("User-Agent", DEFAULT_USER_AGENT)
                    .build()
                chain.proceed(updated)
            }
        }
    }

    private val httpsEnforcementInterceptor: Interceptor by lazy {
        Interceptor { chain ->
            val req = chain.request()
            if (!PortalSecurityPolicy.isSafeHttpUrlForClient(req.url, customBaseUrl)) {
                val reason = if (PortalSecurityPolicy.hasEmbeddedCredentials(req.url)) {
                    "URL with embedded credentials blocked by security policy"
                } else {
                    "Cleartext HTTP communication blocked by security policy for host=${req.url.host}"
                }
                AppLogger.logWarn(
                    component = "CullinanHttpClient",
                    operation = "UnsafeUrlBlocked",
                    message = reason,
                    errorCategory = "TLS_POLICY_BLOCKED"
                )
                throw SSLHandshakeException(reason)
            }
            chain.proceed(req)
        }
    }

    private val standardClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(httpsEnforcementInterceptor)
            .addInterceptor(userAgentInterceptor)
            .addInterceptor(loggingInterceptor)
            .addNetworkInterceptor(httpsEnforcementInterceptor)
            .build()
    }

    private val platformTrustManager: X509TrustManager by lazy {
        standardClient.x509TrustManager ?: run {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as KeyStore?)
            factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }
    }

    internal val fallbackClient: OkHttpClient by lazy {
        try {
            val trackedSocketHosts = TrackedSocketHosts()
            val scopedTrustManager = ScopedCompatibilityTrustManager(
                delegate = platformTrustManager,
                trackedSocketHosts = trackedSocketHosts,
                baseUrlProvider = { BASE_URL }
            )

            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(scopedTrustManager), SecureRandom())
            }
            val trackingSocketFactory = HostTrackingSSLSocketFactory(
                delegate = sslContext.socketFactory,
                trackedSocketHosts = trackedSocketHosts
            )
            val scopedHostnameVerifier = HostnameVerifier { hostname, session ->
                if (PortalSecurityPolicy.isCompatibilityHostAllowed(hostname, BASE_URL)) {
                    true
                } else {
                    standardClient.hostnameVerifier.verify(hostname, session)
                }
            }

            OkHttpClient.Builder()
                .cookieJar(cookieJar)
                .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
                .followSslRedirects(false)
                .sslSocketFactory(trackingSocketFactory, scopedTrustManager)
                .hostnameVerifier(scopedHostnameVerifier)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .addInterceptor(httpsEnforcementInterceptor)
                .addInterceptor(userAgentInterceptor)
                .addInterceptor(loggingInterceptor)
                .addNetworkInterceptor(httpsEnforcementInterceptor)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "Fallback client init error", e)
            standardClient
        }
    }

    val client: OkHttpClient
        get() = if (_isCompatibilityModeActive.value) fallbackClient else standardClient

    private class TrackedSocketHosts {
        private val lock = Any()
        private val hostBySocket = WeakHashMap<Socket, String>()

        fun record(socket: Socket, host: String?) {
            if (host.isNullOrBlank()) return
            synchronized(lock) {
                hostBySocket[socket] = host
            }
        }

        fun resolveHost(socket: Socket?): String? {
            if (socket == null) return null
            val recorded = synchronized(lock) { hostBySocket[socket] }
            if (!recorded.isNullOrBlank()) return recorded
            if (socket is SSLSocket) {
                val peerHost = runCatching { socket.handshakeSession?.peerHost }.getOrNull()
                if (!peerHost.isNullOrBlank()) return peerHost
            }
            return (socket.remoteSocketAddress as? InetSocketAddress)?.hostString
        }
    }

    private class HostTrackingSSLSocketFactory(
        private val delegate: SSLSocketFactory,
        private val trackedSocketHosts: TrackedSocketHosts
    ) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket {
            val socket = delegate.createSocket(s, host, port, autoClose)
            trackedSocketHosts.record(socket, host)
            return socket
        }

        override fun createSocket(host: String?, port: Int): Socket {
            val socket = delegate.createSocket(host, port)
            trackedSocketHosts.record(socket, host)
            return socket
        }

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket {
            val socket = delegate.createSocket(host, port, localHost, localPort)
            trackedSocketHosts.record(socket, host)
            return socket
        }

        override fun createSocket(host: InetAddress?, port: Int): Socket {
            val socket = delegate.createSocket(host, port)
            trackedSocketHosts.record(socket, host?.hostName)
            return socket
        }

        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket {
            val socket = delegate.createSocket(address, port, localAddress, localPort)
            trackedSocketHosts.record(socket, address?.hostName)
            return socket
        }
    }

    private class ScopedCompatibilityTrustManager(
        private val delegate: X509TrustManager,
        private val trackedSocketHosts: TrackedSocketHosts,
        private val baseUrlProvider: () -> String
    ) : X509ExtendedTrustManager() {

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            delegate.checkClientTrusted(chain, authType)
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
            val ext = delegate as? X509ExtendedTrustManager
            if (ext != null) ext.checkClientTrusted(chain, authType, socket)
            else delegate.checkClientTrusted(chain, authType)
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
            val ext = delegate as? X509ExtendedTrustManager
            if (ext != null) ext.checkClientTrusted(chain, authType, engine)
            else delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            // Fail-closed when no host context is provided.
            delegate.checkServerTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
            val host = trackedSocketHosts.resolveHost(socket)
            if (!chain.isNullOrEmpty() && PortalSecurityPolicy.isCompatibilityHostAllowed(host, baseUrlProvider())) {
                return
            }
            val ext = delegate as? X509ExtendedTrustManager
            if (ext != null) ext.checkServerTrusted(chain, authType, socket)
            else delegate.checkServerTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
            val host = engine?.peerHost ?: runCatching { engine?.handshakeSession?.peerHost }.getOrNull()
            if (!chain.isNullOrEmpty() && PortalSecurityPolicy.isCompatibilityHostAllowed(host, baseUrlProvider())) {
                return
            }
            val ext = delegate as? X509ExtendedTrustManager
            if (ext != null) ext.checkServerTrusted(chain, authType, engine)
            else delegate.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
    }

    private val loggingInterceptor: Interceptor by lazy {
        Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val method = req.method

            // Propagate LogContext attached to Request via request.tag(LogContext::class.java)
            val logContext = req.tag(LogContext::class.java)
            val flowId = logContext?.flowId
            val operation = logContext?.operation ?: "Http$method"
            val reqId = logContext?.parentReqId ?: AppLogger.generateRequestId()

            // Safe read-only inspection of request body without mutation or stream exhaustion
            val (formKeys, aspNetDiag) = inspectRequestBodySafely(req)

            try {
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = LogLevel.DEBUG,
                        component = "HTTP",
                        operation = operation,
                        flowId = flowId,
                        requestId = reqId,
                        http = HttpDiagnostics(
                            method = method,
                            url = url,
                            contentType = req.body?.contentType()?.toString(),
                            contentLength = req.body?.contentLength(),
                            userAgent = req.header("User-Agent"),
                            formKeys = formKeys.takeIf { it.isNotEmpty() },
                            isCompatibilitySsl = _isCompatibilityModeActive.value
                        ),
                        aspnet = aspNetDiag,
                        message = "HTTP $method $url"
                    )
                )
            } catch (_: Exception) {}

            val start = System.currentTimeMillis()
            val response: Response
            try {
                response = chain.proceed(req)
            } catch (e: Exception) {
                val cat = classifyNetworkingFailure(e)
                try {
                    AppLogger.log(
                        LogEntry(
                            timestamp = "",
                            level = LogLevel.ERROR,
                            component = "HTTP",
                            operation = "$operation:Failure",
                            flowId = flowId,
                            requestId = reqId,
                            durationMs = System.currentTimeMillis() - start,
                            http = HttpDiagnostics(
                                method = method,
                                url = url,
                                userAgent = req.header("User-Agent"),
                                isCompatibilitySsl = _isCompatibilityModeActive.value
                            ),
                            errorCategory = cat,
                            exceptionType = e.javaClass.simpleName,
                            exceptionMessage = e.message,
                            stackTrace = e.stackTraceToString().take(4000),
                            message = "HTTP $method $url failed with $cat: ${e.message}"
                        )
                    )
                } catch (_: Exception) {}
                throw e
            }
            val duration = System.currentTimeMillis() - start

            var redirectCount = 0
            var prior = response.priorResponse
            while (prior != null) {
                redirectCount++
                prior = prior.priorResponse
            }
            val redirectLocation = response.header("Location")
            val setCookieNames = response.headers("Set-Cookie").mapNotNull { header ->
                header.substringBefore('=', "").trim().takeIf { it.isNotEmpty() }
            }.distinct()

            val respContentType = response.body?.contentType()?.toString()
            val respContentLength = response.body?.contentLength()
            val isBinaryAsset = respContentType?.startsWith("image/", ignoreCase = true) == true && response.isSuccessful
            val finalUrlStr = response.request.url.toString()
            val isLogoutOperation = operation.startsWith("Logout", ignoreCase = true)
            val isLogoutRedirect = response.isRedirect &&
                (isLogoutOperation || redirectLocation?.contains("Login.aspx", ignoreCase = true) == true)
            val isSensitiveProfilePage = finalUrlStr.contains("MyProfile.aspx", ignoreCase = true) ||
                url.contains("MyProfile.aspx", ignoreCase = true)
            val isSensitiveFoodBasketPage = finalUrlStr.contains("FoodBasketSale.aspx", ignoreCase = true) ||
                url.contains("FoodBasketSale.aspx", ignoreCase = true)
            val isSensitiveDailyReservationPage = finalUrlStr.contains("DailyReservation.aspx", ignoreCase = true) ||
                url.contains("DailyReservation.aspx", ignoreCase = true)
            val portalHost = BASE_URL.toHttpUrlOrNull()?.host
            val isPortalRequest = portalHost == null ||
                req.url.host.equals(portalHost, ignoreCase = true) ||
                response.request.url.host.equals(portalHost, ignoreCase = true)
            val isDeltaRequest = req.header("X-MicrosoftAjax")?.contains("Delta=true", ignoreCase = true) == true

            // Never peek or save disk snapshots for logout responses (especially 302 bodies with PII HTML)
            val snapshotRecord = if (!isBinaryAsset && !isLogoutOperation && !isLogoutRedirect && response.body != null) {
                try {
                    val peeked = response.peekBody(2 * 1024 * 1024L)
                    val rawText = peeked.string()
                    if (rawText.isNotEmpty() && isPortalRequest) {
                        masterPageTracker.onHttpResponse(
                            url = finalUrlStr,
                            statusCode = response.code,
                            contentType = respContentType,
                            rawBody = rawText,
                            isDeltaRequest = isDeltaRequest,
                            isLogoutOperation = false
                        )
                    }
                    if (rawText.isNotEmpty() &&
                        !isSensitiveProfilePage &&
                        !isSensitiveFoodBasketPage &&
                        !isSensitiveDailyReservationPage
                    ) {
                        AppLogger.savePageSnapshot(
                            operation = operation,
                            method = method,
                            url = finalUrlStr,
                            statusCode = response.code,
                            contentType = respContentType,
                            rawContent = rawText,
                            flowId = flowId,
                            requestId = reqId
                        )
                    } else null
                } catch (_: Exception) {
                    null
                }
            } else null

            val snapshotDiag = snapshotRecord?.let {
                SnapshotDiagnostics(
                    sequence = it.sequence,
                    fileName = it.fileName,
                    contentType = it.contentType,
                    sizeBytes = it.sizeBytes,
                    sha256Prefix = LogSanitizer.computeFingerprint(it.rawContent)
                )
            }

            val respLogLevel = if (response.isSuccessful || response.isRedirect) LogLevel.DEBUG else LogLevel.WARN
            val bodyDiscardNote = if (isLogoutRedirect && (respContentLength ?: 0L) > 0L) {
                " [RedirectBodyDiscarded=${respContentLength}B]"
            } else if (isLogoutRedirect) {
                " [RedirectBodyDiscarded]"
            } else {
                ""
            }

            try {
                AppLogger.log(
                    LogEntry(
                        timestamp = "",
                        level = respLogLevel,
                        component = "HTTP",
                        operation = "$operation:Response",
                        flowId = flowId,
                        requestId = reqId,
                        durationMs = duration,
                        http = HttpDiagnostics(
                            method = method,
                            url = url,
                            statusCode = response.code,
                            contentType = respContentType,
                            contentLength = respContentLength,
                            redirectCount = redirectCount.takeIf { it > 0 },
                            finalUrl = finalUrlStr,
                            redirectLocation = redirectLocation,
                            setCookieNames = setCookieNames.takeIf { it.isNotEmpty() },
                            isCompatibilitySsl = _isCompatibilityModeActive.value,
                            isNoRedirect = response.isRedirect
                        ),
                        snapshot = snapshotDiag,
                        message = "HTTP ${response.code} (${duration}ms) - $url" +
                            bodyDiscardNote +
                            (snapshotDiag?.let { " [Snapshot: ${it.fileName}]" } ?: "")
                    )
                )
            } catch (_: Exception) {}

            response
        }
    }

    fun executeCall(request: Request): Response {
        val activeClient = if (_isCompatibilityModeActive.value) fallbackClient else standardClient
        return try {
            activeClient.newCall(request).execute()
        } catch (e: IOException) {
            logBlockedSslHandshakeIfNeeded(e, request, "SslHandshakeFailedBlocked")
            throw e
        }
    }

    fun setCompatibilityMode(enabled: Boolean) {
        val previous = _isCompatibilityModeActive.value
        _isCompatibilityModeActive.value = enabled
        if (previous != enabled) {
            AppLogger.logInfo(
                component = "CullinanHttpClient",
                operation = "CompatibilityModeChanged",
                message = "SSL compatibility mode changed: $previous -> $enabled"
            )
        }
    }

    fun executeCallNoRedirect(request: Request): Response {
        val baseClient = if (_isCompatibilityModeActive.value) fallbackClient else standardClient
        val noRedirectClient = baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        return try {
            noRedirectClient.newCall(request).execute()
        } catch (e: IOException) {
            logBlockedSslHandshakeIfNeeded(e, request, "SslHandshakeFailedBlockedNoRedirect")
            throw e
        }
    }

    fun executeCallNoRetry(request: Request): Response {
        val baseClient = if (_isCompatibilityModeActive.value) fallbackClient else standardClient
        val noRetryClient = baseClient.newBuilder()
            .retryOnConnectionFailure(false)
            .build()

        return try {
            noRetryClient.newCall(request).execute()
        } catch (e: IOException) {
            logBlockedSslHandshakeIfNeeded(e, request, "SslHandshakeFailedBlockedNoRetry")
            throw e
        }
    }

    private fun logBlockedSslHandshakeIfNeeded(e: IOException, request: Request, operation: String) {
        if (!_isCompatibilityModeActive.value && isSslHandshakeException(e)) {
            Log.w(TAG, "TLS handshake failed on standard client; insecure compatibility mode stays OFF", e)
            val logCtx = request.tag(LogContext::class.java)
            AppLogger.logWarn(
                component = "CullinanHttpClient",
                operation = operation,
                message = "TLS verification failed on standard client for ${request.url}; insecure SSL compatibility mode remains OFF (manual user confirmation required)",
                throwable = e,
                flowId = logCtx?.flowId,
                errorCategory = "TLS_HANDSHAKE_FAILED"
            )
        }
    }

    /**
     * Safely inspects the request body read-only without consuming or altering the original network stream.
     * Accurately parses URL-encoded parameters with support for Base64 and multi-chunk ViewStates.
     */
    private fun inspectRequestBodySafely(request: Request): Pair<List<String>, AspNetDiagnostics?> {
        val body = request.body ?: return Pair(emptyList(), null)
        val bodyString = try {
            val buffer = Buffer()
            body.writeTo(buffer)
            // Limit preview reading to max 128KB to prevent memory pressure
            val bytesToRead = minOf(buffer.size, 128 * 1024L)
            buffer.readString(bytesToRead, Charsets.UTF_8)
        } catch (_: Exception) {
            return Pair(emptyList(), null)
        }

        var vsTotalLen = 0
        val vsChunks = mutableListOf<String>()
        var vsGen: String? = null
        var hasEv = false
        var evLen: Int? = null
        var target: String? = null
        var fieldCountParam: Int? = null
        val formKeys = mutableListOf<String>()

        val pairs = bodyString.split("&")
        for (pair in pairs) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx != -1) {
                val rawKey = pair.substring(0, eqIdx)
                val rawVal = pair.substring(eqIdx + 1)
                val key = try { URLDecoder.decode(rawKey, "UTF-8") } catch (_: Exception) { rawKey }
                val value = try { URLDecoder.decode(rawVal, "UTF-8") } catch (_: Exception) { rawVal }

                if (key.isNotBlank() && formKeys.size < 40) {
                    formKeys.add(key)
                }

                when {
                    key == "__VIEWSTATE" -> {
                        vsTotalLen += value.length
                        vsChunks.add(value)
                    }
                    key.startsWith("__VIEWSTATE") && key.removePrefix("__VIEWSTATE").toIntOrNull() != null -> {
                        vsTotalLen += value.length
                        vsChunks.add(value)
                    }
                    key == "__VIEWSTATEFIELDCOUNT" -> {
                        fieldCountParam = value.toIntOrNull()
                    }
                    key == "__VIEWSTATEGENERATOR" -> vsGen = value
                    key == "__EVENTVALIDATION" -> {
                        hasEv = true
                        evLen = value.length
                    }
                    key == "__EVENTTARGET" -> if (value.isNotBlank()) target = value
                    key.endsWith("ScriptManager") && value.isNotBlank() && target == null -> target = value
                }
            }
        }

        val primaryFingerprint = if (vsChunks.isNotEmpty()) LogSanitizer.computeFingerprint(vsChunks[0]) else null

        val aspNetDiag = if (vsTotalLen > 0 || hasEv || target != null) {
            AspNetDiagnostics(
                viewStateLength = if (vsTotalLen > 0) vsTotalLen else null,
                viewStateFingerprint = primaryFingerprint,
                viewStateChunksCount = if (vsChunks.size > 1) vsChunks.size else null,
                viewStateFieldCount = fieldCountParam,
                viewStateGenerator = vsGen,
                hasEventValidation = hasEv,
                eventValidationLength = evLen,
                eventTarget = target,
                formFieldCount = pairs.size,
                isCachedState = false
            )
        } else null

        return Pair(formKeys, aspNetDiag)
    }

    private fun classifyNetworkingFailure(e: Throwable): String {
        var curr: Throwable? = e
        while (curr != null) {
            val name = curr.javaClass.name
            if (curr is java.net.UnknownHostException) return "DNS_RESOLUTION_FAILED"
            if (curr is java.net.ConnectException) return "CONNECTION_FAILED"
            if (curr is java.net.SocketTimeoutException) return "SOCKET_TIMEOUT"
            if (isSslHandshakeException(curr)) return "TLS_HANDSHAKE_FAILED"
            if (name.contains("SocketException")) return "CONNECTION_RESET"
            curr = curr.cause
        }
        return "NETWORK_ERROR"
    }

    fun isSslHandshakeException(e: Throwable): Boolean =
        NetworkErrorMapper.isSslHandshakeFailure(e)
}
