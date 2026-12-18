package com.vibepad.controller.util

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter

object CrashLogger {
    private const val PREF_NAME = "vibepad_prefs"
    private const val KEY_LOG = "last_crash_log"
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val trace = sw.toString().take(2400)
                appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LOG, trace)
                    .commit()
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
