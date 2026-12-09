package com.example

import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.menu.SurveyWebViewLifecycleController
import com.example.ui.screens.menu.SurveyWebViewScreen
import com.example.ui.screens.menu.SurveyWebViewScreenContent
import com.example.ui.screens.menu.defaultReleaseWebView
import com.example.ui.theme.CullinanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SurveyWebViewLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class CountingWebView(context: Context) : WebView(context) {
        var canGoBackReturnValue = false
        var goBackCalls = 0
        var reloadCalls = 0
        var destroyCalls = 0
        var stopLoadingCalls = 0

        override fun canGoBack(): Boolean = canGoBackReturnValue

        override fun goBack() {
            goBackCalls++
        }

        override fun reload() {
            reloadCalls++
        }

        override fun stopLoading() {
            stopLoadingCalls++
            super.stopLoading()
        }

        override fun destroy() {
            destroyCalls++
            super.destroy()
        }
    }

    @Test
    fun controller_releasesEachWebViewAtMostOnceAcrossOnReleaseAndOnDisposeOrders() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val wv1 = CountingWebView(context)
        var destroyCount1 = 0
        val controller1 = SurveyWebViewLifecycleController { destroyCount1++ }
        controller1.attach(wv1)
        assertTrue(controller1.isActiveWebView(wv1))

        // Order A: AndroidView.onRelease runs first, then DisposableEffect.onDispose runs
        controller1.release(wv1)
        controller1.releaseCurrent()
        controller1.release(wv1)
        assertEquals(1, destroyCount1)
        assertFalse(controller1.isActiveWebView(wv1))

        val wv2 = CountingWebView(context)
        var destroyCount2 = 0
        val controller2 = SurveyWebViewLifecycleController { destroyCount2++ }
        controller2.attach(wv2)

        // Order B: DisposableEffect.onDispose runs first, then AndroidView.onRelease runs
        controller2.releaseCurrent()
        controller2.release(wv2)
        assertEquals(1, destroyCount2)
        assertFalse(controller2.isActiveWebView(wv2))
    }

    @Test
    fun controller_blocksNavigationAndReloadCallsAfterDisposal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wv = CountingWebView(context).apply {
            canGoBackReturnValue = true
        }
        val controller = SurveyWebViewLifecycleController()

        controller.attach(wv)
        assertTrue(controller.canGoBack())
        assertTrue(controller.goBackIfPossible())
        assertEquals(1, wv.goBackCalls)
        assertTrue(controller.reloadIfActive())
        assertEquals(1, wv.reloadCalls)

        controller.release(wv)

        assertFalse(controller.isActiveWebView(wv))
        assertFalse(controller.canGoBack())
        assertFalse(controller.goBackIfPossible())
        assertFalse(controller.reloadIfActive())
        assertEquals(1, wv.goBackCalls)
        assertEquals(1, wv.reloadCalls)
        assertEquals(1, wv.destroyCalls)
    }

    @Test
    fun controller_attachingReplacementReleasesPreviousAndIgnoresStaleRelease() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wv1 = CountingWebView(context)
        val wv2 = CountingWebView(context)
        val destroyed = mutableListOf<WebView>()
        val controller = SurveyWebViewLifecycleController { destroyed.add(it) }

        controller.attach(wv1)
        controller.attach(wv2)
        assertEquals(listOf<WebView>(wv1), destroyed)
        assertFalse(controller.isActiveWebView(wv1))
        assertTrue(controller.isActiveWebView(wv2))

        // Late onRelease for wv1 must not destroy wv1 again or affect wv2
        controller.release(wv1)
        assertEquals(listOf<WebView>(wv1), destroyed)
        assertTrue(controller.isActiveWebView(wv2))

        controller.releaseCurrent()
        assertEquals(listOf<WebView>(wv1, wv2), destroyed)
        assertFalse(controller.isActiveWebView(wv2))
    }

    @Test
    fun defaultReleaseWebView_detachesFromParentClearsClientsAndDestroysOnce() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = FrameLayout(context)
        val wv = CountingWebView(context)
        val originalClient = object : WebViewClient() {}
        wv.webChromeClient = object : WebChromeClient() {}
        wv.webViewClient = originalClient
        container.addView(wv)

        defaultReleaseWebView(wv)

        assertNull(wv.parent)
        assertEquals(0, container.childCount)
        assertNull(wv.webChromeClient)
        assertNotSame(originalClient, wv.webViewClient)
        assertEquals(1, wv.stopLoadingCalls)
        assertEquals(1, wv.destroyCalls)
        assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    @Test
    fun screen_enterAndExitCompositionMultipleTimesDisposesSafely() {
        var showSurvey by mutableStateOf(true)
        var closeCallbacks = 0

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                if (showSurvey) {
                    SurveyWebViewScreen(
                        surveyUrl = "https://jeton.bums.ac.ir/Survey/Survey_Answer.aspx",
                        onCloseAndRefresh = {
                            closeCallbacks++
                            showSurvey = false
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("survey_webview_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("survey_webview_close_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, closeCallbacks)

        // Re-open and close via done button to ensure no stale state or crash across cycles
        showSurvey = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("survey_webview_done_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, closeCallbacks)
    }

    @Test
    fun screenContent_whenWebViewInitError_showsExternalBrowserFallbackCard() {
        var externalClicked = 0
        var refreshed = 0

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                SurveyWebViewScreenContent(
                    portalHost = "jeton.bums.ac.ir",
                    pageProgress = 0,
                    isPageLoading = false,
                    isSurveyCompletedDetected = false,
                    isCompatibilityModeActive = false,
                    sslBlockedError = false,
                    webViewInitError = true,
                    onCloseAndRefresh = {},
                    onRefresh = { refreshed++ },
                    onOpenExternalBrowser = { externalClicked++ },
                    webViewContent = {}
                )
            }
        }

        composeRule.onNodeWithTag("survey_webview_ssl_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("survey_webview_ssl_external_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, externalClicked)

        composeRule.onNodeWithTag("survey_webview_refresh_button").performClick()
        assertEquals(1, refreshed)
    }
}
