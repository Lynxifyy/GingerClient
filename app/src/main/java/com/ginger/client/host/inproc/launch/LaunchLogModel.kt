package com.ginger.client.host.inproc.launch

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

enum class LogLevel(val label: String) { DEBUG("DEBUG"), INFO("INFO"), WARN("WARN"), ERROR("ERROR") }

/**
 * One line of the launch log.
 *
 * @property tag short stage tag parsed from the text ("C5", "LIB"), or null
 * @property trace true for stack-trace continuation lines, which render indented and monospaced
 */
data class LaunchLogEntry(
    val id: Int,
    val epochMs: Long,
    val level: LogLevel,
    val tag: String?,
    val message: String,
    val percent: Int,
    val trace: Boolean = false,
)

/**
 * In-memory launch log. Add from the main thread; listeners are invoked on the caller's
 * thread, so the screen does not need to marshal.
 */
class LaunchLogStore {
    private val items = ArrayList<LaunchLogEntry>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var nextId = 0
    val startedAt: Long = System.currentTimeMillis()

    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized fun snapshot(): List<LaunchLogEntry> = ArrayList(items)
    @Synchronized fun size(): Int = items.size
    @Synchronized fun count(level: LogLevel): Int = items.count { it.level == level }
    @Synchronized fun lastTag(): String? = items.lastOrNull { it.tag != null && it.tag.startsWith("C") }?.tag

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    /** Adds one entry. Level is inferred from the text unless given. */
    fun add(text: String, percent: Int, level: LogLevel? = null, trace: Boolean = false): LaunchLogEntry {
        val (tag, body) = if (trace) null to text else splitTag(text)
        val entry = synchronized(this) {
            LaunchLogEntry(nextId++, System.currentTimeMillis(), level ?: classify(body), tag, body, percent, trace).also { items.add(it) }
        }
        listeners.forEach { it() }
        return entry
    }

    fun time(entry: LaunchLogEntry): String = synchronized(clock) { clock.format(Date(entry.epochMs)) }

    /** Plain text for Copy / Share / Save. */
    fun plainText(header: List<String> = emptyList()): String = buildString {
        header.forEach { appendLine(it) }
        if (header.isNotEmpty()) appendLine()
        snapshot().forEach { e ->
            val tag = (e.tag ?: "").padEnd(5)
            if (e.trace) appendLine("${time(e)}        $tag    ${e.message}")
            else appendLine("${time(e)}  ${e.level.label.padEnd(5)}  $tag  ${e.message}")
        }
    }.trimEnd()

    private fun splitTag(text: String): Pair<String?, String> {
        val stage = Regex("^(C\\d)\\s*:\\s*(.*)$").find(text)
        if (stage != null) return stage.groupValues[1] to stage.groupValues[2]
        if (text.startsWith("Mapping ")) return "LIB" to text
        return null to text
    }

    private fun classify(text: String): LogLevel {
        val t = text.lowercase(Locale.US)
        return when {
            t.startsWith("error") || t.contains(" failed:") || t.contains("exception") -> LogLevel.ERROR
            WARN_WORDS.any { t.contains(it) } -> LogLevel.WARN
            t.startsWith("mapping ") -> LogLevel.DEBUG
            else -> LogLevel.INFO
        }
    }

    private companion object {
        val WARN_WORDS = listOf("not changed", "refused", "unavailable", "deferred", "not resolved", "cancelled", "falling back", "fallback", "unresolved")
    }
}
