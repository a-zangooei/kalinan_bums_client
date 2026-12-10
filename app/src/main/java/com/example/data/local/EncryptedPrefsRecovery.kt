package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.MasterKey
import com.example.data.logger.AppLogger
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore

/**
 * Fail-closed creation & corruption-recovery utility for Tink / EncryptedSharedPreferences stores.
 *
 * Security invariants:
 * - Never falls back to plaintext SharedPreferences for credentials or session cookies.
 * - If cryptographic verification fails (e.g. AEADBadTagException, corrupted Tink keyset, or
 *   invalidated AndroidKeyStore MasterKey), deletes only the unreadable ciphertext store so the
 *   app restarts cleanly to an unauthenticated state instead of entering an immediate launch crash loop.
 */
internal object EncryptedPrefsRecovery {

    data class CreationResult(
        val prefs: SharedPreferences?,
        val recoveredFromCorruption: Boolean,
        val failureReason: String?,
        val failureThrowable: Throwable?
    )

    fun createWithRecovery(
        context: Context,
        component: String,
        prefsName: String,
        allowKeyStoreAliasReset: Boolean,
        allEncryptedPrefsNames: List<String>,
        createBlock: (Context) -> SharedPreferences
    ): CreationResult {
        val appContext = context.applicationContext ?: context
        var lastError: Throwable? = null

        try {
            return CreationResult(
                prefs = createBlock(appContext),
                recoveredFromCorruption = false,
                failureReason = null,
                failureThrowable = null
            )
        } catch (t: Throwable) {
            lastError = t
            AppLogger.logWarn(
                component = component,
                operation = "EncryptedPrefsCreateFailed",
                message = "Initial encrypted store open failed (${t.javaClass.simpleName}); attempting fail-closed purge & recreate",
                throwable = t
            )
        }

        // Step 1: Purge only the affected encrypted XML file (handles Tink keyset mismatch / partial write / backup restore remnants)
        deleteSharedPrefsSafely(appContext, prefsName)
        try {
            val recreated = createBlock(appContext)
            AppLogger.logWarn(
                component = component,
                operation = "EncryptedPrefsRecoveredAfterPurge",
                message = "Recovered $prefsName after purging unreadable encrypted store (fail-closed reset)"
            )
            return CreationResult(
                prefs = recreated,
                recoveredFromCorruption = true,
                failureReason = null,
                failureThrowable = null
            )
        } catch (t: Throwable) {
            lastError = t
        }

        // Step 2: If Android KeyStore master key itself is permanently invalidated (e.g. lock-screen reset / TEE corruption),
        // remove the corrupted alias + encrypted Tink stores once and retry cleanly.
        if (allowKeyStoreAliasReset && isLikelyKeystoreOrCryptoFailure(lastError)) {
            purgeDefaultMasterKeyAliasSafely(component)
            for (name in allEncryptedPrefsNames) {
                deleteSharedPrefsSafely(appContext, name)
            }
            try {
                val recreated = createBlock(appContext)
                AppLogger.logWarn(
                    component = component,
                    operation = "EncryptedPrefsRecoveredAfterMasterKeyReset",
                    message = "Recovered $prefsName after regenerating AndroidKeyStore master key (fail-closed reset)"
                )
                return CreationResult(
                    prefs = recreated,
                    recoveredFromCorruption = true,
                    failureReason = null,
                    failureThrowable = null
                )
            } catch (t: Throwable) {
                lastError = t
            }
        }

        return CreationResult(
            prefs = null,
            recoveredFromCorruption = false,
            failureReason = lastError?.message ?: lastError?.javaClass?.simpleName ?: "Unknown error",
            failureThrowable = lastError
        )
    }

    fun deleteSharedPrefsSafely(context: Context, prefsName: String) {
        val appContext = context.applicationContext ?: context
        try {
            appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        } catch (_: Throwable) {
            // Best-effort clear; proceed to file deletion
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                appContext.deleteSharedPreferences(prefsName)
            }
        } catch (_: Throwable) {
            // Fall through to direct XML unlink
        }
        try {
            val prefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
            val xmlFile = File(prefsDir, "$prefsName.xml")
            if (xmlFile.exists()) {
                xmlFile.delete()
            }
            val bakFile = File(prefsDir, "$prefsName.xml.bak")
            if (bakFile.exists()) {
                bakFile.delete()
            }
        } catch (_: Throwable) {
            // Best-effort file removal
        }
    }

    private fun purgeDefaultMasterKeyAliasSafely(component: String) {
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            if (ks.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                ks.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                AppLogger.logWarn(
                    component = component,
                    operation = "MasterKeyAliasPurged",
                    message = "Deleted corrupted AndroidKeyStore master key alias for clean regeneration"
                )
            }
        } catch (_: Throwable) {
            // Ignore in JVM/Robolectric or unsupported KeyStore providers
        }
    }

    private fun isLikelyKeystoreOrCryptoFailure(t: Throwable?): Boolean {
        var cur = t
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is GeneralSecurityException || cur is SecurityException || cur is IllegalStateException) {
                return true
            }
            val name = cur.javaClass.name
            if (name.contains("crypto", ignoreCase = true) ||
                name.contains("keystore", ignoreCase = true) ||
                name.contains("InvalidProtocolBuffer", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }
}
