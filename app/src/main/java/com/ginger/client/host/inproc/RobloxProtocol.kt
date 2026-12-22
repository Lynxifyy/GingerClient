package com.ginger.client.host.inproc

import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * Roblox's protocol launch is not handled by MainGameActivity itself. The normal
 * ActivityProtocolLaunch path stores the VIEW intent in ym.g's pending-intent slot and starts
 * MainGameActivity with StartedForEnum.PROTOCOL_LAUNCH; NativeHelper.onStart consumes the slot
 * and hands the URI to the native linker.
 *
 * The in-process host creates MainGameActivity directly, so it has to perform those two steps
 * itself. This is the same public behaviour as tapping a roblox:// link; it is not memory
 * patching or state injection.
 */
internal object RobloxProtocol {
    private const val TAG = "GingerRoblox"

    fun deepLink(placeId: Long): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("roblox://placeId=$placeId")).setPackage(RobloxPackage.PACKAGE)

    fun guestIntent(placeId: Long?, activityName: String): Intent {
        val intent = if (placeId != null) deepLink(placeId) else Intent(Intent.ACTION_MAIN)
        intent.setClassName(RobloxPackage.PACKAGE, activityName)
        if (placeId == null) intent.addCategory(Intent.CATEGORY_LAUNCHER)
        return intent
    }

    /** Mark the intent as a protocol launch and put it where Roblox's native linker looks. */
    fun prepare(loader: ClassLoader, intent: Intent, log: (String) -> Unit): Boolean {
        var ok = false
        runCatching {
            val enumClass = Class.forName("com.roblox.client.startup.StartedForEnum", false, loader)
            val protocol = enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "PROTOCOL_LAUNCH" }
            if (protocol is java.io.Serializable) {
                intent.putExtra("STARTED_FOR_INTENT_KEY", protocol)
                ok = true
            }
        }.onFailure { log("C5: StartedForEnum unavailable (${it.message})") }

        runCatching {
            val g = Class.forName("ym.g", false, loader)
            val singleton = g.getMethod("G").invoke(null)
            g.getMethod("D", Intent::class.java).invoke(singleton, intent)
            ok = true
        }.onFailure { log("C5: protocol dispatcher unavailable (${it.message})") }

        if (!ok) log("C5: protocol launch not prepared; Roblox may open without a place")
        return ok
    }

    /** Consume the pending intent. NativeHelper normally calls this from onStart. */
    fun consume(loader: ClassLoader, log: (String) -> Unit): Boolean = runCatching {
        val g = Class.forName("ym.g", false, loader)
        val singleton = g.getMethod("G").invoke(null)
        g.getMethod("w").invoke(singleton)
        true
    }.onFailure {
        Log.w(TAG, "protocol consume failed: ${it.message}")
        log("C5: protocol consume failed (${it.message})")
    }.getOrDefault(false)
}
