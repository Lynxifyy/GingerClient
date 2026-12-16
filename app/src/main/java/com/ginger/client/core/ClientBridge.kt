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
}

class RealClientBridge(
    private val context: Context,
    override val engine: Engine,
    private val settingsRepo: SettingsRepository,
    private val moduleStore: ModuleStore,
) : ClientBridge {

    override fun robloxInstalled(): Boolean =
        context.packageManager.getLaunchIntentForPackage(ROBLOX_PACKAGE) != null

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
        val intent = context.packageManager.getLaunchIntentForPackage(ROBLOX_PACKAGE)
        if (intent == null) {
            onEvent(LaunchEvent.Failed("Roblox launch intent unavailable."))
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { context.startActivity(intent) }
            .onFailure {
                onEvent(LaunchEvent.Failed("Could not start Roblox: ${it.message}"))
                return false
            }
        onEvent(LaunchEvent.Launched)
        return true
    }

    override fun stop() {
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
