package com.ginger.client.core

/**
 * The only place Kotlin touches native code. Every method maps 1:1 to a JNI
 * symbol in native/ginger_core/src/jni/bridge.cpp.
 *
 * Loading is best-effort: if the native libraries were not built (e.g. a pure
 * UI build without the NDK), [available] is false and the app shows a banner
 * instead of crashing.
 */
object NativeBridge {
    val available: Boolean = runCatching {
        System.loadLibrary("ginger")
        true
    }.getOrElse { false }

    external fun nativeCreate(): Long
    external fun nativeDestroy(handle: Long)
    external fun nativeTick(handle: Long, dt: Double): Int
    external fun nativeReportFrame(handle: Long, frameMs: Double, thermal: Int)
    external fun nativeRunScript(handle: Long, name: String, source: String)
    external fun nativeLoadModule(handle: Long, manifest: String, source: String)
    external fun nativeSetModule(handle: Long, id: String, enabled: Boolean)
    external fun nativeUnloadModule(handle: Long, id: String)
    external fun nativeReload(handle: Long)
    external fun nativeSetTargetFps(handle: Long, fps: Int)
    external fun nativeSetSetting(handle: Long, key: String, value: Double)
    external fun nativeInject(handle: Long, path: String)
    private external fun nativeStats(handle: Long): DoubleArray
    private external fun nativeFrames(handle: Long): DoubleArray
    external fun nativeLog(handle: Long): String
    external fun nativeModules(handle: Long): String
    external fun nativeBuildInfo(): String
    external fun nativeHostStatus(): String
    // ---- Luau executor (see LuauExec) -------------------------------------
    external fun nativeLuauScan(path: String): String
    external fun nativeLuauAttach(path: String): String
    external fun nativeLuauExecute(source: String)
    external fun nativeLuauStatus(): String
    external fun nativeLuauDetach()

    /** dlopen(RTLD_GLOBAL) a foreign library; returns null on success or the linker error. */
    external fun nativeDlopenGlobal(path: String): String?

    data class Stats(
        val tasks: Int = 0,
        val ticks: Long = 0,
        val frameMs: Double = 16.67,
        val p95Ms: Double = 16.67,
        val fps: Double = 60.0,
        val resolutionScale: Float = 1f,
        val fpsCap: Int = 60,
        val qualityTier: Int = 3,
        val thermal: Int = 0,
        val modulesEnabled: Int = 0,
        val errors: Long = 0,
        val budgetMs: Double = 16.67,
        val frames: Long = 0,
        val jitterMs: Double = 0.0,
        val smoothness: Int = 0,
        /** Live post-process switches from the VM; a module can change them mid-session. */
        val shaders: Boolean = true,
        val sharpen: Boolean = true,
    ) {
        val attached: Boolean get() = frames > 0

        companion object {
            fun from(raw: DoubleArray?): Stats {
                if (raw == null || raw.size < 12) return Stats()
                return Stats(
                    tasks = raw[0].toInt(),
                    ticks = raw[1].toLong(),
                    frameMs = raw[2],
                    p95Ms = raw[3],
                    fps = raw[4],
                    resolutionScale = raw[5].toFloat(),
                    fpsCap = raw[6].toInt(),
                    qualityTier = raw[7].toInt(),
                    thermal = raw[8].toInt(),
                    modulesEnabled = raw[9].toInt(),
                    errors = raw[10].toLong(),
                    budgetMs = raw[11],
                    frames = if (raw.size > 12) raw[12].toLong() else 0L,
                    jitterMs = if (raw.size > 13) raw[13] else 0.0,
                    smoothness = if (raw.size > 14) raw[14].toInt() else 0,
                    shaders = if (raw.size > 15) raw[15] != 0.0 else true,
                    sharpen = if (raw.size > 16) raw[16] != 0.0 else true,
                )
            }
        }
    }

    fun stats(handle: Long): Stats = if (!available || handle == 0L) Stats() else Stats.from(nativeStats(handle))

    fun frames(handle: Long): FloatArray {
        if (!available || handle == 0L) return FloatArray(0)
        val raw = nativeFrames(handle)
        return FloatArray(raw.size) { raw[it].toFloat() }
    }
}
