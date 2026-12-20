package com.ginger.client

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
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
        val guestProcess = name == "com.roblox.client"
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // The guest runs under Ginger's UID while presenting Roblox's package.
            // Roblox's widget/appwidget startup calls are rejected by the system
            // with "Package com.roblox.client does not belong to <uid>"; these
            // background widgets are nonessential and must not kill the game.
            if (guestProcess && error.isGuestPackageOwnershipFailure()) {
                Log.w("GingerRoblox", "ignored guest package-ownership failure on ${thread.name}: ${error.message}")
                return@setDefaultUncaughtExceptionHandler
            }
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
        // A stage marker left by an earlier guest process is not proof that this
        // process is crashing. Treating it as one made every retry open CrashActivity
        // before the new host had even finished booting. Record the previous stage
        // for diagnostics and let the current boot replace it.
        if (name == "com.roblox.client") {
            val stage = File(filesDir, "inproc-stage.txt")
            if (stage.isFile) {
                val text = runCatching { stage.readText() }.getOrDefault("unknown stage")
                if (text.isNotBlank() && !text.startsWith("FAILED") && !text.startsWith("C6")) {
                    runCatching {
                        File(filesDir, "last-crash.txt").writeText(
                            "Previous in-process host ended without a Java stack\nstage=$text\n\n" +
                                "This is a native/process crash; the next launch continues normally.\n" +
                                "Attach adb logcat for the signal and tombstone.",
                        )
                    }
                }
                stage.delete()
            }
        }
    }

    private fun Throwable.isGuestPackageOwnershipFailure(): Boolean {
        if (this !is SecurityException) return false
        val text = message ?: return false
        return text.contains("com.roblox.client") && (
            text.contains("does not belong") ||
                text.contains("not allowed") ||
                text.contains("cannot schedule") ||
                text.contains("Permission Denial")
            )
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentProcessName")
                .invoke(null) as String
        }.getOrDefault(packageName)
}
