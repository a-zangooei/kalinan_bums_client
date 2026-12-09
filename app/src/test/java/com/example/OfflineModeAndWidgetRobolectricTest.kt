package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.UserPreferences
import com.example.data.local.nutrition.AccountProfileEntity
import com.example.data.local.nutrition.CullinanDatabase
import com.example.data.local.nutrition.NutritionSyncCoordinator
import com.example.data.local.nutrition.RoomNutritionRepository
import com.example.data.model.DayMenu
import com.example.data.model.FoodOption
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.SelfOption
import com.example.data.model.UserSession
import com.example.data.model.WeeklyMenu
import com.example.ui.screens.LoginScreenContent
import com.example.ui.screens.SessionRestoreScreenContent
import com.example.ui.screens.nutrition.OfflineCachedMenuScreen
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.OfflineMenuUiState
import com.example.ui.viewmodel.SessionRestoreState
import com.example.widget.TodayMealsWidget
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class OfflineModeAndWidgetRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: CullinanDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CullinanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun loginScreen_showsOfflinePickerForMultipleCachedProfiles() {
        var selectedUser: String? = null
        val profiles = listOf(
            AccountProfileEntity("4031001", "علی رضایی", 250_000L, 1_000L, 1_000L),
            AccountProfileEntity("4031002", "مریم محمدی", 150_000L, 2_000L, 2_000L)
        )

        composeRule.setContent {
            CullinanTheme {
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
                    errorMessage = null,
                    isCompatibilityModeActive = false,
                    onOpenSettings = {},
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
                    offlineProfiles = profiles,
                    onEnterOfflineMode = { selectedUser = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_mode_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_account_picker_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_account_option_4031002").performClick()
        composeRule.waitForIdle()

        assertEquals("4031002", selectedUser)
    }

    @Test
    fun sessionRestoreScreen_hidesOfflineButtonWhenBiometricRequired() {
        val dummySession = UserSession(isLoggedIn = false, username = "4031001")
        val profiles = listOf(AccountProfileEntity("4031001", "کاربر", 0L, 0L, 1000L))

        composeRule.setContent {
            CullinanTheme {
                SessionRestoreScreenContent(
                    restoreState = SessionRestoreState.BiometricRequired(dummySession),
                    isCompatibilityModeActive = false,
                    onRetryRestore = {},
                    onAbandonAndGoToLogin = {},
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {},
                    offlineProfiles = profiles,
                    onEnterOfflineMode = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_mode_button").assertDoesNotExist()
    }

    @Test
    fun sessionRestoreScreen_showsOfflineButtonOnNetworkError() {
        val profiles = listOf(AccountProfileEntity("4031001", "کاربر", 0L, 0L, 1000L))

        composeRule.setContent {
            CullinanTheme {
                SessionRestoreScreenContent(
                    restoreState = SessionRestoreState.NetworkError("خطا در اتصال"),
                    isCompatibilityModeActive = false,
                    onRetryRestore = {},
                    onAbandonAndGoToLogin = {},
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {},
                    offlineProfiles = profiles,
                    onEnterOfflineMode = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_mode_button").assertIsDisplayed()
    }

    @Test
    fun offlineCachedMenuScreen_displaysCachedMealsWithoutNetwork() {
        val sampleMenu = WeeklyMenu(
            weekDateRange = "1405/08/16 الی 1405/08/22",
            studentName = "کاربر آفلاین",
            studentNumber = "4031001",
            creditText = "300,000 ریال",
            creditValueRials = 300_000L,
            days = listOf(
                DayMenu(
                    dayIndex = 0,
                    dayName = "شنبه",
                    dateJalali = "1405/08/16",
                    isToday = true,
                    meals = mapOf(
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "m1",
                                mealType = MealType.LUNCH,
                                dayIndex = 0,
                                foodName = "چلو خورشت قیمه",
                                diningHall = "سلف مرکزی",
                                priceRials = 140_000L,
                                priceFormatted = "140,000 ریال",
                                calories = 650,
                                status = ReservationStatus.RESERVED,
                                count = 1,
                                isEditable = true,
                                availableFoodOptions = listOf(FoodOption("1", "چلو خورشت قیمه", 140_000L)),
                                availableSelfOptions = listOf(SelfOption("s1", "سلف مرکزی"))
                            )
                        )
                    )
                )
            )
        )

        composeRule.setContent {
            CullinanTheme {
                OfflineCachedMenuScreen(
                    userSession = UserSession(isLoggedIn = false, username = "4031001", studentName = "کاربر آفلاین", studentNumber = "4031001"),
                    offlineState = OfflineMenuUiState(menu = sampleMenu),
                    isLocalStudentOnly = false,
                    onSelectWeek = {},
                    onSelectDay = {},
                    onSelectMealFilter = {},
                    onGoOnline = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_cached_menu_screen").assertIsDisplayed()
    }

    @Test
    fun widgetSnapshot_honorsLocalStudentLunchOnlyPreference() = runBlocking {
        val repo = RoomNutritionRepository(db)
        val sync = NutritionSyncCoordinator(db, null, repo)
        val prefs = UserPreferences(context).apply {
            lastActiveNutritionUsername = "4031001"
            isLocalStudentOnly = false
        }

        val today = "1405/08/16"
        val menu = WeeklyMenu(
            weekDateRange = "$today الی $today",
            studentName = "دانشجو",
            studentNumber = "4031001",
            creditText = "200,000 ریال",
            creditValueRials = 200_000L,
            days = listOf(
                DayMenu(
                    dayIndex = 0,
                    dayName = "شنبه",
                    dateJalali = today,
                    isToday = true,
                    meals = mapOf(
                        MealType.BREAKFAST to listOf(
                            MealItem(
                                id = "b",
                                mealType = MealType.BREAKFAST,
                                dayIndex = 0,
                                foodName = "پنیر و گردو",
                                diningHall = "سلف",
                                priceRials = 40_000L,
                                priceFormatted = "40,000 ریال",
                                calories = 320,
                                status = ReservationStatus.RESERVED,
                                count = 1,
                                availableFoodOptions = listOf(FoodOption("b1", "پنیر و گردو", 40_000L))
                            )
                        ),
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "l",
                                mealType = MealType.LUNCH,
                                dayIndex = 0,
                                foodName = "کباب تابه ای",
                                diningHall = "سلف",
                                priceRials = 160_000L,
                                priceFormatted = "160,000 ریال",
                                calories = 680,
                                status = ReservationStatus.RESERVED,
                                count = 1,
                                availableFoodOptions = listOf(FoodOption("l1", "کباب تابه ای", 160_000L))
                            )
                        )
                    )
                )
            )
        )
        sync.syncWeeklyMenuSuspending("4031001", menu)

        val allMealsSnap = TodayMealsWidget.loadTodayWidgetSnapshot(context, db, prefs, today)
        assertNotNull(allMealsSnap)
        assertEquals(3, allMealsSnap!!.meals.size)

        prefs.isLocalStudentOnly = true
        val lunchOnlySnap = TodayMealsWidget.loadTodayWidgetSnapshot(context, db, prefs, today)
        assertNotNull(lunchOnlySnap)
        assertEquals(1, lunchOnlySnap!!.meals.size)
        assertTrue(lunchOnlySnap.meals.single().mealType == MealType.LUNCH)
        assertEquals("کباب تابه ای", lunchOnlySnap.meals.single().foodName)
    }

    @Test
    fun widgetSnapshot_handlesNoProfilesAndMissingTodayMenuSafelyOffline() = runBlocking {
        val prefs = UserPreferences(context).apply {
            lastActiveNutritionUsername = ""
            isLocalStudentOnly = false
        }
        val emptySnap = TodayMealsWidget.loadTodayWidgetSnapshot(context, db, prefs, "1405/08/16")
        assertNull(emptySnap)

        val repo = RoomNutritionRepository(db)
        val sync = NutritionSyncCoordinator(db, null, repo)
        val otherDayMenu = WeeklyMenu(
            weekDateRange = "1405/08/16 الی 1405/08/22",
            studentName = "دانشجو",
            studentNumber = "4031001",
            creditText = "100,000 ریال",
            creditValueRials = 100_000L,
            days = listOf(
                DayMenu(
                    dayIndex = 0,
                    dayName = "شنبه",
                    dateJalali = "1405/08/16",
                    isToday = false,
                    meals = mapOf(
                        MealType.LUNCH to listOf(
                            MealItem(
                                id = "l",
                                mealType = MealType.LUNCH,
                                dayIndex = 0,
                                foodName = "عدس پلو",
                                diningHall = "سلف",
                                priceRials = 100_000L,
                                priceFormatted = "100,000 ریال",
                                calories = 500,
                                status = ReservationStatus.RESERVED,
                                count = 1,
                                availableFoodOptions = listOf(FoodOption("l1", "عدس پلو", 100_000L))
                            )
                        )
                    )
                )
            )
        )
        sync.syncWeeklyMenuSuspending("4031001", otherDayMenu)

        val missingTodaySnap = TodayMealsWidget.loadTodayWidgetSnapshot(context, db, prefs, "1405/08/18")
        assertNotNull(missingTodaySnap)
        assertFalse(missingTodaySnap!!.hasCachedTodayMenu)
        assertTrue(missingTodaySnap.meals.all { it.foodName == null })
    }
}
