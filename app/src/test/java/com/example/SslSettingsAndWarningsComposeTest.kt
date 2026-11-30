package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.AppThemeMode
import com.example.data.network.NetworkErrorMapper
import com.example.ui.screens.LoginScreenContent
import com.example.ui.screens.SessionRestoreScreenContent
import com.example.ui.screens.SettingsScreenContent
import com.example.ui.theme.CullinanTheme
import com.example.ui.viewmodel.SessionRestoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SslSettingsAndWarningsComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderSettings(
        isCompatibilityModeActive: Boolean,
        isInsecureSslPersisted: Boolean = false,
        onToggleCompatibilityMode: (Boolean) -> Unit = {},
        onTogglePersistInsecureSsl: (Boolean) -> Unit = {}
    ) {
        composeRule.setContent {
            CullinanTheme {
                SettingsScreenContent(
                    currentThemeMode = AppThemeMode.SYSTEM,
                    isEncryptionAvailable = true,
                    canUseBiometric = false,
                    isBiometricEnabled = false,
                    baseUrl = "https://jeton.bums.ac.ir",
                    isCompatibilityModeActive = isCompatibilityModeActive,
                    isDevUnlocked = false,
                    versionName = "1.0.0",
                    versionCode = 66,
                    onNavigateBack = {},
                    onSelectTheme = {},
                    onToggleBiometric = {},
                    onOpenDeviceSecuritySettings = {},
                    onRecoveryWipeAndDisableLock = {},
                    onToggleCompatibilityMode = onToggleCompatibilityMode,
                    onOpenLogs = {},
                    onExportZip = {},
                    onClearLogs = {},
                    onExitDeveloperMode = {},
                    onVersionClick = {},
                    onCheckForUpdates = null,
                    isInsecureSslPersisted = isInsecureSslPersisted,
                    onTogglePersistInsecureSsl = onTogglePersistInsecureSsl
                )
            }
        }
    }

    @Test
    fun settingsInsecureSslShowsSecurityWarningDialogBeforeEnablingAndAllowsCancel() {
        val toggleEvents = mutableListOf<Boolean>()
        renderSettings(
            isCompatibilityModeActive = false,
            onToggleCompatibilityMode = { toggleEvents.add(it) }
        )

        composeRule.onNodeWithTag("settings_ssl_status_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("اتصال امن استاندارد").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_insecure_ssl_row").performScrollTo().assertIsOff()
        composeRule.onNodeWithTag("settings_insecure_ssl_warning_banner").assertDoesNotExist()

        // Tap switch OFF -> ON shows warning dialog instead of enabling immediately
        composeRule.onNodeWithTag("settings_insecure_ssl_row").performClick()
        composeRule.onNodeWithTag("insecure_ssl_confirm_dialog").assertIsDisplayed()
        assertTrue("Toggle must NOT fire before confirmation", toggleEvents.isEmpty())

        // Cancel keeps it off
        composeRule.onNodeWithTag("insecure_ssl_cancel_button").performClick()
        composeRule.onNodeWithTag("insecure_ssl_confirm_dialog").assertDoesNotExist()
        assertTrue(toggleEvents.isEmpty())

        // Re-open and confirm
        composeRule.onNodeWithTag("settings_insecure_ssl_row").performScrollTo().performClick()
        composeRule.onNodeWithTag("insecure_ssl_confirm_button").performClick()
        assertEquals(listOf(true), toggleEvents)
    }

    @Test
    fun settingsShowsActiveWarningBannerWhenEnabledAndTurnsOffWithoutDialog() {
        val toggleEvents = mutableListOf<Boolean>()
        renderSettings(
            isCompatibilityModeActive = true,
            isInsecureSslPersisted = false,
            onToggleCompatibilityMode = { toggleEvents.add(it) }
        )

        composeRule.onNodeWithText("اتصال غیرامن فعال").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_insecure_ssl_warning_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_insecure_ssl_row").performScrollTo().assertIsOn()

        // Turning OFF does not require confirmation dialog
        composeRule.onNodeWithTag("settings_insecure_ssl_row").performClick()
        composeRule.onNodeWithTag("insecure_ssl_confirm_dialog").assertDoesNotExist()
        assertEquals(listOf(false), toggleEvents)
    }

    @Test
    fun settingsPersistInsecureSslRequiresConfirmationWhenEnabling() {
        val persistEvents = mutableListOf<Boolean>()
        renderSettings(
            isCompatibilityModeActive = false,
            isInsecureSslPersisted = false,
            onTogglePersistInsecureSsl = { persistEvents.add(it) }
        )

        composeRule.onNodeWithTag("settings_persist_insecure_ssl_row").performScrollTo().assertIsOff()
        composeRule.onNodeWithTag("settings_persist_insecure_ssl_row").performClick()
        composeRule.onNodeWithTag("persist_insecure_ssl_confirm_dialog").assertIsDisplayed()
        assertTrue(persistEvents.isEmpty())

        composeRule.onNodeWithTag("persist_insecure_ssl_confirm_button").performClick()
        assertEquals(listOf(true), persistEvents)
    }

    @Test
    fun loginScreenShowsSettingsShortcutOnlyOnSslErrorAndDisplaysActiveWarningBanner() {
        var openSettingsCount = 0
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
                    errorMessage = NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE,
                    isCompatibilityModeActive = true,
                    onOpenSettings = { openSettingsCount++ },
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
                    isSslError = true
                )
            }
        }

        composeRule.onNodeWithTag("insecure_ssl_active_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_ssl_settings_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_ssl_settings_button").performClick()
        assertEquals(1, openSettingsCount)
    }

    @Test
    fun loginScreenHidesSslSettingsButtonForNonSslErrors() {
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
                    errorMessage = "نام کاربری یا رمز عبور اشتباه است.",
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
                    isSslError = false
                )
            }
        }

        composeRule.onNodeWithTag("login_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("login_ssl_settings_button").assertDoesNotExist()
        composeRule.onNodeWithTag("insecure_ssl_active_banner").assertDoesNotExist()
    }

    @Test
    fun sessionRestoreScreenShowsSslSettingsShortcutOnSslErrorAndWarningWhenActive() {
        var openedSettings = 0
        composeRule.setContent {
            CullinanTheme {
                SessionRestoreScreenContent(
                    restoreState = SessionRestoreState.NetworkError(
                        message = NetworkErrorMapper.SSL_HANDSHAKE_USER_MESSAGE,
                        isSslError = true
                    ),
                    isCompatibilityModeActive = true,
                    onRetryRestore = {},
                    onAbandonAndGoToLogin = {},
                    onTriggerBiometricClick = {},
                    onOpenDeviceSecuritySettings = {},
                    onOpenSettings = { openedSettings++ }
                )
            }
        }

        composeRule.onNodeWithTag("insecure_ssl_active_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_ssl_settings_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_ssl_settings_button").performClick()
        assertEquals(1, openedSettings)
    }
}
