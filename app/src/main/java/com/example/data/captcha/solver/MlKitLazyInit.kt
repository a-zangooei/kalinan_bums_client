package com.example.data.captcha.solver

import android.content.Context
import com.google.mlkit.common.sdkinternal.MlKitContext

/**
 * مقداردهی تنبل و ایمن ML Kit به‌جای MlKitInitProvider در هنگام راه‌اندازی برنامه
 * تا خطای احتمالی Play Services یا ComponentDiscovery در دستگاه‌های خاص موجب کرش هنگام بازشدن برنامه نشود.
 */
internal object MlKitLazyInit {

    private val lock = Any()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var initialized: Boolean = false

    fun registerAppContext(context: Context) {
        appContextRef = context.applicationContext ?: context
    }

    fun ensureInitialized(context: Context? = null) {
        val targetContext = (context ?: appContextRef)?.let { it.applicationContext ?: it } ?: return
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            try {
                MlKitContext.initializeIfNeeded(targetContext)
                initialized = true
            } catch (t: Throwable) {
                val msg = t.message.orEmpty()
                if (msg.contains("already initialized", ignoreCase = true)) {
                    initialized = true
                } else {
                    throw t
                }
            }
        }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            initialized = false
            appContextRef = null
        }
    }
}
