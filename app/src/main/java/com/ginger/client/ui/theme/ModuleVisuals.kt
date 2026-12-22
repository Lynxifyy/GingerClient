package com.ginger.client.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

data class ModuleVisual(val icon: ImageVector, val color: Color)

/** Icon and colour for a module. Manifests can override with `icon` / `color`; ids are the fallback. */
fun moduleVisual(id: String, name: String, category: String, icon: String = "", color: String = ""): ModuleVisual {
    if (icon.isNotBlank()) {
        val vector = moduleIcon(icon)
        val tint = color.takeIf { it.isNotBlank() }
            ?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
            ?: GColor.Blue
        return ModuleVisual(vector, tint)
    }
    val key = (id + " " + name + " " + category).lowercase()
    return when {
        "anti" in key || "afk" in key -> ModuleVisual(GI.Moon, GColor.Amber)
        "hud" in key || "clean" in key -> ModuleVisual(GI.Eye, GColor.Blue)
        "fps" in key || "boost" in key -> ModuleVisual(GI.Gauge, GColor.Green)
        "bright" in key || "light" in key -> ModuleVisual(GI.Sun, GColor.Amber)
        "particle" in key || "spark" in key -> ModuleVisual(GI.Sparkles, Color(0xFF9A7BFF))
        "distance" in key || "render" in key -> ModuleVisual(GI.Layers, GColor.Blue)
        "shadow" in key -> ModuleVisual(GI.Moon, GColor.Low)
        "fov" in key || "camera" in key -> ModuleVisual(GI.Camera, GColor.Green)
        "sound" in key || "audio" in key -> ModuleVisual(GI.Sound, Color(0xFF4CC9F0))
        "studio" in key || "script" in key -> ModuleVisual(GI.Code, Color(0xFF9A7BFF))
        else -> ModuleVisual(GI.Code, GColor.Blue)
    }
}

fun moduleIcon(id: String): ImageVector = when (id) {
    "moon" -> GI.Moon
    "sun" -> GI.Sun
    "eye" -> GI.Eye
    "sparkles" -> GI.Sparkles
    "camera" -> GI.Camera
    "code", "script" -> GI.Code
    "gauge" -> GI.Gauge
    "layers" -> GI.Layers
    "cube", "part" -> GI.Cube
    "model" -> GI.Model
    "light" -> GI.Light
    "sound" -> GI.Sound
    "rocket" -> GI.Rocket
    "shield" -> GI.Shield
    "star" -> GI.Star
    "heart" -> GI.Heart
    "bolt", "zap" -> GI.Bolt
    "wrench" -> GI.Wrench
    "palette" -> GI.Palette
    "grid" -> GI.Grid
    else -> GI.Account
}

fun profileIcon(id: String): ImageVector = when (id) {
    "account" -> GI.Account
    "rocket" -> GI.Rocket
    "star" -> GI.Star
    "heart" -> GI.Heart
    "bolt" -> GI.Bolt
    "shield" -> GI.Shield
    "palette" -> GI.Palette
    "cube" -> GI.Cube
    else -> GI.Account
}
