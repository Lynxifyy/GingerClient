package com.ginger.client.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import android.util.Log
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Owns the native preloader handle and the single tick thread.
 *
 * Threading contract:
 *  - `tick` / `stats` / `log` run only on the tick thread.
 *  - command methods (`runScript`, `setModule`, ...) are safe from any thread.
 *  - the handle is freed only by the thread that owns it, after that thread has
 *    stopped calling into native code and while no command call holds the read
 *    lock, so `nativeDestroy` can never free memory under an in-flight call.
 */
class Engine(private val native: NativeEngine = GingerNative) {
    private val handle = AtomicLong(0L)
    private val lock = ReentrantReadWriteLock()
    @Volatile private var running = false
    @Volatile private var thread: Thread? = null

    private val _stats = MutableStateFlow(NativeBridge.Stats())
    val stats: StateFlow<NativeBridge.Stats> = _stats.asStateFlow()

    private val _tickMs = MutableStateFlow(FloatArray(0))
    val tickMs: StateFlow<FloatArray> = _tickMs.asStateFlow()

    private val _frameMs = MutableStateFlow(FloatArray(0))
    val frameMs: StateFlow<FloatArray> = _frameMs.asStateFlow()

    private val _log = MutableStateFlow("")
    val log: StateFlow<String> = _log.asStateFlow()

    /** Frame time and thermal state travel together so a sample never pairs with another tick's thermal. */
    private data class FrameSample(val frameMs: Double, val thermal: Int)

    private val pendingSample = AtomicReference<FrameSample?>(null)
    @Volatile var attached: Boolean = false
        private set

    val available: Boolean get() = native.available
    val isRunning: Boolean get() = running

    @Synchronized
    fun start() {
        if (running || !native.available) return
        // A tick thread that outlived its join still owns its handle; a second handle
        // would leave the old one unreachable but allocated.
        val previous = thread
        if (previous != null) {
            if (previous.isAlive) return
            thread = null
        }
        val fresh = native.create()
        if (fresh == 0L) return
        handle.set(fresh)
        running = true
        thread = Thread({ loop(fresh) }, "ginger-tick").also {
            it.priority = Thread.NORM_PRIORITY
            it.start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        val worker = thread ?: return
        worker.interrupt()
        // The loop frees the handle on the way out. A stuck tick keeps the handle
        // alive, and the thread reference stays so start() cannot create a second one.
        runCatching { worker.join(2000) }
        if (worker.isAlive) Log.w(TAG, "tick thread is stuck; keeping its handle")
        attached = false
        pendingSample.set(null)
    }

    private fun loop(owned: Long) {
        val window = FloatArray(120)
        var filled = 0
        var cursor = 0
        var last = System.nanoTime()
        var lastPublish = 0L
        try {
            while (running) {
                val now = System.nanoTime()
                val dt = ((now - last) / 1e9).coerceIn(0.0, 0.1)
                last = now

                lock.read {
                    if (handle.get() == owned) {
                        native.tick(owned, dt)
                        pendingSample.getAndSet(null)?.let { sample ->
                            native.reportFrame(owned, sample.frameMs, sample.thermal)
                            attached = true
                        }
                    }
                }

                window[cursor] = (dt * 1000.0).toFloat()
                cursor = (cursor + 1) % window.size
                if (filled < window.size) filled++

                if (now - lastPublish > 200_000_000L) {
                    lastPublish = now
                    publish(owned, window, cursor, filled)
                }

                val spentMs = (System.nanoTime() - now) / 1e6
                val sleep = 8L - spentMs.toLong()
                if (sleep > 0) Thread.sleep(sleep)
            }
        } catch (_: InterruptedException) {
        } finally {
            release(owned)
        }
    }

    private fun publish(owned: Long, window: FloatArray, cursor: Int, filled: Int) {
        val ordered = FloatArray(filled)
        val start = (cursor - filled + window.size) % window.size
        for (i in 0 until filled) ordered[i] = window[(start + i) % window.size]
        val stats = lock.read {
            if (handle.get() != owned) return
            native.stats(owned)
        }
        if (stats != _stats.value) _stats.value = stats
        attached = stats.attached
        if (!ordered.contentEquals(_tickMs.value)) _tickMs.value = ordered
        val frames = lock.read {
            if (handle.get() != owned) return
            native.frames(owned)
        }
        if (frames.isNotEmpty()) _frameMs.value = frames
        val log = lock.read {
            if (handle.get() != owned) return
            native.log(owned)
        }
        if (log != _log.value) _log.value = log
    }

    /** Frees the handle only if it is still the one this thread was created for. */
    private fun release(owned: Long) {
        if (!handle.compareAndSet(owned, 0L)) return
        lock.write { native.destroy(owned) }
    }

    fun reportGameFrame(frameMs: Double, thermal: Int) {
        pendingSample.set(FrameSample(frameMs, thermal))
    }

    private inline fun withHandle(block: (Long) -> Unit) {
        lock.read {
            val h = handle.get()
            if (h != 0L) block(h)
        }
    }

    fun runScript(name: String, source: String) = withHandle { native.runScript(it, name, source) }

    fun loadModule(manifest: String, source: String) = withHandle { native.loadModule(it, manifest, source) }

    fun setModule(id: String, enabled: Boolean) = withHandle { native.setModule(it, id, enabled) }

    fun unloadModule(id: String) = withHandle { native.unloadModule(it, id) }

    fun reload() = withHandle { native.reload(it) }

    fun setTargetFps(fps: Int) = withHandle { native.setTargetFps(it, fps) }

    fun setSetting(key: String, value: Double) = withHandle { native.setSetting(it, key, value) }

    fun inject(path: String) = withHandle { native.inject(it, path) }

    fun modulesJson(): String = lock.read {
        val h = handle.get()
        if (h != 0L) native.modules(h) else "[]"
    }

    fun buildInfo(): String =
        if (native.available) runCatching { native.buildInfo() }.getOrDefault("native engine error") else "native engine not built"

    private companion object {
        const val TAG = "GingerEngine"
    }
}
