package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.screens.menu.SurveyWebViewScreenContent
import com.example.ui.screens.menu.SurveyWebViewSecurityPolicy
import com.example.ui.theme.CullinanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SurveyWebViewSslCompatibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun policy_allowsSslProceedOnlyWhenCompatibilityActiveAndUniversityDomainMatches() {
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                isCompatibilityModeActive = true,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                isCompatibilityModeActive = true,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "HTTPS://JETON.BUMS.AC.IR:443/Survey/Survey_Answer.aspx?id=12"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                isCompatibilityModeActive = true,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://survey.bums.ac.ir/Survey/Survey_Answer.aspx"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                isCompatibilityModeActive = true,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://sub.jeton.bums.ac.ir/Survey/Survey_Answer.aspx"
            )
        )
    }

    @Test
    fun policy_blocksSslProceedWhenCompatibilityModeOff() {
        assertFalse(
            SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                isCompatibilityModeActive = false,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldBlockScreenOnSslError(
                isCompatibilityModeActive = false,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldBlockScreenOnSslError(
                isCompatibilityModeActive = false,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://survey.bums.ac.ir/Survey_Answer.aspx"
            )
        )
        assertTrue(
            SurveyWebViewSecurityPolicy.shouldBlockScreenOnSslError(
                isCompatibilityModeActive = false,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = null
            )
        )
    }

    @Test
    fun policy_neverProceedsOnThirdPartyOrSpoofedHostsEvenInCompatibilityMode() {
        val spoofedOrExternalUrls = listOf(
            "https://evil.com/Survey_Answer.aspx",
            "https://jeton.bums.ac.ir.evil.com/Survey_Answer.aspx",
            "https://fakebums.ac.ir/Survey_Answer.aspx",
            "https://user:pass@jeton.bums.ac.ir/Survey_Answer.aspx",
            "http://jeton.bums.ac.ir/Survey_Answer.aspx",
            "javascript:alert(1)",
            "file:///data/local/tmp/x.html",
            "",
            null
        )

        for (candidate in spoofedOrExternalUrls) {
            assertFalse(
                "Expected SSL proceed denial for $candidate",
                SurveyWebViewSecurityPolicy.shouldProceedOnSslError(
                    isCompatibilityModeActive = true,
                    portalHost = "jeton.bums.ac.ir",
                    errorUrl = candidate
                )
            )
        }

        // Third-party asset failure in compatibility mode cancels the asset without blocking portal page
        assertFalse(
            SurveyWebViewSecurityPolicy.shouldBlockScreenOnSslError(
                isCompatibilityModeActive = true,
                portalHost = "jeton.bums.ac.ir",
                errorUrl = "https://cdn.thirdparty.example/font.woff2"
            )
        )
    }

    @Test
    fun policy_validatesSurveyUrlAndEnforcesHttpsNavigationAndSubresources() {
        val base = "https://jeton.bums.ac.ir"
        val fallback = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx"

        assertEquals(
            "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx?id=5",
            SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
                rawSurveyUrl = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx?id=5",
                fallbackUrl = fallback,
                basePortalUrl = base
            )
        )
        assertEquals(
            "https://survey.bums.ac.ir/Form?id=9",
            SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
                rawSurveyUrl = "https://survey.bums.ac.ir/Form?id=9",
                fallbackUrl = fallback,
                basePortalUrl = base
            )
        )
        assertEquals(
            fallback,
            SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
                rawSurveyUrl = "http://jeton.bums.ac.ir/Survey/Survey_Answer.aspx",
                fallbackUrl = fallback,
                basePortalUrl = base
            )
        )
        assertEquals(
            fallback,
            SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
                rawSurveyUrl = "https://attacker.example/phish",
                fallbackUrl = fallback,
                basePortalUrl = base
            )
        )
        assertEquals(
            fallback,
            SurveyWebViewSecurityPolicy.resolveSafeSurveyUrl(
                rawSurveyUrl = "javascript:alert(1)",
                fallbackUrl = fallback,
                basePortalUrl = base
            )
        )

        assertTrue(SurveyWebViewSecurityPolicy.isAllowedWebScheme("https://jeton.bums.ac.ir/x"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("http://127.0.0.1:8080/x"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("http://jeton.bums.ac.ir/x"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("https://user@jeton.bums.ac.ir/x"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("javascript:void(0)"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("file:///etc/hosts"))
        assertFalse(SurveyWebViewSecurityPolicy.isAllowedWebScheme("intent://scan/#Intent;end"))

        assertTrue(SurveyWebViewSecurityPolicy.isBlockedSubresourceScheme("http"))
        assertTrue(SurveyWebViewSecurityPolicy.isBlockedSubresourceScheme("file"))
        assertTrue(SurveyWebViewSecurityPolicy.isBlockedSubresourceScheme("content"))
        assertFalse(SurveyWebViewSecurityPolicy.isBlockedSubresourceScheme("https"))
    }

    @Test
    fun ui_whenCompatibilityModeActive_showsAmberWarningBannerAndWebViewContent() {
        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                SurveyWebViewScreenContent(
                    portalHost = "jeton.bums.ac.ir",
                    pageProgress = 100,
                    isPageLoading = false,
                    isSurveyCompletedDetected = false,
                    isCompatibilityModeActive = true,
                    sslBlockedError = false,
                    onCloseAndRefresh = {},
                    onRefresh = {},
                    onOpenExternalBrowser = {},
                    webViewContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("fake_webview_slot")
                        ) {
                            Text("Survey Loaded")
                        }
                    }
                )
            }
        }

        composeRule.onNodeWithTag("survey_webview_ssl_compatibility_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("fake_webview_slot").assertIsDisplayed()
        composeRule.onNodeWithTag("survey_webview_ssl_error_card").assertDoesNotExist()
    }

    @Test
    fun ui_whenCompatibilityModeOffAndSslError_showsBlockedCardWithOnlyExternalBrowserAction() {
        var externalOpenedCount = 0
        var refreshCount = 0
        var closeCount = 0

        composeRule.setContent {
            CullinanTheme(darkTheme = true) {
                SurveyWebViewScreenContent(
                    portalHost = "jeton.bums.ac.ir",
                    pageProgress = 0,
                    isPageLoading = false,
                    isSurveyCompletedDetected = false,
                    isCompatibilityModeActive = false,
                    sslBlockedError = true,
                    onCloseAndRefresh = { closeCount++ },
                    onRefresh = { refreshCount++ },
                    onOpenExternalBrowser = { externalOpenedCount++ },
                    webViewContent = {
                        Box(modifier = Modifier.testTag("fake_webview_slot"))
                    }
                )
            }
        }

        composeRule.onNodeWithTag("survey_webview_ssl_compatibility_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("fake_webview_slot").assertDoesNotExist()
        composeRule.onNodeWithTag("survey_webview_ssl_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("survey_webview_ssl_external_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, externalOpenedCount)

        composeRule.onNodeWithTag("survey_webview_refresh_button").performClick()
        assertEquals(1, refreshCount)

        composeRule.onNodeWithTag("survey_webview_done_button").performClick()
        assertEquals(1, closeCount)
    }
}
