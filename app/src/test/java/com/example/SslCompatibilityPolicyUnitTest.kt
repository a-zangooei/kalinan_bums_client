package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.local.UserPreferences
import com.example.data.model.LoginPageState
import com.example.data.network.CullinanHttpClient
import com.example.data.network.NetworkErrorMapper
import com.example.data.repository.AuthRepository
import com.example.data.repository.SessionValidationOutcome
import com.example.data.security.BiometricCapabilityChecker
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.SessionRestoreState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Cookie
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SslCompatibilityPolicyUnitTest {

    private lateinit var context: Application
    private val testDispatcher = UnconfinedTestDispatcher()

    companion object {
        private const val TEST_PUBLIC_KEY = """-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3pAPzCnTcX4A3p9w+10PNY5ekRthWl/3mXANELfvo6mAzNlHhHLCKfjcXMuYT0XeaPyirNZjSdjWKyasou0Bb3JqVYsJBxCMzAOLv2fCMuOvYRwGWMqfmfrD25oUzFL2BQO8YTSCz766jm8h7RNeLQsmxObAIevSeSNNSF7A3q2dX6l0hj+TgSV5oewEVKTSu1MRKggXkTq02m33vdeqNhXwzQX1bmj783kUsSq6HP3ko6CzMyMAmszJNuQZ/o0/OxpIUMWRsp4Y2fcRrWtGzVbzjFw9R7RqLYUk4YX0Hl5BZXPj/lOjpVK9Mljc5yZc0nYhV78tk54W9i0fUERhWQIDAQAB
-----END PUBLIC KEY-----"""
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(UserPreferences.UI_PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("test_ssl_secure_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("test_ssl_session_store", Context.MODE_PRIVATE).edit().clear().commit()
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCompatibilityMode(false)
        CullinanHttpClient.resetCustomBaseUrl()
    }

    @After
    fun tearDown() {
        CullinanHttpClient.client.dispatcher.cancelAll()
        CullinanHttpClient.fallbackClient.dispatcher.cancelAll()
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCompatibilityMode(false)
        CullinanHttpClient.resetCustomBaseUrl()
        Dispatchers.resetMain()
    }

    private fun testPrefs(): UserPreferences = UserPreferences(
        context = context,
        securePrefsFactory = { ctx ->
            ctx.getSharedPreferences("test_ssl_secure_prefs", Context.MODE_PRIVATE)
        }
    )

    private fun testSessionStore(): EncryptedSessionStore = EncryptedSessionStore(
        context = context,
        securePrefsFactory = { ctx ->
            ctx.getSharedPreferences("test_ssl_session_store", Context.MODE_PRIVATE)
        }
    )

    private inline fun runAgainstBrokenTlsServer(block: (baseUrl: String) -> Unit) {
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { serverSocket ->
            val acceptThread = Thread {
                while (!serverSocket.isClosed) {
                    try {
                        serverSocket.accept().use { client ->
                            // Respond with plain HTTP bytes so OkHttp's TLS handshake fails with SSLException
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
            block("https://127.0.0.1:${serverSocket.localPort}")
        }
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    @Test
    fun executeCallVariantsNeverAutoEnableCompatibilityModeOnSslFailure() {
        CullinanHttpClient.setCompatibilityMode(false)
        assertFalse(CullinanHttpClient.isCompatibilityModeActive.value)

        runAgainstBrokenTlsServer { baseUrl ->
            val request = Request.Builder().url("$baseUrl/Login.aspx").build()

            try {
                CullinanHttpClient.executeCall(request)
                fail("Expected SSL failure in executeCall")
            } catch (e: IOException) {
                assertTrue(
                    "Expected SSLException or SSL handshake failure, got ${e.javaClass.simpleName}",
                    e is SSLException || NetworkErrorMapper.isSslHandshakeFailure(e)
                )
            }
            assertFalse("executeCall must NEVER auto-enable insecure SSL", CullinanHttpClient.isCompatibilityModeActive.value)

            try {
                CullinanHttpClient.executeCallNoRedirect(request)
                fail("Expected SSL failure in executeCallNoRedirect")
            } catch (e: IOException) {
                assertTrue(
                    "Expected SSLException or SSL handshake failure, got ${e.javaClass.simpleName}",
                    e is SSLException || NetworkErrorMapper.isSslHandshakeFailure(e)
                )
            }
            assertFalse("executeCallNoRedirect must NEVER auto-enable insecure SSL", CullinanHttpClient.isCompatibilityModeActive.value)

            try {
                CullinanHttpClient.executeCallNoRetry(request)
                fail("Expected SSL failure in executeCallNoRetry")
            } catch (e: IOException) {
                assertTrue(
                    "Expected SSLException or SSL handshake failure, got ${e.javaClass.simpleName}",
                    e is SSLException || NetworkErrorMapper.isSslHandshakeFailure(e)
                )
            }
            assertFalse("executeCallNoRetry must NEVER auto-enable insecure SSL", CullinanHttpClient.isCompatibilityModeActive.value)
        }
    }

    @Test
    fun userPreferencesDefaultOffTemporaryByDefaultAndOptionalPermanent() {
        val prefs = testPrefs()

        // 1. Default state: off and temporary
        assertFalse(prefs.persistInsecureSsl)
        assertFalse(prefs.savedInsecureSslEnabled)
        assertFalse(prefs.shouldEnableInsecureSslOnStartup())

        // 2. Manual enable in default (temporary) mode activates runtime flag but does NOT persist for restart
        prefs.updateCompatibilityModeFromUser(true)
        assertTrue(CullinanHttpClient.isCompatibilityModeActive.value)
        assertFalse(prefs.persistInsecureSsl)
        assertFalse(prefs.savedInsecureSslEnabled)
        assertFalse(prefs.shouldEnableInsecureSslOnStartup())

        // Simulated restart with temporary mode
        CullinanHttpClient.setCompatibilityMode(prefs.shouldEnableInsecureSslOnStartup())
        assertFalse(CullinanHttpClient.isCompatibilityModeActive.value)

        // 3. Turn on both manual insecure SSL and permanent toggle
        prefs.updateCompatibilityModeFromUser(true)
        prefs.setPersistInsecureSslAndSync(persist = true, currentlyActive = true)
        assertTrue(prefs.persistInsecureSsl)
        assertTrue(prefs.savedInsecureSslEnabled)
        assertTrue(prefs.shouldEnableInsecureSslOnStartup())

        // Simulated restart with permanent toggle ON preserves state
        val prefsAfterRestart = testPrefs()
        assertTrue(prefsAfterRestart.shouldEnableInsecureSslOnStartup())

        // 4. Turning permanent toggle OFF clears saved state immediately
        prefsAfterRestart.persistInsecureSsl = false
        assertFalse(prefsAfterRestart.savedInsecureSslEnabled)
        assertFalse(prefsAfterRestart.shouldEnableInsecureSslOnStartup())
    }

    @Test
    fun networkErrorMapperClassifiesSslAndNetworkExceptionsCleanly() {
        val sslEx = SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")
        assertTrue(NetworkErrorMapper.isSslHandshakeFailure(sslEx))
        assertEquals(NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE, NetworkErrorMapper.toUserFriendlyMessage(sslEx, "خطا"))

        val wrappedTrustEx = IOException("Wrapper", RuntimeException("PKIX path building failed"))
        assertTrue(NetworkErrorMapper.isSslHandshakeFailure(wrappedTrustEx))
        assertEquals(NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE, NetworkErrorMapper.toUserFriendlyMessage(wrappedTrustEx, "خطا"))

        assertFalse(NetworkErrorMapper.isSslHandshakeFailure(UnknownHostException("jeton.bums.ac.ir")))
        assertTrue(NetworkErrorMapper.toUserFriendlyMessage(UnknownHostException("host"), "خطا").contains("اینترنت"))
        assertTrue(NetworkErrorMapper.toUserFriendlyMessage(SocketTimeoutException("timeout"), "خطا").contains("زمان انتظار"))
        assertTrue(NetworkErrorMapper.toUserFriendlyMessage(ConnectException("refused"), "خطا").contains("امکان برقراری اتصال"))
        assertEquals("پیام خطای فارسی اختصاصی", NetworkErrorMapper.toUserFriendlyMessage(IOException("پیام خطای فارسی اختصاصی"), "خطا"))
    }

    @Test
    fun authRepositoryAndViewModelExposeSslErrorsWithoutAutoEnablingCompatibilityMode() = runBlocking {
        val prefs = testPrefs()

        runAgainstBrokenTlsServer { baseUrl ->
            CullinanHttpClient.setCustomBaseUrl(baseUrl)
            val repo = AuthRepository(sessionMutex = Mutex())

            // Case A: AuthRepository.login against TLS failure returns SSL exception cleanly and keeps compatibility OFF
            val loginResult = repo.login(
                usernamePlain = "403100123",
                passwordPlain = "secret",
                captchaInput = "12345",
                pageState = LoginPageState(
                    viewState = "VS",
                    viewStateGenerator = "VSG",
                    publicKeyPem = TEST_PUBLIC_KEY
                )
            )
            assertTrue(loginResult.isFailure)
            assertTrue(NetworkErrorMapper.isSslHandshakeFailure(loginResult.exceptionOrNull()))
            assertFalse(CullinanHttpClient.isCompatibilityModeActive.value)

            // Case B: AuthViewModel on fresh start hits TLS failure during loadLoginPage
            val emptyStore = testSessionStore()
            val loginVm = AuthViewModel(
                application = context,
                authRepository = repo,
                userPrefs = prefs,
                biometricCapabilityChecker = BiometricCapabilityChecker { false },
                sessionStore = emptyStore
            )

            awaitCondition { !loginVm.isLoading.value && loginVm.errorMessage.value != null }
            assertFalse(CullinanHttpClient.isCompatibilityModeActive.value)
            assertTrue(loginVm.isSslError.value)
            assertEquals(NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE, loginVm.errorMessage.value)

            // Case C: AuthRepository.validatePersistedSession + AuthViewModel session restore hit TLS failure
            val restorableStore = testSessionStore()
            val sessionCookie = Cookie.Builder()
                .name("ASP.NET_SessionId")
                .value("persisted_sid")
                .domain("127.0.0.1")
                .path("/")
                .build()
            restorableStore.persistAuthenticatedSession(
                cookies = listOf(sessionCookie),
                meta = PersistedSessionMeta(
                    username = "403100123",
                    studentName = "دانشجو تست",
                    studentNumber = "403100123",
                    savedAtMs = System.currentTimeMillis()
                )
            )
            CullinanHttpClient.attachSessionPersistence(restorableStore)

            val outcome = repo.validatePersistedSession(restorableStore.loadSessionMeta())
            assertTrue(outcome is SessionValidationOutcome.NetworkOrServerError)
            val repoNetErr = outcome as SessionValidationOutcome.NetworkOrServerError
            assertTrue(repoNetErr.isSslError)
            assertEquals(NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE, repoNetErr.message)

            val restoreVm = AuthViewModel(
                application = context,
                authRepository = repo,
                userPrefs = prefs,
                biometricCapabilityChecker = BiometricCapabilityChecker { false },
                sessionStore = restorableStore
            )
            awaitCondition { restoreVm.sessionRestoreState.value !is SessionRestoreState.Checking }
            val restoreState = restoreVm.sessionRestoreState.value
            assertTrue("Expected NetworkError, got $restoreState", restoreState is SessionRestoreState.NetworkError)
            val vmNetErr = restoreState as SessionRestoreState.NetworkError
            assertTrue(vmNetErr.isSslError)
            assertEquals(NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE, vmNetErr.message)
            assertFalse(CullinanHttpClient.isCompatibilityModeActive.value)
        }
    }
}
