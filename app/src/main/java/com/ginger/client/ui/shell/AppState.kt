package com.ginger.client.ui.shell

import android.content.Context
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ginger.client.core.ClientBridge
import com.ginger.client.core.Engine
import com.ginger.client.core.LaunchEvent
import com.ginger.client.core.LaunchOptions
import com.ginger.client.core.RealClientBridge
import com.ginger.client.data.LuauModule
import com.ginger.client.data.ModuleStore
import com.ginger.client.data.Settings
import com.ginger.client.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

enum class Tab(val label: String) {
    Launch("Launch"),
    Performance("Performance"),
    Mods("Luau"),
    Studio("Studio"),
    Settings("Settings"),
}

sealed interface LaunchState {
    data object Idle : LaunchState
    data object Running : LaunchState
    data object Launched : LaunchState
    data object Failed : LaunchState
}

class AppState(context: Context) {
    val settingsRepo = SettingsRepository(context)
    val moduleStore = ModuleStore(context)
    val engine = Engine()
    val bridge: ClientBridge = RealClientBridge(context, engine, settingsRepo, moduleStore)
    val appContext: Context = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val choreographer = Choreographer.getInstance()
    private var reportingFrames = false
    private var lastFrameNanos = 0L
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!reportingFrames) return
            val deltaMs = if (lastFrameNanos == 0L) 0.0 else (frameTimeNanos - lastFrameNanos) / 1_000_000.0
            lastFrameNanos = frameTimeNanos
            if (deltaMs > 0.0) engine.reportGameFrame(deltaMs, engine.stats.value.thermal)
            choreographer.postFrameCallback(this)
        }
    }

    var tab by mutableStateOf(Tab.Launch)
    var launchState by mutableStateOf<LaunchState>(LaunchState.Idle)
    var launchProgress by mutableFloatStateOf(0f)
    var launchStep by mutableStateOf("")
    var lastError by mutableStateOf<String?>(null)

    var modules by mutableStateOf<List<LuauModule>>(emptyList())
        private set
    var enabledIds by mutableStateOf<Set<String>>(emptySet())
        private set

    var editing by mutableStateOf<LuauModule?>(null)
    var consoleOpen by mutableStateOf(false)

    init {
        refreshModules()
    }

    fun refreshModules() {
        modules = moduleStore.all()
        if (enabledIds.isEmpty()) {
            enabledIds = modules.filter { it.defaultEnabled }.map { it.id }.toSet()
        }
    }

    val settings: Settings get() = settingsRepo.settings.value

    fun updateSettings(transform: (Settings) -> Settings) {
        settingsRepo.update(transform)
        applyToEngine(settingsRepo.settings.value)
    }

    private fun applyToEngine(s: Settings) {
        if (!engine.isRunning) return
        engine.setTargetFps(s.effectiveCap)
        engine.setSetting("resolution_scale", s.resolutionScale.toDouble())
        engine.setSetting("quality_tier", s.qualityTier.toDouble())
        engine.setSetting("thermal_guard", if (s.thermalGuard) 1.0 else 0.0)
        engine.setSetting("shaders", if (s.shaders) 1.0 else 0.0)
        engine.setSetting("adaptive_scale", if (s.adaptive) 1.0 else 0.0)
        engine.setSetting("unlock_fps", if (s.fpsUnlock) 1.0 else 0.0)
    }

    fun toggleModule(id: String, on: Boolean) {
        enabledIds = if (on) enabledIds + id else enabledIds - id
        engine.setModule(id, on)
    }

    fun saveModule(module: LuauModule) {
        moduleStore.save(module)
        refreshModules()
        if (engine.isRunning) {
            engine.loadModule(moduleStore.manifestJson(module), module.source)
            engine.setModule(module.id, module.id in enabledIds)
        }
    }

    fun deleteModule(id: String) {
        moduleStore.delete(id)
        enabledIds = enabledIds - id
        if (engine.isRunning) engine.unloadModule(id)
        refreshModules()
    }

    fun runSnippet(source: String) {
        engine.runScript("studio", source)
    }

    fun launch() {
        if (launchState is LaunchState.Running) return
        launchState = LaunchState.Running
        launchProgress = 0f
        launchStep = "Preparing"
        lastError = null
        val s = settingsRepo.settings.value
        val options = LaunchOptions(
            profileId = s.profileId,
            fpsUnlock = s.fpsUnlock,
            luauMods = s.luauMods,
            modMenu = s.modMenu,
            shaders = s.shaders,
            quality = s.quality,
            fpsCap = s.effectiveCap,
            resolutionScale = s.resolutionScale,
        )
        scope.launch {
            val ok = bridge.launch(options) { event ->
                when (event) {
                    is LaunchEvent.Progress -> {
                        launchStep = event.step
                        launchProgress = event.pct
                    }
                    is LaunchEvent.Failed -> {
                        lastError = event.reason
                        launchState = LaunchState.Failed
                    }
                    LaunchEvent.Launched -> launchState = LaunchState.Launched
                }
            }
            if (!ok && launchState is LaunchState.Running) launchState = LaunchState.Failed
        }
    }

    fun resetLaunch() {
        launchState = LaunchState.Idle
        launchProgress = 0f
        launchStep = ""
    }

    fun setFrameReporting(enabled: Boolean) {
        if (enabled == reportingFrames) return
        reportingFrames = enabled
        lastFrameNanos = 0L
        if (enabled) choreographer.postFrameCallback(frameCallback)
    }

    fun shutdown() {
        setFrameReporting(false)
        bridge.stop()
    }
}
