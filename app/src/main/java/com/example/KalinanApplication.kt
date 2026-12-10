package com.example

import android.app.Application
import com.example.data.captcha.solver.MlKitLazyInit
import com.example.data.logger.AppLogger
import com.example.data.logger.EmergencyCrashStore

/**
 * Custom Application entry point that guarantees crash diagnostics and handler installation
 * run at the earliest possible process lifecycle boundary before any Activity, ViewModel,
 * Room database, or KeyStore initialization executes.
 */
class KalinanApplication : Application() {

    override fun onCreate() {
        EmergencyCrashStore.installEarlyCrashHandler(this, stage = "ApplicationOnCreate")
        super.onCreate()
        MlKitLazyInit.registerAppContext(this)
        try {
            AppLogger.init(this)
        } catch (_: Throwable) {
            // EmergencyCrashStore already handles uncaught crashes independently
        }
    }
}
