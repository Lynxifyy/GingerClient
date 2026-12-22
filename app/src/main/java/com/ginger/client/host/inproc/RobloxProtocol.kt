package com.ginger.client.host.inproc

import android.content.Intent
import android.util.Log
import java.util.concurrent.atomic.AtomicReference

/**
 * Roblox's protocol launch is not handled by MainGameActivity itself.
 *
 * `ActivityProtocolLaunch` (the exported handler for `roblox://` and roblox.com links) stores
 * the VIEW intent in the linking singleton and starts `MainGameActivity` with
 * `StartedForEnum.PROTOCOL_LAUNCH`. `NativeHelper.onStart` then drains that slot with
 * `ym.g.w()`, which forwards the URI string to the native linker.
 *
 * The in-process host creates `MainGameActivity` directly, so it performs the same two steps
 * itself: put the intent in the slot, then let `onStart` drain it. If this Roblox version's
 * helper never drains the slot, [consumeIfPending] drains it after `onStart`. This is the same
 * public behaviour as tapping a `roblox://` link.
 */
internal object RobloxProtocol {
    private const val TAG = "GingerRoblox"

    fun deepLink(placeId: Long): Intent = RobloxLink.joinIntent(placeId)

    fun guestIntent(placeId: Long?, activityName: String): Intent {
        val intent = if (placeId != null && placeId > 0) {
            RobloxLink.joinIntent(placeId)
        } else {
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        }
        intent.setClassName(RobloxPackage.PACKAGE, activityName)
        if (placeId != null && placeId > 0) {
            intent.putExtra("placeId", placeId)
            intent.putExtra("PlaceId", placeId)
            intent.putExtra("com.roblox.client.startup.PlaceId", placeId)
        }
        return intent
    }

    private fun singleton(loader: ClassLoader): Any? = runCatching {
        val g = Class.forName("ym.g", false, loader)
        g.getMethod("G").invoke(null)
    }.getOrNull()

    private fun pendingRef(loader: ClassLoader): AtomicReference<*>? = runCatching {
        val g = Class.forName("ym.g", false, loader)
        g.getDeclaredField("f").apply { isAccessible = true }.get(singleton(loader)) as AtomicReference<*>
    }.getOrNull()

    /** Mark the intent as a protocol launch and put it where Roblox's native linker looks. */
    fun prepare(loader: ClassLoader, intent: Intent, log: (String) -> Unit): Boolean {
        var startedFor = false
        runCatching {
            val enumClass = Class.forName("com.roblox.client.startup.StartedForEnum", false, loader)
            val protocol = enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "PROTOCOL_LAUNCH" }
            if (protocol is java.io.Serializable) {
                intent.putExtra("STARTED_FOR_INTENT_KEY", protocol)
                startedFor = true
            }
        }.onFailure { log("Protocol marker unavailable (${it.message})") }

        var stored = false
        runCatching {
            val g = Class.forName("ym.g", false, loader)
            val instance = g.getMethod("G").invoke(null)
            g.getMethod("D", Intent::class.java).invoke(instance, intent)
            stored = true
        }.onFailure { log("Protocol dispatcher unavailable (${it.message})") }

        if (!stored) log("Protocol launch not prepared; Roblox may open without a place")
        return stored || startedFor
    }

    /** True while the slot still holds an intent, i.e. the activity never drained it. */
    fun isPending(loader: ClassLoader): Boolean =
        runCatching { pendingRef(loader)?.get() != null }.getOrDefault(false)

    /**
     * Drain the slot only when `onStart` did not. Returns true when this call forwarded the
     * URI (and therefore a place join was requested).
     */
    fun consumeIfPending(loader: ClassLoader, log: (String) -> Unit): Boolean {
        if (!isPending(loader)) return false
        val ok = runCatching {
            val g = Class.forName("ym.g", false, loader)
            val instance = g.getMethod("G").invoke(null)
            g.getMethod("w").invoke(instance)
            true
        }.onFailure {
            Log.w(TAG, "protocol consume failed: ${it.message}")
            log("Protocol consume failed (${it.message})")
        }.getOrDefault(false)
        if (ok) log("Place link forwarded to the Roblox linker")
        return ok
    }
}
