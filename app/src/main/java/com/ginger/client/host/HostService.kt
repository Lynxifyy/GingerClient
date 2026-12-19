package com.ginger.client.host

import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Privileged half of the embedded launcher. Shizuku starts this class in a separate process
 * (uid shell or root), so hidden-API restrictions do not apply here and reflection on the
 * input service is fine.
 *
 * Keep this class free of Android UI and Compose: it must load fast and stay dependency-light.
 */
class HostService : IHostService.Stub() {

    private val inputManager: Any by lazy {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "input") as IBinder
        Class.forName("android.hardware.input.IInputManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    private val injectMethod: Method by lazy {
        inputManager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }

    private val setDisplayId: Method by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun startOnDisplay(displayId: Int, pkg: String, component: String, dataUri: String): String {
        if (!PKG.matches(pkg)) return "Error: bad package"
        val cmd = mutableListOf("am", "start", "-W", "-S", "--display", displayId.toString())
        if (component.isNotEmpty()) {
            if (!COMPONENT.matches(component)) return "Error: bad component"
            cmd += listOf("-n", component)
        }
        if (dataUri.isNotEmpty()) {
            if (!URI.matches(dataUri)) return "Error: bad uri"
            cmd += listOf("-a", "android.intent.action.VIEW", "-d", dataUri, "-p", pkg)
        }
        return run(cmd)
    }

    override fun injectMotion(event: MotionEvent, displayId: Int) {
        runCatching {
            setDisplayId.invoke(event, displayId)
            injectMethod.invoke(inputManager, event, INJECT_ASYNC)
        }
        event.recycle()
    }

    override fun injectKey(keyCode: Int, action: Int, displayId: Int) {
        runCatching {
            val now = SystemClock.uptimeMillis()
            val e = KeyEvent(now, now, action, keyCode, 0, 0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
            setDisplayId.invoke(e, displayId)
            injectMethod.invoke(inputManager, e, INJECT_ASYNC)
        }
    }

    override fun isRunning(pkg: String): Boolean = PKG.matches(pkg) && run(listOf("pidof", pkg)).trim().isNotEmpty()

    override fun forceStop(pkg: String) {
        if (PKG.matches(pkg)) run(listOf("am", "force-stop", pkg))
    }

    private fun run(cmd: List<String>): String = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        out
    }.getOrElse { "Error: ${it.message}" }

    private companion object {
        const val INJECT_ASYNC = 0
        val PKG = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
        val COMPONENT = Regex("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+")
        val URI = Regex("roblox://placeId=\\d{1,20}")
    }
}
