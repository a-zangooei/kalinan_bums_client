package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.model.AppThemeMode
import com.example.data.model.MealType
import com.example.ui.screens.DayPillModel
import com.example.ui.screens.SettingsScreenContent
import com.example.ui.screens.menu.MenuQuickJumpAndFilterBar
import com.example.ui.theme.CullinanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LocalStudentLunchOnlyComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun menuFilterBarHidesMealFilterRowWhenLunchOnlyEnabled() {
        val pills = listOf(
            DayPillModel(dayIndex = 0, dayName = "شنبه", isToday = true, hasReserved = true),
            DayPillModel(dayIndex = 1, dayName = "یکشنبه", isToday = false, hasReserved = false)
        )

        composeRule.setContent {
            CullinanTheme {
                Column {
                    MenuQuickJumpAndFilterBar(
                        dayPills = pills,
                        selectedDayIndex = 0,
                        selectedMealFilter = MealType.LUNCH,
                        onDayClick = {},
                        onMealFilterClick = {},
                        isLunchOnlyMode = true
                    )
                }
            }
        }

        composeRule.onNodeWithTag("day_tab_0").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_meal_filter_row").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_all_meals").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_BREAKFAST").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_LUNCH").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_DINNER").assertDoesNotExist()
    }

    @Test
    fun settingsLocalStudentToggleInvokesCallbackAndUpdatesSwitchState() {
        var toggledTo: Boolean? = null

        composeRule.setContent {
            CullinanTheme {
                SettingsScreenContent(
                    currentThemeMode = AppThemeMode.SYSTEM,
                    isEncryptionAvailable = true,
                    canUseBiometric = false,
                    isBiometricEnabled = false,
                    baseUrl = "https://jeton.bums.ac.ir",
                    isCompatibilityModeActive = false,
                    isDevUnlocked = false,
                    versionName = "1.0.0",
                    versionCode = 66,
                    onNavigateBack = {},
                    onSelectTheme = {},
                    onToggleBiometric = {},
                    onOpenDeviceSecuritySettings = {},
                    onRecoveryWipeAndDisableLock = {},
                    onToggleCompatibilityMode = {},
                    onOpenLogs = {},
                    onExportZip = {},
                    onClearLogs = {},
                    onExitDeveloperMode = {},
                    onVersionClick = {},
                    onCheckForUpdates = null,
                    isLocalStudentOnly = false,
                    onToggleLocalStudentOnly = { toggledTo = it }
                )
            }
        }

        composeRule.onNodeWithTag("settings_local_student_row").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_local_student_row").assertIsOff()
        composeRule.onNodeWithTag("settings_local_student_row").performClick()

        assertEquals(true, toggledTo)
    }
}
