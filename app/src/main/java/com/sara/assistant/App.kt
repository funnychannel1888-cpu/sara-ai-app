package com.sara.assistant

import android.app.Application
import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Crash ko file mein likhta hai. Background thread ka error app band nahi karta; main thread ka error agli baar dikhaya jata hai. */
class App : Application() {
    companion object { @Volatile var foreground = false }
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                File(filesDir, "crash.log").writeText("thread=${t.name}\n$sw".take(7000))
            } catch (_: Throwable) { }
            if (t.name == "main") old?.uncaughtException(t, e)
        }
    }
}

object CrashLog {
    fun read(ctx: Context): String? = try {
        val f = File(ctx.filesDir, "crash.log")
        if (f.exists()) f.readText().ifBlank { null } else null
    } catch (_: Throwable) { null }

    fun clear(ctx: Context) { try { File(ctx.filesDir, "crash.log").delete() } catch (_: Throwable) { } }
}
