package com.ginger.client.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Settings(
    val profileId: String = "main",
    val fpsCap: Int = 60,
    val resolutionScale: Float = 1f,
    val quality: String = "Balanced",
    val fpsUnlock: Boolean = false,
    val luauMods: Boolean = true,
    val modMenu: Boolean = true,
    val shaders: Boolean = true,
    val adaptive: Boolean = true,
    val thermalGuard: Boolean = true,
    val reduceMotion: Boolean = false,
    val accent: String = "ember",
    /** Comma separated local launch profiles; the active one is [profileId]. */
    val profiles: String = "main",
    /** "auto" uses the embedded host when Shizuku is ready, "embedded" insists on it, "external" opens the Roblox app. */
    val launchMode: String = "inproc",
    /** Hide the system bars and draw under the cutout. */
    val fullscreen: Boolean = true,
    /** "left", "right", "top" or "bottom". */
    val navPosition: String = "left",
    val navLabels: Boolean = false,
    val navCompact: Boolean = false,
    /** "compact", "comfortable" or "spacious". */
    val density: String = "comfortable",
    val fontScale: Float = 1f,
    /** "solid" or "gradient". */
    val background: String = "solid",
    val showStatusPills: Boolean = true,
    /** JSON object keyed by profile name: {color, icon, note}. */
    val profileMeta: String = "{}",
    /** First-run setup is complete. */
    val setupComplete: Boolean = false,
    /** Selected setup language. Kept even though this build only ships English strings. */
    val language: String = "English",
    /** Epoch millis when the terms were accepted. */
    val tosAcceptedAt: Long = 0L,
    /** Revision of the terms the user accepted. Bump [SettingsRepository.TOS_VERSION] to re-prompt. */
    val tosVersion: Int = 0,
) {
    val qualityTier: Int
        get() = when (quality) {
            "Potato" -> 0
            "Low" -> 1
            "Balanced" -> 2
            else -> 3
        }

    val profileList: List<String> get() = profiles.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("main") }

    fun profile(name: String): ProfileMeta = ProfileMetas.parse(profileMeta)[name] ?: ProfileMeta(name)

    val effectiveCap: Int
        get() = if (fpsUnlock) 0 else fpsCap

    /**
     * Values read from disk come from older builds (or a hand-edited prefs file), and an
     * unknown quality silently fell through to Ultra. Everything enumerated or ranged is
     * checked here so a bad value can never reach the engine.
     */
    fun sanitized(): Settings = copy(
        fpsCap = fpsCap.coerceIn(FPS_CAP_MIN, FPS_CAP_MAX),
        resolutionScale = resolutionScale.coerceIn(RESOLUTION_MIN, RESOLUTION_MAX),
        fontScale = fontScale.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX),
        quality = quality.takeIf { it in QUALITIES } ?: "Balanced",
        launchMode = launchMode.takeIf { it in LAUNCH_MODES } ?: "inproc",
        navPosition = navPosition.takeIf { it in NAV_POSITIONS } ?: "left",
        density = density.takeIf { it in DENSITIES } ?: "comfortable",
        background = background.takeIf { it in BACKGROUNDS } ?: "solid",
        accent = accent.takeIf { it in ACCENTS } ?: "ember",
        profiles = profiles.ifBlank { "main" },
        profileId = profileId.ifBlank { "main" },
    )

    companion object {
        const val FPS_CAP_MIN = 30
        const val FPS_CAP_MAX = 240
        val FPS_CAP_RANGE = FPS_CAP_MIN..FPS_CAP_MAX
        const val RESOLUTION_MIN = 0.5f
        const val RESOLUTION_MAX = 1f
        const val FONT_SCALE_MIN = 0.8f
        const val FONT_SCALE_MAX = 1.4f
        val QUALITIES = listOf("Potato", "Low", "Balanced", "Ultra")
        val LAUNCH_MODES = listOf("auto", "embedded", "inproc", "external")
        val NAV_POSITIONS = listOf("left", "right", "top", "bottom")
        val DENSITIES = listOf("compact", "comfortable", "spacious")
        val BACKGROUNDS = listOf("solid", "gradient")
        val ACCENTS = listOf("ember", "ice", "mint", "violet")
    }
}

class SettingsRepository(context: Context) {
    companion object {
        /** Bump whenever terms_of_use.txt changes in a way users must re-accept. */
        const val TOS_VERSION = 2
        private const val SAVE_DEBOUNCE_MS = 400L
    }
    private val prefs = context.getSharedPreferences("ginger.settings", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var save: Job? = null
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun load(): Settings = Settings(
        profileId = prefs.getString("profileId", "main") ?: "main",
        fpsCap = prefs.getInt("fpsCap", 60).coerceIn(Settings.FPS_CAP_MIN, Settings.FPS_CAP_MAX),
        resolutionScale = prefs.getFloat("resolutionScale", 1f),
        quality = prefs.getString("quality", "Balanced") ?: "Balanced",
        fpsUnlock = prefs.getBoolean("fpsUnlock", false),
        luauMods = prefs.getBoolean("luauMods", true),
        modMenu = prefs.getBoolean("modMenu", true),
        shaders = prefs.getBoolean("shaders", true),
        adaptive = prefs.getBoolean("adaptive", true),
        thermalGuard = prefs.getBoolean("thermalGuard", true),
        reduceMotion = prefs.getBoolean("reduceMotion", false),
        accent = prefs.getString("accent", "ember") ?: "ember",
        profiles = prefs.getString("profiles", "main") ?: "main",
        launchMode = prefs.getString("launchMode", "inproc") ?: "inproc",
        fullscreen = prefs.getBoolean("fullscreen", true),
        navPosition = prefs.getString("navPosition", "left") ?: "left",
        navLabels = prefs.getBoolean("navLabels", false),
        navCompact = prefs.getBoolean("navCompact", false),
        density = prefs.getString("density", "comfortable") ?: "comfortable",
        fontScale = prefs.getFloat("fontScale", 1f),
        background = prefs.getString("background", "solid") ?: "solid",
        showStatusPills = prefs.getBoolean("showStatusPills", true),
        profileMeta = prefs.getString("profileMeta", "{}") ?: "{}",
        setupComplete = prefs.getBoolean("setupComplete", false),
        language = prefs.getString("language", "English") ?: "English",
        tosAcceptedAt = prefs.getLong("tosAcceptedAt", 0L),
        tosVersion = prefs.getInt("tosVersion", 0),
    ).sanitized()

    /**
     * Applies [transform] atomically and persists shortly afterwards. A slider drag calls
     * this tens of times a second; each call used to rewrite the whole prefs file.
     */
    fun update(transform: (Settings) -> Settings) {
        _settings.update { transform(it).sanitized() }
        save?.cancel()
        save = scope.launch {
            delay(SAVE_DEBOUNCE_MS)
            write(_settings.value)
        }
    }

    /** Writes anything still pending. Call when the process may not come back. */
    fun flush() {
        save?.cancel()
        save = null
        write(_settings.value)
    }

    private fun write(next: Settings) {
        val committed = prefs.edit()
            .putString("profileId", next.profileId)
            .putInt("fpsCap", next.fpsCap)
            .putFloat("resolutionScale", next.resolutionScale)
            .putString("quality", next.quality)
            .putBoolean("fpsUnlock", next.fpsUnlock)
            .putBoolean("luauMods", next.luauMods)
            .putBoolean("modMenu", next.modMenu)
            .putBoolean("shaders", next.shaders)
            .putBoolean("adaptive", next.adaptive)
            .putBoolean("thermalGuard", next.thermalGuard)
            .putBoolean("reduceMotion", next.reduceMotion)
            .putString("accent", next.accent)
            .putString("profiles", next.profiles)
            .putString("launchMode", next.launchMode)
            .putBoolean("fullscreen", next.fullscreen)
            .putString("navPosition", next.navPosition)
            .putBoolean("navLabels", next.navLabels)
            .putBoolean("navCompact", next.navCompact)
            .putString("density", next.density)
            .putFloat("fontScale", next.fontScale)
            .putString("background", next.background)
            .putBoolean("showStatusPills", next.showStatusPills)
            .putInt("tosVersion", next.tosVersion)
            .putString("profileMeta", next.profileMeta)
            .putBoolean("setupComplete", next.setupComplete)
            .putString("language", next.language)
            .putLong("tosAcceptedAt", next.tosAcceptedAt)
            .commit()
        if (!committed) Log.w("GingerSettings", "settings write failed")
    }
}
