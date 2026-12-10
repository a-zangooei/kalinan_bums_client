package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.data.logger.AppLogger
import com.example.data.logger.LogSanitizer
import okhttp3.Cookie
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encrypted persistent store for authenticated session cookies (e.g. ASP.NET_SessionId)
 * and minimal UserSession metadata, backed by Android KeyStore AES256-GCM / EncryptedSharedPreferences.
 *
 * Security invariants:
 * - Fails closed if KeyStore / EncryptedSharedPreferences is unavailable (never writes plaintext cookies).
 * - Never persists ViewState, EventValidation, HTML pages, passwords, or nationalId.
 * - Independent of "Remember Me" credential storage.
 */
class EncryptedSessionStore @VisibleForTesting internal constructor(
    context: Context,
    securePrefsFactory: SecurePrefsFactory
) : SessionPersistence {

    constructor(context: Context) : this(context.applicationContext, DefaultSecurePrefsFactory)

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
                ENCRYPTED_SESSION_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    private val appContext: Context = context.applicationContext ?: context
    private val lock = Any()

    @Volatile
    private var securePrefs: SharedPreferences?

    @Volatile
    private var availabilityFlag: Boolean

    override val isAvailable: Boolean
        get() = availabilityFlag && securePrefs != null

    val encryptionFailureReason: String?

    init {
        val result = EncryptedPrefsRecovery.createWithRecovery(
            context = appContext,
            component = "EncryptedSessionStore",
            prefsName = ENCRYPTED_SESSION_PREFS_NAME,
            allowKeyStoreAliasReset = securePrefsFactory === DefaultSecurePrefsFactory,
            allEncryptedPrefsNames = listOf(
                ENCRYPTED_SESSION_PREFS_NAME,
                UserPreferences.ENCRYPTED_PREFS_NAME
            ),
            createBlock = { ctx -> securePrefsFactory.create(ctx) }
        )

        securePrefs = result.prefs
        availabilityFlag = result.prefs != null
        encryptionFailureReason = result.failureReason
        if (result.failureThrowable != null) {
            AppLogger.logWarn(
                component = "EncryptedSessionStore",
                operation = "EncryptedSessionPrefsUnavailable",
                message = "Encrypted session storage unavailable (${result.failureThrowable.javaClass.simpleName}); persistent session disabled",
                throwable = result.failureThrowable
            )
        }
    }

    private inline fun <T> runCryptoSafe(
        operation: String,
        defaultValue: T,
        block: (SharedPreferences) -> T
    ): T {
        val enc = securePrefs ?: return defaultValue
        return synchronized(lock) {
            val activeEnc = securePrefs ?: return@synchronized defaultValue
            try {
                block(activeEnc)
            } catch (t: Throwable) {
                AppLogger.logWarn(
                    component = "EncryptedSessionStore",
                    operation = "EncryptedSessionRuntimeFailure",
                    message = "Encrypted session $operation failed (${t.javaClass.simpleName}); disabling and purging unreadable store",
                    throwable = t
                )
                securePrefs = null
                availabilityFlag = false
                EncryptedPrefsRecovery.deleteSharedPrefsSafely(appContext, ENCRYPTED_SESSION_PREFS_NAME)
                defaultValue
            }
        }
    }

    override fun isPersistenceActive(): Boolean {
        return runCryptoSafe("isPersistenceActive", false) { enc ->
            enc.getBoolean(KEY_SESSION_ACTIVE, false)
        }
    }

    override fun hasRestorableSession(): Boolean {
        return runCryptoSafe("hasRestorableSession", false) { enc ->
            if (!enc.getBoolean(KEY_SESSION_ACTIVE, false)) return@runCryptoSafe false
            val cookies = loadCookiesLocked(enc)
            val hasSessionCookie = cookies.any {
                it.name.equals(ASP_NET_SESSION_COOKIE, ignoreCase = true) && it.value.isNotBlank()
            }
            if (!hasSessionCookie) {
                // Clean up dangling state if cookies were purged or expired
                clearSessionLocked(enc)
                return@runCryptoSafe false
            }
            true
        }
    }

    override fun persistAuthenticatedSession(cookies: List<Cookie>, meta: PersistedSessionMeta) {
        runCryptoSafe("persistAuthenticatedSession", Unit) { enc ->
            val now = System.currentTimeMillis()
            val validCookies = filterPersistableCookies(cookies, now)
            val hasSession = validCookies.any {
                it.name.equals(ASP_NET_SESSION_COOKIE, ignoreCase = true) && it.value.isNotBlank()
            }
            if (!hasSession) {
                AppLogger.logWarn(
                    component = "EncryptedSessionStore",
                    operation = "PersistSessionSkipped",
                    message = "Skipped persisting session because no active ASP.NET_SessionId cookie was present"
                )
                return@runCryptoSafe
            }

            val cookiesJson = serializeCookies(validCookies)
            val metaJson = serializeMeta(meta)
            enc.edit()
                .putBoolean(KEY_SESSION_ACTIVE, true)
                .putString(KEY_COOKIES_JSON, cookiesJson)
                .putString(KEY_SESSION_META_JSON, metaJson)
                .commit()

            val sessionFp = validCookies
                .firstOrNull { it.name.equals(ASP_NET_SESSION_COOKIE, ignoreCase = true) }
                ?.let { LogSanitizer.computeFingerprint(it.value) }
                ?: "NONE"

            AppLogger.logInfo(
                component = "EncryptedSessionStore",
                operation = "PersistAuthenticatedSession",
                message = "Persisted encrypted session (cookies=${validCookies.size}, sessionFp=$sessionFp)"
            )
        }
    }

    override fun saveCookies(cookies: List<Cookie>) {
        runCryptoSafe("saveCookies", Unit) { enc ->
            if (!enc.getBoolean(KEY_SESSION_ACTIVE, false)) return@runCryptoSafe
            val now = System.currentTimeMillis()
            val validCookies = filterPersistableCookies(cookies, now)
            if (validCookies.isEmpty()) {
                clearSessionLocked(enc)
                return@runCryptoSafe
            }
            val cookiesJson = serializeCookies(validCookies)
            enc.edit()
                .putString(KEY_COOKIES_JSON, cookiesJson)
                .commit()
        }
    }

    override fun loadCookies(): List<Cookie> {
        return runCryptoSafe("loadCookies", emptyList()) { enc ->
            if (!enc.getBoolean(KEY_SESSION_ACTIVE, false)) return@runCryptoSafe emptyList()
            loadCookiesLocked(enc)
        }
    }

    override fun loadSessionMeta(): PersistedSessionMeta? {
        return runCryptoSafe("loadSessionMeta", null) { enc ->
            if (!enc.getBoolean(KEY_SESSION_ACTIVE, false)) return@runCryptoSafe null
            val raw = enc.getString(KEY_SESSION_META_JSON, null) ?: return@runCryptoSafe null
            deserializeMeta(raw)
        }
    }

    override fun updateStudentMetadata(studentName: String, studentNumber: String) {
        val cleanName = studentName.trim()
        val cleanNumber = studentNumber.trim()
        if (cleanName.isBlank() && cleanNumber.isBlank()) return
        runCryptoSafe("updateStudentMetadata", Unit) { enc ->
            if (!enc.getBoolean(KEY_SESSION_ACTIVE, false)) return@runCryptoSafe
            val current = enc.getString(KEY_SESSION_META_JSON, null)?.let { deserializeMeta(it) }
                ?: PersistedSessionMeta(username = cleanNumber)
            val updated = current.copy(
                username = current.username.ifBlank { cleanNumber },
                studentName = cleanName.ifBlank { current.studentName },
                studentNumber = cleanNumber.ifBlank { current.studentNumber }
            )
            if (updated == current) return@runCryptoSafe
            enc.edit()
                .putString(KEY_SESSION_META_JSON, serializeMeta(updated))
                .commit()
        }
    }

    override fun clearCookies() {
        clearSession()
    }

    override fun clearSession() {
        runCryptoSafe("clearSession", Unit) { enc ->
            clearSessionLocked(enc)
        }
    }

    private fun clearSessionLocked(enc: SharedPreferences) {
        val wasActive = enc.getBoolean(KEY_SESSION_ACTIVE, false) ||
            enc.contains(KEY_COOKIES_JSON) ||
            enc.contains(KEY_SESSION_META_JSON)
        enc.edit()
            .remove(KEY_COOKIES_JSON)
            .remove(KEY_SESSION_META_JSON)
            .putBoolean(KEY_SESSION_ACTIVE, false)
            .commit()
        if (wasActive) {
            AppLogger.logInfo(
                component = "EncryptedSessionStore",
                operation = "ClearPersistedSession",
                message = "Purged persisted encrypted session cookies and metadata"
            )
        }
    }

    private fun loadCookiesLocked(enc: SharedPreferences): List<Cookie> {
        val raw = enc.getString(KEY_COOKIES_JSON, null) ?: return emptyList()
        val now = System.currentTimeMillis()
        val parsed = deserializeCookies(raw, now)
        return parsed
    }

    private fun filterPersistableCookies(cookies: List<Cookie>, now: Long): List<Cookie> {
        val dedup = LinkedHashMap<String, Cookie>()
        for (cookie in cookies) {
            if (cookie.expiresAt < now) continue
            if (cookie.name.isBlank() || cookie.value.isBlank()) continue
            val key = "${cookie.domain.lowercase()}|${cookie.path}|${cookie.name}"
            dedup[key] = cookie
        }
        return dedup.values.toList()
    }

    private fun serializeCookies(cookies: List<Cookie>): String {
        val array = JSONArray()
        for (cookie in cookies) {
            val obj = JSONObject().apply {
                put("name", cookie.name)
                put("value", cookie.value)
                put("domain", cookie.domain)
                put("path", cookie.path)
                put("expiresAt", cookie.expiresAt)
                put("secure", cookie.secure)
                put("httpOnly", cookie.httpOnly)
                put("hostOnly", cookie.hostOnly)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun deserializeCookies(raw: String, now: Long): List<Cookie> {
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<Cookie>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val value = obj.optString("value", "")
                val domain = obj.optString("domain", "").trim()
                val path = obj.optString("path", "/").ifBlank { "/" }
                val expiresAt = obj.optLong("expiresAt", Long.MAX_VALUE)
                val secure = obj.optBoolean("secure", false)
                val httpOnly = obj.optBoolean("httpOnly", false)
                val hostOnly = obj.optBoolean("hostOnly", true)

                if (name.isEmpty() || value.isEmpty() || domain.isEmpty() || expiresAt < now) {
                    continue
                }

                val builder = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .path(path)
                    .expiresAt(expiresAt)

                if (hostOnly) {
                    builder.hostOnlyDomain(domain)
                } else {
                    builder.domain(domain)
                }
                if (secure) builder.secure()
                if (httpOnly) builder.httpOnly()

                result.add(builder.build())
            }
            result
        } catch (e: Exception) {
            AppLogger.logWarn(
                component = "EncryptedSessionStore",
                operation = "DeserializeCookiesError",
                message = "Failed to parse persisted session cookies (${e.javaClass.simpleName})",
                throwable = e
            )
            emptyList()
        }
    }

    private fun serializeMeta(meta: PersistedSessionMeta): String {
        return JSONObject().apply {
            put("username", meta.username)
            put("studentName", meta.studentName)
            put("studentNumber", meta.studentNumber)
            put("savedAtMs", meta.savedAtMs)
        }.toString()
    }

    private fun deserializeMeta(raw: String): PersistedSessionMeta? {
        return try {
            val obj = JSONObject(raw)
            PersistedSessionMeta(
                username = obj.optString("username", ""),
                studentName = obj.optString("studentName", ""),
                studentNumber = obj.optString("studentNumber", ""),
                savedAtMs = obj.optLong("savedAtMs", System.currentTimeMillis())
            )
        } catch (e: Exception) {
            AppLogger.logWarn(
                component = "EncryptedSessionStore",
                operation = "DeserializeMetaError",
                message = "Failed to parse persisted session metadata (${e.javaClass.simpleName})",
                throwable = e
            )
            null
        }
    }

    companion object {
        internal const val ENCRYPTED_SESSION_PREFS_NAME = "cullinan_encrypted_session_prefs"
        internal const val KEY_SESSION_ACTIVE = "session_active"
        internal const val KEY_COOKIES_JSON = "session_cookies_json"
        internal const val KEY_SESSION_META_JSON = "session_meta_json"
        private const val ASP_NET_SESSION_COOKIE = "ASP.NET_SessionId"

        @Volatile
        private var sharedInstance: EncryptedSessionStore? = null

        fun getInstance(context: Context): EncryptedSessionStore {
            val appCtx = context.applicationContext
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: EncryptedSessionStore(appCtx).also { sharedInstance = it }
            }
        }
    }
}
