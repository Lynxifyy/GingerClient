package com.ginger.client

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes the last fatal exception and opens [CrashActivity] in its own process,
 * so a startup failure is readable instead of an instant close.
 */
class GingerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val name = processName()
        if (name.endsWith(":crash")) return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                File(filesDir, "last-crash.txt").writeText(
                    buildString {
                        appendLine("GingerClient crash $stamp")
                        appendLine("thread=${thread.name}")
                        appendLine(error.stackTraceToString())
                    },
                )
            }
            runCatching {
                startActivity(
                    Intent(this, CrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
            }
            // Do not call the default handler immediately: it kills the process
            // before the separate :crash activity can show the stack trace.
            Thread {
                Thread.sleep(1500)
                Process.killProcess(Process.myPid())
                Runtime.getRuntime().exit(10)
            }.start()
        }
        // The stage marker belongs to the guest process only. Main-process
        // startup must never turn a previous guest failure into a crash screen.
        if (name == "com.roblox.client") {
            val stage = File(filesDir, "inproc-stage.txt")
            if (stage.isFile) {
                val text = runCatching { stage.readText() }.getOrDefault("unknown stage")
                if (text.startsWith("FAILED") || text.startsWith("C6")) {
                    stage.delete()
                } else {
                    runCatching {
                        File(filesDir, "last-crash.txt").writeText(
                            "GingerClient in-process host died\nstage=$text\n\n" +
                                "This is a native/process crash: no Java stack was written.\n" +
                                "Attach adb logcat for the signal and tombstone.",
                        )
                        stage.delete()
                        startActivity(
                            Intent(this, CrashActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                        )
                    }
                }
            }
        }
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentProcessName")
                .invoke(null) as String
        }.getOrDefault(packageName)
}
