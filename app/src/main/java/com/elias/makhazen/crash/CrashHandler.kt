package com.elias.makhazen.crash

import android.content.Context
import android.content.Intent
import com.elias.makhazen.data.db.DatabaseMigrations
import com.example.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CrashHandler(
    private val context: Context,
    private val defaultHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val sanitizedTrace = sanitizeSensitiveData(sw.toString())
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val report = buildString {
                appendLine("=== MakhazenElias Crash Report ===")
                appendLine("Time: $timestamp")
                appendLine("Thread: ${thread.name}")
                appendLine("AppVersion: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("DbVersion: ${DatabaseMigrations.CURRENT_VERSION}")
                appendLine()
                appendLine(sanitizedTrace)
                appendLine("==================================")
            }

            appendRollingLog(context, report)

            val intent = Intent(context, CrashActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(CrashActivity.EXTRA_TRACE, sanitizedTrace)
                putExtra(
                    CrashActivity.EXTRA_META,
                    "إصدار التطبيق: ${BuildConfig.VERSION_NAME} | إصدار القاعدة: ${DatabaseMigrations.CURRENT_VERSION}"
                )
            }
            context.startActivity(intent)
        } catch (_: Throwable) {
            defaultHandler?.uncaughtException(thread, throwable)
        } finally {
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }

    companion object {
        private const val MAX_LOG_BYTES = 400 * 1024L
        private const val LOG_FILE_NAME = "crash_log.txt"

        fun install(context: Context) {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current !is CrashHandler) {
                Thread.setDefaultUncaughtExceptionHandler(CrashHandler(context.applicationContext, current))
            }
        }

        fun sanitizeSensitiveData(raw: String): String {
            return raw
                .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "[REDACTED_API_KEY]")
                .replace(Regex("(?i)(x-goog-api-key|authorization|bearer|key)\\s*[:=]\\s*[^\\s,;]+"), "$1=[REDACTED]")
        }

        fun appendRollingLog(context: Context, entry: String) {
            val logFile = File(context.filesDir, LOG_FILE_NAME)
            val existing = if (logFile.exists()) logFile.readText(Charsets.UTF_8) else ""
            val combined = entry + "\n" + existing
            val bytes = combined.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_LOG_BYTES) {
                logFile.writeBytes(bytes.copyOf(MAX_LOG_BYTES.toInt()))
            } else {
                logFile.writeBytes(bytes)
            }
        }
    }
}
