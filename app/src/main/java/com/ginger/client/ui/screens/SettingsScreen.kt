package com.ginger.client.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*

private enum class Section(val title: String, val icon: ImageVector) {
    General("General", GI.Settings), Performance("Performance", GI.Gauge), Appearance("Appearance", GI.Palette), Advanced("Advanced", GI.Terminal),
}

@Composable
fun SettingsScreen(state: AppState) {
    val s by state.settingsRepo.settings.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    var section by remember { mutableStateOf(Section.General) }
    val set = state::updateSettings
    Panel(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(190.dp).fillMaxHeight().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Section.entries.forEach { sec ->
                    val on = sec == section
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (on) GColor.CardHi else Color.Transparent)
                            .clickable(remember { MutableInteractionSource() }, null) { section = sec }.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) { Icon(sec.icon, null, Modifier.size(17.dp), tint = if (on) GColor.Text else GColor.Mid); Text(sec.title, style = GType.Body.copy(color = if (on) GColor.Text else GColor.Mid)) }
                }
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(GColor.Border))
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                when (section) {
                    Section.General -> {
                        SettingRow("Luau modules", "Run enabled modules while Roblox is open") { GToggle(s.luauMods, { v -> set { it.copy(luauMods = v) } }) }
                        SettingRow("Mod menu overlay", "Show the in-game menu shortcut") { GToggle(s.modMenu, { v -> set { it.copy(modMenu = v) } }) }
                        SettingRow("Shaders", "Post-process stack, budgeted by quality tier", last = true) { GToggle(s.shaders, { v -> set { it.copy(shaders = v) } }) }
                    }
                    Section.Performance -> {
                        SettingRow("Frame cap", "Target frame rate while playing") { Slider("${s.fpsCap}", s.fpsCap.toFloat(), 30f..144f) { v -> set { it.copy(fpsCap = v.toInt()) } } }
                        SettingRow("Render scale", "Lower for speed, higher for sharpness") { Slider("${(s.resolutionScale * 100).toInt()}%", s.resolutionScale, 0.5f..1f) { v -> set { it.copy(resolutionScale = (v * 100).toInt() / 100f) } } }
                        SettingRow("Quality") { GSelect(s.quality, listOf("Potato", "Low", "Balanced", "Ultra"), { q -> set { it.copy(quality = q) } }, Modifier.width(160.dp)) }
                        SettingRow("Unlock FPS", "Push past the display cap") { GToggle(s.fpsUnlock, { v -> set { it.copy(fpsUnlock = v) } }) }
                        SettingRow("Adaptive governor", "Scale resolution to hold the target") { GToggle(s.adaptive, { v -> set { it.copy(adaptive = v) } }) }
                        SettingRow("Thermal guard", "Back off before the device throttles", last = true) { GToggle(s.thermalGuard, { v -> set { it.copy(thermalGuard = v) } }) }
                    }
                    Section.Appearance -> {
                        SettingRow("Accent color", "Used for the primary action and selection") {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Accents.all.forEach { a ->
                                    Box(Modifier.size(24.dp).background(a.color, CircleShape).border(if (a.id == s.accent) 2.dp else 0.dp, GColor.Text, CircleShape).clickable(remember { MutableInteractionSource() }, null) { set { it.copy(accent = a.id) } })
                                }
                            }
                        }
                        SettingRow("Reduce motion", "Remove transitions", last = true) { GToggle(s.reduceMotion, { v -> set { it.copy(reduceMotion = v) } }) }
                    }
                    Section.Advanced -> {
                        val access by rememberHostAccess(state.host)
                        SettingRow("Launch mode", "Auto runs Roblox inside Ginger when Shizuku is ready, otherwise opens the Roblox app") {
                            val names = mapOf("auto" to "Auto", "embedded" to "Embedded only", "external" to "Open Roblox app")
                            GSelect(names[s.launchMode] ?: "Auto", names.values.toList(), { v -> set { it.copy(launchMode = names.entries.first { e -> e.value == v }.key) } }, Modifier.width(180.dp))
                        }
                        SettingRow("Shizuku", "Needed to run Roblox on a Ginger virtual display") {
                            when (access) {
                                com.ginger.client.host.HostAccess.Ready -> Tag("Ready")
                                com.ginger.client.host.HostAccess.NeedsPermission -> GButton("Grant", { state.host.requestAccess { } }, height = 30.dp)
                                com.ginger.client.host.HostAccess.Unavailable -> Tag(if (state.host.shizukuInstalled()) "Not running" else "Not installed", false)
                            }
                        }
                        InfoRow("Native engine", if (NativeBridge.available) "online" else "not built", if (NativeBridge.available) GColor.Green else GColor.Amber)
                        InfoRow("Frame source", if (stats.attached) "display vsync" else "engine only")
                        InfoRow("Luau tasks", "${stats.tasks}")
                        InfoRow("Errors", "${stats.errors}", if (stats.errors == 0L) GColor.Green else GColor.Red)
                        SettingRow("Build", last = true) { Text(state.engine.buildInfo().lineSequence().firstOrNull().orEmpty(), style = GType.Mid, maxLines = 1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Slider(label: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GSlider(v, onChange, Modifier.width(160.dp), range); Text(label, style = GType.Mid, modifier = Modifier.width(44.dp))
    }
}
