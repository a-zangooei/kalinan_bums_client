package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.local.UserPreferences
import com.example.data.model.UserSession
import com.example.data.network.CullinanHttpClient
import com.example.data.repository.AuthRepository
import com.example.data.security.BiometricAuthenticator
import com.example.data.security.BiometricCapabilityChecker
import com.example.ui.screens.SessionRestoreScreenContent
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.SessionRestoreState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistentSessionRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private val testDispatcher = UnconfinedTestDispatcher()

    companion object {
        private const val TEST_PUBLIC_KEY = """-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3pAPzCnTcX4A3p9w+10PNY5ekRthWl/3mXANELfvo6mAzNlHhHLCKfjcXMuYT0XeaPyirNZjSdjWKyasou0Bb3JqVYsJBxCMzAOLv2fCMuOvYRwGWMqfmfrD25oUzFL2BQO8YTSCz766jm8h7RNeLQsmxObAIevSeSNNSF7A3q2dX6l0hj+TgSV5oewEVKTSu1MRKggXkTq02m33vdeqNhXwzQX1bmj783kUsSq6HP3ko6CzMyMAmszJNuQZ/o0/OxpIUMWRsp4Y2fcRrWtGzVbzjFw9R7RqLYUk4YX0Hl5BZXPj/lOjpVK9Mljc5yZc0nYhV78tk54W9i0fUERhWQIDAQAB
-----END PUBLIC KEY-----"""

        private val LOGIN_HTML = """
            <html><body>
            <input type="hidden" name="__VIEWSTATE" value="VS_LOGIN_PAGE" />
            <input type="hidden" name="__VIEWSTATEGENERATOR" value="C2EE9ABB" />
            <textarea id="publicKeytxt" name="publicKeytxt">$TEST_PUBLIC_KEY</textarea>
            </body></html>
        """.trimIndent()

        private val RESERVATION_HTML = """
            <html><body>
            <form method="post" action="./Reservation.aspx" id="MainForm">
                <input type="hidden" name="__VIEWSTATE" value="VS_VALID_MENU" />
                <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                <span id="cphMain_titleBoxValue">کاربر: سارا احمدی - 403100999</span>
                <span id="cphMain_lblCreditValue">اعتبار شما: ۴۲۰,۰۰۰ ریال</span>
                <span id="cphMain_lblWeekDate">۱۴۰۵/۰۹/۰۱ الی ۱۴۰۵/۰۹/۰۷</span>
                <table id="cphMain_grdReservationLunch"><tr><td>منو</td></tr></table>
            </form>
            </body></html>
        """.trimIndent()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("test_secure_prefs_session_vm", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("test_secure_session_store", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("cullinan_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        server = MockWebServer()
        server.start()
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCustomBaseUrl(server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.resetCustomBaseUrl()
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun fakePrefsFactory() = UserPreferences.SecurePrefsFactory { ctx ->
        ctx.getSharedPreferences("test_secure_prefs_session_vm", Context.MODE_PRIVATE)
    }

    private fun fakeSessionStoreFactory() = EncryptedSessionStore.SecurePrefsFactory { ctx ->
        ctx.getSharedPreferences("test_secure_session_store", Context.MODE_PRIVATE)
    }

    private fun failingSessionStoreFactory() = EncryptedSessionStore.SecurePrefsFactory {
        throw GeneralSecurityException("Simulated KeyStore unavailable")
    }

    private fun createViewModel(
        prefs: UserPreferences,
        sessionStore: EncryptedSessionStore,
        canBiometric: Boolean = true
    ): AuthViewModel = AuthViewModel(
        application = context,
        authRepository = AuthRepository(),
        userPrefs = prefs,
        biometricCapabilityChecker = BiometricCapabilityChecker { canBiometric },
        sessionStore = sessionStore
    )

    @Test
    fun encryptedSessionStoreFailsClosedWithoutPlaintextFallback() {
        val store = EncryptedSessionStore(context, failingSessionStoreFactory())
        assertFalse(store.isAvailable)
        assertFalse(store.hasRestorableSession())

        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("MUST_NOT_BE_WRITTEN_PLAINTEXT")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        store.persistAuthenticatedSession(
            cookies = listOf(cookie),
            meta = PersistedSessionMeta(username = "403100123")
        )

        assertFalse(store.hasRestorableSession())
        assertTrue(store.loadCookies().isEmpty())
    }

    @Test
    fun persistentSessionRestoresAcrossColdRestartEvenWhenRememberMeIsDisabled() = runTest {
        val prefs = UserPreferences(context, fakePrefsFactory())
        prefs.rememberMe = false

        val store1 = EncryptedSessionStore(context, fakeSessionStoreFactory())

        // 1. Fresh startup without session -> fetches Login.aspx
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Set-Cookie", "ASP.NET_SessionId=SESSION_REMEMBER_OFF; path=/; HttpOnly")
                .setBody(LOGIN_HTML)
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        )

        val vm1 = createViewModel(prefs, store1)
        assertTrue(vm1.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        assertEquals(2, server.requestCount)
        repeat(2) { server.takeRequest() }

        // 2. User logs in with rememberMe = false
        vm1.onUsernameChange("403100999")
        vm1.onPasswordChange("MySecretPassword")
        vm1.onCaptchaChange("4321")
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Master/Default.aspx")
        )

        var loggedInSession: UserSession? = null
        vm1.login { loggedInSession = it }
        assertTrue(loggedInSession?.isLoggedIn == true)
        assertFalse("RememberMe must stay disabled", prefs.hasSavedCredentials())
        assertTrue("Session must be persisted independently of RememberMe", store1.hasRestorableSession())
        server.takeRequest()

        // 3. Simulate process death & cold restart: clear in-memory singletons, instantiate new store + ViewModel
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.masterPageTracker.clear("process_killed")

        val restartedStore = EncryptedSessionStore(context, fakeSessionStoreFactory())
        val restartedPrefs = UserPreferences(context, fakePrefsFactory())
        assertFalse(restartedPrefs.hasSavedCredentials())

        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm2 = createViewModel(restartedPrefs, restartedStore)

        val state = vm2.sessionRestoreState.value
        assertTrue("Expected Restored state, got $state", state is SessionRestoreState.Restored)
        val restored = (state as SessionRestoreState.Restored).session
        assertEquals("سارا احمدی", restored.studentName)
        assertEquals("403100999", restored.studentNumber)

        // Verify ONLY Reservation.aspx validation ran (NO Login.aspx request!)
        assertEquals(1, server.requestCount)
        val validateReq = server.takeRequest()
        assertEquals("/Reservation/Reservation.aspx", validateReq.path)
        assertTrue(validateReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=SESSION_REMEMBER_OFF") == true)
    }

    @Test
    fun biometricLockGatesValidSessionRestoreUntilFingerprintConfirmedAndSkipsExpiredSession() = runTest {
        val prefs = UserPreferences(context, fakePrefsFactory())
        prefs.isBiometricLockEnabled = true

        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("BIO_GATED_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(
            cookies = listOf(cookie),
            meta = PersistedSessionMeta(username = "403100999", studentName = "سارا احمدی", studentNumber = "403100999")
        )

        // 1. Server validates session -> ViewModel must gate behind BiometricRequired
        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm = createViewModel(prefs, store, canBiometric = true)

        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.BiometricRequired)

        // Cancelling biometric MUST NOT unlock active session
        vm.authenticateSessionRestoreWithBiometrics(
            BiometricAuthenticator { _, _, _, _, onCancelled -> onCancelled() }
        )
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.BiometricRequired)

        // Failing biometric MUST NOT unlock active session
        vm.authenticateSessionRestoreWithBiometrics(
            BiometricAuthenticator { _, _, _, onError, _ -> onError("اثر انگشت مطابقت نداشت") }
        )
        val failedGate = vm.sessionRestoreState.value as SessionRestoreState.BiometricRequired
        assertEquals("اثر انگشت مطابقت نداشت", failedGate.errorMessage)

        // Successful biometric unlocks session cleanly
        vm.authenticateSessionRestoreWithBiometrics(
            BiometricAuthenticator { _, _, onSuccess, _, _ -> onSuccess() }
        )
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.Restored)

        // 2. If biometric lock is ON but device security is unavailable -> fail closed!
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vmUnavailable = createViewModel(prefs, store, canBiometric = false)
        val unavailableGate = vmUnavailable.sessionRestoreState.value as SessionRestoreState.BiometricRequired
        assertTrue(unavailableGate.isDeviceSecurityUnavailable)
        vmUnavailable.authenticateSessionRestoreWithBiometrics(
            BiometricAuthenticator { _, _, onSuccess, _, _ -> onSuccess() }
        )
        assertTrue(vmUnavailable.sessionRestoreState.value is SessionRestoreState.BiometricRequired)

        // 3. If server says session EXPIRED, do NOT prompt biometric -> purge and open LoginScreen directly
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/Login.aspx"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        val vmExpired = createViewModel(prefs, store, canBiometric = true)
        assertTrue(vmExpired.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        assertFalse(store.hasRestorableSession())
    }

    @Test
    fun networkErrorOffersRetryAndAbandonUiActionsWhilePreservingCookies() = runTest {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("RETRY_SURVIVING_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(listOf(cookie), PersistedSessionMeta(username = "403100999"))

        // Initial check hits 503
        server.enqueue(MockResponse().setResponseCode(503).setBody("Unavailable"))
        val vm = createViewModel(prefs, store)
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.NetworkError)
        assertTrue("Cookies must remain persisted on network error", store.hasRestorableSession())

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                SessionRestoreScreenContent(
                    restoreState = vm.sessionRestoreState.value,
                    isCompatibilityModeActive = false,
                    onRetryRestore = { vm.retrySessionRestore() },
                    onAbandonAndGoToLogin = { vm.abandonRestoreAndGoToLogin() },
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("session_restore_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_retry_button").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_abandon_session_button").assertIsDisplayed()

        // Retry succeeds when server recovers
        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        composeRule.onNodeWithTag("restore_retry_button").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.Restored)

        // Calling abandon clears persisted session and transitions to RequiresLogin
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        vm.abandonRestoreAndGoToLogin()
        assertFalse(store.hasRestorableSession())
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
    }

    @Test
    fun logoutPurgesPersistedSessionSoNextColdRestartStartsAtLogin() = runTest {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("LOGOUT_PURGE_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(listOf(cookie), PersistedSessionMeta(username = "403100999"))

        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm = createViewModel(prefs, store)
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.Restored)
        server.takeRequest()

        // Logout clears store and fetches fresh Login.aspx
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        vm.onLogout()
        assertFalse(store.hasRestorableSession())
        assertTrue(store.loadCookies().isEmpty())
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        server.takeRequest()
        server.takeRequest()

        // Cold restart after logout goes straight to Login.aspx without checking Reservation.aspx
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        val restartedStore = EncryptedSessionStore(context, fakeSessionStoreFactory())
        assertFalse(restartedStore.hasRestorableSession())

        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        val vmAfterRestart = createViewModel(prefs, restartedStore)
        assertTrue(vmAfterRestart.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        val firstReq = server.takeRequest()
        assertEquals("/Login.aspx", firstReq.path)
    }
}
