package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.example.data.logger.AppLogger
import com.example.data.model.DailySaleMeal
import com.example.data.model.DailySalePurchaseOutcome
import com.example.data.model.DailySaleReloadResult
import com.example.data.model.DailySaleRow
import com.example.data.model.DailySaleRowStatus
import com.example.data.model.DailySaleState
import com.example.data.parser.DailySaleParser
import com.example.data.parser.DeltaParser
import com.example.data.repository.DailySaleDataSource
import com.example.ui.screens.DailySaleScreen
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.DailySaleViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DailySaleComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        AppLogger.clearLogs()
    }

    @After
    fun tearDown() {
        AppLogger.clearLogs()
    }

    private fun readFixture(name: String): String {
        val file = listOf(
            File("docs/05-samples-and-fixtures/$name"),
            File("../docs/05-samples-and-fixtures/$name")
        ).firstOrNull { it.exists() }
        requireNotNull(file) { "Fixture not found: $name" }
        return file.readText(Charsets.UTF_8)
    }

    private class FixtureDailySaleDataSource(
        private val initialHtml: String,
        private val reloadSequence: ArrayDeque<String> = ArrayDeque(),
        private val saveDeltaText: String = "",
        private val onSaveCalled: (() -> Unit)? = null
    ) : DailySaleDataSource {
        var openCalls = 0
            private set
        var refreshCalls = 0
            private set
        var purchaseCalls = 0
            private set
        var lastRequestedDate: String? = null
            private set

        override suspend fun openPage(): Result<DailySaleState> {
            openCalls++
            return Result.success(DailySaleParser.parseInitialPage(initialHtml))
        }

        override suspend fun refreshDate(
            dateJalali: String,
            state: DailySaleState
        ): Result<DailySaleReloadResult> {
            refreshCalls++
            lastRequestedDate = dateJalali
            val rawDelta = reloadSequence.removeFirstOrNull()
                ?: error("Unexpected refreshDate call #$refreshCalls")
            val delta = DeltaParser.parse(rawDelta)
            val parsed = DailySaleParser.parseUpdatePanelDelta(delta, state)
            return Result.success(parsed.copy(state = parsed.state.copy(dateJalali = dateJalali)))
        }

        override suspend fun changeSelf(
            meal: DailySaleMeal,
            state: DailySaleState
        ): Result<DailySaleReloadResult> {
            return Result.success(DailySaleReloadResult(state = state))
        }

        override suspend fun purchaseMeal(
            targetRow: DailySaleRow,
            state: DailySaleState
        ): Result<DailySalePurchaseOutcome> {
            purchaseCalls++
            onSaveCalled?.invoke()
            val delta = DeltaParser.parse(saveDeltaText)
            val parsed = DailySaleParser.parseUpdatePanelDelta(delta, state)
            return Result.success(
                DailySalePurchaseOutcome(
                    targetMeal = targetRow.meal,
                    isSuccess = delta.toastType.equals("success", ignoreCase = true),
                    toastType = delta.toastType.orEmpty(),
                    toastTitle = delta.toastTitle.orEmpty(),
                    toastMessage = delta.toastMessage.orEmpty(),
                    updatedState = parsed.state,
                    alertMessage = parsed.state.alertMessage
                )
            )
        }
    }

    @Test
    fun manualRefreshThenConfirmationDialogWithNegativeCreditWarningAndPurchase() {
        val dataSource = FixtureDailySaleDataSource(
            initialHtml = readFixture("DailyReservation_page_sanitized.html"),
            reloadSequence = ArrayDeque(listOf(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt"))),
            saveDeltaText = readFixture("DailyReservation_save_success_delta_sanitized.txt")
        )
        val viewModel = DailySaleViewModel(repository = dataSource)

        composeRule.setContent {
            CullinanTheme {
                DailySaleScreen(
                    viewModel = viewModel,
                    onLogout = {},
                    isLoggingOut = false,
                    onOpenProfile = {},
                    onOpenMessagesTab = {},
                    onOpenSurveyWebView = {},
                    onReloginRequired = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Initial credit shown as negative debt (no "رایگان")
        composeRule.onNodeWithTag("daily_credit_value")
            .assertIsDisplayed()
            .assertTextContains("بدهکار", substring = true)

        // Manual refresh -> lunch unlocks, zero purchases sent automatically
        composeRule.onNodeWithTag("daily_check_status_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dataSource.refreshCalls)
        assertEquals(0, dataSource.purchaseCalls)

        composeRule.onNodeWithTag("daily_buy_button_lunch").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Confirmation dialog opened with non-blocking debt warning + enabled confirm button
        composeRule.onNodeWithTag("daily_dialog_debt_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_dialog_confirm").assertIsDisplayed().assertIsEnabled()
        assertEquals(0, dataSource.purchaseCalls)

        // Cancel does NOT purchase
        composeRule.onNodeWithTag("daily_dialog_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(0, dataSource.purchaseCalls)

        // Re-open and confirm -> executes btnSave once and transitions lunch to PURCHASED
        composeRule.onNodeWithTag("daily_buy_button_lunch").performScrollTo().performClick()
        composeRule.onNodeWithTag("daily_dialog_confirm").performClick()
        composeRule.waitForIdle()

        assertEquals(1, dataSource.purchaseCalls)
        composeRule.onNodeWithTag("daily_sale_lazy_column")
            .performScrollToIndex(0)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("daily_feedback_banner")
            .assertIsDisplayed()
            .assertTextContains("خرید روزفروش با موفقیت انجام شد", substring = true)
        composeRule.onNodeWithTag("daily_sale_lazy_column")
            .performScrollToNode(hasTestTag("daily_meal_card_lunch"))
        composeRule.onNodeWithTag("daily_purchased_amount_lunch")
            .assertIsDisplayed()
            .assertTextContains("360,000", substring = true)
    }

    @Test
    fun controlledPollingStopsAutomaticallyWhenUnlockedAndNeverAutoBuys() {
        val lockedDelta = readFixture("DailyReservation_goto_locked_delta_sanitized.txt")
        val unlockedDelta = readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt")
        val dataSource = FixtureDailySaleDataSource(
            initialHtml = readFixture("DailyReservation_page_sanitized.html"),
            reloadSequence = ArrayDeque(listOf(lockedDelta, lockedDelta, unlockedDelta)),
            saveDeltaText = readFixture("DailyReservation_save_success_delta_sanitized.txt")
        )
        val viewModel = DailySaleViewModel(
            repository = dataSource,
            pollIntervalMs = 20L,
            maxPollAttempts = 10,
            pollDelay = { }
        )

        composeRule.setContent {
            CullinanTheme {
                DailySaleScreen(
                    viewModel = viewModel,
                    onLogout = {},
                    isLoggingOut = false,
                    onOpenProfile = {},
                    onOpenMessagesTab = {},
                    onOpenSurveyWebView = {},
                    onReloginRequired = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("daily_start_polling_button").performClick()

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            !viewModel.uiState.value.isPollingActive &&
                viewModel.uiState.value.pageState?.rows?.any { it.status == DailySaleRowStatus.OPEN } == true
        }
        composeRule.waitForIdle()

        assertEquals(3, dataSource.refreshCalls)
        assertEquals(0, dataSource.purchaseCalls)
        assertFalse(viewModel.uiState.value.isPollingActive)
        composeRule.onNodeWithTag("daily_sale_lazy_column")
            .performScrollToNode(hasTestTag("daily_meal_card_lunch"))
        composeRule.onNodeWithTag("daily_buy_button_lunch").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun stopPollingButtonAndTabSwitchHaltPollingAndCustomDateQueriesServer() {
        val lockedDelta = readFixture("DailyReservation_goto_locked_delta_sanitized.txt")
        val dataSource = FixtureDailySaleDataSource(
            initialHtml = readFixture("DailyReservation_page_sanitized.html"),
            reloadSequence = ArrayDeque(List(20) { lockedDelta }),
            saveDeltaText = readFixture("DailyReservation_save_success_delta_sanitized.txt")
        )
        val viewModel = DailySaleViewModel(
            repository = dataSource,
            pollIntervalMs = 150L,
            maxPollAttempts = 15
        )

        composeRule.setContent {
            CullinanTheme {
                DailySaleScreen(
                    viewModel = viewModel,
                    onLogout = {},
                    isLoggingOut = false,
                    onOpenProfile = {},
                    onOpenMessagesTab = {},
                    onOpenSurveyWebView = {},
                    onReloginRequired = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("daily_start_polling_button").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000L) {
            viewModel.uiState.value.isPollingActive
        }

        // User stops polling via Stop button
        composeRule.onNodeWithTag("daily_stop_polling_button").performClick()
        composeRule.waitForIdle()
        assertFalse(viewModel.uiState.value.isPollingActive)

        // Switching tab while polling active also halts polling
        composeRule.onNodeWithTag("daily_start_polling_button").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000L) {
            viewModel.uiState.value.isPollingActive
        }
        viewModel.onTabVisibilityChanged(isActive = false)
        assertFalse(viewModel.uiState.value.isPollingActive)

        // Custom date entry queries server with the new Jalali date
        composeRule.onNodeWithTag("daily_date_input").performTextReplacement("1405/09/16")
        composeRule.onNodeWithTag("daily_check_status_button").performClick()
        composeRule.waitForIdle()
        assertEquals("1405/09/16", dataSource.lastRequestedDate)

        // Clear session wipes all sensitive state
        viewModel.clearSession()
        assertNull(viewModel.uiState.value.pageState)
        assertEquals("", viewModel.uiState.value.jalaliDateInput)
    }

    @Test
    fun doubleTapDebouncePreventsDuplicatePurchaseRequests() {
        val dataSource = FixtureDailySaleDataSource(
            initialHtml = readFixture("DailyReservation_page_sanitized.html"),
            reloadSequence = ArrayDeque(listOf(readFixture("DailyReservation_goto_unlocked_delta_sanitized.txt"))),
            saveDeltaText = readFixture("DailyReservation_save_success_delta_sanitized.txt")
        )
        var fakeClockMs = 1_000L
        val viewModel = DailySaleViewModel(
            repository = dataSource,
            nowElapsedMsProvider = { fakeClockMs }
        )

        kotlinx.coroutines.runBlocking {
            viewModel.ensurePageLoaded()
            viewModel.refreshDateStatus()
            viewModel.requestPurchaseConfirmation(DailySaleMeal.LUNCH)
            viewModel.confirmAndPurchase()
            // Immediate second call within 600ms debounce window
            fakeClockMs += 100L
            viewModel.confirmAndPurchase()
        }

        assertEquals(1, dataSource.purchaseCalls)
        assertTrue(viewModel.uiState.value.pageState?.rows?.get(1)?.status == DailySaleRowStatus.PURCHASED)
    }
}
