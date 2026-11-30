package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.logger.AppLogger
import com.example.data.model.BasketActionButton
import com.example.data.model.BasketActionOutcome
import com.example.data.model.BasketItemState
import com.example.data.model.BasketPageSession
import com.example.data.model.BasketReloadResult
import com.example.data.model.BasketSlot
import com.example.data.model.BasketStatus
import com.example.data.model.DayMenu
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.WeeklyMenu
import com.example.data.parser.DeltaParser
import com.example.data.parser.FoodBasketParser
import com.example.data.repository.FoodBasketDataSource
import com.example.ui.screens.FoodBasketScreen
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.FoodBasketViewModel
import com.example.ui.viewmodel.UpcomingMenusFetcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class FoodBasketComposeTest {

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

    private class FixtureFoodBasketDataSource(
        private val initialHtml: String,
        private val reloadSequence: ArrayDeque<String>,
        private val actionSequence: ArrayDeque<Pair<BasketActionButton, String>>
    ) : FoodBasketDataSource {
        var openCalls = 0
            private set
        var reloadCalls = 0
            private set
        var actionCalls = 0
            private set

        val totalRequests: Int
            get() = openCalls + reloadCalls + actionCalls

        override suspend fun openSalePage(): Result<BasketPageSession> {
            openCalls++
            return Result.success(FoodBasketParser.parseInitialPage(initialHtml))
        }

        override suspend fun reloadSlot(
            slot: BasketSlot,
            session: BasketPageSession
        ): Result<BasketReloadResult> {
            reloadCalls++
            val rawDelta = reloadSequence.removeFirstOrNull()
                ?: error("Unexpected reloadSlot call #$reloadCalls")
            val delta = DeltaParser.parse(rawDelta)
            return Result.success(FoodBasketParser.parseUpdatePanelDelta(delta, slot, session))
        }

        override suspend fun executeSaleOrCancel(
            action: BasketActionButton,
            item: BasketItemState,
            session: BasketPageSession
        ): Result<BasketActionOutcome> {
            actionCalls++
            val (expectedAction, rawDelta) = actionSequence.removeFirstOrNull()
                ?: error("Unexpected executeSaleOrCancel call #$actionCalls")
            assertEquals(expectedAction, action)
            val delta = DeltaParser.parse(rawDelta)
            val parsed = FoodBasketParser.parseUpdatePanelDelta(delta, item.slot, session)
            return Result.success(
                BasketActionOutcome(
                    action = action,
                    isSuccess = delta.toastType.equals("success", ignoreCase = true),
                    toastType = delta.toastType.orEmpty(),
                    toastTitle = delta.toastTitle.orEmpty(),
                    toastMessage = delta.toastMessage.orEmpty(),
                    updatedItem = parsed.item,
                    updatedSession = parsed.updatedSession,
                    alertMessage = parsed.alertMessage
                )
            )
        }
    }

    private fun scrollBasketTo(tag: String) {
        composeRule.onNodeWithTag("basket_lazy_column")
            .performScrollToNode(hasTestTag(tag))
        composeRule.waitForIdle()
    }

    @Test
    fun sellRequiresExplicitConfirmationDialogAndUpdatesViaPostActionReload() {
        val dataSource = FixtureFoodBasketDataSource(
            initialHtml = readFixture("FoodBasketSale_page_sanitized.html"),
            reloadSequence = ArrayDeque(
                listOf(
                    readFixture("FoodBasket_reload_delta_sanitized.txt"),
                    readFixture("FoodBasket_reload_after_sell_delta_sanitized.txt")
                )
            ),
            actionSequence = ArrayDeque(
                listOf(
                    BasketActionButton.ACCEPT to readFixture("FoodBasket_sell_delta_sanitized.txt")
                )
            )
        )

        val viewModel = FoodBasketViewModel(dataSource)
        viewModel.updateWeeklyMenu(
            WeeklyMenu(
                weekDateRange = "1405/09/01 الی 1405/09/07",
                days = listOf(
                    DayMenu(
                        dayIndex = 3,
                        dayName = "سه‌شنبه",
                        dateJalali = "1405/09/03",
                        meals = mapOf(
                            MealType.LUNCH to listOf(
                                MealItem(
                                    id = "m1",
                                    mealType = MealType.LUNCH,
                                    dayIndex = 3,
                                    foodName = "نام غذای نمونه",
                                    diningHall = "سلف نمونه",
                                    priceRials = 180000L,
                                    priceFormatted = "180,000 ریال",
                                    calories = 0,
                                    status = ReservationStatus.RESERVED_LOCKED,
                                    count = 1
                                )
                            )
                        )
                    )
                )
            )
        )

        composeRule.setContent {
            CullinanTheme {
                FoodBasketScreen(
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

        // Wait until initial page session completes
        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.pageSession != null && !viewModel.uiState.value.isBusy
        }

        // Click the quick reserved meal chip (triggers btnFoodReload)
        scrollBasketTo("basket_quick_slot_1405/09/03_2")
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/03_2").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.currentItem != null && !viewModel.uiState.value.isBusy
        }

        scrollBasketTo("basket_result_card")
        composeRule.onNodeWithTag("basket_result_card").assertIsDisplayed()
        scrollBasketTo("basket_sell_button")
        composeRule.onNodeWithTag("basket_sell_button").assertIsDisplayed()

        val requestsBeforeTap = dataSource.totalRequests
        // Tap "فروش به سبد غذا" -> MUST open confirmation dialog, ZERO sell POST yet!
        composeRule.onNodeWithTag("basket_sell_button").performClick()
        composeRule.waitForIdle()

        assertEquals(
            "Tapping sell must not fire network request before dialog confirmation",
            requestsBeforeTap,
            dataSource.totalRequests
        )
        composeRule.onNodeWithTag("basket_dialog_confirm").assertIsDisplayed()
        composeRule.onNodeWithTag("basket_dialog_cancel").assertIsDisplayed()

        // Confirm dialog -> sends btnAccept + mandatory post-action sync btnFoodReload
        composeRule.onNodeWithTag("basket_dialog_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.currentItem?.status == BasketStatus.IN_BASKET &&
                !viewModel.uiState.value.isBusy
        }

        scrollBasketTo("basket_cancel_button")
        composeRule.onNodeWithTag("basket_cancel_button").assertIsDisplayed()

        scrollBasketTo("basket_feedback_banner")
        composeRule.onNodeWithTag("basket_feedback_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("basket_feedback_banner")
            .assertTextContains("این غذا به سبد غذایی جهت فروش اضافه شد", substring = true)

        assertEquals(1, dataSource.openCalls)
        assertEquals(2, dataSource.reloadCalls)
        assertEquals(1, dataSource.actionCalls)
        assertEquals(4, dataSource.totalRequests)
    }

    @Test
    fun dismissingConfirmationDialogSendsZeroNetworkRequests() {
        val dataSource = FixtureFoodBasketDataSource(
            initialHtml = readFixture("FoodBasketSale_page_sanitized.html"),
            reloadSequence = ArrayDeque(
                listOf(
                    readFixture("FoodBasket_reload_delta_sanitized.txt")
                )
            ),
            actionSequence = ArrayDeque()
        )

        val viewModel = FoodBasketViewModel(dataSource)

        composeRule.setContent {
            CullinanTheme {
                FoodBasketScreen(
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

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.pageSession != null && !viewModel.uiState.value.isBusy
        }

        scrollBasketTo("basket_meal_type_2")
        composeRule.onNodeWithTag("basket_meal_type_2").performClick()
        scrollBasketTo("basket_reload_button")
        composeRule.onNodeWithTag("basket_reload_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.currentItem != null && !viewModel.uiState.value.isBusy
        }

        scrollBasketTo("basket_sell_button")
        val countAfterReload = dataSource.totalRequests
        composeRule.onNodeWithTag("basket_sell_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("basket_dialog_cancel").performClick()
        composeRule.waitForIdle()

        assertEquals(countAfterReload, dataSource.totalRequests)
        assertEquals(0, dataSource.actionCalls)
        composeRule.onNodeWithTag("basket_sell_button").assertIsDisplayed()
        composeRule.onNodeWithTag("basket_sell_button").assertTextContains("فروش به سبد غذا", substring = true)
    }

    @Test
    fun thursdayAutoFetchedNextWeekSuggestionsRenderInOrderAndExcludePastDays() {
        val thursdayHtml = readFixture("FoodBasketSale_page_sanitized.html")
            .replace("value=\"1405/09/03\"", "value=\"1405/09/05\"")

        val dataSource = FixtureFoodBasketDataSource(
            initialHtml = thursdayHtml,
            reloadSequence = ArrayDeque(
                listOf(
                    readFixture("FoodBasket_reload_delta_sanitized.txt")
                )
            ),
            actionSequence = ArrayDeque()
        )

        val pastAndCurrentWeek = WeeklyMenu(
            weekDateRange = "1405/08/30 الی 1405/09/06",
            days = listOf(
                DayMenu(
                    dayIndex = 1,
                    dayName = "یکشنبه",
                    dateJalali = "1405/09/01",
                    meals = mapOf(
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "past1",
                                mealType = MealType.LUNCH,
                                dayIndex = 1,
                                foodName = "غذای گذشته",
                                diningHall = "سلف نمونه",
                                priceRials = 150000L,
                                priceFormatted = "150,000 ریال",
                                calories = 0,
                                status = ReservationStatus.RESERVED_LOCKED,
                                count = 1
                            )
                        )
                    )
                )
            )
        )
        val nextWeek = WeeklyMenu(
            weekDateRange = "1405/09/07 الی 1405/09/13",
            days = listOf(
                DayMenu(
                    dayIndex = 0,
                    dayName = "شنبه",
                    dateJalali = "1405/09/07",
                    meals = mapOf(
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "next1",
                                mealType = MealType.LUNCH,
                                dayIndex = 0,
                                foodName = "زرشک‌پلو هفته آینده",
                                diningHall = "سلف نمونه",
                                priceRials = 180000L,
                                priceFormatted = "180,000 ریال",
                                calories = 0,
                                status = ReservationStatus.RESERVED,
                                count = 1
                            )
                        )
                    )
                )
            )
        )

        val viewModel = FoodBasketViewModel(
            repository = dataSource,
            upcomingMenusFetcher = UpcomingMenusFetcher { includeNextWeek ->
                assertEquals(true, includeNextWeek)
                Result.success(listOf(pastAndCurrentWeek, nextWeek))
            },
            todayDateProvider = { "1405/09/05" }
        )

        composeRule.setContent {
            CullinanTheme {
                FoodBasketScreen(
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

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.pageSession != null &&
                !viewModel.uiState.value.isBusy &&
                !viewModel.uiState.value.isLoadingSuggestions &&
                viewModel.uiState.value.quickReservedSlots.isNotEmpty()
        }

        scrollBasketTo("basket_quick_slots_title")
        composeRule.onNodeWithTag("basket_quick_slots_title")
            .assertTextContains("وعده‌های قابل فروش (امروز و هفته آینده)", substring = true)

        composeRule.onNodeWithTag("basket_quick_slot_1405/09/01_2").assertDoesNotExist()
        scrollBasketTo("basket_quick_slot_1405/09/07_2")
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/07_2").assertIsDisplayed()
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/07_2").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.currentItem != null && !viewModel.uiState.value.isBusy
        }
        assertEquals(1, dataSource.reloadCalls)
    }

    @Test
    fun lunchOnlyModeHidesMealSelectorAndNonLunchSuggestions() {
        val dataSource = FixtureFoodBasketDataSource(
            initialHtml = readFixture("FoodBasketSale_page_sanitized.html"),
            reloadSequence = ArrayDeque(),
            actionSequence = ArrayDeque()
        )
        val viewModel = FoodBasketViewModel(
            repository = dataSource,
            todayDateProvider = { "1405/09/03" }
        )
        viewModel.setLunchOnlyMode(true)
        viewModel.updateWeeklyMenu(
            WeeklyMenu(
                weekDateRange = "1405/08/30 الی 1405/09/06",
                days = listOf(
                    DayMenu(
                        dayIndex = 3,
                        dayName = "سه‌شنبه",
                        dateJalali = "1405/09/03",
                        meals = mapOf(
                            MealType.BREAKFAST to listOf(
                                MealItem(
                                    id = "b1",
                                    mealType = MealType.BREAKFAST,
                                    dayIndex = 3,
                                    foodName = "صبحانه",
                                    diningHall = "سلف نمونه",
                                    priceRials = 50000L,
                                    priceFormatted = "50,000 ریال",
                                    calories = 0,
                                    status = ReservationStatus.RESERVED,
                                    count = 1
                                )
                            ),
                            MealType.LUNCH to listOf(
                                MealItem(
                                    id = "l1",
                                    mealType = MealType.LUNCH,
                                    dayIndex = 3,
                                    foodName = "قیمه",
                                    diningHall = "سلف نمونه",
                                    priceRials = 180000L,
                                    priceFormatted = "180,000 ریال",
                                    calories = 0,
                                    status = ReservationStatus.RESERVED,
                                    count = 1
                                )
                            ),
                            MealType.DINNER to listOf(
                                MealItem(
                                    id = "d1",
                                    mealType = MealType.DINNER,
                                    dayIndex = 3,
                                    foodName = "شام",
                                    diningHall = "سلف نمونه",
                                    priceRials = 120000L,
                                    priceFormatted = "120,000 ریال",
                                    calories = 0,
                                    status = ReservationStatus.RESERVED,
                                    count = 1
                                )
                            )
                        )
                    )
                )
            )
        )

        composeRule.setContent {
            CullinanTheme {
                FoodBasketScreen(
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

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.pageSession != null && !viewModel.uiState.value.isBusy
        }

        composeRule.onNodeWithTag("basket_meal_type_section").assertDoesNotExist()
        composeRule.onNodeWithTag("basket_meal_type_1").assertDoesNotExist()
        composeRule.onNodeWithTag("basket_meal_type_2").assertDoesNotExist()
        composeRule.onNodeWithTag("basket_meal_type_3").assertDoesNotExist()

        scrollBasketTo("basket_quick_slot_1405/09/03_2")
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/03_2").assertIsDisplayed()
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/03_1").assertDoesNotExist()
        composeRule.onNodeWithTag("basket_quick_slot_1405/09/03_3").assertDoesNotExist()
    }
}
