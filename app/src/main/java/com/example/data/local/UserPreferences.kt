package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.data.logger.AppLogger
import com.example.data.model.AppThemeMode

class UserPreferences @VisibleForTesting internal constructor(
    context: Context,
    securePrefsFactory: SecurePrefsFactory
) {

    constructor(context: Context) : this(context, DefaultSecurePrefsFactory)

    fun interface SecurePrefsFactory {
        fun create(context: Context): SharedPreferences
    }

    private object DefaultSecurePrefsFactory : SecurePrefsFactory {
        override fun create(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            return EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    private val appContext: Context = context.applicationContext ?: context
    private val uiPrefs: SharedPreferences =
        appContext.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)

    private val cryptoLock = Any()

    @Volatile
    private var securePrefs: SharedPreferences?

    @Volatile
    var isEncryptionAvailable: Boolean
        private set

    val encryptionFailureReason: String?

    init {
        val result = EncryptedPrefsRecovery.createWithRecovery(
            context = appContext,
            component = "UserPreferences",
            prefsName = ENCRYPTED_PREFS_NAME,
            allowKeyStoreAliasReset = securePrefsFactory === DefaultSecurePrefsFactory,
            allEncryptedPrefsNames = listOf(
                ENCRYPTED_PREFS_NAME,
                EncryptedSessionStore.ENCRYPTED_SESSION_PREFS_NAME
            ),
            createBlock = { ctx -> securePrefsFactory.create(ctx) }
        )

        securePrefs = result.prefs
        isEncryptionAvailable = result.prefs != null
        encryptionFailureReason = result.failureReason
        if (result.failureThrowable != null) {
            AppLogger.logWarn(
                component = "UserPreferences",
                operation = "EncryptedPrefsUnavailable",
                message = "EncryptedSharedPreferences initialization failed (${result.failureThrowable.javaClass.simpleName}); credential storage disabled",
                throwable = result.failureThrowable
            )
        }

        migrateLegacyAndUiPreferences(appContext)
    }

    private inline fun <T> runCryptoSafe(
        operation: String,
        defaultValue: T,
        block: (SharedPreferences) -> T
    ): T {
        val enc = securePrefs ?: return defaultValue
        return synchronized(cryptoLock) {
            val activeEnc = securePrefs ?: return@synchronized defaultValue
            try {
                block(activeEnc)
            } catch (t: Throwable) {
                AppLogger.logWarn(
                    component = "UserPreferences",
                    operation = "EncryptedPrefsRuntimeFailure",
                    message = "Encrypted preferences $operation failed (${t.javaClass.simpleName}); disabling and purging unreadable store",
                    throwable = t
                )
                securePrefs = null
                isEncryptionAvailable = false
                EncryptedPrefsRecovery.deleteSharedPrefsSafely(appContext, ENCRYPTED_PREFS_NAME)
                defaultValue
            }
        }
    }

    private fun migrateLegacyAndUiPreferences(context: Context) {
        try {
            // 1. Preserve non-sensitive UI preferences previously kept in encrypted prefs
            runCryptoSafe("migrateUiPrefsFromEncrypted", Unit) { enc ->
                if (!uiPrefs.contains(KEY_THEME_MODE) && enc.contains(KEY_THEME_MODE)) {
                    val existingTheme = enc.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
                    uiPrefs.edit().putString(KEY_THEME_MODE, existingTheme).apply()
                }
                if (!uiPrefs.contains(KEY_DEV_MODE) && enc.contains(KEY_DEV_MODE)) {
                    val existingDev = enc.getBoolean(KEY_DEV_MODE, false)
                    uiPrefs.edit().putBoolean(KEY_DEV_MODE, existingDev).apply()
                }
            }

            // 2. Migrate and purge legacy unencrypted preferences if present
            val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            if (legacyPrefs.all.isNotEmpty()) {
                val legacyTheme = legacyPrefs.getString(KEY_THEME_MODE, null)
                if (legacyTheme != null && !uiPrefs.contains(KEY_THEME_MODE)) {
                    uiPrefs.edit().putString(KEY_THEME_MODE, legacyTheme).apply()
                }
                if (legacyPrefs.contains(KEY_DEV_MODE) && !uiPrefs.contains(KEY_DEV_MODE)) {
                    uiPrefs.edit().putBoolean(KEY_DEV_MODE, legacyPrefs.getBoolean(KEY_DEV_MODE, false)).apply()
                }

                val legacyUser = legacyPrefs.getString(KEY_USERNAME, "") ?: ""
                val legacyPass = legacyPrefs.getString(KEY_PASSWORD, "") ?: ""
                val legacyRem = legacyPrefs.getBoolean(KEY_REMEMBER_ME, false)

                runCryptoSafe("migrateLegacyCredentials", Unit) { enc ->
                    if (legacyRem && legacyUser.isNotEmpty() && !enc.contains(KEY_USERNAME)) {
                        enc.edit()
                            .putString(KEY_USERNAME, legacyUser)
                            .putString(KEY_PASSWORD, legacyPass)
                            .putBoolean(KEY_REMEMBER_ME, true)
                            .putInt(KEY_MIGRATION_VERSION, CURRENT_MIGRATION_VERSION)
                            .apply()
                        AppLogger.logInfo("UserPreferences", "LegacyMigration", "Migrated legacy saved credentials to MasterKey AES256_GCM store")
                    }
                }

                // Always purge legacy plaintext store so credentials cannot remain unencrypted
                legacyPrefs.edit().clear().apply()
            }

            // 3. Enforce invariant: if rememberMe is false, ensure no credentials linger in securePrefs
            runCryptoSafe("enforceCredentialInvariant", Unit) { enc ->
                val rem = enc.getBoolean(KEY_REMEMBER_ME, false)
                if (!rem && (enc.contains(KEY_USERNAME) || enc.contains(KEY_PASSWORD))) {
                    enc.edit()
                        .remove(KEY_USERNAME)
                        .remove(KEY_PASSWORD)
                        .apply()
                    AppLogger.logInfo("UserPreferences", "CredentialInvariantPurge", "Purged residual credentials while rememberMe=false")
                }
                if (enc.getInt(KEY_MIGRATION_VERSION, 0) < CURRENT_MIGRATION_VERSION) {
                    enc.edit().putInt(KEY_MIGRATION_VERSION, CURRENT_MIGRATION_VERSION).apply()
                }
            }
        } catch (t: Throwable) {
            AppLogger.logWarn("UserPreferences", "LegacyMigration", "Preferences migration check failed: ${t.message}", t)
        }
    }

    var savedUsername: String
        get() = runCryptoSafe("getSavedUsername", "") { enc ->
            if (!enc.getBoolean(KEY_REMEMBER_ME, false)) return@runCryptoSafe ""
            enc.getString(KEY_USERNAME, "") ?: ""
        }
        set(value) {
            runCryptoSafe("setSavedUsername", Unit) { enc ->
                if (!enc.getBoolean(KEY_REMEMBER_ME, false)) return@runCryptoSafe
                enc.edit().putString(KEY_USERNAME, value).apply()
            }
        }

    var savedPassword: String
        get() = runCryptoSafe("getSavedPassword", "") { enc ->
            if (!enc.getBoolean(KEY_REMEMBER_ME, false)) return@runCryptoSafe ""
            enc.getString(KEY_PASSWORD, "") ?: ""
        }
        set(value) {
            runCryptoSafe("setSavedPassword", Unit) { enc ->
                if (!enc.getBoolean(KEY_REMEMBER_ME, false)) return@runCryptoSafe
                enc.edit().putString(KEY_PASSWORD, value).apply()
            }
        }

    var rememberMe: Boolean
        get() = runCryptoSafe("getRememberMe", false) { enc ->
            enc.getBoolean(KEY_REMEMBER_ME, false)
        }
        set(value) {
            if (securePrefs == null) {
                AppLogger.logWarn(
                    component = "UserPreferences",
                    operation = "RememberMeBlocked",
                    message = "Ignored remember-me change because encrypted storage is unavailable"
                )
                return
            }
            if (!value) {
                clearCredentials()
            } else {
                runCryptoSafe("setRememberMeTrue", Unit) { enc ->
                    enc.edit().putBoolean(KEY_REMEMBER_ME, true).apply()
                    AppLogger.logDebug("UserPreferences", "RememberMeChanged", "Remember-me preference set to true")
                }
            }
        }

    var isBiometricLockEnabled: Boolean
        get() = runCryptoSafe("getBiometricLockEnabled", false) { enc ->
            enc.getBoolean(KEY_BIOMETRIC_LOCK, false)
        }
        set(value) {
            runCryptoSafe("setBiometricLockEnabled", Unit) { enc ->
                enc.edit().putBoolean(KEY_BIOMETRIC_LOCK, value).apply()
                AppLogger.logInfo("UserPreferences", "BiometricLockChanged", "Biometric lock set to $value")
            }
        }

    var themeMode: AppThemeMode
        get() {
            val raw = uiPrefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
            return try {
                AppThemeMode.valueOf(raw ?: AppThemeMode.SYSTEM.name)
            } catch (e: Exception) {
                AppLogger.logWarn("UserPreferences", "InvalidThemeMode", "Invalid stored theme mode '$raw'; defaulting to SYSTEM", e)
                AppThemeMode.SYSTEM
            }
        }
        set(value) = uiPrefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    var isDeveloperModeUnlocked: Boolean
        get() = uiPrefs.getBoolean(KEY_DEV_MODE, false)
        set(value) = uiPrefs.edit().putBoolean(KEY_DEV_MODE, value).apply()

    var isAutoCaptchaEnabled: Boolean
        get() = uiPrefs.getBoolean(KEY_AUTO_CAPTCHA_ENABLED, false)
        set(value) {
            uiPrefs.edit().putBoolean(KEY_AUTO_CAPTCHA_ENABLED, value).apply()
            AppLogger.logInfo("UserPreferences", "AutoCaptchaChanged", "Auto captcha recognition set to $value")
        }

    var isLocalStudentOnly: Boolean
        get() = uiPrefs.getBoolean(KEY_LOCAL_STUDENT_ONLY, false)
        set(value) {
            uiPrefs.edit().putBoolean(KEY_LOCAL_STUDENT_ONLY, value).apply()
            AppLogger.logInfo("UserPreferences", "LocalStudentOnlyChanged", "Local student lunch-only mode set to $value")
        }

    /**
     * Controls whether per-username local nutrition history, menus, ratings, and consumption logs
     * remain stored on-device after logout. Enabled by default per user preference.
     */
    var keepNutritionDataAcrossLogout: Boolean
        get() = uiPrefs.getBoolean(KEY_KEEP_NUTRITION_DATA_ON_LOGOUT, true)
        set(value) {
            uiPrefs.edit().putBoolean(KEY_KEEP_NUTRITION_DATA_ON_LOGOUT, value).apply()
            AppLogger.logInfo(
                "UserPreferences",
                "KeepNutritionDataChanged",
                "Keep local nutrition data across logout set to $value"
            )
        }

    var lastActiveNutritionUsername: String
        get() = uiPrefs.getString(KEY_LAST_NUTRITION_USERNAME, "") ?: ""
        set(value) {
            uiPrefs.edit().putString(KEY_LAST_NUTRITION_USERNAME, value.trim()).apply()
        }

    var persistInsecureSsl: Boolean
        get() = uiPrefs.getBoolean(KEY_PERSIST_INSECURE_SSL, false)
        set(value) {
            val editor = uiPrefs.edit().putBoolean(KEY_PERSIST_INSECURE_SSL, value)
            if (!value) {
                editor.putBoolean(KEY_SAVED_INSECURE_SSL_ENABLED, false)
            }
            editor.apply()
            AppLogger.logInfo("UserPreferences", "PersistInsecureSslChanged", "Persist insecure SSL across restarts set to $value")
        }

    var savedInsecureSslEnabled: Boolean
        get() = persistInsecureSsl && uiPrefs.getBoolean(KEY_SAVED_INSECURE_SSL_ENABLED, false)
        set(value) {
            val stored = if (persistInsecureSsl) value else false
            uiPrefs.edit().putBoolean(KEY_SAVED_INSECURE_SSL_ENABLED, stored).apply()
            AppLogger.logInfo("UserPreferences", "SavedInsecureSslChanged", "Saved insecure SSL enabled=$stored (persist=$persistInsecureSsl)")
        }

    fun shouldEnableInsecureSslOnStartup(): Boolean = persistInsecureSsl && savedInsecureSslEnabled

    fun updateCompatibilityModeFromUser(enabled: Boolean) {
        com.example.data.network.CullinanHttpClient.setCompatibilityMode(enabled)
        savedInsecureSslEnabled = if (persistInsecureSsl) enabled else false
    }

    fun setPersistInsecureSslAndSync(persist: Boolean, currentlyActive: Boolean) {
        persistInsecureSsl = persist
        savedInsecureSslEnabled = if (persist) currentlyActive else false
    }

    fun hasSavedCredentials(): Boolean = runCryptoSafe("hasSavedCredentials", false) { enc ->
        val rem = enc.getBoolean(KEY_REMEMBER_ME, false)
        if (!rem) return@runCryptoSafe false
        val user = enc.getString(KEY_USERNAME, "") ?: ""
        val pass = enc.getString(KEY_PASSWORD, "") ?: ""
        user.isNotEmpty() && pass.isNotEmpty()
    }

    fun saveCredentials(username: String, password: String) {
        runCryptoSafe("saveCredentials", Unit) { enc ->
            if (!enc.getBoolean(KEY_REMEMBER_ME, false)) return@runCryptoSafe
            enc.edit()
                .putString(KEY_USERNAME, username)
                .putString(KEY_PASSWORD, password)
                .apply()
        }
    }

    fun clearCredentials() {
        runCryptoSafe("clearCredentials", Unit) { enc ->
            enc.edit()
                .remove(KEY_USERNAME)
                .remove(KEY_PASSWORD)
                .putBoolean(KEY_REMEMBER_ME, false)
                .apply()
        }
        AppLogger.logInfo("UserPreferences", "ClearCredentials", "Cleared saved credentials from local storage")
    }

    companion object {
        internal const val ENCRYPTED_PREFS_NAME = "cullinan_encrypted_prefs"
        internal const val UI_PREFS_NAME = "cullinan_ui_prefs"
        internal const val LEGACY_PREFS_NAME = "cullinan_user_prefs"

        internal const val KEY_USERNAME = "saved_username"
        internal const val KEY_PASSWORD = "saved_password"
        internal const val KEY_REMEMBER_ME = "remember_me"
        internal const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
        internal const val KEY_THEME_MODE = "theme_mode"
        internal const val KEY_DEV_MODE = "dev_mode_unlocked"
        internal const val KEY_AUTO_CAPTCHA_ENABLED = "auto_captcha_enabled"
        internal const val KEY_LOCAL_STUDENT_ONLY = "local_student_only"
        internal const val KEY_KEEP_NUTRITION_DATA_ON_LOGOUT = "keep_nutrition_data_across_logout"
        internal const val KEY_LAST_NUTRITION_USERNAME = "last_nutrition_username"
        internal const val KEY_PERSIST_INSECURE_SSL = "persist_insecure_ssl"
        internal const val KEY_SAVED_INSECURE_SSL_ENABLED = "saved_insecure_ssl_enabled"
        internal const val KEY_MIGRATION_VERSION = "crypto_migration_version"
        internal const val CURRENT_MIGRATION_VERSION = 2
    }
}
