package com.example

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.captcha.solver.MlKitLazyInit
import com.example.data.captcha.solver.PlayServicesOcrModuleClient
import com.example.data.local.EncryptedSessionStore
import com.example.data.local.PersistedSessionMeta
import com.example.data.local.UserPreferences
import com.example.data.logger.EmergencyCrashStore
import com.example.data.model.AppThemeMode
import com.example.ui.components.EmergencyCrashRecoveryScreen
import com.example.ui.theme.CullinanTheme
import okhttp3.Cookie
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KalinanApplication::class, qualifiers = "w411dp-h891dp")
class StartupCrashHardeningRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        EmergencyCrashStore.acknowledgeCrashReport(context)
        MlKitLazyInit.resetForTest()
        context.getSharedPreferences(UserPreferences.UI_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        EmergencyCrashStore.acknowledgeCrashReport(context)
        MlKitLazyInit.resetForTest()
    }

    @Test
    fun `application and MainActivity cold launch succeeds cleanly without MlKitInitProvider`() {
        val pm = context.packageManager
        val appInfo = context.applicationInfo
        assertEquals(KalinanApplication::class.java.name, appInfo.className)

        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PROVIDERS
        )
        val providerNames = pkgInfo.providers?.map { it.name }.orEmpty()
        assertFalse(
            "MlKitInitProvider must be removed from merged manifest for lazy initialization",
            providerNames.contains("com.google.mlkit.common.internal.MlKitInitProvider")
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        assertFalse(activity.isFinishing)
        assertNull(EmergencyCrashStore.getPendingCrashReport(context))
        controller.pause().stop().destroy()
    }

    @Test
    fun `MainActivity surfaces crash recovery instead of normal launch when prior crash marker exists`() {
        EmergencyCrashStore.updateStage("ComposeKalinanApp")
        EmergencyCrashStore.recordCrash(
            context = context,
            threadName = "main",
            throwable = IllegalStateException("Simulated launch crash")
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        assertFalse(activity.isFinishing)
        assertNotNull(EmergencyCrashStore.getPendingCrashReport(context))
        controller.pause().stop().destroy()
    }

    @Test
    fun `EmergencyCrashStore sanitizes sensitive data builds share intent and acknowledges cleanly`() {
        val recorded = EmergencyCrashStore.recordCrash(
            context = context,
            threadName = "main",
            throwable = RuntimeException("Crash with ASP.NET_SessionId=abc123secret Cookie: foo=bar"),
            stageHint = "ActivityOnCreateInit"
        )
        assertNotNull(recorded)

        val loaded = EmergencyCrashStore.getPendingCrashReport(context)
        assertNotNull(loaded)
        assertEquals("ActivityOnCreateInit", loaded!!.stageHint)
        assertFalse(loaded.message.contains("abc123secret"))
        assertFalse(loaded.stackTrace.contains("abc123secret"))

        val shareText = EmergencyCrashStore.buildShareableReportText(loaded)
        assertTrue(shareText.contains("Kalinan Emergency Crash Report"))
        assertFalse(shareText.contains("abc123secret"))

        val shareIntent = EmergencyCrashStore.buildShareCrashIntent(
            context = context,
            report = loaded,
            sslCompatibilityActive = false
        )
        assertEquals(Intent.ACTION_SEND, shareIntent.action)

        EmergencyCrashStore.acknowledgeCrashReport(context)
        assertNull(EmergencyCrashStore.getPendingCrashReport(context))
    }

    @Test
    fun `EmergencyCrashRecoveryScreen renders details and invokes continue reset and share actions`() {
        val report = EmergencyCrashStore.recordCrash(
            context = context,
            threadName = "RenderThread",
            throwable = IllegalArgumentException("Simulated startup failure"),
            stageHint = "ActivityPreCreate"
        )!!

        var shared = false
        var continued = false
        var resetClicked = false

        composeRule.setContent {
            CullinanTheme(themeMode = AppThemeMode.LIGHT) {
                EmergencyCrashRecoveryScreen(
                    report = report,
                    isSslCompatibilityActive = false,
                    onContinue = { continued = true },
                    onSafeResetAndContinue = { resetClicked = true },
                    onShareReport = { shared = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emergency_crash_recovery_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("emergency_crash_details_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emergency_crash_stack_trace").assertIsDisplayed()

        composeRule.onNodeWithTag("emergency_crash_share_button").performClick()
        assertTrue(shared)

        composeRule.onNodeWithTag("emergency_crash_reset_session_button").performClick()
        assertTrue(resetClicked)

        composeRule.onNodeWithTag("emergency_crash_continue_button").performClick()
        assertTrue(continued)
    }

    @Test
    fun `EncryptedSessionStore recovers from single-shot Tink keyset corruption and guards runtime exceptions`() {
        val attempts = AtomicInteger(0)
        val shouldThrowRuntimeRead = AtomicBoolean(false)

        val backing = context.getSharedPreferences("test_session_recover_1", Context.MODE_PRIVATE)
        backing.edit().clear().commit()

        val recoveringFactory = EncryptedSessionStore.SecurePrefsFactory {
            if (attempts.incrementAndGet() == 1) {
                throw GeneralSecurityException("Simulated AEADBadTagException on first open")
            }
            ThrowingOnDemandSharedPreferences(backing, shouldThrowRuntimeRead)
        }

        val store = EncryptedSessionStore(context, recoveringFactory)
        assertEquals(2, attempts.get())
        assertTrue(store.isAvailable)

        val validCookie = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("session_ok")
            .hostOnlyDomain("food.bums.ac.ir")
            .path("/")
            .expiresAt(System.currentTimeMillis() + 60_000L)
            .build()
        store.persistAuthenticatedSession(
            cookies = listOf(validCookie),
            meta = PersistedSessionMeta(username = "401001")
        )
        assertTrue(store.hasRestorableSession())

        // Now simulate runtime AEADBadTagException on decryption read
        shouldThrowRuntimeRead.set(true)
        assertFalse(store.hasRestorableSession())
        assertFalse(store.isAvailable)
        assertTrue(store.loadCookies().isEmpty())
        assertNull(store.loadSessionMeta())
    }

    @Test
    fun `UserPreferences self-heals on initial corruption and shields runtime credential reads without crashing`() {
        val attempts = AtomicInteger(0)
        val shouldThrowRuntimeRead = AtomicBoolean(false)
        val backing = context.getSharedPreferences("test_user_prefs_recover_1", Context.MODE_PRIVATE)
        backing.edit().clear().commit()

        val prefs = UserPreferences(
            context,
            UserPreferences.SecurePrefsFactory {
                if (attempts.incrementAndGet() == 1) {
                    throw GeneralSecurityException("Simulated KeyStore invalidation")
                }
                ThrowingOnDemandSharedPreferences(backing, shouldThrowRuntimeRead)
            }
        )

        assertEquals(2, attempts.get())
        assertTrue(prefs.isEncryptionAvailable)
        prefs.themeMode = AppThemeMode.DARK
        prefs.rememberMe = true
        prefs.saveCredentials("student1", "secret1")
        assertTrue(prefs.hasSavedCredentials())

        // Runtime Tink decryption error must NOT crash caller; fails closed while keeping UI prefs intact
        shouldThrowRuntimeRead.set(true)
        assertFalse(prefs.hasSavedCredentials())
        assertFalse(prefs.isEncryptionAvailable)
        assertEquals("", prefs.savedUsername)
        assertEquals("", prefs.savedPassword)
        assertFalse(prefs.rememberMe)
        assertFalse(prefs.isBiometricLockEnabled)
        assertEquals(AppThemeMode.DARK, prefs.themeMode)
    }

    @Test
    fun `PlayServicesOcrModuleClient checks availability safely without eager MlKitInitProvider`() {
        val client = PlayServicesOcrModuleClient(context)
        val availability = client.checkPlayServicesAvailability()
        assertNotNull(availability)
    }

    private class ThrowingOnDemandSharedPreferences(
        private val delegate: SharedPreferences,
        private val shouldThrow: AtomicBoolean
    ) : SharedPreferences {
        private fun checkThrow() {
            if (shouldThrow.get()) {
                throw SecurityException("Simulated Tink AEADBadTagException at runtime")
            }
        }

        override fun getAll(): MutableMap<String, *> {
            checkThrow()
            return delegate.all
        }

        override fun getString(key: String?, defValue: String?): String? {
            checkThrow()
            return delegate.getString(key, defValue)
        }

        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            checkThrow()
            return delegate.getStringSet(key, defValues)
        }

        override fun getInt(key: String?, defValue: Int): Int {
            checkThrow()
            return delegate.getInt(key, defValue)
        }

        override fun getLong(key: String?, defValue: Long): Long {
            checkThrow()
            return delegate.getLong(key, defValue)
        }

        override fun getFloat(key: String?, defValue: Float): Float {
            checkThrow()
            return delegate.getFloat(key, defValue)
        }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean {
            checkThrow()
            return delegate.getBoolean(key, defValue)
        }

        override fun contains(key: String?): Boolean {
            checkThrow()
            return delegate.contains(key)
        }

        override fun edit(): SharedPreferences.Editor {
            checkThrow()
            return delegate.edit()
        }

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            delegate.registerOnSharedPreferenceChangeListener(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            delegate.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
}
