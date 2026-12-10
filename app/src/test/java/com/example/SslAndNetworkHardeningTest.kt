package com.example

import android.app.Application
import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.CullinanHttpClient
import com.example.data.network.PortalSecurityPolicy
import com.example.data.repository.UpdateRepository
import okhttp3.ConnectionSpec
import okhttp3.Request
import okhttp3.TlsVersion
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.Principal
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSessionContext
import javax.net.ssl.X509ExtendedTrustManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SslAndNetworkHardeningTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CullinanHttpClient.setCompatibilityMode(false)
        CullinanHttpClient.resetCustomBaseUrl()
        CullinanHttpClient.clearLocalSession()
    }

    @After
    fun tearDown() {
        CullinanHttpClient.client.dispatcher.cancelAll()
        CullinanHttpClient.fallbackClient.dispatcher.cancelAll()
        CullinanHttpClient.setCompatibilityMode(false)
        CullinanHttpClient.resetCustomBaseUrl()
        CullinanHttpClient.clearLocalSession()
    }

    @Test
    fun networkSecurityConfig_rejectsUserCertificatesAndCleartextTraffic() {
        val parser: XmlResourceParser = context.resources.getXml(R.xml.network_security_config)
        val certificateSources = mutableListOf<String>()
        val cleartextFlags = mutableListOf<String>()
        val domains = mutableListOf<String>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "certificates" -> {
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i) == "src") {
                                certificateSources.add(parser.getAttributeValue(i))
                            }
                        }
                    }
                    "domain-config", "base-config" -> {
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i) == "cleartextTrafficPermitted") {
                                cleartextFlags.add(parser.getAttributeValue(i))
                            }
                        }
                    }
                    "domain" -> {
                        domains.add(parser.nextText().trim())
                    }
                }
            }
            eventType = parser.next()
        }

        assertTrue("Expected system CA trust anchors", certificateSources.contains("system"))
        assertFalse(
            "User-installed / manual CAs must NEVER be trusted in network_security_config.xml",
            certificateSources.any { it.equals("user", ignoreCase = true) }
        )
        assertTrue(cleartextFlags.isNotEmpty())
        assertTrue(
            "All domain-config and base-config blocks must disable cleartext traffic",
            cleartextFlags.all { it.equals("false", ignoreCase = true) }
        )
        assertTrue(domains.contains("bums.ac.ir"))
    }

    @Test
    fun portalSecurityPolicy_scopesCompatibilityStrictToUniversityDomainAndSubdomains() {
        val base = "https://jeton.bums.ac.ir"
        assertTrue(PortalSecurityPolicy.isCompatibilityHostAllowed("jeton.bums.ac.ir", base))
        assertTrue(PortalSecurityPolicy.isCompatibilityHostAllowed("survey.bums.ac.ir", base))
        assertTrue(PortalSecurityPolicy.isCompatibilityHostAllowed("bums.ac.ir", base))
        assertTrue(PortalSecurityPolicy.isCompatibilityHostAllowed("sub.jeton.bums.ac.ir.", base))

        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("evil.com", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("jeton.bums.ac.ir.evil.com", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("fakebums.ac.ir", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("github.com", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("127.0.0.1", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed("", base))
        assertFalse(PortalSecurityPolicy.isCompatibilityHostAllowed(null, base))
    }

    @Test
    fun portalSecurityPolicy_validatesGitHubUpdateEndpointsStrictly() {
        assertTrue(PortalSecurityPolicy.isTrustedGitHubApiUrl("https://api.github.com/repos/a-zangooei/kalinan_bums_client/releases/latest"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubApiUrl("http://api.github.com/repos/a-zangooei/kalinan_bums_client/releases/latest"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubApiUrl("https://api.github.com.evil.com/releases"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubApiUrl("https://user:pass@api.github.com/releases"))

        assertTrue(PortalSecurityPolicy.isTrustedGitHubDownloadUrl("https://github.com/a-zangooei/kalinan_bums_client/releases/download/v1.0/app.apk"))
        assertTrue(PortalSecurityPolicy.isTrustedGitHubDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/app.apk"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubDownloadUrl("http://github.com/a-zangooei/kalinan_bums_client/releases/latest"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubDownloadUrl("https://evilgithub.com/app.apk"))
        assertFalse(PortalSecurityPolicy.isTrustedGitHubDownloadUrl("https://github.com@evil.com/app.apk"))
    }

    @Test
    fun httpClient_blocksCleartextHttpEvenWhenCompatibilityModeActive() {
        CullinanHttpClient.setCompatibilityMode(true)
        val cleartextReq = Request.Builder()
            .url("http://jeton.bums.ac.ir/Login.aspx")
            .build()

        try {
            CullinanHttpClient.executeCall(cleartextReq)
            fail("Expected cleartext HTTP request to be blocked")
        } catch (e: SSLHandshakeException) {
            assertTrue(e.message?.contains("Cleartext HTTP", ignoreCase = true) == true)
        }
    }

    @Test
    fun httpClient_enforcesModernTlsOnlyAndDisablesSslDowngradeRedirects() {
        val updateClient = UpdateRepository.defaultUpdateClient()
        assertFalse(updateClient.followSslRedirects)
        assertTrue(updateClient.connectionSpecs.contains(ConnectionSpec.MODERN_TLS))
        assertFalse(updateClient.connectionSpecs.contains(ConnectionSpec.CLEARTEXT))

        val fallback = CullinanHttpClient.fallbackClient
        assertFalse(fallback.followSslRedirects)
        val modernSpec = fallback.connectionSpecs.first()
        val tlsVersions = modernSpec.tlsVersions ?: emptyList()
        assertTrue(tlsVersions.contains(TlsVersion.TLS_1_2) || tlsVersions.contains(TlsVersion.TLS_1_3))
        assertFalse(tlsVersions.contains(TlsVersion.TLS_1_0))
        assertFalse(tlsVersions.contains(TlsVersion.TLS_1_1))
    }

    @Test
    fun updateRepositoryClient_blocksNonGithubOrCleartextRequests() {
        val updateClient = UpdateRepository.defaultUpdateClient()
        try {
            updateClient.newCall(Request.Builder().url("https://evil.com/release.json").build()).execute()
            fail("Expected untrusted non-GitHub update host to be blocked")
        } catch (e: SSLHandshakeException) {
            assertTrue(e.message?.contains("Untrusted update endpoint", ignoreCase = true) == true)
        }
    }

    @Test
    fun fallbackTrustManagerAndHostnameVerifier_areStrictlyScopedToUniversityDomains() {
        CullinanHttpClient.resetCustomBaseUrl()
        val fallback = CullinanHttpClient.fallbackClient
        val tm = fallback.x509TrustManager as? X509ExtendedTrustManager
        assertNotNull("Fallback TrustManager must extend X509ExtendedTrustManager", tm)

        val sslContext = SSLContext.getDefault()
        val certPem = """
            -----BEGIN CERTIFICATE-----
            MIIC+jCCAeKgAwIBAgIJAOvTCsrk3t+WMA0GCSqGSIb3DQEBDAUAMCsxDTALBgNV
            BAoTBFRlc3QxGjAYBgNVBAMTEXVudHJ1c3RlZC5pbnZhbGlkMB4XDTI2MTIxMDA3
            MDc1OVoXDTM2MTIwNzA3MDc1OVowKzENMAsGA1UEChMEVGVzdDEaMBgGA1UEAxMR
            dW50cnVzdGVkLmludmFsaWQwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIB
            AQDLhsXZoLZmwMMVerpyuMkXudhh6YAQGTmBW0ICs6ulm2qOfamHSvNGNsTxbSjf
            6B9ajYtNtqEWw+NixTH7CTcJtQS4JEQ1cvO/ErBRwQwHoio93P+6pEdMzWtYaKTH
            S68Qjpz+ayXykcOmMl0dzeeGjUi5IEUcQdAhq4XglSGy3AICsrIk8R1XSLyPqJEY
            3tBJqzovR4TY3dIxEiXJLdbrBonHLePpu4GDe5BPDTgUE9FTYiGyK5u40txS6oK6
            W7bPjxCyjQtxCQcvazwwkVN3W3qd1bTwenuF0LwmDuVfoZku3mP/EmHJ9oi9pQbo
            MNS49m4bAiP2EvJMxYiU7byZAgMBAAGjITAfMB0GA1UdDgQWBBQovV7X+I/xNef8
            JAwu37dO5VYvhDANBgkqhkiG9w0BAQwFAAOCAQEAGocokuV4ryQjyWL5x1mw0NVM
            yj0p/DK36JgDCBdo2/ID7O5WH1DughSvT9BDg1ZTPN5zlAB9glON1UupqstREHYq
            7OXpP+CfzExav0Whuv9/OfHhPlY3y4fTTaitu4L1GxOsSfiWDqlv7keHmzJ4X2km
            paAFqyC+Hw9MMrO9LpQRY0L0N7fnCAiIEVLO9hrCRxFLNtdHOo0ryOvcyOLnNQ4U
            PDIc3turmLOTndMKAYYSaK24ZkfX5U2DlgDQlPCk+m7q6QA6rA2+iUsoSWY2nH5O
            2mLpd7Di/CfEwJAhVhkBKDbEvr0N1HZL0I0QCUAl7bbeRs6U6Kzk/rNBZhCVdQ==
            -----END CERTIFICATE-----
        """.trimIndent()
        val realUntrustedCert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certPem.toByteArray(Charsets.UTF_8))) as X509Certificate
        val untrustedChain = arrayOf(realUntrustedCert)

        // 1. Allowed under compatibility mode: primary portal host and university subdomain
        tm!!.checkServerTrusted(untrustedChain, "RSA", sslContext.createSSLEngine("jeton.bums.ac.ir", 443))
        tm.checkServerTrusted(untrustedChain, "RSA", sslContext.createSSLEngine("survey.bums.ac.ir", 443))

        // 2. Rejected even in compatibility mode: unrelated host, suffix spoof, or missing host context
        for (blockedHost in listOf("evil.com", "jeton.bums.ac.ir.evil.com", "fakebums.ac.ir", "github.com")) {
            try {
                tm.checkServerTrusted(untrustedChain, "RSA", sslContext.createSSLEngine(blockedHost, 443))
                fail("Expected CertificateException for external/spoofed host $blockedHost")
            } catch (_: CertificateException) {
                // Expected fail-closed rejection
            }
        }
        try {
            tm.checkServerTrusted(untrustedChain, "RSA")
            fail("Expected CertificateException when no peer host context is present")
        } catch (_: CertificateException) {
            // Expected fail-closed rejection
        }

        // 3. HostnameVerifier must allow university domains in compatibility mode, and reject external mismatch
        val verifier = fallback.hostnameVerifier
        val emptySession = FakeEmptySslSession()
        assertTrue(verifier.verify("jeton.bums.ac.ir", emptySession))
        assertTrue(verifier.verify("survey.bums.ac.ir", emptySession))
        assertFalse(verifier.verify("evil.com", emptySession))
        assertFalse(verifier.verify("jeton.bums.ac.ir.evil.com", emptySession))
    }

    @Test
    fun fallbackClient_rejectsUntrustedExternalHostOverRealSocketEvenWhenCompatibilityModeActive() {
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { serverSocket ->
            val acceptThread = Thread {
                while (!serverSocket.isClosed) {
                    try {
                        serverSocket.accept().use { client ->
                            client.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray())
                            client.getOutputStream().flush()
                        }
                    } catch (_: IOException) {
                        // Server closed
                    }
                }
            }
            acceptThread.isDaemon = true
            acceptThread.start()

            CullinanHttpClient.resetCustomBaseUrl()
            CullinanHttpClient.setCompatibilityMode(true)
            val externalReq = Request.Builder()
                .url("https://127.0.0.1:${serverSocket.localPort}/external")
                .build()

            try {
                CullinanHttpClient.executeCall(externalReq)
                fail("Expected non-university 127.0.0.1 TLS failure even when compatibility mode is ON")
            } catch (e: IOException) {
                assertTrue(CullinanHttpClient.isSslHandshakeException(e))
            }
        }
    }

    private class FakeEmptySslSession : SSLSession {
        override fun getId(): ByteArray = ByteArray(0)
        override fun getSessionContext(): SSLSessionContext? = null
        override fun getCreationTime(): Long = 0L
        override fun getLastAccessedTime(): Long = 0L
        override fun invalidate() {}
        override fun isValid(): Boolean = true
        override fun putValue(name: String?, value: Any?) {}
        override fun getValue(name: String?): Any? = null
        override fun removeValue(name: String?) {}
        override fun getValueNames(): Array<String> = emptyArray()
        override fun getPeerCertificates(): Array<java.security.cert.Certificate> =
            throw SSLPeerUnverifiedException("No peer certs")
        override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
        @Deprecated("Deprecated in Java")
        override fun getPeerCertificateChain(): Array<javax.security.cert.X509Certificate> =
            throw SSLPeerUnverifiedException("No peer certs")
        override fun getPeerPrincipal(): Principal = throw SSLPeerUnverifiedException("No peer")
        override fun getLocalPrincipal(): Principal? = null
        override fun getCipherSuite(): String = "TLS_AES_128_GCM_SHA256"
        override fun getProtocol(): String = "TLSv1.3"
        override fun getPeerHost(): String = "untrusted"
        override fun getPeerPort(): Int = 443
        override fun getPacketBufferSize(): Int = 16384
        override fun getApplicationBufferSize(): Int = 16384
    }
}
