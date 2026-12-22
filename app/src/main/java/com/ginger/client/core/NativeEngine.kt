package com.ginger.client.core

/** The native calls [Engine] needs, so the lifecycle can be tested without a device. */
interface NativeEngine {
    val available: Boolean
    fun create(): Long
    fun destroy(handle: Long)
    fun tick(handle: Long, dt: Double)
    fun reportFrame(handle: Long, frameMs: Double, thermal: Int)
    fun runScript(handle: Long, name: String, source: String)
    fun loadModule(handle: Long, manifest: String, source: String)
    fun setModule(handle: Long, id: String, enabled: Boolean)
    fun unloadModule(handle: Long, id: String)
    fun reload(handle: Long)
    fun setTargetFps(handle: Long, fps: Int)
    fun setSetting(handle: Long, key: String, value: Double)
    fun inject(handle: Long, path: String)
    fun stats(handle: Long): NativeBridge.Stats
    fun frames(handle: Long): FloatArray
    fun log(handle: Long): String
    fun modules(handle: Long): String
    fun buildInfo(): String
}

/** Production binding to [NativeBridge]. */
object GingerNative : NativeEngine {
    override val available: Boolean get() = NativeBridge.available
    override fun create(): Long = NativeBridge.nativeCreate()
    override fun destroy(handle: Long) = NativeBridge.nativeDestroy(handle)
    override fun tick(handle: Long, dt: Double) {
        NativeBridge.nativeTick(handle, dt)
    }
    override fun reportFrame(handle: Long, frameMs: Double, thermal: Int) =
        NativeBridge.nativeReportFrame(handle, frameMs, thermal)
    override fun runScript(handle: Long, name: String, source: String) =
        NativeBridge.nativeRunScript(handle, name, source)
    override fun loadModule(handle: Long, manifest: String, source: String) =
        NativeBridge.nativeLoadModule(handle, manifest, source)
    override fun setModule(handle: Long, id: String, enabled: Boolean) =
        NativeBridge.nativeSetModule(handle, id, enabled)
    override fun unloadModule(handle: Long, id: String) = NativeBridge.nativeUnloadModule(handle, id)
    override fun reload(handle: Long) = NativeBridge.nativeReload(handle)
    override fun setTargetFps(handle: Long, fps: Int) = NativeBridge.nativeSetTargetFps(handle, fps)
    override fun setSetting(handle: Long, key: String, value: Double) =
        NativeBridge.nativeSetSetting(handle, key, value)
    override fun inject(handle: Long, path: String) = NativeBridge.nativeInject(handle, path)
    override fun stats(handle: Long): NativeBridge.Stats = NativeBridge.stats(handle)
    override fun frames(handle: Long): FloatArray = NativeBridge.frames(handle)
    override fun log(handle: Long): String = NativeBridge.nativeLog(handle)
    override fun modules(handle: Long): String = NativeBridge.nativeModules(handle)
    override fun buildInfo(): String = NativeBridge.nativeBuildInfo()
}
