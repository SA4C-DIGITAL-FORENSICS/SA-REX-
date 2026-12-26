package com.sa4c.sarex

import android.app.Application
import android.content.Context
import java.io.File

// saves the crash reason so the next launch can show it (stays on the device)
class CrashApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { File(base.filesDir, "crash.txt").writeText(e.stackTraceToString().take(20000)) }
            previous?.uncaughtException(t, e)
        }
    }
}
