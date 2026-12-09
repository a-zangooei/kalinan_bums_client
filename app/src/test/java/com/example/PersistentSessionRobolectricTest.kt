package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.local.UserPreferences
import com.example.data.model.UserSession
import com.example.data.network.CullinanHttpClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.LogoutStrategy
import com.example.data.security.BiometricAuthenticator
import com.example.data.security.BiometricCapabilityChecker
import com.example.ui.screens.LoginScreenContent
import com.example.ui.screens.SessionRestoreScreenContent
import com.example.ui.theme.CullinanTheme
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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PersistentSessionRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var testSessionMutex: Mutex
    private lateinit var viewModelStore: ViewModelStore
    private val vmCounter = java.util.concurrent.atomic.AtomicInteger(0)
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
                <input type="hidden" name="__VIEWSTATEGENERATOR" value="3ED98A75" />
                <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                <span id="cphMain_titleBoxValue">کاربر: سارا احمدی - 403100999</span>
                <span id="cphMain_lblCreditValue">اعتبار شما: ۴۲۰,۰۰۰ ریال</span>
                <span id="cphMain_lblWeekDate">۱۴۰۵/۰۹/۰۱ الی ۱۴۰۵/۰۹/۰۷</span>
                <table id="cphMain_grdReservationLunch"><tr><td>منو</td></tr></table>
            </form>
            </body></html>
        """.trimIndent()

        private val UNREAD_MESSAGES_HTML = """
            <html><body>
            <form method="post" action="./MyMessage.aspx" id="MainForm">
                <input type="hidden" name="__VIEWSTATE" value="VS_MESSAGES" />
                <input type="hidden" name="__VIEWSTATEGENERATOR" value="3ED98A75" />
                <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                <span id="cphMain_titleBoxValue">کاربر: سارا احمدی - 403100999</span>
                <table id="cphMain_grdContent">
                    <tr>
                        <td>1</td><td>اطلاعیه سامانه</td>
                        <td><input type="image" name="ctl00${'$'}cphMain${'$'}grdContent${'$'}ctl02${'$'}imgbtnMessageText" /></td>
                        <td>1405/09/01</td><td>09:00</td>
                        <td><img src="../Images/MsgClose.png" /></td><td>-</td><td>-</td>
                    </tr>
                </table>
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
        testSessionMutex = Mutex()
        viewModelStore = ViewModelStore()
        CullinanHttpClient.setCompatibilityMode(false)
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCustomBaseUrl(server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        CullinanHttpClient.client.dispatcher.cancelAll()
        CullinanHttpClient.fallbackClient.dispatcher.cancelAll()
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCompatibilityMode(false)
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
    ): AuthViewModel = ViewModelProvider(
        viewModelStore,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthViewModel(
                application = context,
                authRepository = AuthRepository(sessionMutex = testSessionMutex),
                userPrefs = prefs,
                biometricCapabilityChecker = BiometricCapabilityChecker { canBiometric },
                sessionStore = sessionStore
            ) as T
        }
    )["persistent_vm_${vmCounter.incrementAndGet()}", AuthViewModel::class.java]

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(10)
        }
        val mutexLocked = CullinanHttpClient.portalSessionMutex.isLocked
        val compat = CullinanHttpClient.isCompatibilityModeActive.value
        val baseUrl = CullinanHttpClient.BASE_URL
        val recentOps = com.example.data.logger.AppLogger.recentEntries.value
            .takeLast(5)
            .joinToString(" | ") { "${it.component}.${it.operation}:${it.message}" }
        assertTrue(
            "Condition timed out after ${timeoutMs}ms (reqCount=${server.requestCount}, mutexLocked=$mutexLocked, compat=$compat, baseUrl=$baseUrl, logs=[$recentOps])",
            predicate()
        )
    }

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
    fun persistentSessionRestoresAcrossColdRestartEvenWhenRememberMeIsDisabled() {
        val prefs = UserPreferences(context, fakePrefsFactory())
        prefs.rememberMe = false

        val store1 = EncryptedSessionStore(context, fakeSessionStoreFactory())

        // 1. Fresh startup without session -> fetches Login.aspx + Captcha.ashx on Dispatchers.IO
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
        awaitCondition {
            vm1.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm1.isLoading.value &&
                vm1.pageState.value.publicKeyPem.isNotBlank() &&
                server.requestCount == 2
        }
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
        awaitCondition { loggedInSession != null && !vm1.isLoading.value }

        assertTrue(loggedInSession?.isLoggedIn == true)
        assertFalse("RememberMe must stay disabled", prefs.hasSavedCredentials())
        assertTrue("Session must be persisted independently of RememberMe", store1.hasRestorableSession())
        server.takeRequest()
        val requestsBeforeRestart = server.requestCount

        // 3. Simulate process death & cold restart: clear in-memory singletons, instantiate new store + ViewModel
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.masterPageTracker.clear("process_killed")

        val restartedStore = EncryptedSessionStore(context, fakeSessionStoreFactory())
        val restartedPrefs = UserPreferences(context, fakePrefsFactory())
        assertFalse(restartedPrefs.hasSavedCredentials())

        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm2 = createViewModel(restartedPrefs, restartedStore)

        awaitCondition { vm2.sessionRestoreState.value !is SessionRestoreState.Checking }
        val state = vm2.sessionRestoreState.value
        assertTrue("Expected Restored state, got $state", state is SessionRestoreState.Restored)
        val restored = (state as SessionRestoreState.Restored).session
        assertEquals("سارا احمدی", restored.studentName)
        assertEquals("403100999", restored.studentNumber)

        // Verify ONLY Reservation.aspx validation ran after restart (NO Login.aspx request!)
        assertEquals(requestsBeforeRestart + 1, server.requestCount)
        val validateReq = server.takeRequest()
        assertEquals("/Reservation/Reservation.aspx", validateReq.path)
        assertTrue(validateReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=SESSION_REMEMBER_OFF") == true)
    }

    @Test
    fun biometricLockGatesValidSessionRestoreUntilFingerprintConfirmedAndSkipsExpiredSession() {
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
        awaitCondition { vm.sessionRestoreState.value !is SessionRestoreState.Checking }

        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.BiometricRequired)
        server.takeRequest()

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
        awaitCondition { vmUnavailable.sessionRestoreState.value !is SessionRestoreState.Checking }

        val unavailableGate = vmUnavailable.sessionRestoreState.value as SessionRestoreState.BiometricRequired
        assertTrue(unavailableGate.isDeviceSecurityUnavailable)
        server.takeRequest()
        vmUnavailable.authenticateSessionRestoreWithBiometrics(
            BiometricAuthenticator { _, _, onSuccess, _, _ -> onSuccess() }
        )
        assertTrue(vmUnavailable.sessionRestoreState.value is SessionRestoreState.BiometricRequired)

        // 3. If server says session EXPIRED, do NOT prompt biometric -> purge and open LoginScreen directly
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        val requestsBeforeExpiredCheck = server.requestCount
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/Login.aspx"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        val vmExpired = createViewModel(prefs, store, canBiometric = true)
        awaitCondition {
            vmExpired.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vmExpired.isLoading.value &&
                vmExpired.pageState.value.publicKeyPem.isNotBlank() &&
                server.requestCount >= requestsBeforeExpiredCheck + 3
        }
        val expiredState = vmExpired.sessionRestoreState.value as SessionRestoreState.RequiresLogin
        assertFalse(expiredState.noticeMessage.isNullOrBlank())
        assertFalse(store.hasRestorableSession())
    }

    @Test
    fun networkErrorOffersRetryAndAbandonUiActionsWhilePreservingCookies() {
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
        awaitCondition { vm.sessionRestoreState.value !is SessionRestoreState.Checking }
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.NetworkError)
        assertTrue("Cookies must remain persisted on network error", store.hasRestorableSession())
        server.takeRequest()

        composeRule.setContent {
            val restoreState by vm.sessionRestoreState.collectAsState()
            CullinanTheme(darkTheme = false) {
                SessionRestoreScreenContent(
                    restoreState = restoreState,
                    isCompatibilityModeActive = false,
                    onRetryRestore = { vm.retrySessionRestore() },
                    onAbandonAndGoToLogin = { vm.abandonRestoreAndGoToLogin() },
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("session_restore_error_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_retry_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_abandon_session_button").performScrollTo().assertIsDisplayed()

        // Retry succeeds when server recovers and updates Compose UI reactively
        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        composeRule.onNodeWithTag("restore_retry_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.sessionRestoreState.value is SessionRestoreState.Restored
        }
        composeRule.waitForIdle()
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.Restored)
        composeRule.onNodeWithTag("session_restore_error_card").assertDoesNotExist()
        server.takeRequest()

        // Calling abandon clears persisted session and transitions to RequiresLogin
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        vm.abandonRestoreAndGoToLogin()
        awaitCondition {
            vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm.isLoading.value &&
                vm.pageState.value.publicKeyPem.isNotBlank()
        }
        assertFalse(store.hasRestorableSession())
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
    }

    @Test
    fun logoutPurgesPersistedSessionSoNextColdRestartStartsAtLogin() {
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
        awaitCondition { vm.sessionRestoreState.value !is SessionRestoreState.Checking }
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.Restored)
        server.takeRequest()

        // Logout clears store and fetches fresh Login.aspx
        val requestsBeforeLogout = server.requestCount
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        vm.onLogout()
        awaitCondition {
            vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm.isLoading.value &&
                vm.pageState.value.publicKeyPem.isNotBlank() &&
                server.requestCount >= requestsBeforeLogout + 2
        }
        assertFalse(store.hasRestorableSession())
        assertTrue(store.loadCookies().isEmpty())
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        server.takeRequest()
        server.takeRequest()

        // Cold restart after logout goes straight to Login.aspx without checking Reservation.aspx
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        val restartedStore = EncryptedSessionStore(context, fakeSessionStoreFactory())
        assertFalse(restartedStore.hasRestorableSession())

        val requestsBeforeRestart = server.requestCount
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        val vmAfterRestart = createViewModel(prefs, restartedStore)
        awaitCondition {
            vmAfterRestart.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vmAfterRestart.isLoading.value &&
                vmAfterRestart.pageState.value.publicKeyPem.isNotBlank() &&
                server.requestCount >= requestsBeforeRestart + 2
        }
        assertTrue(vmAfterRestart.sessionRestoreState.value is SessionRestoreState.RequiresLogin)
        val firstReq = server.takeRequest()
        assertEquals("/Login.aspx", firstReq.path)
    }

    @Test
    fun processDeathRestorePersistsRotatedCookieAndUnreadRedirectAcrossSecondRestart() {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val initialCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("INITIAL_SID_001")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()

        val store1 = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store1.persistAuthenticatedSession(
            cookies = listOf(initialCookie),
            meta = PersistedSessionMeta(username = "403100999")
        )

        // 1st cold start: Reservation redirects to MyMessage.aspx AND server rotates session cookie
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/MyCullinan/MyMessage.aspx")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Set-Cookie", "ASP.NET_SessionId=ROTATED_SID_002; path=/; HttpOnly")
                .setBody(UNREAD_MESSAGES_HTML)
        )

        val vm1 = createViewModel(prefs, store1)
        awaitCondition { vm1.sessionRestoreState.value !is SessionRestoreState.Checking }
        val state1 = vm1.sessionRestoreState.value
        assertTrue("Expected Restored state, got $state1", state1 is SessionRestoreState.Restored)
        val session1 = (state1 as SessionRestoreState.Restored).session
        assertTrue(session1.hasUnreadMessages)
        assertEquals("سارا احمدی", session1.studentName)
        repeat(2) { server.takeRequest() }

        // 2nd process death: restarted store MUST send ROTATED_SID_002 (never INITIAL_SID_001)
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.masterPageTracker.clear("second_process_death")
        val store2 = EncryptedSessionStore(context, fakeSessionStoreFactory())
        assertTrue(store2.hasRestorableSession())
        assertEquals(
            "ROTATED_SID_002",
            store2.loadCookies().firstOrNull { it.name == "ASP.NET_SessionId" }?.value
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm2 = createViewModel(prefs, store2)
        awaitCondition { vm2.sessionRestoreState.value !is SessionRestoreState.Checking }
        assertTrue(vm2.sessionRestoreState.value is SessionRestoreState.Restored)

        val probeReq = server.takeRequest()
        assertEquals("/Reservation/Reservation.aspx", probeReq.path)
        assertTrue(probeReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=ROTATED_SID_002") == true)
    }

    @Test
    fun networkDisconnectAndAbandonButtonViaComposeUiClearsCookiesAndNavigatesToLogin() {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("DISCONNECT_PRESERVED_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(listOf(cookie), PersistedSessionMeta(username = "403100999"))

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val vm = createViewModel(prefs, store)
        awaitCondition { vm.sessionRestoreState.value !is SessionRestoreState.Checking }

        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.NetworkError)
        assertTrue("Disconnect must preserve persisted session cookies", store.hasRestorableSession())
        server.takeRequest()

        composeRule.setContent {
            val restoreState by vm.sessionRestoreState.collectAsState()
            CullinanTheme(darkTheme = false) {
                SessionRestoreScreenContent(
                    restoreState = restoreState,
                    isCompatibilityModeActive = false,
                    onRetryRestore = { vm.retrySessionRestore() },
                    onAbandonAndGoToLogin = { vm.abandonRestoreAndGoToLogin() },
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("session_restore_error_card").performScrollTo().assertIsDisplayed()

        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        composeRule.onNodeWithTag("restore_abandon_session_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm.isLoading.value &&
                vm.pageState.value.publicKeyPem.isNotBlank()
        }
        composeRule.waitForIdle()

        assertFalse(store.hasRestorableSession())
        assertTrue(store.loadCookies().isEmpty())
    }

    @Test
    fun biometricGateComposeUiHandlesFailedAttemptAndUnlocksOnConfirmation() {
        val prefs = UserPreferences(context, fakePrefsFactory())
        prefs.isBiometricLockEnabled = true

        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("BIO_UI_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(
            cookies = listOf(cookie),
            meta = PersistedSessionMeta(username = "403100999", studentName = "سارا احمدی", studentNumber = "403100999")
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm = createViewModel(prefs, store, canBiometric = true)
        awaitCondition { vm.sessionRestoreState.value is SessionRestoreState.BiometricRequired }
        server.takeRequest()

        var nextAuthenticator = BiometricAuthenticator { _, _, _, onError, _ ->
            onError("اثر انگشت تایید نشد")
        }

        composeRule.setContent {
            val restoreState by vm.sessionRestoreState.collectAsState()
            CullinanTheme(darkTheme = false) {
                SessionRestoreScreenContent(
                    restoreState = restoreState,
                    isCompatibilityModeActive = false,
                    onRetryRestore = { vm.retrySessionRestore() },
                    onAbandonAndGoToLogin = { vm.abandonRestoreAndGoToLogin() },
                    onTriggerBiometricClick = {
                        vm.authenticateSessionRestoreWithBiometrics(nextAuthenticator)
                    },
                    onOpenDeviceSecuritySettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("session_restore_biometric_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_biometric_button").performScrollTo().assertIsDisplayed()

        // First click fails biometric -> card stays displayed with error message
        composeRule.onNodeWithTag("restore_biometric_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("اثر انگشت تایید نشد").performScrollTo().assertIsDisplayed()
        assertTrue(vm.sessionRestoreState.value is SessionRestoreState.BiometricRequired)

        // Second click succeeds -> unlocks into Restored state and dismisses gate card
        nextAuthenticator = BiometricAuthenticator { _, _, onSuccess, _, _ -> onSuccess() }
        composeRule.onNodeWithTag("restore_biometric_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.sessionRestoreState.value is SessionRestoreState.Restored
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("session_restore_biometric_card").assertDoesNotExist()
    }

    @Test
    fun realServerLogoutFromRestoredSessionClearsServerMasterStateAndEncryptedStore() = runBlocking {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("FULL_LOGOUT_FLOW_SID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(
            cookies = listOf(cookie),
            meta = PersistedSessionMeta(username = "403100999", studentName = "سارا احمدی", studentNumber = "403100999")
        )

        // 1. Restore session from server (populates MasterPageTracker + validates cookie)
        server.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val vm = createViewModel(prefs, store)
        awaitCondition { vm.sessionRestoreState.value is SessionRestoreState.Restored }
        assertNotNull(CullinanHttpClient.masterPageTracker.currentState())
        server.takeRequest()

        // 2. Execute server logout POST -> 302 Login.aspx
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/Login.aspx"))
        val logoutOutcome = AuthRepository(sessionMutex = testSessionMutex).logoutDetailed()
        assertTrue(logoutOutcome.serverConfirmed)
        assertEquals(LogoutStrategy.DIRECT_PAGE_STATE, logoutOutcome.strategy)
        val logoutPostReq = server.takeRequest()
        assertEquals("POST", logoutPostReq.method)
        assertTrue(logoutPostReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=FULL_LOGOUT_FLOW_SID") == true)
        assertNull(CullinanHttpClient.masterPageTracker.currentState())

        // 3. Complete local ViewModel logout purge & fetch fresh pre-login page
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Set-Cookie", "ASP.NET_SessionId=FRESH_ANON_SID; path=/").setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))
        vm.onLogout()
        awaitCondition {
            vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm.isLoading.value &&
                vm.pageState.value.publicKeyPem.isNotBlank()
        }
        assertFalse("Persisted session must stay cleared even after pre-login Login.aspx fetch", store.hasRestorableSession())
        assertTrue(store.loadCookies().isEmpty())
    }

    @Test
    fun expiredSessionShowsTemporaryNoticeWithoutRefreshOrRetryButton() {
        val prefs = UserPreferences(context, fakePrefsFactory())
        val baseUrl = server.url("/").toString().toHttpUrl()
        val cookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("EXPIRED_SESSION_ID")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .build()

        val store = EncryptedSessionStore(context, fakeSessionStoreFactory())
        store.persistAuthenticatedSession(
            cookies = listOf(cookie),
            meta = PersistedSessionMeta(username = "403100999")
        )

        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/Login.aspx"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(LOGIN_HTML))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA"))

        val vm = createViewModel(prefs, store)
        awaitCondition {
            vm.sessionRestoreState.value is SessionRestoreState.RequiresLogin &&
                !vm.isLoading.value &&
                vm.pageState.value.publicKeyPem.isNotBlank()
        }

        // Expired notice must NOT populate persistent errorMessage (which shows login_retry_button)
        assertNull(vm.errorMessage.value)
        assertFalse(vm.sessionNoticeMessage.value.isNullOrBlank())

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val sessionNotice by vm.sessionNoticeMessage.collectAsState()
            val errorMsg by vm.errorMessage.collectAsState()
            CullinanTheme(darkTheme = false) {
                LoginScreenContent(
                    username = "",
                    password = "",
                    passwordVisible = false,
                    captchaInput = "",
                    captchaBitmap = null,
                    rememberMe = false,
                    isEncryptionAvailable = true,
                    requiresBiometricUnlock = false,
                    biometricUnavailableWhileLocked = false,
                    canQuickFillSavedCredentials = false,
                    isLoading = false,
                    isCaptchaRefreshing = false,
                    errorMessage = errorMsg,
                    isCompatibilityModeActive = false,
                    onOpenSettings = null,
                    onOpenDeviceSecuritySettings = {},
                    onClearLockedSavedCredentials = {},
                    onRetryConnection = {},
                    onBiometricUnlockClick = {},
                    onQuickFillSavedCredentials = {},
                    onUsernameChange = {},
                    onPasswordChange = {},
                    onTogglePasswordVisibility = {},
                    onCaptchaChange = {},
                    onRefreshCaptcha = {},
                    onToggleRememberMe = {},
                    onSubmitLogin = {},
                    sessionNoticeMessage = sessionNotice,
                    onDismissSessionNotice = { vm.clearSessionNotice() }
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_session_expired_notice")
            .assertIsDisplayed()
            .assertTextContains("منقضی", substring = true)
        composeRule.onNodeWithTag("login_error_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("login_retry_button").assertDoesNotExist()

        // Advance past SnackbarDuration.Short (4000ms) -> notice disappears automatically
        composeRule.mainClock.advanceTimeBy(4_500L)
        composeRule.waitForIdle()

        assertNull(vm.sessionNoticeMessage.value)
        composeRule.onNodeWithTag("login_session_expired_notice").assertDoesNotExist()
    }
}
