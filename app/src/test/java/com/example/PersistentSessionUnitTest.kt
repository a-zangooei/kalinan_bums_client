package com.example

import com.example.data.local.CookiePersistenceStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.logger.AppLogger
import com.example.data.network.CullinanHttpClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.LogoutStrategy
import com.example.data.repository.SessionValidationOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PersistentSessionUnitTest {

    companion object {
        private const val TEST_PUBLIC_KEY = """-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3pAPzCnTcX4A3p9w+10PNY5ekRthWl/3mXANELfvo6mAzNlHhHLCKfjcXMuYT0XeaPyirNZjSdjWKyasou0Bb3JqVYsJBxCMzAOLv2fCMuOvYRwGWMqfmfrD25oUzFL2BQO8YTSCz766jm8h7RNeLQsmxObAIevSeSNNSF7A3q2dX6l0hj+TgSV5oewEVKTSu1MRKggXkTq02m33vdeqNhXwzQX1bmj783kUsSq6HP3ko6CzMyMAmszJNuQZ/o0/OxpIUMWRsp4Y2fcRrWtGzVbzjFw9R7RqLYUk4YX0Hl5BZXPj/lOjpVK9Mljc5yZc0nYhV78tk54W9i0fUERhWQIDAQAB
-----END PUBLIC KEY-----"""

        private val RESERVATION_HTML = """
            <html><body>
            <form method="post" action="./Reservation.aspx" id="MainForm">
                <input type="hidden" name="__VIEWSTATE" value="VS_AUTH_VALID" />
                <input type="hidden" name="__VIEWSTATEGENERATOR" value="3ED98A75" />
                <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                <span id="cphMain_titleBoxValue">کاربر: دانشجوی نمونه - 4031001234</span>
                <span id="cphMain_lblCreditValue">اعتبار شما: ۲۵۰,۰۰۰ ریال</span>
                <span id="cphMain_lblWeekDate">۱۴۰۵/۰۹/۰۱ الی ۱۴۰۵/۰۹/۰۷</span>
                <table id="cphMain_grdReservationLunch"><tr><td>برنامه</td></tr></table>
            </form>
            </body></html>
        """.trimIndent()
    }

    private class InMemoryPersistentCookieStore : CookiePersistenceStore {
        override var isAvailable: Boolean = true
        var sessionActive: Boolean = false
        private var storedCookies: List<Cookie> = emptyList()

        override fun isPersistenceActive(): Boolean = isAvailable && sessionActive

        fun activateWith(cookies: List<Cookie>) {
            sessionActive = true
            storedCookies = cookies.toList()
        }

        override fun loadCookies(): List<Cookie> = if (isPersistenceActive()) storedCookies.toList() else emptyList()

        override fun saveCookies(cookies: List<Cookie>) {
            if (isPersistenceActive()) {
                storedCookies = cookies.toList()
            }
        }

        override fun clearCookies() {
            sessionActive = false
            storedCookies = emptyList()
        }
    }

    private lateinit var mockWebServer: MockWebServer
    private lateinit var persistentStore: InMemoryPersistentCookieStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        AppLogger.clearLogs()
        mockWebServer = MockWebServer()
        mockWebServer.start()
        persistentStore = InMemoryPersistentCookieStore()
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCustomBaseUrl(mockWebServer.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.resetCustomBaseUrl()
        mockWebServer.shutdown()
        AppLogger.clearLogs()
        Dispatchers.resetMain()
    }

    @Test
    fun preLoginFetchDoesNotPersistUnauthenticatedSessionCookies() = runBlocking {
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        val loginHtml = """
            <html><body>
                <input type="hidden" name="__VIEWSTATE" value="VS_LOGIN_1" />
                <input type="hidden" name="__VIEWSTATEGENERATOR" value="C2EE9ABB" />
                <textarea id="publicKeytxt" name="publicKeytxt">$TEST_PUBLIC_KEY</textarea>
            </body></html>
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Set-Cookie", "ASP.NET_SessionId=PRE_LOGIN_ONLY; path=/; HttpOnly")
                .setBody(loginHtml)
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        )

        val repo = AuthRepository()
        val res = repo.fetchLoginPage()
        assertTrue(res.isSuccess)
        assertFalse("Pre-login cookie must not mark persistent session active", persistentStore.isPersistenceActive())
        assertTrue("Pre-login cookies must not be persisted before login succeeds", persistentStore.loadCookies().isEmpty())
    }

    @Test
    fun persistedSessionRestoresAfterSimulatedProcessDeathWithoutCallingLoginPage() = runBlocking {
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        val loginHtml = """
            <html><body>
                <input type="hidden" name="__VIEWSTATE" value="VS_LOGIN_1" />
                <input type="hidden" name="__VIEWSTATEGENERATOR" value="C2EE9ABB" />
                <textarea id="publicKeytxt" name="publicKeytxt">$TEST_PUBLIC_KEY</textarea>
            </body></html>
        """.trimIndent()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Set-Cookie", "ASP.NET_SessionId=PERSISTED_SID_777; path=/; HttpOnly")
                .setBody(loginHtml)
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Master/Default.aspx")
        )

        val repo = AuthRepository()
        val pageState = repo.fetchLoginPage().getOrThrow()
        val loginRes = repo.login("4031001234", "secretPass", "1234", pageState)
        assertTrue(loginRes.isSuccess)

        // Simulate AuthViewModel activating persistence on confirmed login
        persistentStore.activateWith(CullinanHttpClient.cookieJar.snapshotAllCookies())
        assertEquals(3, mockWebServer.requestCount)
        repeat(3) { mockWebServer.takeRequest() }

        // Simulate Android process death / cold restart:
        // Wipe RAM MasterPageTracker & detach store cleanly without calling clearCookies on store
        CullinanHttpClient.masterPageTracker.clear("process_death")
        CullinanHttpClient.cookieJar.attachPersistentStore(null)
        assertEquals("NONE", CullinanHttpClient.cookieJar.getSessionFingerprint(mockWebServer.url("/").host))

        // Cold start re-attaches encrypted store
        CullinanHttpClient.attachSessionPersistence(persistentStore)
        val requestsBeforeRestore = mockWebServer.requestCount
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))

        val outcome = repo.validatePersistedSession(
            PersistedSessionMeta(username = "4031001234", studentNumber = "4031001234")
        )

        assertTrue("Expected Valid session outcome, got $outcome", outcome is SessionValidationOutcome.Valid)
        val validSession = (outcome as SessionValidationOutcome.Valid).session
        assertTrue(validSession.isLoggedIn)
        assertEquals("4031001234", validSession.studentNumber)
        assertEquals("دانشجوی نمونه", validSession.studentName)
        assertEquals("۲۵۰,۰۰۰ ریال", validSession.creditFormatted)
        assertFalse(validSession.hasUnreadMessages)
        assertFalse(validSession.hasMandatorySurvey)

        // Must send exact single validation request carrying persisted ASP.NET_SessionId and NEVER hit Login.aspx
        assertEquals(requestsBeforeRestore + 1, mockWebServer.requestCount)
        val validateReq = mockWebServer.takeRequest()
        assertEquals("/Reservation/Reservation.aspx", validateReq.path)
        assertTrue(validateReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=PERSISTED_SID_777") == true)
        assertNotNull(
            "MasterPageTracker should also be hydrated from validation HTML",
            CullinanHttpClient.masterPageTracker.currentState()
        )
    }

    @Test
    fun validatePersistedSessionExtractsUnreadMessagesAndMandatorySurveyFlags() = runBlocking {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        val sessionCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("ACTIVE_SID_888")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()
        persistentStore.activateWith(listOf(sessionCookie))
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        // Scenario A: Redirect to MyMessage.aspx with unread message row
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/MyCullinan/MyMessage.aspx")
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html><body>
                    <form id="MainForm" action="./MyMessage.aspx">
                        <input type="hidden" name="__VIEWSTATE" value="VS_MSG" />
                        <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                        <table id="cphMain_grdContent">
                            <tr>
                                <td>1</td><td>اطلاعیه مهم</td>
                                <td><input type="image" name="ctl00${'$'}cphMain${'$'}grdContent${'$'}ctl02${'$'}imgbtnMessageText" /></td>
                                <td>1405/09/01</td><td>10:00</td>
                                <td><img src="../Images/MsgClose.png" /></td><td>-</td><td>-</td>
                            </tr>
                        </table>
                    </form>
                    </body></html>
                    """.trimIndent()
                )
        )

        val repo = AuthRepository()
        val msgOutcome = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))
        assertTrue(msgOutcome is SessionValidationOutcome.Valid)
        assertTrue((msgOutcome as SessionValidationOutcome.Valid).session.hasUnreadMessages)
        assertFalse(msgOutcome.session.hasMandatorySurvey)

        // Scenario B: Redirect to Survey_Answer.aspx
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Survey/Survey_Answer.aspx")
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    <html><body>
                    <form id="MainForm" action="./Survey_Answer.aspx">
                        <input type="hidden" name="__VIEWSTATE" value="VS_SURVEY" />
                        <a id="logout" href="javascript:__doPostBack('ctl00${'$'}logout','')">خروج</a>
                        <table id="cphMain_grdContent">
                            <tr><td><input type="image" name="ctl00${'$'}cphMain${'$'}grdContent${'$'}ctl02${'$'}imgbtnView" /></td></tr>
                        </table>
                    </form>
                    </body></html>
                    """.trimIndent()
                )
        )

        val surveyOutcome = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))
        assertTrue(surveyOutcome is SessionValidationOutcome.Valid)
        assertTrue((surveyOutcome as SessionValidationOutcome.Valid).session.hasMandatorySurvey)
    }

    @Test
    fun expiredSessionRedirectOrLoginDomPurgesPersistedCookiesCleanly() = runBlocking {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        val expiredCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("EXPIRED_SID_111")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()
        persistentStore.activateWith(listOf(expiredCookie))
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Login.aspx")
        )

        val repo = AuthRepository()
        val outcome = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))

        assertTrue("302 to Login.aspx must return Expired outcome", outcome is SessionValidationOutcome.Expired)
        assertFalse("Expired session must deactivate persistent store", persistentStore.isPersistenceActive())
        assertTrue("Expired cookies must be wiped", persistentStore.loadCookies().isEmpty())
        assertFalse(
            "Expired cookie must be removed from CookieJar",
            CullinanHttpClient.cookieJar.hasSessionCookieForUrl(baseUrl)
        )
    }

    @Test
    fun transientServerErrorOrTimeoutPreservesCookiesAndAllowsLaterRetry() = runBlocking {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        val activeCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("SURVIVING_SID_222")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()
        persistentStore.activateWith(listOf(activeCookie))
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        // 1. Server returns 503 Service Unavailable
        mockWebServer.enqueue(MockResponse().setResponseCode(503).setBody("Busy"))
        val repo = AuthRepository()
        val err503 = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))
        assertTrue(err503 is SessionValidationOutcome.NetworkOrServerError)
        assertTrue("Cookies must remain preserved after 503", persistentStore.isPersistenceActive())
        assertEquals(1, persistentStore.loadCookies().size)
        assertTrue(CullinanHttpClient.cookieJar.hasSessionCookieForUrl(baseUrl))

        // 2. Network connection drop
        mockWebServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val errIo = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))
        assertTrue(errIo is SessionValidationOutcome.NetworkOrServerError)
        assertTrue("Cookies must remain preserved after network error", persistentStore.isPersistenceActive())

        // 3. Server recovers -> Retry succeeds with same session cookie
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val retrySuccess = repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234"))
        assertTrue(retrySuccess is SessionValidationOutcome.Valid)
    }

    @Test
    fun manualLogoutClearsPersistedCookiesAndPreventsAutoRestore() = runBlocking {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        val sessionCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("LOGOUT_TARGET_SID_999")
            .hostOnlyDomain(baseUrl.host)
            .path("/")
            .httpOnly()
            .build()
        persistentStore.activateWith(listOf(sessionCookie))
        CullinanHttpClient.attachSessionPersistence(persistentStore)

        // Validate/restore session first so MasterPageTracker is populated
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(RESERVATION_HTML))
        val repo = AuthRepository()
        assertTrue(repo.validatePersistedSession(PersistedSessionMeta(username = "4031001234")) is SessionValidationOutcome.Valid)
        mockWebServer.takeRequest()

        // User initiates manual logout
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Login.aspx")
        )
        val logoutOutcome = repo.logoutDetailed()
        assertTrue(logoutOutcome.serverConfirmed)
        assertEquals(LogoutStrategy.DIRECT_PAGE_STATE, logoutOutcome.strategy)

        val logoutReq = mockWebServer.takeRequest()
        assertTrue(logoutReq.getHeader("Cookie")?.contains("ASP.NET_SessionId=LOGOUT_TARGET_SID_999") == true)

        // App executes local purge on logout completion
        CullinanHttpClient.clearLocalSession()

        assertFalse(persistentStore.isPersistenceActive())
        assertTrue(persistentStore.loadCookies().isEmpty())

        // Next startup validation must return NoSession with 0 HTTP requests
        val requestsBefore = mockWebServer.requestCount
        val postLogoutCheck = repo.validatePersistedSession(null)
        assertTrue(postLogoutCheck is SessionValidationOutcome.NoSession)
        assertEquals(requestsBefore, mockWebServer.requestCount)
    }
}
