package com.example

import com.example.data.logger.AppLogger
import com.example.data.logger.LogSanitizer
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleUncertainTimeoutException
import com.example.data.model.MandatorySurveyException
import com.example.data.model.UnreadMessagesException
import com.example.data.network.CullinanHttpClient
import com.example.data.parser.DailySaleParser
import com.example.data.parser.PageClassifier
import com.example.data.parser.ReservationHtmlParser
import com.example.data.repository.AuthRepository
import com.example.data.repository.DailySaleFormBuilder
import com.example.data.repository.DailySaleRepository
import com.example.ui.viewmodel.DailySaleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URLDecoder

@OptIn(ExperimentalCoroutinesApi::class)
class DailySaleUnitTest {

    private lateinit var mockWebServer: MockWebServer

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        AppLogger.clearLogs()
        mockWebServer = MockWebServer()
        mockWebServer.start()
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.setCustomBaseUrl(mockWebServer.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        CullinanHttpClient.clearLocalSession()
        CullinanHttpClient.resetCustomBaseUrl()
        mockWebServer.shutdown()
        AppLogger.clearLogs()
        Dispatchers.resetMain()
    }

    private fun readFixture(name: String): String {
        val file = listOf(
            File("docs/05-samples-and-fixtures/$name"),
            File("../docs/05-samples-and-fixtures/$name")
        ).firstOrNull { it.exists() }
        requireNotNull(file) { "Fixture not found: $name" }
        return file.readText(Charsets.UTF_8)
    }

    private fun decodeFormPairs(body: String): List<Pair<String, String>> {
        if (body.isBlank()) return emptyList()
        return body.split("&").mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq == -1) null
            else {
                URLDecoder.decode(part.substring(0, eq), "UTF-8") to
                    URLDecoder.decode(part.substring(eq + 1), "UTF-8")
            }
        }
    }

    private fun formBodyToString(body: okhttp3.RequestBody): String {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun parseInitialAndAllThreeDeltaFixtures() {
        val initialHtml = readFixture("DailyReservation_page_sanitized.html")
        val lockedDeltaText = readFixture("DailyReservation_goto_locked_delta_sanitized.txt")
        val unlockedDeltaText = readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt")
        val saveSuccessDeltaText = readFixture("DailyReservation_save_success_delta_sanitized.txt")

        // 1. Initial GET page
        val initialState = DailySaleParser.parseInitialPage(initialHtml)
        assertEquals("1405/09/15", initialState.dateJalali)
        assertEquals("1405/09/15", initialState.defaultTodayJalali)
        assertEquals("یکشنبه 1405/09/15", initialState.todayLabel)
        assertEquals("75B13D2C", initialState.webFormsState.viewStateGenerator)
        assertEquals(8748, initialState.webFormsState.viewState.length)
        assertFalse(initialState.lastFocusPresent)
        assertNull(initialState.alertMessage)
        assertEquals(3, initialState.windows.size)
        assertEquals("19:30:00", initialState.windows[0].startTime)
        assertEquals("23:00:00", initialState.windows[0].endTime)
        assertEquals("13:00:00", initialState.windows[1].startTime)
        assertEquals("14:20:00", initialState.windows[1].endTime)
        assertEquals("17:30:00", initialState.windows[2].startTime)
        assertEquals("20:20:00", initialState.windows[2].endTime)
        assertEquals(3, initialState.rows.size)
        assertTrue(initialState.rows.all { it.status == DailySaleRowStatus.LOCKED })
        assertEquals(-860000L, initialState.creditRialsSigned)
        assertEquals("860,000 ریال بدهکار", ReservationHtmlParser.formatCredit(initialState.creditRialsSigned))

        // 2. Locked GoToDate Delta
        val lockedDelta = com.example.data.parser.DeltaParser.parse(lockedDeltaText)
        val lockedResult = DailySaleParser.parseUpdatePanelDelta(lockedDelta, initialState)
        assertTrue(lockedResult.state.rows.all { it.status == DailySaleRowStatus.LOCKED })
        assertFalse(lockedResult.state.lastFocusPresent)
        assertNull(lockedResult.toastMessage)

        // 3. Unlocked GoToDate Delta
        val unlockedDelta = com.example.data.parser.DeltaParser.parse(unlockedDeltaText)
        val unlockedResult = DailySaleParser.parseUpdatePanelDelta(unlockedDelta, lockedResult.state)
        assertTrue(unlockedResult.state.lastFocusPresent)
        assertEquals(8620, unlockedResult.state.webFormsState.viewState.length)
        assertEquals(-500000L, unlockedResult.state.creditRialsSigned)

        val breakfast = unlockedResult.state.rows[0]
        val lunch = unlockedResult.state.rows[1]
        val dinner = unlockedResult.state.rows[2]
        assertEquals(DailySaleRowStatus.LOCKED, breakfast.status)
        assertEquals(DailySaleRowStatus.OPEN, lunch.status)
        assertEquals(DailySaleRowStatus.LOCKED, dinner.status)
        assertNull(lunch.statusTitle)
        assertEquals(3, lunch.foodOptions.size)
        assertEquals("10001", lunch.selectedFoodId)
        assertEquals(360000L, lunch.foodOptions[0].priceRials)
        assertFalse(lunch.foodOptions[0].isHalfPortion)
        assertEquals("10003", lunch.foodOptions[2].id)
        assertEquals(180000L, lunch.foodOptions[2].priceRials)
        assertTrue(lunch.foodOptions[2].isHalfPortion)

        // 4. Save Success Delta
        val saveDelta = com.example.data.parser.DeltaParser.parse(saveSuccessDeltaText)
        val saveResult = DailySaleParser.parseUpdatePanelDelta(saveDelta, unlockedResult.state)
        assertEquals("success", saveResult.toastType)
        assertEquals("خرید روزفروش با موفقیت انجام شد", saveResult.toastMessage)
        assertEquals("عملیات موفق!", saveResult.toastTitle)
        assertEquals(-860000L, saveResult.state.creditRialsSigned)
        assertEquals(8832, saveResult.state.webFormsState.viewState.length)
        val savedLunch = saveResult.state.rows[1]
        assertEquals(DailySaleRowStatus.PURCHASED, savedLunch.status)
        assertEquals(360000L, savedLunch.buyAmountRials)
        assertEquals("رزرو شده، خورده نشده، غیرفعال", savedLunch.statusTitle)
    }

    @Test
    fun parseFreeAndNegativeFormats() {
        assertEquals(-860000L, DailySaleParser.parseSignedCreditRials("اعتبار شما: 860,000- ریال"))
        assertEquals(-120000L, DailySaleParser.parseSignedCreditRials("-120,000 ریال"))
        assertEquals(450000L, DailySaleParser.parseSignedCreditRials("اعتبار شما: 450,000 ریال"))
        assertEquals("رایگان", ReservationHtmlParser.formatRials(0L))
        assertEquals("860,000 ریال بدهکار", ReservationHtmlParser.formatCredit(-860000L))
    }

    @Test
    fun formBuilderMatches19FieldGoToDateAnd20FieldSaveProtocols() {
        val initialState = DailySaleParser.parseInitialPage(readFixture("DailyReservation_page_sanitized.html"))
        val goToBody = DailySaleFormBuilder.buildGoToDateBody("1405/09/15", initialState)
        val goToPairs = decodeFormPairs(formBodyToString(goToBody))
        assertEquals(19, goToPairs.size)
        val goToMap = goToPairs.toMap()
        assertEquals("ctl00\$UpdatePanel1|ctl00\$cphMain\$imgbtnGoToDate", goToMap["ctl00\$ScriptManager"])
        assertEquals("1405/09/15", goToMap["ctl00\$cphMain\$txtDate"])
        assertEquals("-1", goToMap["ctl00\$cphMain\$grdDailyReservation\$ctl02\$drpSelf"])
        assertEquals("1", goToMap["ctl00\$cphMain\$grdDailyReservation\$ctl03\$drpSelf"])
        assertEquals("-1", goToMap["ctl00\$cphMain\$grdDailyReservation\$ctl04\$drpFood"])
        assertFalse(goToMap.containsKey("ctl00\$cphMain\$grdDailyReservation\$ctl03\$chkReserve"))
        assertFalse(goToMap.containsKey("__LASTFOCUS"))
        assertEquals("18", goToMap["ctl00\$cphMain\$imgbtnGoToDate.x"])
        assertEquals("12", goToMap["ctl00\$cphMain\$imgbtnGoToDate.y"])

        // Unlocked state -> 20-field btnSave body
        val unlockedDelta = com.example.data.parser.DeltaParser.parse(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt"))
        val unlockedState = DailySaleParser.parseUpdatePanelDelta(unlockedDelta, initialState).state
        val saveBody = DailySaleFormBuilder.buildSaveBody(DailySaleMeal.LUNCH, unlockedState)
        val savePairs = decodeFormPairs(formBodyToString(saveBody))
        assertEquals(20, savePairs.size)
        val saveMap = savePairs.toMap()
        assertEquals("ctl00\$UpdatePanel1|ctl00\$cphMain\$btnSave", saveMap["ctl00\$ScriptManager"])
        assertEquals("on", saveMap["ctl00\$cphMain\$grdDailyReservation\$ctl03\$chkReserve"])
        assertFalse(saveMap.containsKey("ctl00\$cphMain\$grdDailyReservation\$ctl02\$chkReserve"))
        assertFalse(saveMap.containsKey("ctl00\$cphMain\$grdDailyReservation\$ctl04\$chkReserve"))
        assertTrue(saveMap.containsKey("__LASTFOCUS"))
        assertEquals("", saveMap["__LASTFOCUS"])
        assertEquals("ذخیره", saveMap["ctl00\$cphMain\$btnSave"])
        assertFalse(saveMap.containsKey("ctl00\$cphMain\$imgbtnGoToDate.x"))
    }

    @Test
    fun pageClassifierAndLogSanitizerProtectDailySaleData() {
        val initialHtml = readFixture("DailyReservation_page_sanitized.html")
        val classification = PageClassifier.classify(
            html = initialHtml,
            httpStatusCode = 200,
            finalUrl = "https://jeton.bums.ac.ir/Reservation/DailyReservation.aspx"
        )
        assertEquals(PageClassifier.TYPE_DAILY_RESERVATION, classification.pageType)

        val rawLog = "ctl00\$cphMain\$grdDailyReservation\$ctl03\$chkReserve=on&" +
            "ctl00\$cphMain\$grdDailyReservation\$ctl03\$drpFood=10001&" +
            "ctl00\$cphMain\$grdDailyReservation\$ctl03\$drpSelf=1&" +
            "اعتبار شما: 860,000- ریال"
        val sanitized = LogSanitizer.sanitizeText(rawLog)
        assertFalse(sanitized.contains("10001"))
        assertFalse(sanitized.contains("860,000-"))
        assertTrue(sanitized.contains("[REDACTED_DAILY_SALE]"))
        assertTrue(sanitized.contains("[REDACTED_CREDIT]"))
    }

    @Test
    fun mockWebServerEndToEndFlowAndDynamicLogoutWithoutDiskSnapshot() = runBlocking {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        CullinanHttpClient.cookieJar.saveFromResponse(
            baseUrl,
            listOf(Cookie.Builder().name("ASP.NET_SessionId").value("test-sid-123").domain(baseUrl.host).path("/").build())
        )

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_page_sanitized.html")))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_goto_locked_delta_sanitized.txt")))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt")))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_save_success_delta_sanitized.txt")))
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/Login.aspx")
                .addHeader("Set-Cookie", "ASP.NET_SessionId=; path=/")
        )

        val repo = DailySaleRepository()
        val initial = repo.openPage().getOrThrow()
        val locked = repo.refreshDate("1405/09/15", initial).getOrThrow()
        assertTrue(locked.state.rows.all { it.status == DailySaleRowStatus.LOCKED })

        val unlocked = repo.refreshDate("1405/09/15", locked.state).getOrThrow()
        val openLunch = unlocked.state.rows.first { it.meal == DailySaleMeal.LUNCH }
        assertEquals(DailySaleRowStatus.OPEN, openLunch.status)

        val outcome = repo.purchaseMeal(openLunch, unlocked.state).getOrThrow()
        assertTrue(outcome.isSuccess)
        assertEquals("خرید روزفروش با موفقیت انجام شد", outcome.toastMessage)
        assertEquals(-860000L, outcome.updatedState.creditRialsSigned)
        assertEquals(8832, outcome.updatedState.webFormsState.viewState.length)

        // Verify disk snapshots NEVER persisted DailyReservation.aspx content and logs contain no PII/credit/foods
        val allLogStrings = AppLogger.recentEntries.value.joinToString("\n") { it.message + " " + (it.http?.url ?: "") }
        assertFalse("Food name must never appear in logs", allLogStrings.contains("غذای نمونه"))
        assertFalse("Self name must never appear in logs", allLogStrings.contains("سلف نمونه"))
        assertFalse("Credit balance must never appear in logs", allLogStrings.contains("860,000-"))
        assertTrue(
            "No DailyReservation disk snapshots should be saved",
            AppLogger.pageSnapshots.value.none { it.url.contains("DailyReservation", ignoreCase = true) }
        )

        // Verify dynamic logout from DailyReservation works with latest VS=8832
        val logoutOutcome = AuthRepository().logoutDetailed(null)
        assertTrue(logoutOutcome.serverConfirmed)

        // Inspect recorded requests
        val reqGet = mockWebServer.takeRequest()
        assertEquals("GET", reqGet.method)
        assertEquals("/Reservation/DailyReservation.aspx", reqGet.path)

        val reqGoToLocked = mockWebServer.takeRequest()
        assertEquals("Delta=true", reqGoToLocked.getHeader("X-MicrosoftAjax"))
        assertEquals("XMLHttpRequest", reqGoToLocked.getHeader("X-Requested-With"))

        val reqGoToUnlocked = mockWebServer.takeRequest()
        assertEquals("POST", reqGoToUnlocked.method)

        val reqSave = mockWebServer.takeRequest()
        val savePairs = decodeFormPairs(reqSave.body.readUtf8()).toMap()
        assertEquals("ctl00\$UpdatePanel1|ctl00\$cphMain\$btnSave", savePairs["ctl00\$ScriptManager"])
        assertEquals("on", savePairs["ctl00\$cphMain\$grdDailyReservation\$ctl03\$chkReserve"])
        assertEquals("ذخیره", savePairs["ctl00\$cphMain\$btnSave"])

        val reqLogout = mockWebServer.takeRequest()
        val logoutPairs = decodeFormPairs(reqLogout.body.readUtf8()).toMap()
        assertEquals("ctl00\$logout", logoutPairs["__EVENTTARGET"])
        assertEquals(8832, logoutPairs["__VIEWSTATE"]?.length)
        assertNull(logoutPairs["ctl00\$ScriptManager"])
    }

    @Test
    fun viewModelTimeoutDuringBtnSaveRecoversViaGoToDateWithoutRetry() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_page_sanitized.html")))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt")))
        // btnSave disconnects immediately (uncertain timeout — must NOT auto-retry btnSave)
        mockWebServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        // Automatic state recovery via imgbtnGoToDate shows server already recorded purchase
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("DailyReservation_save_success_delta_sanitized.txt")))

        val vm = DailySaleViewModel(repository = DailySaleRepository())
        vm.ensurePageLoaded()
        vm.uiState.first { !it.isInitializingPage && it.pageState != null }

        vm.refreshDateStatus()
        vm.uiState.first { !it.isRefreshingDate && it.pageState?.rows?.get(1)?.status == DailySaleRowStatus.OPEN }

        vm.requestPurchaseConfirmation(DailySaleMeal.LUNCH)
        assertNotNull(vm.uiState.value.pendingPurchase)

        vm.confirmAndPurchase()
        val finalState = vm.uiState.first {
            !it.isExecutingPurchase &&
                !it.isRecoveringFromTimeout &&
                it.pageState?.rows?.get(1)?.status == DailySaleRowStatus.PURCHASED
        }

        assertFalse(finalState.isExecutingPurchase)
        assertFalse(finalState.isRecoveringFromTimeout)
        assertEquals(DailySaleRowStatus.PURCHASED, finalState.pageState?.rows?.get(1)?.status)
        assertTrue(finalState.feedbackBanner?.isSuccess == true)
        assertEquals(4, mockWebServer.requestCount)
    }

    @Test
    fun repositoryHandlesErrorToastVisibleAlertAndGates() = runBlocking {
        val baseState = DailySaleParser.parseInitialPage(readFixture("DailyReservation_page_sanitized.html"))
        val unlockedState = DailySaleParser.parseUpdatePanelDelta(
            com.example.data.parser.DeltaParser.parse(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt")),
            baseState
        ).state

        val errorDelta = """
            1|#||4|460|updatePanel|UpdatePanel1|
            <div id="cphMain_alertBox" class="alertBox" style="display:block;"><label id="cphMain_alertBoxValue">ظرفیت غذای انتخابی به پایان رسیده است.</label></div>
            <input name="ctl00${'$'}cphMain${'$'}txtDate" id="cphMain_txtDate" value="1405/09/15" />
            <label id="cphMain_lblCreditValue">اعتبار شما: 500,000- ریال</label>
            <table id="cphMain_grdDailyReservation"><tr><td><input id="cphMain_grdDailyReservation_chkReserve_1" /></td></tr></table>
            |0|hiddenField|__VIEWSTATE|VS_ERR|64|scriptStartupBlock|ScriptContentNoTags|toastify('error', 'خطا در ثبت خرید روزفروش', 'خطا');|
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(errorDelta))

        val repo = DailySaleRepository()
        val res = repo.purchaseMeal(unlockedState.rows[1], unlockedState).getOrThrow()
        assertFalse(res.isSuccess)
        assertEquals("error", res.toastType)
        assertEquals("خطا در ثبت خرید روزفروش", res.toastMessage)
        assertEquals("ظرفیت غذای انتخابی به پایان رسیده است.", res.alertMessage)

        // Gate check: Survey redirect
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("<html><body><form id='MainForm' action='./Survey_Answer.aspx'></form></body></html>")
        )
        val surveyErr = repo.openPage().exceptionOrNull()
        assertTrue(surveyErr is MandatorySurveyException)

        // Gate check: Unread messages
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("<html><body><form id='MainForm' action='./MyMessage.aspx'><table id='cphMain_grdContent'><tr><td><input name='imgbtnMessageText'/><img src='MsgClose.png'/></td></tr></table></form></body></html>")
        )
        val unreadErr = repo.openPage().exceptionOrNull()
        assertTrue(unreadErr is UnreadMessagesException)

        // Ensure DailySaleUncertainTimeoutException carries expected message
        assertEquals("timeout", DailySaleUncertainTimeoutException("timeout").message)
    }
}
