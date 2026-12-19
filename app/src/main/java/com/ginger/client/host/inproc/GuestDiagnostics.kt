package com.ginger.client.host.inproc

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException

/**
 * A failure that knows which C5 step it happened in.
 *
 * Every reflective call into Roblox (`Method.invoke`, `Constructor.newInstance`,
 * `Instrumentation.newActivity`) wraps the real exception in an
 * [InvocationTargetException] whose own `message` is `null`. The old code logged
 * `it.message`, which is why the launch screen said "C5 failed: null" and hid the
 * actual cause. [GuestFailure] always carries the unwrapped root.
 */
class GuestFailure(val step: String, cause: Throwable) : RuntimeException("$step: ${cause.summary()}", cause)

/** Strip reflection wrappers until the exception that was actually thrown by Roblox/Android is left. */
fun Throwable.unwrapped(): Throwable {
    var t: Throwable = this
    var guard = 0
    while (guard++ < 16) {
        val next = when (t) {
            is GuestFailure -> t.cause
            is InvocationTargetException -> t.targetException
            is UndeclaredThrowableException -> t.undeclaredThrowable
            is ExceptionInInitializerError -> t.cause
            else -> null
        } ?: break
        t = next
    }
    return t
}

/** `ClassName: message`, never "null". */
fun Throwable.summary(): String {
    val root = unwrapped()
    val msg = root.message?.takeIf { it.isNotBlank() } ?: root.localizedMessage?.takeIf { it.isNotBlank() }
    return if (msg != null) "${root.javaClass.name}: $msg" else root.javaClass.name
}

/**
 * Multi-line report for the launch log and for `last-launch-error.txt`: the root
 * exception, the cause chain, and the stack frames. Frames from Roblox/Google/Ginger
 * come first because those are the ones that point at the real fault.
 */
fun Throwable.fullReport(maxFrames: Int = 28): String = buildString {
    val root = unwrapped()
    appendLine("Root cause: ${root.summary()}")
    var c: Throwable? = root.cause
    var depth = 0
    while (c != null && depth++ < 6) {
        appendLine("Caused by: ${c.summary()}")
        c = c.cause
    }
    val frames = root.stackTrace.toList()
    val interesting = frames.filter { f ->
        f.className.startsWith("com.roblox.") || f.className.startsWith("com.google.androidgamesdk") ||
            f.className.startsWith("androidx.") || f.className.startsWith("com.ginger.")
    }
    val ordered = (interesting + frames.filterNot { it in interesting }).take(maxFrames)
    ordered.forEach { appendLine("    at $it") }
    if (frames.size > ordered.size) appendLine("    ... ${frames.size - ordered.size} more")
}.trimEnd()

/** Run [block]; any failure is rethrown as a [GuestFailure] naming [step] with the unwrapped cause. */
inline fun <T> guestStep(step: String, block: () -> T): T =
    try {
        block()
    } catch (t: Throwable) {
        throw GuestFailure(step, t.unwrapped())
    }
