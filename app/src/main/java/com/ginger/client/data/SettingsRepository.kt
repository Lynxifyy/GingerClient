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
    val launchMode: String = "auto",
) {
    val qualityTier: Int
        get() = when (quality) {
            "Potato" -> 0
            "Low" -> 1
            "Balanced" -> 2
            else -> 3
        }

    val profileList: List<String> get() = profiles.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("main") }

    val effectiveCap: Int
        get() = if (fpsUnlock) 144 else fpsCap
}

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun load(): Settings = Settings(
        profileId = prefs.getString("profileId", "main") ?: "main",
        fpsCap = prefs.getInt("fpsCap", 60),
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
        launchMode = prefs.getString("launchMode", "auto") ?: "auto",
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
            .apply()
    }
}
