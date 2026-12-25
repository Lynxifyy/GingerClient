package com.ginger.client.core

import android.content.Context
import android.content.Intent
import com.ginger.client.data.LuauModule
import com.ginger.client.data.ModuleStore
import com.ginger.client.data.SettingsRepository
import com.ginger.client.service.LaunchService
import java.io.File

data class LaunchOptions(
    val profileId: String = "main",
    val fpsUnlock: Boolean = false,
    val luauMods: Boolean = true,
    val modMenu: Boolean = true,
    val shaders: Boolean = true,
    val quality: String = "Balanced",
    val fpsCap: Int = 60,
    val resolutionScale: Float = 1f,
    val inject: Boolean = false,
    val payloadPath: String? = null,
    /** When set, Roblox is opened straight into this place via the roblox:// deep link. */
    val placeId: Long? = null,
    /** "auto", "embedded", "external" or "inproc" (probe, then fall back). See Settings.launchMode. */
    val launchMode: String = "auto",
)

sealed class LaunchEvent {
    data class Progress(val step: String, val pct: Float) : LaunchEvent()
    data class Failed(val reason: String) : LaunchEvent()
    data object Launched : LaunchEvent()
}

interface ClientBridge {
    val engine: Engine
    fun prepare(onProgress: (String, Float) -> Unit): Boolean
    fun launch(options: LaunchOptions, onEvent: (LaunchEvent) -> Unit): Boolean
    fun stop()
    fun robloxInstalled(): Boolean

    /** Null when the in-process host can run the installed Roblox, otherwise why not. */
    fun embeddedBlocker(): String? = null
    fun robloxVersion(): String?

    /** Distribution + layout of the installed Roblox build (Play, Amazon Appstore, ...). */
    fun robloxDistribution(): String? = null
}

class RealClientBridge(
    private val context: Context,
    override val engine: Engine,
    private val settingsRepo: SettingsRepository,
    private val moduleStore: ModuleStore,
    private val host: com.ginger.client.host.RobloxHost,
) : ClientBridge {

    private fun robloxPackageInstalled(): Boolean =
        runCatching { context.packageManager.getPackageInfo(ROBLOX_PACKAGE, 0) }.isSuccess

    override fun robloxInstalled(): Boolean = robloxPackageInstalled()

    override fun embeddedBlocker(): String? =
        com.ginger.client.host.inproc.RobloxPackage.find(context)?.embeddedBlocker()

    override fun robloxVersion(): String? =
        runCatching { context.packageManager.getPackageInfo(ROBLOX_PACKAGE, 0).versionName }.getOrNull()

    override fun robloxDistribution(): String? =
        com.ginger.client.host.inproc.RobloxPackage.find(context)?.let {
            com.ginger.client.host.inproc.RobloxFlavors.describe(it.flavor, it.installer, it.abi, it.splits.size)
        }

    override fun prepare(onProgress: (String, Float) -> Unit): Boolean {
        onProgress("Booting native engine", 0.10f)
        engine.start()
        if (!engine.isRunning) {
            onProgress("Native engine unavailable", 1f)
            return false
        }

        val s = settingsRepo.settings.value
        onProgress("Applying performance profile", 0.30f)
        engine.setTargetFps(s.effectiveCap)
        engine.setSetting("resolution_scale", s.resolutionScale.toDouble())
        engine.setSetting("quality_tier", s.qualityTier.toDouble())
        engine.setSetting("thermal_guard", if (s.thermalGuard) 1.0 else 0.0)
        engine.setSetting("shaders", if (s.shaders) 1.0 else 0.0)
        engine.setSetting("adaptive_scale", if (s.adaptive) 1.0 else 0.0)
        engine.setSetting("unlock_fps", if (s.fpsUnlock) 1.0 else 0.0)

        onProgress("Mounting Luau modules", 0.55f)
        val modules = moduleStore.all()
        modules.forEach { engine.loadModule(moduleStore.manifestJson(it), it.source) }
        // Let the tick thread drain the load queue before enabling.
        Thread.sleep(60)
        modules.forEach { engine.setModule(it.id, s.luauMods && it.defaultEnabled) }

        onProgress("Warming scheduler", 0.85f)
        Thread.sleep(40)
        onProgress("Ready", 1f)
        return true
    }

    override fun launch(options: LaunchOptions, onEvent: (LaunchEvent) -> Unit): Boolean {
        if (!robloxInstalled()) {
            onEvent(LaunchEvent.Failed("Roblox is not installed on this device."))
            return false
        }
        // "auto" means: use the in-process host unless Shizuku can give us a real virtual
        // display. That keeps the in-app mod menu available without any extra app.
        val wantsInproc = options.launchMode == "inproc" ||
            (options.launchMode == "auto" && host.access() != com.ginger.client.host.HostAccess.Ready)
        if (wantsInproc) {
            // The in-process host needs libginger's dlopen bridge, not the Luau engine.
            // Starting the engine first made a host failure look like an engine failure.
            onEvent(LaunchEvent.Progress("Starting in-process Roblox host", 0.10f))
            val started = com.ginger.client.host.inproc.RobloxGuestActivity.start(context, options.placeId)
            if (!started) {
                onEvent(LaunchEvent.Failed("Could not start the in-process host activity."))
                return false
            }
            onEvent(LaunchEvent.Launched)
            return true
        }
        if (options.modMenu) com.ginger.client.service.GuestOverlayService.start(context)
        onEvent(LaunchEvent.Progress("Starting engine", 0.05f))
        if (!prepare { step, pct -> onEvent(LaunchEvent.Progress(step, pct)) }) {
            onEvent(LaunchEvent.Failed("Native engine failed to start."))
            return false
        }

        if (options.inject && !options.payloadPath.isNullOrBlank()) {
            onEvent(LaunchEvent.Progress("Injecting payload", 0.9f))
            val payload = File(options.payloadPath)
            if (payload.exists() && isRooted()) {
                engine.inject(payload.absolutePath)
            }
        }

        onEvent(LaunchEvent.Progress("Handing off to Roblox", 0.95f))
        runCatching {
            context.startForegroundService(Intent(context, LaunchService::class.java))
        }
        // Preferred path: run Roblox inside Ginger on a virtual display.
        val wantEmbedded = options.launchMode != "external"
        if (wantEmbedded && host.access() == com.ginger.client.host.HostAccess.Ready) {
            val dm = context.resources.displayMetrics
            val scale = options.resolutionScale.coerceIn(0.5f, 1f)
            fun even(v: Float) = (v.toInt() and 1.inv()).coerceAtLeast(320)
            val w = even(maxOf(dm.widthPixels, dm.heightPixels) * scale)
            val h = even(minOf(dm.widthPixels, dm.heightPixels) * scale)
            val dpi = (dm.densityDpi * scale).toInt().coerceAtLeast(160)
            val err = host.startBlocking(w, h, dpi, options.placeId, options.shaders) { onEvent(LaunchEvent.Progress(it, 0.97f)) }
            if (err == null) { onEvent(LaunchEvent.Launched); return true }
            if (options.launchMode == "embedded") { onEvent(LaunchEvent.Failed(err)); return false }
            onEvent(LaunchEvent.Progress("Embedded launch failed, opening Roblox normally", 0.97f))
        } else if (options.launchMode == "embedded") {
            onEvent(LaunchEvent.Failed("Embedded mode needs Shizuku running and granted. See Settings > Advanced."))
            return false
        }

        // Start the exact join link first. resolveActivity is deliberately not used as a gate:
        // package-visibility quirks make it return null even when the exported handler exists.
        val candidates = com.ginger.client.host.inproc.RobloxLink.candidates(context, options.placeId)
        if (candidates.isEmpty()) {
            onEvent(LaunchEvent.Failed("Roblox launch intent unavailable."))
            return false
        }
        var lastError: Throwable? = null
        for ((index, intent) in candidates.withIndex()) {
            val label = com.ginger.client.host.inproc.RobloxLink.describe(intent)
            onEvent(LaunchEvent.Progress(if (options.placeId != null && index == 0) "Joining place ${options.placeId}" else "Opening $label", 0.96f))
            val start = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            }
            if (start.isSuccess) {
                onEvent(LaunchEvent.Progress("Handed off to Roblox ($label)", 1f))
                onEvent(LaunchEvent.Launched)
                return true
            }
            lastError = start.exceptionOrNull()
        }
        onEvent(LaunchEvent.Failed("Could not start Roblox: ${lastError?.message ?: "no activity accepted the link"}"))
        return false
    }

    /** Deep link into a place when we have one, otherwise the plain launcher intent. */
    internal fun buildLaunchIntent(placeId: Long?): Intent? =
        com.ginger.client.host.inproc.RobloxLink.candidates(context, placeId).firstOrNull()

    override fun stop() {
        host.stop()
        engine.stop()
        runCatching { context.stopService(Intent(context, LaunchService::class.java)) }
    }

    private fun isRooted(): Boolean {
        val paths = listOf(
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su",
        )
        return paths.any { File(it).exists() }
    }

    companion object {
        const val ROBLOX_PACKAGE = "com.roblox.client"
    }
}
