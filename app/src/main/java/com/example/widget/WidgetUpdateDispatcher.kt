package com.example.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.example.data.logger.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object WidgetUpdateDispatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun dispatchUpdate(context: Context?) {
        val appContext = context?.applicationContext ?: return
        scope.launch {
            updateNow(appContext)
        }
    }

    suspend fun updateNow(context: Context) {
        try {
            TodayMealsWidget().updateAll(context.applicationContext)
        } catch (t: Throwable) {
            AppLogger.logWarn(
                component = "WidgetUpdateDispatcher",
                operation = "GlanceUpdateSkipped",
                message = "Widget update skipped or failed safely: ${t.javaClass.simpleName}"
            )
        }
    }
}
