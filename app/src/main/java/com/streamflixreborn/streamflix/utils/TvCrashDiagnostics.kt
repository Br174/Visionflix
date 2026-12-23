package com.streamflixreborn.streamflix.utils

import android.content.Context
import com.streamflixreborn.streamflix.BuildConfig

/** Local TV diagnostic only. Never intercept recovery, transmit, or collect URLs/messages. */
internal object TvCrashDiagnostics {
    @Volatile private var lastStage = "startup"

    fun stage(value: String) {
        if (BuildConfig.APP_LAYOUT == "tv") lastStage = value.take(96)
    }

    fun install(context: Context) {
        if (BuildConfig.APP_LAYOUT != "tv") return
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        val prefs = context.getSharedPreferences("vision_tv_runtime_diagnostics", Context.MODE_PRIVATE)
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val frames = error.stackTrace.take(8).joinToString("\n") { frame ->
                    "${frame.className}.${frame.methodName}:${frame.lineNumber}"
                }
                val root = error.cause?.javaClass?.name.orEmpty()
                prefs.edit().putString("last_crash",
                    "Versione ${BuildConfig.VERSION_NAME}\nAndroid ${android.os.Build.VERSION.SDK_INT}\n" +
                    "Fase: $lastStage\n${error.javaClass.name}\n$root\n$frames").commit()
            } catch (_: Exception) {
                // Diagnostics must not replace Android's original crash handler.
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    fun lastCrash(context: Context): String? =
        context.getSharedPreferences("vision_tv_runtime_diagnostics", Context.MODE_PRIVATE)
            .getString("last_crash", null)
}
