package com.ginger.client.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    companion object {
        const val FPS_CAP_MIN = 30
        const val FPS_CAP_MAX = 240
        val FPS_CAP_RANGE = FPS_CAP_MIN..FPS_CAP_MAX
    }
}

class SettingsRepository(context: Context) {
    companion object {
        /** Bump whenever terms_of_use.txt changes in a way users must re-accept. */
        const val TOS_VERSION = 2
    }
    private val prefs = context.getSharedPreferences("ginger.settings", Context.MODE_PRIVATE)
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
    )

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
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
            .apply()
    }
}
