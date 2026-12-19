package com.ginger.client.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the native preloader handle and the single tick thread.
 *
 * Threading contract:
 *  - `tick` / `stats` / `log` run only on the tick thread.
 *  - command methods (`runScript`, `setModule`, ...) are safe from any thread;
 *    they post to the Rust command queue.
 */
class Engine {
    private var handle = 0L
    @Volatile private var running = false
    private var thread: Thread? = null

    private val _stats = MutableStateFlow(NativeBridge.Stats())
    val stats: StateFlow<NativeBridge.Stats> = _stats.asStateFlow()

    private val _tickMs = MutableStateFlow(FloatArray(0))
    val tickMs: StateFlow<FloatArray> = _tickMs.asStateFlow()

    private val _frameMs = MutableStateFlow(FloatArray(0))
    val frameMs: StateFlow<FloatArray> = _frameMs.asStateFlow()

    private val _log = MutableStateFlow("")
    val log: StateFlow<String> = _log.asStateFlow()

    @Volatile private var pendingFrameMs = -1.0
    @Volatile private var pendingThermal = 0
    @Volatile var attached: Boolean = false
        private set

    val available: Boolean get() = NativeBridge.available
    val isRunning: Boolean get() = running

    @Synchronized
    fun start() {
        if (running || !NativeBridge.available) return
        if (handle == 0L) handle = NativeBridge.nativeCreate()
        if (handle == 0L) return
        running = true
        thread = Thread({ loop() }, "ginger-tick").also {
            it.priority = Thread.MAX_PRIORITY
            it.start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(2000)
        thread = null
        if (handle != 0L) {
            NativeBridge.nativeDestroy(handle)
            handle = 0L
        }
        attached = false
    }

    private fun loop() {
        val window = ArrayDeque<Float>(120)
        var last = System.nanoTime()
        var lastPublish = 0L
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9).coerceIn(0.0, 0.1)
            last = now

            NativeBridge.nativeTick(handle, dt)

            val frame = pendingFrameMs
            if (frame >= 0.0) {
                NativeBridge.nativeReportFrame(handle, frame, pendingThermal)
                pendingFrameMs = -1.0
                attached = true
            }

            if (window.size >= 120) window.removeFirst()
            window.addLast((dt * 1000.0).toFloat())

            if (now - lastPublish > 200_000_000L) {
                lastPublish = now
                val s = NativeBridge.stats(handle)
                _stats.value = s
                attached = s.attached
                _tickMs.value = window.toFloatArray()
                _frameMs.value = NativeBridge.frames(handle)
                _log.value = NativeBridge.nativeLog(handle)
            }

            val spentMs = (System.nanoTime() - now) / 1e6
            val sleep = 8L - spentMs.toLong()
            if (sleep > 0) Thread.sleep(sleep)
        }
    }

    fun reportGameFrame(frameMs: Double, thermal: Int) {
        pendingFrameMs = frameMs
        pendingThermal = thermal
    }

    fun runScript(name: String, source: String) {
        if (handle != 0L) NativeBridge.nativeRunScript(handle, name, source)
    }

    fun loadModule(manifest: String, source: String) {
        if (handle != 0L) NativeBridge.nativeLoadModule(handle, manifest, source)
    }

    fun setModule(id: String, enabled: Boolean) {
        if (handle != 0L) NativeBridge.nativeSetModule(handle, id, enabled)
    }

    fun unloadModule(id: String) {
        if (handle != 0L) NativeBridge.nativeUnloadModule(handle, id)
    }

    fun reload() {
        if (handle != 0L) NativeBridge.nativeReload(handle)
    }

    fun setTargetFps(fps: Int) {
        if (handle != 0L) NativeBridge.nativeSetTargetFps(handle, fps)
    }

    fun setSetting(key: String, value: Double) {
        if (handle != 0L) NativeBridge.nativeSetSetting(handle, key, value)
    }

    fun inject(path: String) {
        if (handle != 0L) NativeBridge.nativeInject(handle, path)
    }

    fun modulesJson(): String = if (handle != 0L) NativeBridge.nativeModules(handle) else "[]"

    fun buildInfo(): String =
        if (NativeBridge.available) runCatching { NativeBridge.nativeBuildInfo() }.getOrDefault("native engine error") else "native engine not built"
}
