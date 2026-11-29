package com.example.data.local

import okhttp3.Cookie

/**
 * Minimal non-credential metadata persisted alongside an active authenticated session
 * so UserSession can be reconstructed cleanly after process death without storing passwords or PII secrets.
 */
data class PersistedSessionMeta(
    val username: String,
    val studentName: String = "",
    val studentNumber: String = "",
    val savedAtMs: Long = System.currentTimeMillis()
)

/**
 * Persistence contract for CullinanCookieJar so network cookie storage stays testable
 * in pure JVM tests and backed by hardware-key encrypted storage on Android.
 */
interface CookiePersistenceStore {
    val isAvailable: Boolean
    fun isPersistenceActive(): Boolean
    fun loadCookies(): List<Cookie>
    fun saveCookies(cookies: List<Cookie>)
    fun clearCookies()
}

/**
 * Full session persistence contract used by AuthViewModel and MainActivity.
 */
interface SessionPersistence : CookiePersistenceStore {
    fun hasRestorableSession(): Boolean
    fun persistAuthenticatedSession(cookies: List<Cookie>, meta: PersistedSessionMeta)
    fun loadSessionMeta(): PersistedSessionMeta?
    fun updateStudentMetadata(studentName: String, studentNumber: String)
    fun clearSession()
}
