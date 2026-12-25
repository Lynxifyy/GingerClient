package com.ginger.client.diag

import android.content.Context
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostics without a PC.
 *
 * Two independent sources, because they answer different questions:
 *
 * * **in-process** — a ring buffer the app writes itself, including uncaught
 *   exceptions. This works on a device with no `adb`, and a crash leaves both
 *   the ring and a file behind.
 * * **device** — this process's own logcat, read with `logcat --pid=<pid>`. It
 *   picks up what the app never sees: native crash lines, ART, the OS. Reading
 *   your own pid needs no READ_LOGS, so it works on a stock device.
 */
object Diag {
    private const val RING = 1200
    private const val DEVICE_RING = 1500
    private const val FILE_CAP = 512 * 1024

    private val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val ring = ArrayDeque<String>()
    private var readerStarted = false
    private var bump = 0L
    private var file: File? = null
    private var installed = false

    /** In-process log, newest last. */
    var appLog by mutableStateOf("")
        private set

    /** This process's logcat, newest last. */
    var deviceLog by mutableStateOf("")
        private set

    /** Stack trace of the last uncaught exception, if any. */
    var crashLog by mutableStateOf("")
        private set

    /** What the device reader is doing, or why it cannot. */
    var deviceNote by mutableStateOf("not started")
        private set

    fun install(context: Context) {
        if (installed) return
        installed = true
        file = File(context.filesDir, "logs/ginger.log").also { it.parentFile?.mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val trace = error.stackTraceToString()
            crashLog = trace
            record("FATAL", "${thread.name} died\n$trace")
            runCatching {
                File(context.filesDir, "logs/crash-${System.currentTimeMillis()}.log")
                    .writeText(trace)
            }
            previous?.uncaughtException(thread, error)
        }
        record("Diag", "installed, pid=${Process.myPid()}")
    }

    fun log(tag: String, message: String) {
        Log.i(tag, message)
        record(tag, message)
    }

    fun clear() {
        synchronized(ring) {
            ring.clear()
            appLog = ""
        }
        deviceLog = ""
        crashLog = ""
        runCatching { file?.writeText("") }
    }

    /** Everything, for the copy and share actions. */
    fun export(): String = buildString {
        appendLine("== in-process ==")
        appendLine(appLog)
        appendLine()
        appendLine("== crash ==")
        appendLine(crashLog.ifBlank { "none" })
        appendLine()
        appendLine("== device (${deviceNote}) ==")
        appendLine(deviceLog)
    }

    private fun record(tag: String, message: String) {
        val line = "${stamp.format(Date())} $tag: $message"
        synchronized(ring) {
            ring.addLast(line)
            while (ring.size > RING) ring.removeFirst()
            appLog = ring.joinToString("\n")
        }
        runCatching {
            val f = file ?: return@runCatching
            f.appendText(line + "\n")
            if (f.length() > FILE_CAP) {
                val keep = f.readLines().takeLast(RING)
                f.writeText(keep.joinToString("\n", postfix = "\n"))
            }
        }
    }

    /**
     * Starts the logcat reader. Called when the Logs screen first shows the
     * device stream: dumping the buffer costs a process spawn, so it should not
     * run in the background for an app that is not being inspected.
     */
    fun startDeviceReader() {
        if (readerStarted) return
        readerStarted = true
        val pid = Process.myPid()
        Thread {
            var tail: String? = null
            var pidFlag = true
            while (true) {
                val out = runCatching {
                    // -t matters: an app uid reading the whole buffer gets an
                    // empty stream, while a tailed dump is served normally.
                    val cmd = if (pidFlag) {
                        arrayOf("logcat", "-v", "threadtime", "-d", "-t", "400", "--pid=$pid")
                    } else {
                        arrayOf("logcat", "-v", "threadtime", "-d", "-t", "400")
                    }
                    exec(*cmd)
                }.getOrNull()
                if (out == null) {
                    deviceNote = "logcat could not run"
                } else if (pidFlag && out.contains("unrecognized option")) {
                    // Older logcat: dump everything and keep only our pid column.
                    pidFlag = false
                    deviceNote = "logcat has no --pid, filtering by pid"
                } else {
                    val lines = out.lines()
                        .filter { it.isNotBlank() && !it.startsWith("--------- beginning") }
                        .let { if (pidFlag) it else it.filter { line -> pidColumn(line) == pid } }
                    val fresh = if (tail == null) {
                        lines
                    } else {
                        val at = lines.indexOfLast { it == tail }
                        if (at >= 0) lines.drop(at + 1) else lines
                    }
                    if (fresh.isNotEmpty()) {
                        val merged = (deviceLog.lines() + fresh).filter { it.isNotBlank() }
                        deviceLog = merged.takeLast(DEVICE_RING).joinToString("\n")
                    }
                    tail = lines.lastOrNull() ?: tail
                    deviceNote = if (pidFlag) "logcat --pid=$pid" else "logcat, pid $pid"
                }
                // Poll gently; a refresh request cuts the wait short.
                val startBump = bump
                var waited = 0
                while (waited < 3000 && bump == startBump) {
                    Thread.sleep(100)
                    waited += 100
                }
            }
        }.apply {
            isDaemon = true
            name = "ginger-logcat"
        }.start()
    }

    /** Ask the reader for a fresh dump now, e.g. after the user taps refresh. */
    fun refreshDevice() {
        startDeviceReader()
        bump = System.currentTimeMillis()
    }

    /** threadtime format: `MM-DD HH:MM:SS.mmm  PID  TID L TAG: message`. */
    private fun pidColumn(line: String): Int? {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 4) return null
        return parts.getOrNull(2)?.toIntOrNull()
    }

    private fun exec(vararg cmd: String): String {
        val process = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return text
    }
}
