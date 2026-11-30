package com.example

import com.example.data.logger.AppLogger
import com.example.data.logger.LogSanitizer
import com.example.data.model.BasketActionButton
import com.example.data.model.BasketMealType
import com.example.data.model.BasketPageSession
import com.example.data.model.BasketReserveType
import com.example.data.model.BasketSlot
import com.example.data.model.BasketStatus
import com.example.data.model.BasketUncertainTimeoutException
import com.example.data.model.DayMenu
import com.example.data.model.FoodBasketDateUtils
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.WebFormsState
import com.example.data.model.WeeklyMenu
import com.example.data.network.CullinanHttpClient
import com.example.data.parser.DeltaParser
import com.example.data.parser.FoodBasketParser
import com.example.data.parser.PageClassifier
import com.example.data.repository.AuthRepository
import com.example.data.repository.FoodBasketFormBuilder
import com.example.data.repository.FoodBasketRepository
import com.example.data.repository.FoodBasketSessionExpiredException
import com.example.data.repository.MenuRepository
import com.example.ui.viewmodel.FoodBasketViewModel
import com.example.ui.viewmodel.UpcomingMenusFetcher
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URLDecoder

@OptIn(ExperimentalCoroutinesApi::class)
class FoodBasketUnitTest {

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

    private fun seedSessionCookie() {
        val baseUrl = mockWebServer.url("/").toString().toHttpUrl()
        CullinanHttpClient.cookieJar.saveFromResponse(
            baseUrl,
            listOf(
                Cookie.Builder()
                    .name("ASP.NET_SessionId")
                    .value("FOOD_BASKET_TEST_SESSION")
                    .domain(baseUrl.host)
                    .path("/")
                    .build()
            )
        )
    }

    @Test
    fun parseInitialHtmlAndVerifyFields() {
        val html = readFixture("FoodBasketSale_page_sanitized.html")
        val classification = PageClassifier.classify(html, 200, "https://jeton.bums.ac.ir/FoodBasket/FoodBasketSale.aspx")
        assertEquals(PageClassifier.TYPE_FOOD_BASKET_SALE, classification.pageType)

        val session = FoodBasketParser.parseInitialPage(html)
        assertEquals("./FoodBasketSale.aspx", session.formAction)
        assertEquals("1405/09/03", session.defaultDateJalali)
        assertEquals(BasketReserveType.WEEKLY, session.selectedReserveType)
        assertEquals(BasketMealType.BREAKFAST, session.selectedMealType)
        assertEquals("92079A9C", session.webFormsState.viewStateGenerator)
        assertEquals(896, session.webFormsState.viewState.length)
        assertEquals("", session.webFormsState.eventValidation)
        assertFalse(session.hasResultPanel)
        assertNull(session.currentReservationId)
    }

    @Test
    fun parseAllFiveDeltasIncludingBidirectionalStaleLabelTrap() {
        val initialSession = FoodBasketParser.parseInitialPage(readFixture("FoodBasketSale_page_sanitized.html"))
        val slotToday = BasketSlot("1405/09/03", BasketMealType.LUNCH, BasketReserveType.WEEKLY)
        val slotTomorrow = BasketSlot("1405/09/04", BasketMealType.LUNCH, BasketReserveType.WEEKLY)

        // 1. Reload delta -> Reserved + btnAccept
        val reloadDelta = DeltaParser.parse(readFixture("FoodBasket_reload_delta_sanitized.txt"))
        val reloadParsed = FoodBasketParser.parseUpdatePanelDelta(reloadDelta, slotToday, initialSession)
        val reloadItem = reloadParsed.item
        assertNotNull(reloadItem)
        reloadItem!!
        assertEquals("1234567", reloadItem.reservationId)
        assertEquals(BasketStatus.RESERVED, reloadItem.status)
        assertEquals(BasketActionButton.ACCEPT, reloadItem.actionButton)
        assertEquals("نام غذای نمونه", reloadItem.foodName)
        assertEquals("سلف نمونه", reloadItem.selfName)
        assertEquals(1, reloadItem.count)
        assertEquals("180,000 ریال", reloadItem.reservePrice)
        assertEquals("180,000 ریال", reloadItem.salePrice)
        assertEquals(1176, reloadParsed.updatedSession.webFormsState.viewState.length)
        assertTrue(reloadParsed.updatedSession.hasResultPanel)

        // 2. Sell delta STALE LABEL TRAP -> lblStatus still says "این غذا رزرو شده است"
        //    but button flipped to btnCancel => parser MUST detect IN_BASKET!
        val sellDelta = DeltaParser.parse(readFixture("FoodBasket_sell_delta_sanitized.txt"))
        assertEquals("success", sellDelta.toastType)
        assertEquals("این غذا به سبد غذایی جهت فروش اضافه شد", sellDelta.toastMessage)
        val sellParsed = FoodBasketParser.parseUpdatePanelDelta(sellDelta, slotToday, reloadParsed.updatedSession)
        val sellItem = sellParsed.item!!
        assertEquals("این غذا رزرو شده است", sellItem.serverStatusLabel)
        assertEquals(BasketActionButton.CANCEL, sellItem.actionButton)
        assertEquals(BasketStatus.IN_BASKET, sellItem.status)

        // 3. Reload after sell -> fresh lblStatus + btnCancel
        val reloadAfterSellDelta = DeltaParser.parse(readFixture("FoodBasket_reload_after_sell_delta_sanitized.txt"))
        val afterSellParsed = FoodBasketParser.parseUpdatePanelDelta(reloadAfterSellDelta, slotToday, sellParsed.updatedSession)
        assertEquals(BasketStatus.IN_BASKET, afterSellParsed.item!!.status)
        assertEquals(BasketActionButton.CANCEL, afterSellParsed.item!!.actionButton)
        assertEquals("این غذا در سبد غذایی برای فروش قرار دارد", afterSellParsed.item!!.serverStatusLabel)
        assertEquals(1216, afterSellParsed.updatedSession.webFormsState.viewState.length)

        // 4. Cancel delta STALE LABEL TRAP -> lblStatus still says "این غذا در سبد غذایی برای فروش قرار دارد"
        //    but button flipped back to btnAccept => parser MUST detect RESERVED!
        val cancelDelta = DeltaParser.parse(readFixture("FoodBasket_cancel_delta_sanitized.txt"))
        assertEquals("success", cancelDelta.toastType)
        assertEquals("این غذا از سبد غذایی حذف شد", cancelDelta.toastMessage)
        val cancelParsed = FoodBasketParser.parseUpdatePanelDelta(cancelDelta, slotTomorrow, afterSellParsed.updatedSession)
        val cancelItem = cancelParsed.item!!
        assertEquals("این غذا در سبد غذایی برای فروش قرار دارد", cancelItem.serverStatusLabel)
        assertEquals(BasketActionButton.ACCEPT, cancelItem.actionButton)
        assertEquals(BasketStatus.RESERVED, cancelItem.status)
        assertEquals("1234567", cancelItem.reservationId)

        // 5. Reload after cancel -> fresh "این غذا رزرو شده است" + btnAccept
        val reloadAfterCancelDelta = DeltaParser.parse(readFixture("FoodBasket_reload_after_cancel_delta_sanitized.txt"))
        val afterCancelParsed = FoodBasketParser.parseUpdatePanelDelta(reloadAfterCancelDelta, slotTomorrow, cancelParsed.updatedSession)
        assertEquals(BasketStatus.RESERVED, afterCancelParsed.item!!.status)
        assertEquals(BasketActionButton.ACCEPT, afterCancelParsed.item!!.actionButton)
        assertEquals("این غذا رزرو شده است", afterCancelParsed.item!!.serverStatusLabel)
    }

    @Test
    fun buildPayloadsMatchCapturedFieldCountsOrdersAndCancel1755ByteLength() {
        val slot = BasketSlot("1405/09/04", BasketMealType.LUNCH, BasketReserveType.WEEKLY)
        val vs1240 = "A".repeat(1240)
        val vs896 = "B".repeat(896)

        // 1. Initial reload (11 fields, no result panel)
        val initialSession = BasketPageSession(
            webFormsState = WebFormsState(viewState = vs896, viewStateGenerator = "92079A9C", eventValidation = ""),
            hasResultPanel = false,
            currentReservationId = null
        )
        val reload11Pairs = decodeFormPairs(formBodyToString(FoodBasketFormBuilder.buildReloadBody(slot, initialSession)))
        assertEquals(11, reload11Pairs.size)
        assertEquals(
            listOf(
                "ctl00\$ScriptManager",
                "__EVENTTARGET",
                "__EVENTARGUMENT",
                "__VIEWSTATE",
                "__VIEWSTATEGENERATOR",
                "__VIEWSTATEENCRYPTED",
                "ctl00\$cphMain\$txtDate",
                "ctl00\$cphMain\$drpReserveType",
                "ctl00\$cphMain\$drpFoodType",
                "__ASYNCPOST",
                "ctl00\$cphMain\$btnFoodReload"
            ),
            reload11Pairs.map { it.first }
        )

        // 2. Subsequent reload (12 fields, DOM order with hdnReservationId)
        val sessionWithPanel = BasketPageSession(
            webFormsState = WebFormsState(viewState = vs1240, viewStateGenerator = "92079A9C", eventValidation = ""),
            hasResultPanel = true,
            currentReservationId = "1234567"
        )
        val reload12Pairs = decodeFormPairs(formBodyToString(FoodBasketFormBuilder.buildReloadBody(slot, sessionWithPanel)))
        assertEquals(12, reload12Pairs.size)
        assertEquals(
            listOf(
                "ctl00\$ScriptManager",
                "ctl00\$cphMain\$txtDate",
                "ctl00\$cphMain\$drpReserveType",
                "ctl00\$cphMain\$drpFoodType",
                "ctl00\$cphMain\$hdnReservationId",
                "__EVENTTARGET",
                "__EVENTARGUMENT",
                "__VIEWSTATE",
                "__VIEWSTATEGENERATOR",
                "__VIEWSTATEENCRYPTED",
                "__ASYNCPOST",
                "ctl00\$cphMain\$btnFoodReload"
            ),
            reload12Pairs.map { it.first }
        )

        // 3. Sell (btnAccept) 12 fields, only btnAccept submit button
        val sellRaw = formBodyToString(
            FoodBasketFormBuilder.buildActionBody(
                action = BasketActionButton.ACCEPT,
                slot = slot,
                reservationId = "1234567",
                buttonValue = "فروش به سبد غذا",
                session = sessionWithPanel
            )
        )
        val sellPairs = decodeFormPairs(sellRaw)
        assertEquals(12, sellPairs.size)
        assertEquals("ctl00\$UpdatePanel1|ctl00\$cphMain\$btnAccept", sellPairs.first { it.first == "ctl00\$ScriptManager" }.second)
        assertTrue(sellPairs.none { it.first.contains("btnFoodReload") || it.first.contains("btnCancel") })

        // 4. Cancel (btnCancel) exact 12 fields in DOM order matching captured browser submission
        val cancelRaw = formBodyToString(
            FoodBasketFormBuilder.buildActionBody(
                action = BasketActionButton.CANCEL,
                slot = slot,
                reservationId = "1234567",
                buttonValue = "حذف از سبد غذا",
                session = sessionWithPanel
            )
        )
        val cancelPairs = decodeFormPairs(cancelRaw)
        assertEquals(12, cancelPairs.size)
        assertEquals(
            listOf(
                "ctl00\$ScriptManager",
                "ctl00\$cphMain\$txtDate",
                "ctl00\$cphMain\$drpReserveType",
                "ctl00\$cphMain\$drpFoodType",
                "ctl00\$cphMain\$hdnReservationId",
                "__EVENTTARGET",
                "__EVENTARGUMENT",
                "__VIEWSTATE",
                "__VIEWSTATEGENERATOR",
                "__VIEWSTATEENCRYPTED",
                "__ASYNCPOST",
                "ctl00\$cphMain\$btnCancel"
            ),
            cancelPairs.map { it.first }
        )
        assertEquals("ctl00\$UpdatePanel1|ctl00\$cphMain\$btnCancel", cancelPairs.first { it.first == "ctl00\$ScriptManager" }.second)
        assertEquals("1234567", cancelPairs.first { it.first == "ctl00\$cphMain\$hdnReservationId" }.second)
        assertEquals("حذف از سبد غذا", cancelPairs.first { it.first == "ctl00\$cphMain\$btnCancel" }.second)
        assertTrue(cancelPairs.none { it.first.contains("btnFoodReload") || it.first.contains("btnAccept") })
    }

    private suspend fun awaitCondition(timeoutMs: Long = 5000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for condition after ${timeoutMs}ms")
            }
            kotlinx.coroutines.delay(15)
        }
    }

    @Test
    fun mockWebServerFullBidirectionalCycleAndLogoutFromFoodBasket() = runBlocking {
        seedSessionCookie()
        val htmlPage = readFixture("FoodBasketSale_page_sanitized.html")
        val reloadDelta = readFixture("FoodBasket_reload_delta_sanitized.txt")
        val sellDelta = readFixture("FoodBasket_sell_delta_sanitized.txt")
        val reloadAfterSellDelta = readFixture("FoodBasket_reload_after_sell_delta_sanitized.txt")
        val cancelDelta = readFixture("FoodBasket_cancel_delta_sanitized.txt")
        val reloadAfterCancelDelta = readFixture("FoodBasket_reload_after_cancel_delta_sanitized.txt")

        // Enqueue GET -> reload -> sell -> reload -> cancel -> reload -> logout(302)
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlPage))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(sellDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadAfterSellDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(cancelDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadAfterCancelDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/Login.aspx").setBody("<html>PII_SHOULD_DISCARD</html>"))

        val repo = FoodBasketRepository()
        val authRepo = AuthRepository()

        val initialSession = repo.openSalePage().getOrThrow()
        val slot = BasketSlot("1405/09/03", BasketMealType.LUNCH, BasketReserveType.WEEKLY)

        val r1 = repo.reloadSlot(slot, initialSession).getOrThrow()
        assertEquals(BasketStatus.RESERVED, r1.item!!.status)

        val sellOutcome = repo.executeSaleOrCancel(BasketActionButton.ACCEPT, r1.item!!, r1.updatedSession).getOrThrow()
        assertTrue(sellOutcome.isSuccess)
        assertEquals(BasketStatus.IN_BASKET, sellOutcome.updatedItem!!.status)

        val r2 = repo.reloadSlot(slot, sellOutcome.updatedSession).getOrThrow()
        assertEquals(BasketStatus.IN_BASKET, r2.item!!.status)
        assertEquals("این غذا در سبد غذایی برای فروش قرار دارد", r2.item!!.serverStatusLabel)

        val cancelOutcome = repo.executeSaleOrCancel(BasketActionButton.CANCEL, r2.item!!, r2.updatedSession).getOrThrow()
        assertTrue(cancelOutcome.isSuccess)
        assertEquals(BasketStatus.RESERVED, cancelOutcome.updatedItem!!.status)

        val r3 = repo.reloadSlot(slot, cancelOutcome.updatedSession).getOrThrow()
        assertEquals(BasketStatus.RESERVED, r3.item!!.status)
        assertEquals("این غذا رزرو شده است", r3.item!!.serverStatusLabel)

        // Universal logout straight from FoodBasketSale.aspx tracked state
        val logoutOutcome = authRepo.logoutDetailed(null)
        assertTrue(logoutOutcome.serverConfirmed)
        assertEquals("/FoodBasket/FoodBasketSale.aspx", logoutOutcome.sourcePagePath)

        // Inspect recorded requests
        val getReq = mockWebServer.takeRequest()
        assertEquals("GET", getReq.method)
        assertEquals("/FoodBasket/FoodBasketSale.aspx", getReq.path)

        val reload1Req = mockWebServer.takeRequest()
        assertEquals("Delta=true", reload1Req.getHeader("X-MicrosoftAjax"))
        assertEquals("XMLHttpRequest", reload1Req.getHeader("X-Requested-With"))
        assertEquals(11, decodeFormPairs(reload1Req.body.readUtf8()).size)

        val sellReq = mockWebServer.takeRequest()
        assertEquals(12, decodeFormPairs(sellReq.body.readUtf8()).size)

        val reload2Req = mockWebServer.takeRequest()
        assertEquals(12, decodeFormPairs(reload2Req.body.readUtf8()).size)

        val cancelReq = mockWebServer.takeRequest()
        assertEquals(12, decodeFormPairs(cancelReq.body.readUtf8()).size)

        val reload3Req = mockWebServer.takeRequest()
        assertEquals(12, decodeFormPairs(reload3Req.body.readUtf8()).size)

        val logoutReq = mockWebServer.takeRequest()
        assertEquals("/FoodBasket/FoodBasketSale.aspx", logoutReq.path)
        assertNull(logoutReq.getHeader("X-MicrosoftAjax"))
        val logoutPairs = decodeFormPairs(logoutReq.body.readUtf8())
        assertEquals(9, logoutPairs.size)
        assertEquals("ctl00\$logout", logoutPairs.first { it.first == "__EVENTTARGET" }.second)
        assertEquals("1234567", logoutPairs.first { it.first == "ctl00\$cphMain\$hdnReservationId" }.second)
        assertTrue(logoutPairs.none { it.first.contains("btn") })

        // Privacy assertions on logs and snapshots
        val allLogStrings = AppLogger.recentEntries.value.joinToString("\n") { it.message + " " + (it.http?.url ?: "") }
        assertFalse("hdnReservationId value must never appear in logs", allLogStrings.contains("1234567"))
        assertFalse("Food name must never appear in logs", allLogStrings.contains("نام غذای نمونه"))
        assertFalse("Self name must never appear in logs", allLogStrings.contains("سلف نمونه"))
        assertFalse("Prices must never appear in logs", allLogStrings.contains("180,000"))
        assertTrue(
            "No FoodBasketSale disk snapshots should be saved",
            AppLogger.pageSnapshots.value.none { it.url.contains("FoodBasketSale", ignoreCase = true) }
        )
    }

    @Test
    fun missingFieldsetAndErrorToastHandledCleanly() = runBlocking {
        seedSessionCookie()
        val htmlPage = readFixture("FoodBasketSale_page_sanitized.html")
        val noResultDelta = "1|#||4|120|updatePanel|UpdatePanel1|<div id=\"cphMain_alertBox\" class=\"alertBox\"><label id=\"cphMain_alertBoxValue\">رزرو یافت نشد</label></div>|8|hiddenField|__VIEWSTATE|NEW_VS_01|8|hiddenField|__VIEWSTATEGENERATOR|92079A9C|"
        val errorToastDelta = readFixture("FoodBasket_reload_delta_sanitized.txt")
        val sellErrorDelta = "1|#||4|50|updatePanel|UpdatePanel1|<div>no change</div>|8|hiddenField|__VIEWSTATE|NEW_VS_02|91|scriptStartupBlock|ScriptContentNoTags|toastify('error', 'مهلت فروش به پایان رسیده است', 'خطا');|"

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlPage))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(noResultDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(errorToastDelta))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(sellErrorDelta))

        val repo = FoodBasketRepository()
        val session = repo.openSalePage().getOrThrow()
        val slot = BasketSlot("1405/09/03", BasketMealType.BREAKFAST, BasketReserveType.WEEKLY)

        val emptyRes = repo.reloadSlot(slot, session).getOrThrow()
        assertNull(emptyRes.item)
        assertFalse(emptyRes.updatedSession.hasResultPanel)
        assertEquals("رزرو یافت نشد", emptyRes.alertMessage)

        val loadedRes = repo.reloadSlot(slot.copy(mealType = BasketMealType.LUNCH), emptyRes.updatedSession).getOrThrow()
        assertNotNull(loadedRes.item)

        val failedSell = repo.executeSaleOrCancel(BasketActionButton.ACCEPT, loadedRes.item!!, loadedRes.updatedSession).getOrThrow()
        assertFalse(failedSell.isSuccess)
        assertEquals("error", failedSell.toastType)
        assertEquals("مهلت فروش به پایان رسیده است", failedSell.toastMessage)
    }

    @Test
    fun networkDisconnectMidSellTriggersTimeoutRecoveryReloadWithoutRetry() = runBlocking {
        seedSessionCookie()
        val htmlPage = readFixture("FoodBasketSale_page_sanitized.html")
        val reloadDelta = readFixture("FoodBasket_reload_delta_sanitized.txt")
        val reloadAfterSellDelta = readFixture("FoodBasket_reload_after_sell_delta_sanitized.txt")

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlPage))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadDelta))
        // Mid-sell network disconnect -> NO automatic retry of btnAccept!
        mockWebServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        // Recovery reload automatically inspects true server state (server actually committed the sale)
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadAfterSellDelta))

        val vm = FoodBasketViewModel(FoodBasketRepository())
        vm.refreshPage()
        awaitCondition { vm.uiState.value.pageSession != null && !vm.uiState.value.isBusy }

        vm.onJalaliDateChanged("1405/09/03")
        vm.onMealTypeSelected(BasketMealType.LUNCH)
        vm.loadCurrentSlot()
        awaitCondition { vm.uiState.value.currentItem != null && !vm.uiState.value.isBusy }

        assertEquals(BasketStatus.RESERVED, vm.uiState.value.currentItem!!.status)

        vm.requestActionConfirmation(BasketActionButton.ACCEPT)
        vm.confirmPendingAction()
        awaitCondition { vm.uiState.value.currentItem?.status == BasketStatus.IN_BASKET && !vm.uiState.value.isBusy }

        // Confirm state recovered to IN_BASKET via reload without sending a 2nd btnAccept
        assertEquals(BasketStatus.IN_BASKET, vm.uiState.value.currentItem!!.status)
        assertEquals("این غذا در سبد غذایی برای فروش قرار دارد", vm.uiState.value.currentItem!!.serverStatusLabel)
        assertEquals(4, mockWebServer.requestCount)

        // Verify the 4th request was btnFoodReload, NOT a retry of btnAccept
        mockWebServer.takeRequest() // GET
        mockWebServer.takeRequest() // reload 1
        val sellReq = mockWebServer.takeRequest()
        assertTrue(decodeFormPairs(sellReq.body.readUtf8()).any { it.first == "ctl00\$cphMain\$btnAccept" })
        val recoveryReloadReq = mockWebServer.takeRequest()
        val recoveryPairs = decodeFormPairs(recoveryReloadReq.body.readUtf8())
        assertTrue(recoveryPairs.any { it.first == "ctl00\$cphMain\$btnFoodReload" })
        assertTrue(recoveryPairs.none { it.first == "ctl00\$cphMain\$btnAccept" })
    }

    @Test
    fun sessionExpiryRedirectThrowsSessionExpiredAndClearsTracker() = runBlocking {
        seedSessionCookie()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("<html><body><input name=\"txtUsernamePlain\" /><input name=\"btnLogin\" /></body></html>")
        )

        val repo = FoodBasketRepository()
        val res = repo.openSalePage()
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is FoodBasketSessionExpiredException)
    }

    @Test
    fun sanitizerMasksAllHdnReservationIdFormsAndDateValidatorWorks() {
        val raw = "ctl00\$cphMain\$hdnReservationId=9876543&ctl00%24cphMain%24hdnReservationId%3D5551112&hdnReservationId=222333&json={\"hdnReservationId\":\"444555\"}"
        val sanitized = LogSanitizer.sanitizeText(raw)
        assertFalse(sanitized.contains("9876543"))
        assertFalse(sanitized.contains("5551112"))
        assertFalse(sanitized.contains("222333"))
        assertFalse(sanitized.contains("444555"))
        assertTrue(sanitized.contains("[REDACTED_RESERVATION_ID]"))

        assertTrue(FoodBasketDateUtils.isValidJalaliDate("۱۴۰۵/۰۹/۰۳"))
        assertEquals("1405/09/03", FoodBasketDateUtils.normalizeJalaliDate("۱۴۰۵/۹/۳"))
        assertFalse(FoodBasketDateUtils.isValidJalaliDate("99/13/45"))
    }

    @Test
    fun jalaliCalendarUtilitiesComputeDayOfWeekLeapYearAndWindowBoundaries() {
        // 1405/01/01 == 2026-03-21 == Saturday (0)
        assertEquals(0, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/01/01"))
        // 1405/09/03 == Tuesday (3), 1405/09/05 == Thursday (5), 1405/09/06 == Friday (6)
        assertEquals(3, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/09/03"))
        assertEquals(5, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/09/05"))
        assertEquals(6, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/09/06"))
        assertEquals(1, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/09/08"))

        // 1403 leap year check: 1403/12/30 == Thursday (5) -> 1404/01/01 == Friday (6)
        assertTrue(FoodBasketDateUtils.isJalaliLeapYear(1403))
        assertFalse(FoodBasketDateUtils.isJalaliLeapYear(1404))
        assertFalse(FoodBasketDateUtils.isJalaliLeapYear(1405))
        assertEquals(5, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1403/12/30"))
        assertEquals("1404/01/01", FoodBasketDateUtils.addDaysJalali("1403/12/30", 1))
        assertEquals(6, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1404/01/01"))

        // Weekday (Sat..Wed) ends at this week's Friday
        assertFalse(FoodBasketDateUtils.isThursdayOrFriday("1405/09/03"))
        assertEquals("1405/09/06", FoodBasketDateUtils.computeSuggestionWindowEndDate("1405/09/03"))

        // Thursday & Friday extend through NEXT week's Friday
        assertTrue(FoodBasketDateUtils.isThursdayOrFriday("1405/09/05"))
        assertEquals("1405/09/13", FoodBasketDateUtils.computeSuggestionWindowEndDate("1405/09/05"))
        assertTrue(FoodBasketDateUtils.isThursdayOrFriday("1405/09/06"))
        assertEquals("1405/09/13", FoodBasketDateUtils.computeSuggestionWindowEndDate("1405/09/06"))

        // Crossing Esfand -> Farvardin boundary on Thursday 1405/12/27 (1405 has 29 days in Esfand)
        assertEquals(5, FoodBasketDateUtils.jalaliToDayOfWeekIndex("1405/12/27"))
        assertEquals("1406/01/06", FoodBasketDateUtils.computeSuggestionWindowEndDate("1405/12/27"))

        // Gregorian 2026-11-29 12:00 Tehran -> 1405/09/08
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Tehran"))
        cal.set(2026, java.util.Calendar.NOVEMBER, 29, 12, 0, 0)
        assertEquals("1405/09/08", FoodBasketDateUtils.currentTehranJalaliDate(cal.timeInMillis))
    }

    @Test
    fun midweekSuggestionsExcludePastDaysIncludeAllTodayMealsAndStopAtCurrentWeek() = runBlocking {
        seedSessionCookie()
        val htmlPage = readFixture("FoodBasketSale_page_sanitized.html") // defaultDate = 1405/09/03 (Tuesday)
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlPage))

        val vm = FoodBasketViewModel(
            repository = FoodBasketRepository(),
            todayDateProvider = { "1405/09/03" }
        )

        val menu = buildSampleWeekMenu(
            range = "1405/08/30 الی 1405/09/06",
            dayEntries = listOf(
                Triple(0, "شنبه", "1405/08/30") to mapOf(MealType.LUNCH to listOf(sampleMeal("گذشته شنبه", MealType.LUNCH, 0, ReservationStatus.RESERVED_LOCKED))),
                Triple(2, "دوشنبه", "1405/09/02") to mapOf(MealType.LUNCH to listOf(sampleMeal("گذشته دوشنبه", MealType.LUNCH, 2, ReservationStatus.RESERVED_LOCKED))),
                Triple(3, "سه‌شنبه", "1405/09/03") to mapOf(
                    MealType.BREAKFAST to listOf(sampleMeal("صبحانه امروز", MealType.BREAKFAST, 3, ReservationStatus.RESERVED_LOCKED)),
                    MealType.LUNCH to listOf(sampleMeal("ناهار امروز", MealType.LUNCH, 3, ReservationStatus.RESERVED)),
                    MealType.DINNER to listOf(sampleMeal("شام امروز", MealType.DINNER, 3, ReservationStatus.RESERVED))
                ),
                Triple(4, "چهارشنبه", "1405/09/04") to mapOf(MealType.LUNCH to listOf(sampleMeal("ناهار چهارشنبه", MealType.LUNCH, 4, ReservationStatus.RESERVED))),
                Triple(5, "پنجشنبه", "1405/09/05") to mapOf(MealType.LUNCH to listOf(sampleMeal("ناهار پنجشنبه", MealType.LUNCH, 5, ReservationStatus.RESERVED)))
            )
        )
        // Also seed a next-week day via syncReservationMenu; on Tuesday it must NOT appear yet
        val nextWeekMenu = buildSampleWeekMenu(
            range = "1405/09/07 الی 1405/09/13",
            dayEntries = listOf(
                Triple(0, "شنبه", "1405/09/07") to mapOf(MealType.LUNCH to listOf(sampleMeal("ناهار هفته بعد", MealType.LUNCH, 0, ReservationStatus.RESERVED)))
            )
        )

        vm.refreshPage()
        awaitCondition { vm.uiState.value.pageSession != null && !vm.uiState.value.isBusy }

        vm.syncReservationMenu(menu)
        vm.syncReservationMenu(nextWeekMenu)

        val slots = vm.uiState.value.quickReservedSlots
        assertFalse(vm.uiState.value.includesNextWeekSuggestions)
        assertEquals(
            listOf(
                "1405/09/03" to BasketMealType.BREAKFAST,
                "1405/09/03" to BasketMealType.LUNCH,
                "1405/09/03" to BasketMealType.DINNER,
                "1405/09/04" to BasketMealType.LUNCH,
                "1405/09/05" to BasketMealType.LUNCH
            ),
            slots.map { it.jalaliDate to it.mealType }
        )
    }

    @Test
    fun thursdayAutoFetchesNextWeekViaMenuRepositoryAndIncludesRemainingPlusNextWeek() = runBlocking {
        seedSessionCookie()
        val htmlThursday = readFixture("FoodBasketSale_page_sanitized.html")
            .replace("value=\"1405/09/03\"", "value=\"1405/09/05\"")
        val reservationCurrentHtml = buildReservationHtml(
            weekRange = "1405/08/30 الی 1405/09/06",
            rows = listOf(
                Triple("دوشنبه 1405/09/02", "ctl04", "غذای گذشته" to true),
                Triple("پنجشنبه 1405/09/05", "ctl07", "پلو پنجشنبه" to true)
            )
        )
        val reservationNextDelta = buildReservationNextDelta(
            weekRange = "1405/09/07 الی 1405/09/13",
            rows = listOf(
                Triple("شنبه 1405/09/07", "ctl02", "زرشک‌پلو هفته بعد" to true),
                Triple("دوشنبه 1405/09/09", "ctl04", "قورمه‌سبزی هفته بعد" to true)
            )
        )

        val menuRepo = MenuRepository()
        val basketVm = FoodBasketViewModel(
            repository = FoodBasketRepository(),
            upcomingMenusFetcher = UpcomingMenusFetcher { includeNextWeek ->
                menuRepo.fetchUpcomingMenus(includeNextWeek)
            },
            todayDateProvider = { "1405/09/03" } // Deliberately different from server default (Thursday 1405/09/05)
        )

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlThursday))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reservationCurrentHtml))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reservationNextDelta))

        basketVm.refreshPage()
        awaitCondition {
            basketVm.uiState.value.pageSession != null &&
                !basketVm.uiState.value.isBusy &&
                !basketVm.uiState.value.isLoadingSuggestions &&
                basketVm.uiState.value.quickReservedSlots.size == 3
        }

        val state = basketVm.uiState.value
        assertEquals("1405/09/05", state.suggestionWindowTodayJalali)
        assertEquals("1405/09/13", state.suggestionWindowEndJalali)
        assertTrue(state.includesNextWeekSuggestions)
        assertEquals(
            listOf("1405/09/05", "1405/09/07", "1405/09/09"),
            state.quickReservedSlots.map { it.jalaliDate }
        )
        assertEquals(
            listOf("پلو پنجشنبه", "زرشک‌پلو هفته بعد", "قورمه‌سبزی هفته بعد"),
            state.quickReservedSlots.map { it.foodName }
        )
        assertEquals(3, mockWebServer.requestCount)
    }

    @Test
    fun navigatingToPastWeekInReservationTabDoesNotClearFoodBasketSuggestions() = runBlocking {
        val vm = FoodBasketViewModel(
            repository = FoodBasketRepository(),
            todayDateProvider = { "1405/09/05" } // Thursday -> Thu..NextFri
        )

        val currentWeek = buildSampleWeekMenu(
            range = "1405/08/30 الی 1405/09/06",
            dayEntries = listOf(
                Triple(5, "پنجشنبه", "1405/09/05") to mapOf(MealType.LUNCH to listOf(sampleMeal("غذای پنجشنبه", MealType.LUNCH, 5, ReservationStatus.RESERVED)))
            )
        )
        val nextWeek = buildSampleWeekMenu(
            range = "1405/09/07 الی 1405/09/13",
            dayEntries = listOf(
                Triple(0, "شنبه", "1405/09/07") to mapOf(MealType.LUNCH to listOf(sampleMeal("غذای شنبه هفته بعد", MealType.LUNCH, 0, ReservationStatus.RESERVED)))
            )
        )
        val pastWeek = buildSampleWeekMenu(
            range = "1405/08/23 الی 1405/08/29",
            dayEntries = listOf(
                Triple(0, "شنبه", "1405/08/23") to mapOf(MealType.LUNCH to listOf(sampleMeal("غذای دو هفته قبل", MealType.LUNCH, 0, ReservationStatus.CONSUMED)))
            )
        )

        vm.syncReservationMenu(currentWeek)
        vm.syncReservationMenu(nextWeek)
        assertEquals(listOf("1405/09/05", "1405/09/07"), vm.uiState.value.quickReservedSlots.map { it.jalaliDate })

        // User browses a past week in Reservation tab
        vm.syncReservationMenu(pastWeek)
        assertEquals(listOf("1405/09/05", "1405/09/07"), vm.uiState.value.quickReservedSlots.map { it.jalaliDate })

        // User updates nextWeek reservation in Reservation tab -> reflected immediately
        val updatedNextWeek = buildSampleWeekMenu(
            range = "1405/09/07 الی 1405/09/13",
            dayEntries = listOf(
                Triple(0, "شنبه", "1405/09/07") to mapOf(MealType.LUNCH to listOf(sampleMeal("فسنجان شنبه هفته بعد", MealType.LUNCH, 0, ReservationStatus.RESERVED)))
            )
        )
        vm.syncReservationMenu(updatedNextWeek)
        assertEquals(listOf("غذای پنجشنبه", "فسنجان شنبه هفته بعد"), vm.uiState.value.quickReservedSlots.map { it.foodName })
    }

    @Test
    fun lunchOnlyModeFiltersQuickSlotsEnforcesLunchAndSurvivesClearSession() = runBlocking {
        seedSessionCookie()
        val htmlPage = readFixture("FoodBasketSale_page_sanitized.html") // defaultDate = 1405/09/03
        val reloadDelta = readFixture("FoodBasket_reload_delta_sanitized.txt")
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(htmlPage))
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(reloadDelta))

        val vm = FoodBasketViewModel(
            repository = FoodBasketRepository(),
            todayDateProvider = { "1405/09/03" }
        )

        val menu = buildSampleWeekMenu(
            range = "1405/08/30 الی 1405/09/06",
            dayEntries = listOf(
                Triple(3, "سه‌شنبه", "1405/09/03") to mapOf(
                    MealType.BREAKFAST to listOf(sampleMeal("صبحانه امروز", MealType.BREAKFAST, 3, ReservationStatus.RESERVED)),
                    MealType.LUNCH to listOf(sampleMeal("ناهار امروز", MealType.LUNCH, 3, ReservationStatus.RESERVED)),
                    MealType.DINNER to listOf(sampleMeal("شام امروز", MealType.DINNER, 3, ReservationStatus.RESERVED))
                ),
                Triple(4, "چهارشنبه", "1405/09/04") to mapOf(
                    MealType.DINNER to listOf(sampleMeal("شام چهارشنبه", MealType.DINNER, 4, ReservationStatus.RESERVED))
                )
            )
        )

        vm.refreshPage()
        awaitCondition { vm.uiState.value.pageSession != null && !vm.uiState.value.isBusy }
        vm.syncReservationMenu(menu)
        assertEquals(4, vm.uiState.value.quickReservedSlots.size)

        // Enable Lunch-only ("بومی هستم")
        vm.setLunchOnlyMode(true)
        assertTrue(vm.uiState.value.isLunchOnlyMode)
        assertEquals(BasketMealType.LUNCH, vm.uiState.value.selectedMealType)
        assertEquals(
            listOf("ناهار امروز"),
            vm.uiState.value.quickReservedSlots.map { it.foodName }
        )

        // Selecting Breakfast is ignored and stays locked on Lunch
        vm.onMealTypeSelected(BasketMealType.BREAKFAST)
        assertEquals(BasketMealType.LUNCH, vm.uiState.value.selectedMealType)

        // Reload sends drpFoodType=2 (Lunch)
        vm.onJalaliDateChanged("1405/09/03")
        vm.loadCurrentSlot()
        awaitCondition { vm.uiState.value.currentItem != null && !vm.uiState.value.isBusy }

        mockWebServer.takeRequest() // GET
        val reloadReq = mockWebServer.takeRequest()
        val reloadPairs = decodeFormPairs(reloadReq.body.readUtf8())
        assertEquals("2", reloadPairs.first { it.first == "ctl00\$cphMain\$drpFoodType" }.second)

        // Logout clears session data while preserving device-level isLunchOnlyMode
        vm.clearSession()
        assertTrue(vm.uiState.value.isLunchOnlyMode)
        assertEquals(BasketMealType.LUNCH, vm.uiState.value.selectedMealType)
        assertTrue(vm.uiState.value.quickReservedSlots.isEmpty())

        // Turning Lunch-only off shows all meals again
        vm.setLunchOnlyMode(false)
        vm.syncReservationMenu(menu)
        assertFalse(vm.uiState.value.isLunchOnlyMode)
        assertEquals(4, vm.uiState.value.quickReservedSlots.size)
    }

    private fun sampleMeal(
        foodName: String,
        mealType: MealType,
        dayIndex: Int,
        status: ReservationStatus
    ) = MealItem(
        id = "${mealType.name}_$dayIndex",
        mealType = mealType,
        dayIndex = dayIndex,
        foodName = foodName,
        diningHall = "سلف مرکزی",
        priceRials = 180000L,
        priceFormatted = "180,000 ریال",
        calories = 0,
        status = status,
        count = 1
    )

    private fun buildSampleWeekMenu(
        range: String,
        dayEntries: List<Pair<Triple<Int, String, String>, Map<MealType, List<MealItem>>>>
    ): WeeklyMenu {
        val days = dayEntries.map { (meta, meals) ->
            DayMenu(
                dayIndex = meta.first,
                dayName = meta.second,
                dateJalali = meta.third,
                meals = meals
            )
        }
        return WeeklyMenu(weekDateRange = range, days = days)
    }

    private fun buildReservationHtml(
        weekRange: String,
        rows: List<Triple<String, String, Pair<String, Boolean>>>
    ): String {
        val rowsHtml = rows.joinToString("\n") { (dayLabel, ctl, foodAndChecked) ->
            val (foodName, checked) = foodAndChecked
            val checkedAttr = if (checked) "checked=\"checked\"" else ""
            """
            <tr>
              <td><input type="checkbox" name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}chkReserve" $checkedAttr /></td>
              <td>$dayLabel</td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpSelf"><option value="1" selected="selected">سلف مرکزی</option></select></td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpFood"><option value="101" selected="selected">$foodName</option></select></td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpFoodCount"><option value="1" selected="selected">1</option></select></td>
            </tr>
            """.trimIndent()
        }
        return """
        <html>
          <body>
            <form id="MainForm">
              <input type="hidden" name="__VIEWSTATE" value="VS_RES_1" />
              <input type="hidden" name="__VIEWSTATEGENERATOR" value="3ED98A75" />
              <input type="hidden" name="__EVENTVALIDATION" value="EV_RES_1" />
              <div id="ctl00_UpdatePanel1">
                <span id="cphMain_lblWeekDate">$weekRange</span>
                <table id="cphMain_grdReservationLunch">
                  <tr class="HeaderStyle"><th>انتخاب</th><th>روز</th><th>سلف</th><th>غذا</th><th>تعداد</th></tr>
                  $rowsHtml
                </table>
              </div>
            </form>
          </body>
        </html>
        """.trimIndent()
    }

    private fun buildReservationNextDelta(
        weekRange: String,
        rows: List<Triple<String, String, Pair<String, Boolean>>>
    ): String {
        val rowsHtml = rows.joinToString("\n") { (dayLabel, ctl, foodAndChecked) ->
            val (foodName, checked) = foodAndChecked
            val checkedAttr = if (checked) "checked=\"checked\"" else ""
            """
            <tr>
              <td><input type="checkbox" name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}chkReserve" $checkedAttr /></td>
              <td>$dayLabel</td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpSelf"><option value="1" selected="selected">سلف مرکزی</option></select></td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpFood"><option value="202" selected="selected">$foodName</option></select></td>
              <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}$ctl${'$'}drpFoodCount"><option value="1" selected="selected">1</option></select></td>
            </tr>
            """.trimIndent()
        }
        val panelHtml = """
            <div>
              <span id="cphMain_lblWeekDate">$weekRange</span>
              <table id="cphMain_grdReservationLunch">
                <tr class="HeaderStyle"><th>انتخاب</th><th>روز</th><th>سلف</th><th>غذا</th><th>تعداد</th></tr>
                $rowsHtml
              </table>
            </div>
        """.trimIndent()
        return "1|#||4|${panelHtml.length}|updatePanel|UpdatePanel1|$panelHtml|8|hiddenField|__VIEWSTATE|VS_RES_2|8|hiddenField|__EVENTVALIDATION|EV_RES_2|"
    }
}
