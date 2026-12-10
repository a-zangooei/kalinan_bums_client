package com.example.data.logger

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class EmergencyCrashReport(
    val crashId: String,
    val timestampUtc: String,
    val epochMs: Long,
    val threadName: String,
    val exceptionType: String,
    val message: String,
    val stackTrace: String,
    val appVersionName: String,
    val appVersionCode: Int,
    val deviceInfo: String,
    val stageHint: String
)

/**
 * Process-early crash marker persistence that does not depend on Compose, ViewModels,
 * Tink/KeyStore, Room, or heavy log preloading. Guarantees immediate launch crashes are
 * captured synchronously on disk and recoverable on the next app start.
 */
object EmergencyCrashStore {

    private const val CRASH_DIR_NAME = "emergency_crash"
    private const val CRASH_FILE_NAME = "last_crash.json"
    private const val MAX_STACK_TRACE_CHARS = 12_000
    private const val MAX_MESSAGE_CHARS = 500

    private val handlerLock = Any()
    private val fileLock = Any()

    @Volatile
    private var handlerInstalled = false

    @Volatile
    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null

    @Volatile
    var currentStartupStage: String = "ProcessInit"
        private set

    fun updateStage(stage: String) {
        currentStartupStage = stage.take(64).ifBlank { "Unknown" }
    }

    /**
     * Installs an idempotent global UncaughtExceptionHandler at process startup.
     * Safe to invoke from both Application.onCreate() and MainActivity.onCreate().
     */
    fun installEarlyCrashHandler(context: Context, stage: String? = null) {
        if (!stage.isNullOrBlank()) {
            updateStage(stage)
        }
        val appContext = context.applicationContext ?: context
        if (handlerInstalled) return
        synchronized(handlerLock) {
            if (handlerInstalled) return
            val existing = Thread.getDefaultUncaughtExceptionHandler()
            previousUncaughtHandler = existing
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    recordCrash(
                        context = appContext,
                        threadName = thread.name,
                        throwable = throwable,
                        stageHint = currentStartupStage
                    )
                } catch (_: Throwable) {
                    // Never block default system crash handling
                }
                try {
                    AppLogger.logCrash(thread.name, throwable)
                } catch (_: Throwable) {
                    // Never block default system crash handling
                }
                previousUncaughtHandler?.uncaughtException(thread, throwable)
            }
            handlerInstalled = true
        }
    }

    fun recordCrash(
        context: Context,
        threadName: String,
        throwable: Throwable,
        stageHint: String = currentStartupStage
    ): EmergencyCrashReport? {
        return try {
            val nowMs = System.currentTimeMillis()
            val formattedTime = formatUtcIso(nowMs)
            val rawMessage = buildRootMessage(throwable)
            val sanitizedMessage = LogSanitizer.sanitizeText(rawMessage).take(MAX_MESSAGE_CHARS)
            val sanitizedStack = LogSanitizer.sanitizeText(throwable.stackTraceToString())
                .take(MAX_STACK_TRACE_CHARS)
            val device = "${Build.MANUFACTURER ?: "Android"} ${Build.MODEL ?: "Device"} (SDK ${Build.VERSION.SDK_INT})"

            val report = EmergencyCrashReport(
                crashId = UUID.randomUUID().toString().take(8),
                timestampUtc = formattedTime,
                epochMs = nowMs,
                threadName = threadName.ifBlank { "unknown" },
                exceptionType = throwable.javaClass.name,
                message = sanitizedMessage,
                stackTrace = sanitizedStack,
                appVersionName = safeVersionName(),
                appVersionCode = safeVersionCode(),
                deviceInfo = device,
                stageHint = stageHint.ifBlank { "Unknown" }
            )

            val file = crashFile(context)
            synchronized(fileLock) {
                file.parentFile?.let { dir ->
                    if (!dir.exists()) dir.mkdirs()
                }
                val tmpFile = File(file.parentFile, "$CRASH_FILE_NAME.tmp")
                tmpFile.writeText(serializeReport(report), Charsets.UTF_8)
                if (file.exists()) {
                    file.delete()
                }
                if (!tmpFile.renameTo(file)) {
                    file.writeText(serializeReport(report), Charsets.UTF_8)
                }
            }
            report
        } catch (_: Throwable) {
            null
        }
    }

    fun getPendingCrashReport(context: Context): EmergencyCrashReport? {
        return try {
            val file = crashFile(context)
            val raw = synchronized(fileLock) {
                if (!file.exists() || !file.isFile) return null
                file.readText(Charsets.UTF_8)
            }
            if (raw.isBlank()) return null
            deserializeReport(raw)
        } catch (_: Throwable) {
            null
        }
    }

    fun acknowledgeCrashReport(context: Context) {
        try {
            val file = crashFile(context)
            synchronized(fileLock) {
                if (file.exists()) {
                    file.delete()
                }
                val tmp = File(file.parentFile, "$CRASH_FILE_NAME.tmp")
                if (tmp.exists()) {
                    tmp.delete()
                }
            }
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    fun buildShareableReportText(report: EmergencyCrashReport): String {
        return buildString {
            appendLine("=== Kalinan Emergency Crash Report ===")
            appendLine("CrashId: ${report.crashId}")
            appendLine("TimestampUTC: ${report.timestampUtc}")
            appendLine("AppVersion: ${report.appVersionName} (build #${report.appVersionCode})")
            appendLine("Device: ${report.deviceInfo}")
            appendLine("StartupStage: ${report.stageHint}")
            appendLine("Thread: ${report.threadName}")
            appendLine("Exception: ${report.exceptionType}")
            if (report.message.isNotBlank()) {
                appendLine("Message: ${report.message}")
            }
            appendLine()
            appendLine("--- Sanitized StackTrace ---")
            appendLine(report.stackTrace)
        }
    }

    fun buildShareCrashIntent(
        context: Context,
        report: EmergencyCrashReport,
        sslCompatibilityActive: Boolean
    ): Intent {
        val reportText = buildShareableReportText(report)

        try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(report.epochMs))
            val zipFile = File(exportDir, "kalinan_crash_${safeStamp}.zip")
            val zipOk = AppLogger.exportDiagnosticsZip(
                destFile = zipFile,
                appVersion = report.appVersionName,
                versionCode = report.appVersionCode,
                sslCompatibilityActive = sslCompatibilityActive,
                emergencyCrashText = reportText
            )
            if (zipOk && zipFile.exists()) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    zipFile
                )
                return Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Kalinan Crash Report (${report.exceptionType})")
                    putExtra(Intent.EXTRA_TEXT, buildShortHeaderSummary(report))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        } catch (_: Throwable) {
            // Fall through to plain text file / inline text fallback
        }

        try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val txtFile = File(exportDir, "kalinan_crash_${report.crashId}.txt")
            txtFile.writeText(reportText, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                txtFile
            )
            return Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Kalinan Crash Report (${report.exceptionType})")
                putExtra(Intent.EXTRA_TEXT, buildShortHeaderSummary(report))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (_: Throwable) {
            // Fall back to direct text share intent
        }

        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Kalinan Crash Report (${report.exceptionType})")
            putExtra(Intent.EXTRA_TEXT, reportText.take(40_000))
        }
    }

    private fun buildShortHeaderSummary(report: EmergencyCrashReport): String {
        return buildString {
            appendLine("Kalinan Emergency Crash Report")
            appendLine("Version: ${report.appVersionName} (#${report.appVersionCode})")
            appendLine("Stage: ${report.stageHint} | Thread: ${report.threadName}")
            appendLine("Exception: ${report.exceptionType}: ${report.message}")
            appendLine("TimeUTC: ${report.timestampUtc}")
        }
    }

    internal fun crashFile(context: Context): File {
        val base = (context.applicationContext ?: context).filesDir
        return File(File(base, CRASH_DIR_NAME), CRASH_FILE_NAME)
    }

    private fun buildRootMessage(throwable: Throwable): String {
        val direct = throwable.message?.trim().orEmpty()
        val cause = throwable.cause?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().trim()}" }.orEmpty()
        return when {
            direct.isNotBlank() && cause.isNotBlank() -> "$direct (caused by $cause)"
            direct.isNotBlank() -> direct
            cause.isNotBlank() -> cause
            else -> throwable.javaClass.simpleName
        }
    }

    private fun serializeReport(report: EmergencyCrashReport): String {
        return JSONObject().apply {
            put("crashId", report.crashId)
            put("timestampUtc", report.timestampUtc)
            put("epochMs", report.epochMs)
            put("threadName", report.threadName)
            put("exceptionType", report.exceptionType)
            put("message", report.message)
            put("stackTrace", report.stackTrace)
            put("appVersionName", report.appVersionName)
            put("appVersionCode", report.appVersionCode)
            put("deviceInfo", report.deviceInfo)
            put("stageHint", report.stageHint)
        }.toString()
    }

    private fun deserializeReport(raw: String): EmergencyCrashReport? {
        return try {
            val obj = JSONObject(raw)
            val exType = obj.optString("exceptionType", "").trim()
            if (exType.isEmpty()) return null
            EmergencyCrashReport(
                crashId = obj.optString("crashId", "unknown"),
                timestampUtc = obj.optString("timestampUtc", ""),
                epochMs = obj.optLong("epochMs", 0L),
                threadName = obj.optString("threadName", "main"),
                exceptionType = exType,
                message = obj.optString("message", ""),
                stackTrace = obj.optString("stackTrace", ""),
                appVersionName = obj.optString("appVersionName", safeVersionName()),
                appVersionCode = obj.optInt("appVersionCode", safeVersionCode()),
                deviceInfo = obj.optString("deviceInfo", ""),
                stageHint = obj.optString("stageHint", "Unknown")
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun formatUtcIso(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochMs))
    }

    private fun safeVersionName(): String = try {
        BuildConfig.VERSION_NAME
    } catch (_: Throwable) {
        "unknown"
    }

    private fun safeVersionCode(): Int = try {
        BuildConfig.VERSION_CODE
    } catch (_: Throwable) {
        0
    }
}
