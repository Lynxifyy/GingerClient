package com.ginger.client.host.inproc.launch

/**
 * Turns the host's technical stage text into the short, human lines shown on the loading
 * screen. The detailed text still goes to the launch log and logcat; the loading screen only
 * ever shows a stage a player can understand, never an internal code like "C5" or "C6".
 */
object LaunchText {
    private val stages = listOf(
        "Preparing" to "Preparing Roblox",
        "Reading installed Roblox" to "Finding Roblox",
        "Mapping native" to "Loading Roblox libraries",
        "Preparing Roblox application" to "Preparing Roblox",
        "building Roblox resources" to "Loading Roblox resources",
        "creating Roblox Application" to "Starting Roblox",
        "RobloxApplication" to "Starting Roblox",
        "instantiating" to "Starting the experience",
        "GameActivity onCreate" to "Loading the engine",
        "onStart" to "Loading the engine",
        "onResume" to "Starting the experience",
        "attached" to "Roblox window ready",
        "frame captured" to "Experience running",
    )

    /** True when the line is an internal host detail that belongs in the log, not the HUD. */
    fun isInternal(text: String): Boolean {
        val t = text.trim()
        if (Regex("^C\\d\\s*:").containsMatchIn(t)) return true
        return t.startsWith("Mapping ") || t.startsWith("lib")
    }

    /** The friendly loading-screen line for a stage. */
    fun friendly(text: String): String {
        val raw = text.trim()
        val body = raw.replace(Regex("^C\\d\\s*:\\s*"), "")
        stages.firstOrNull { body.startsWith(it.first, ignoreCase = true) }?.let { return it.second }
        if (body.contains("placeId", true) || body.contains("protocol launch", true)) return "Joining the experience"
        if (body.contains("shader", true)) return "Preparing graphics"
        if (body.contains("library", true) || body.contains("libroblox", true)) return "Loading Roblox libraries"
        if (body.isEmpty()) return "Preparing Roblox"
        return body.take(64)
    }
}
