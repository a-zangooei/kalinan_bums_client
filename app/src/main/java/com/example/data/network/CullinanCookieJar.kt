package com.example.data.network

import com.example.data.local.CookiePersistenceStore
import com.example.data.logger.AppLogger
import com.example.data.logger.CookieDiagnostics
import com.example.data.logger.LogEntry
import com.example.data.logger.LogLevel
import com.example.data.logger.LogSanitizer
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

class CullinanCookieJar : CookieJar {

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val storeSyncLock = Any()

    @Volatile
    private var persistentStore: CookiePersistenceStore? = null

    @Volatile
    private var hydrated: Boolean = false

    fun attachPersistentStore(store: CookiePersistenceStore?) {
        synchronized(storeSyncLock) {
            if (this.persistentStore === store && hydrated) {
                return
            }
            this.persistentStore = store
            cookieStore.clear()
            hydrated = false
        }
        ensureHydrated()
    }

    private fun ensureHydrated() {
        val store = persistentStore ?: return
        if (hydrated) return
        synchronized(storeSyncLock) {
            if (!hydrated && store === persistentStore) {
                if (store.isPersistenceActive()) {
                    val now = System.currentTimeMillis()
                    val loaded = store.loadCookies().filter { it.expiresAt >= now && it.value.isNotEmpty() }
                    for (cookie in loaded) {
                        val hostKey = cookie.domain.lowercase()
                        val list = cookieStore.getOrPut(hostKey) { mutableListOf() }
                        synchronized(list) {
                            list.removeAll { it.name == cookie.name && it.path == cookie.path }
                            list.add(cookie)
                        }
                    }
                    if (loaded.isNotEmpty()) {
                        AppLogger.logDebug(
                            component = "CookieJar",
                            operation = "HydrateCookies",
                            message = "Hydrated ${loaded.size} persisted cookies into memory"
                        )
                    }
                }
                hydrated = true
            }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        ensureHydrated()
        val host = url.host.lowercase()
        val currentCookies = cookieStore.getOrPut(host) { mutableListOf() }
        val now = System.currentTimeMillis()
        var sessionFp: String? = null
        var hasSession = false

        synchronized(currentCookies) {
            for (newCookie in cookies) {
                currentCookies.removeAll { it.name == newCookie.name && it.path == newCookie.path }
                if (newCookie.expiresAt >= now) {
                    currentCookies.add(newCookie)
                }
                if (newCookie.name == "ASP.NET_SessionId" && newCookie.value.isNotBlank() && newCookie.expiresAt >= now) {
                    hasSession = true
                    sessionFp = LogSanitizer.computeFingerprint(newCookie.value)
                }
            }
            currentCookies.removeAll { it.expiresAt < now }
        }

        syncToPersistentStoreIfActive()

        val cookieNames = synchronized(currentCookies) { currentCookies.map { it.name }.distinct() }

        try {
            AppLogger.log(
                LogEntry(
                    timestamp = "",
                    level = LogLevel.DEBUG,
                    component = "CookieJar",
                    operation = "SaveCookies",
                    cookies = CookieDiagnostics(
                        action = "SAVE_RESPONSE",
                        cookieCount = currentCookies.size,
                        hasSessionCookie = hasSession || getSessionFingerprint(host) != "NONE",
                        sessionFingerprint = sessionFp ?: getSessionFingerprint(host),
                        cookieNames = cookieNames
                    ),
                    message = "Saved ${cookies.size} cookies for host $host (total=${currentCookies.size})"
                )
            )
        } catch (_: Exception) {
            // Failure isolation
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        ensureHydrated()
        val now = System.currentTimeMillis()
        var expiredCount = 0
        val validCookies = mutableListOf<Cookie>()

        for (cookies in cookieStore.values) {
            synchronized(cookies) {
                val countBefore = cookies.size
                cookies.removeAll { it.expiresAt < now }
                expiredCount += (countBefore - cookies.size)
                for (cookie in cookies) {
                    if (cookie.matches(url)) {
                        validCookies.add(cookie)
                    }
                }
            }
        }

        if (expiredCount > 0) {
            syncToPersistentStoreIfActive()
        }

        val host = url.host.lowercase()
        val sessionFp = getSessionFingerprint(host)
        val hasSession = sessionFp != "NONE"

        try {
            AppLogger.log(
                LogEntry(
                    timestamp = "",
                    level = LogLevel.DEBUG,
                    component = "CookieJar",
                    operation = "LoadCookies",
                    cookies = CookieDiagnostics(
                        action = "LOAD_REQUEST",
                        cookieCount = validCookies.size,
                        hasSessionCookie = hasSession,
                        sessionFingerprint = sessionFp,
                        expiredRemovedCount = expiredCount,
                        cookieNames = validCookies.map { it.name }.distinct()
                    ),
                    message = "Loaded ${validCookies.size} cookies for ${url.encodedPath} (expired pruned: $expiredCount)"
                )
            )
        } catch (_: Exception) {
            // Failure isolation
        }

        return validCookies
    }

    fun clear() {
        val countBefore = cookieStore.values.sumOf { it.size }
        synchronized(storeSyncLock) {
            cookieStore.clear()
            hydrated = true
            persistentStore?.clearCookies()
        }
        try {
            AppLogger.log(
                LogEntry(
                    timestamp = "",
                    level = LogLevel.INFO,
                    component = "CookieJar",
                    operation = "ClearCookies",
                    cookies = CookieDiagnostics(
                        action = "CLEAR_ALL",
                        cookieCount = 0,
                        hasSessionCookie = false,
                        sessionFingerprint = "PURGED",
                        expiredRemovedCount = 0
                    ),
                    message = "Purged all cookies (cleared $countBefore cookies)"
                )
            )
        } catch (_: Exception) {
            // Failure isolation
        }
    }

    fun snapshotAllCookies(): List<Cookie> {
        ensureHydrated()
        val now = System.currentTimeMillis()
        val snapshot = mutableListOf<Cookie>()
        for (cookies in cookieStore.values) {
            synchronized(cookies) {
                cookies.removeAll { it.expiresAt < now }
                snapshot.addAll(cookies)
            }
        }
        return snapshot
    }

    fun hasSessionCookieForUrl(url: HttpUrl): Boolean {
        return getCookiesForUrl(url).any {
            it.name.equals("ASP.NET_SessionId", ignoreCase = true) && it.value.isNotBlank()
        }
    }

    private fun syncToPersistentStoreIfActive() {
        val store = persistentStore ?: return
        synchronized(storeSyncLock) {
            if (store === persistentStore && store.isPersistenceActive()) {
                store.saveCookies(snapshotAllCookiesLocked())
            }
        }
    }

    private fun snapshotAllCookiesLocked(): List<Cookie> {
        val now = System.currentTimeMillis()
        val snapshot = mutableListOf<Cookie>()
        for (cookies in cookieStore.values) {
            synchronized(cookies) {
                cookies.removeAll { it.expiresAt < now }
                snapshot.addAll(cookies)
            }
        }
        return snapshot
    }

    private fun getCookieValue(host: String, cookieName: String): String? {
        ensureHydrated()
        val normalized = host.lowercase()
        val now = System.currentTimeMillis()
        val cookies = cookieStore[normalized] ?: return null
        synchronized(cookies) {
            return cookies.firstOrNull {
                it.name == cookieName && it.expiresAt >= now && it.value.isNotBlank()
            }?.value
        }
    }

    fun getCookiesForUrl(url: HttpUrl): List<Cookie> {
        ensureHydrated()
        val now = System.currentTimeMillis()
        val matched = mutableListOf<Cookie>()
        for (cookies in cookieStore.values) {
            synchronized(cookies) {
                cookies.removeAll { it.expiresAt < now }
                for (cookie in cookies) {
                    if (cookie.matches(url)) {
                        matched.add(cookie)
                    }
                }
            }
        }
        return matched
    }

    fun getSessionFingerprint(host: String = "jeton.bums.ac.ir"): String {
        val sessionValue = getCookieValue(host, "ASP.NET_SessionId") ?: return "NONE"
        return LogSanitizer.computeFingerprint(sessionValue)
    }
}

