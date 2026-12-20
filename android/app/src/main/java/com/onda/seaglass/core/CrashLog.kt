package com.onda.seaglass.core

import android.content.Context
import android.os.Build
import com.onda.seaglass.BuildConfig
import java.io.File
import java.time.Instant

/**
 * What made the app close, kept on the phone only: when Seaglass crashes, the error is written to a
 * file, and at the next launch the app offers to share it (see `CrashReportDialog`), so a crash on a
 * phone nobody can plug into a computer can still be found. Nothing is sent anywhere by itself.
 */
object CrashLog {
    private const val MAX_CHARACTERS = 12_000
    private var file: File? = null

    /** First thing at launch: errors from here on are written down before Android closes the app. */
    fun install(context: Context) {
        val target = File(context.filesDir, "last-crash.txt")
        file = target
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { target.writeText(report(thread, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun report(thread: Thread, error: Throwable): String = buildString {
        appendLine("Seaglass ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine(Instant.now().toString())
        appendLine("Thread: ${thread.name}")
        append(error.stackTraceToString())
    }.take(MAX_CHARACTERS)

    /** The last crash's report, until [clear]. */
    fun pending(): String? = runCatching { file?.takeIf { it.exists() }?.readText()?.ifBlank { null } }.getOrNull()

    fun clear() {
        runCatching { file?.delete() }
    }
}
