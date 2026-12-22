package com.ginger.client.host

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.IBinder
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import com.ginger.client.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** What the embedded launcher needs from the device, in the order the user fixes it. */
enum class HostAccess {
    /** Shizuku is not installed, or installed but not running. */
    Unavailable,
    /** Shizuku is running; Ginger has not been granted access yet. */
    NeedsPermission,
    Ready,
}

sealed interface HostState {
    data object Idle : HostState
    data class Starting(val step: String) : HostState
    data object Running : HostState
    data class Failed(val reason: String) : HostState
    data object Ended : HostState
}

/**
 * Runs Roblox inside Ginger.
 *
 * Ginger owns a VirtualDisplay whose output is the SurfaceView on the Game page. A Shizuku
 * service (see [HostService]) launches Roblox onto that display and injects touch into it,
 * because an unprivileged app is not allowed to do either for another app.
 *
 * The display outlives the UI: leaving the Game page only detaches the surface.
 */
class RobloxHost(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val input = Executors.newSingleThreadExecutor { Thread(it, "ginger-host-input").apply { isDaemon = true } }

    private val _state = MutableStateFlow<HostState>(HostState.Idle)
    val state: StateFlow<HostState> = _state

    @Volatile private var service: IHostService? = null
    @Volatile private var display: VirtualDisplay? = null
    @Volatile private var surface: Surface? = null
    private var compositor: GlCompositor? = null
    private var compositorSurface: Surface? = null
    private var pollJob: Job? = null
    private var connection: ServiceConnection? = null
    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(app.packageName, HostService::class.java.name))
            .processNameSuffix("host").debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE).daemon(false)
    }

    /**
     * Size of the virtual display in pixels. Observable: the Game page needs to re-fit its
     * surface and aspect ratio the moment a session starts, not on the next unrelated change.
     */
    var displayWidth by mutableIntStateOf(0); private set
    var displayHeight by mutableIntStateOf(0); private set
    val isActive: Boolean get() = display != null && _state.value is HostState.Running

    // ---------- access ----------

    fun shizukuInstalled(): Boolean = runCatching { app.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true }.getOrDefault(false)

    fun shizukuLaunchIntent() = app.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)

    fun access(): HostAccess = when {
        !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> HostAccess.Unavailable
        Shizuku.isPreV11() -> HostAccess.Unavailable
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> HostAccess.Ready
        else -> HostAccess.NeedsPermission
    }

    /** Shows Shizuku's permission dialog. Result arrives through [onPermissionResult]. */
    fun requestAccess(onPermissionResult: (Boolean) -> Unit) {
        if (access() != HostAccess.NeedsPermission) { onPermissionResult(access() == HostAccess.Ready); return }
        lateinit var l: Shizuku.OnRequestPermissionResultListener
        l = Shizuku.OnRequestPermissionResultListener { code, result ->
            if (code == REQUEST_CODE) { Shizuku.removeRequestPermissionResultListener(l); onPermissionResult(result == PackageManager.PERMISSION_GRANTED) }
        }
        Shizuku.addRequestPermissionResultListener(l)
        // A throwing request (dead binder, Shizuku killed mid-dialog) used to leave the
        // listener registered for the life of the process.
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure {
                Shizuku.removeRequestPermissionResultListener(l)
                onPermissionResult(false)
            }
    }

    // ---------- session ----------

    /**
     * Blocking. Creates the display, starts Roblox on it, and returns null on success or a
     * human-readable reason on failure. Call from a background thread.
     */
    @SuppressLint("WrongConstant") // FLAG_DESTROY_CONTENT_ON_REMOVAL is hidden, not invalid
    fun startBlocking(width: Int, height: Int, dpi: Int, placeId: Long?, shaders: Boolean, onStep: (String) -> Unit): String? = runBlocking {
        if (access() != HostAccess.Ready) return@runBlocking "Shizuku access is not ready"
        stopInternal(killRoblox = false)
        fun step(s: String) { _state.value = HostState.Starting(s); onStep(s) }

        step("Connecting to Shizuku")
        val svc = connect() ?: return@runBlocking fail("Could not start the Shizuku service")

        step("Creating display")
        val dm = app.getSystemService(DisplayManager::class.java)
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or FLAG_DESTROY_CONTENT_ON_REMOVAL
        if (shaders) {
            val gl = GlCompositor()
            gl.setGrade(
                sharp = if (shaders) 0.35f else 0.15f,
                sat = if (shaders) 1.14f else 1.0f,
                vig = if (shaders) 1f else 0f,
                exp = 1.05f,
                aa = shaders,
            )
            compositorSurface = gl.start(width, height)
            if (compositorSurface != null) compositor = gl else gl.stop()
        }
        var vd = runCatching { dm.createVirtualDisplay("ginger-roblox", width, height, dpi, compositorSurface ?: surface, flags) }.getOrNull()
        if (vd == null && compositor != null) {
            compositor?.stop(); compositor = null
            compositorSurface?.release(); compositorSurface = null
            vd = runCatching { dm.createVirtualDisplay("ginger-roblox", width, height, dpi, surface, flags) }.getOrNull()
        }
        if (vd == null) return@runBlocking fail("Android refused to create the virtual display")
        display = vd; displayWidth = width; displayHeight = height
        val id = vd.display.displayId

        step("Starting Roblox")
        val component = if (placeId == null) app.packageManager.getLaunchIntentForPackage(ROBLOX)?.component?.flattenToString().orEmpty() else ""
        val out = runCatching { svc.startOnDisplay(id, ROBLOX, component, placeId?.let { "roblox://placeId=$it" }.orEmpty()) }
            .getOrElse { return@runBlocking fail("Shizuku call failed: ${it.message}") }
        if (!out.contains("Status: ok") && !out.contains("Complete")) {
            val why = out.lineSequence().firstOrNull { it.isNotBlank() }?.take(140) ?: "no output"
            return@runBlocking fail("Roblox did not start on the display ($why)")
        }
        _state.value = HostState.Running
        pollJob = scope.launch { watch(svc) }
        null
    }

    private fun fail(reason: String): String {
        stopInternal(killRoblox = true)
        _state.value = HostState.Failed(reason)
        return reason
    }

    /** Roblox is a separate process: tell the UI when it exits. */
    private suspend fun watch(svc: IHostService) {
        var misses = 0
        while (currentCoroutineContext().isActive) {
            delay(2000)
            val alive = runCatching { svc.isRunning(ROBLOX) }.getOrDefault(false)
            misses = if (alive) 0 else misses + 1
            if (misses >= 3) { stopInternal(killRoblox = false); _state.value = HostState.Ended; return }
        }
    }

    private suspend fun connect(): IHostService? {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        return withTimeoutOrNull(8000) {
            suspendCancellableCoroutine { cont ->
                val c = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                        val s = IHostService.Stub.asInterface(binder); service = s
                        if (cont.isActive) cont.resume(s)
                    }
                    override fun onServiceDisconnected(name: ComponentName) { service = null }
                }
                connection = c
                runCatching { Shizuku.bindUserService(args, c) }.onFailure { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { runCatching { Shizuku.unbindUserService(args, c, false) } }
            }
        }
    }

    // ---------- surface and input ----------

    /** Called by the Game page. Pass null when the page goes away; the session keeps running. */
    fun attachSurface(s: Surface?) {
        surface = s
        val gl = compositor
        if (gl != null) gl.attach(s) else runCatching { display?.surface = s }
    }

    /** [ev] is in view pixels; it is scaled into display pixels and injected on the input thread. */
    fun sendTouch(ev: MotionEvent, viewWidth: Int, viewHeight: Int) {
        val svc = service ?: return
        val id = display?.display?.displayId ?: return
        if (viewWidth <= 0 || viewHeight <= 0 || displayWidth <= 0 || displayHeight <= 0) return
        val copy = MotionEvent.obtain(ev)
        copy.transform(Matrix().apply { setScale(displayWidth.toFloat() / viewWidth, displayHeight.toFloat() / viewHeight) })
        // The copy used to be recycled only when injection failed, so every successful
        // touch leaked one MotionEvent from the pool.
        val submitted = runCatching {
            input.execute {
                try {
                    runCatching { svc.injectMotion(copy, id) }
                } finally {
                    copy.recycle()
                }
            }
        }
        if (submitted.isFailure) copy.recycle()
    }

    fun sendKey(keyCode: Int) {
        val svc = service ?: return
        val id = display?.display?.displayId ?: return
        runCatching {
            input.execute {
                runCatching { svc.injectKey(keyCode, KeyEvent.ACTION_DOWN, id); svc.injectKey(keyCode, KeyEvent.ACTION_UP, id) }
            }
        }
    }

    fun stop() = stopInternal(killRoblox = true).also { _state.value = HostState.Idle }

    private fun stopInternal(killRoblox: Boolean) {
        pollJob?.cancel(); pollJob = null
        if (killRoblox) runCatching { service?.forceStop(ROBLOX) }
        runCatching { display?.release() }
        display = null; displayWidth = 0; displayHeight = 0
        compositor?.stop(); compositor = null
        compositorSurface?.release(); compositorSurface = null
    }

    /** Release the Shizuku service too. Call when the app is going away. */
    fun shutdown() {
        stop()
        connection?.let { runCatching { Shizuku.unbindUserService(args, it, true) } }
        connection = null; service = null
        input.shutdownNow()
        scope.cancel()
    }

    companion object {
        const val ROBLOX = "com.roblox.client"
        const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE = 4242
        /** Hidden DisplayManager flag: without it, removing the display moves Roblox onto the real screen. */
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
    }
}
