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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.data.Settings
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*

private enum class Section(val title: String, val icon: ImageVector) {
    General("General", GI.Settings),
    Interface("Interface", GI.Layout),
    Performance("Performance", GI.Gauge),
    Appearance("Appearance", GI.Palette),
    Advanced("Advanced", GI.Terminal),
}

@Composable
fun SettingsScreen(state: AppState) {
    val s by state.settingsRepo.settings.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    var section by remember { mutableStateOf(Section.General) }
    Panel(Modifier.fillMaxSize()) {
        // A 190 dp rail leaves a phone about 150 dp of settings, so narrow screens get
        // scrolling section chips above the content instead.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth < 640.dp) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) { Section.entries.forEach { sec -> GChip(sec.title, sec == section) { section = sec } } }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(GColor.Border))
                    SectionBody(state, s, section, stats, Modifier.weight(1f).fillMaxWidth())
                }
            } else {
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
                    SectionBody(state, s, section, stats, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }

    state.inprocReport?.let { report ->
        Dialog({ state.inprocReport = null }) {
            Panel(Modifier.widthIn(max = 560.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("In-process host probe", style = GType.Title)
                    Text("Track C gates C1-C4. This loads the installed Roblox libraries and resolves its dex; it does not claim a frame.", style = GType.Mid)
                    Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()).clip(RoundedCornerShape(8.dp)).background(GColor.Field).padding(10.dp)) {
                        Text(report, style = GType.Mono.copy(fontSize = 10.5.sp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GButton("Close", { state.inprocReport = null }, kind = BtnKind.Primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionBody(state: AppState, s: Settings, section: Section, stats: NativeBridge.Stats, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
        when (section) {
        Section.General -> {
            SettingRow("Luau modules", "Run enabled modules while Roblox is open") { GToggle(s.luauMods, { v -> state.updateSettings { it.copy(luauMods = v) } }) }
            SettingRow("Mod menu overlay", "Show the in-game menu shortcut") { GToggle(s.modMenu, { v -> state.updateSettings { it.copy(modMenu = v) } }) }
            SettingRow("Shaders", "Real GLES3 post-process: ACES tonemap, sharpen, grade, vignette") { GToggle(s.shaders, { v -> state.updateSettings { it.copy(shaders = v) } }) }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var canOverlay by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(ctx)) }
            // Granting the permission happens in system settings; refresh when we come back.
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canOverlay = android.provider.Settings.canDrawOverlays(ctx) }
            SettingRow("Overlay permission", "Lets the Ginger icon float over Roblox in external mode", last = true) {
                if (canOverlay) Tag("Allowed") else GButton("Allow", {
                    ctx.startActivity(android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + ctx.packageName),
                    ))
                }, height = 30.dp)
            }
        }
        Section.Interface -> {
            val navNames = mapOf("left" to "Left rail", "right" to "Right rail", "top" to "Top bar", "bottom" to "Bottom bar")
            val navKeys = navNames.entries.associate { (k, v) -> v to k }
            val densityNames = mapOf("compact" to "Compact", "comfortable" to "Comfortable", "spacious" to "Spacious")
            val densityKeys = densityNames.entries.associate { (k, v) -> v to k }
            SettingRow("Navigation", "Move the main tabs to any edge") {
                GSelect(navNames[s.navPosition] ?: "Left rail", navNames.values.toList(), { v -> state.updateSettings { it.copy(navPosition = navKeys[v] ?: "left") } }, Modifier.width(170.dp))
            }
            SettingRow("Show labels", "Text next to the tab icons") { GToggle(s.navLabels, { v -> state.updateSettings { it.copy(navLabels = v) } }) }
            SettingRow("Compact navigation", "Thinner rail and shorter bars") { GToggle(s.navCompact, { v -> state.updateSettings { it.copy(navCompact = v) } }) }
            SettingRow("Density", "Space between controls and content") {
                GSelect(densityNames[s.density] ?: "Comfortable", densityNames.values.toList(), { v -> state.updateSettings { it.copy(density = densityKeys[v] ?: "comfortable") } }, Modifier.width(170.dp))
            }
            SettingRow("Font scale", "Scales every label without restarting") {
                Slider("${(s.fontScale * 100).toInt()}%", s.fontScale, 0.85f..1.3f) { v -> state.updateSettings { it.copy(fontScale = kotlin.math.round(v * 100) / 100f) } }
            }
            SettingRow("Full screen", "Hide the status and navigation bars") { GToggle(s.fullscreen, { v -> state.updateSettings { it.copy(fullscreen = v) } }) }
            SettingRow("Background", "Solid is the fastest; gradient is one draw") {
                GSelect(if (s.background == "gradient") "Gradient" else "Solid", listOf("Solid", "Gradient"), { v -> state.updateSettings { it.copy(background = if (v == "Gradient") "gradient" else "solid") } }, Modifier.width(140.dp))
            }
            SettingRow("Status pills", "Roblox, mods and FPS in the top bar", last = true) { GToggle(s.showStatusPills, { v -> state.updateSettings { it.copy(showStatusPills = v) } }) }
            Spacer(Modifier.height(10.dp))
            Text("Navigation preview", style = GType.Label)
            NavPreview(s.navPosition)
        }
        Section.Performance -> {
            SettingRow("Frame cap", "Target frame rate while playing") { Slider("${s.fpsCap}", s.fpsCap.coerceIn(Settings.FPS_CAP_MIN, Settings.FPS_CAP_MAX).toFloat(), Settings.FPS_CAP_MIN.toFloat()..Settings.FPS_CAP_MAX.toFloat()) { v -> state.updateSettings { it.copy(fpsCap = v.toInt()) } } }
            SettingRow("Render scale", "Lower for speed, higher for sharpness") { Slider("${(s.resolutionScale * 100).toInt()}%", s.resolutionScale, 0.5f..1f) { v -> state.updateSettings { it.copy(resolutionScale = kotlin.math.round(v * 100) / 100f) } } }
            SettingRow("Quality") { GSelect(s.quality, listOf("Potato", "Low", "Balanced", "Ultra"), { q -> state.updateSettings { it.copy(quality = q) } }, Modifier.width(160.dp)) }
            SettingRow("Unlock FPS", "Push past the display cap") { GToggle(s.fpsUnlock, { v -> state.updateSettings { it.copy(fpsUnlock = v) } }) }
            SettingRow("Adaptive governor", "Scale resolution to hold the target") { GToggle(s.adaptive, { v -> state.updateSettings { it.copy(adaptive = v) } }) }
            SettingRow("Thermal guard", "Back off before the device throttles", last = true) { GToggle(s.thermalGuard, { v -> state.updateSettings { it.copy(thermalGuard = v) } }) }
        }
        Section.Appearance -> {
            SettingRow("Accent color", "Used for the primary action and selection") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Accents.all.forEach { a ->
                        Box(Modifier.size(24.dp).background(a.color, CircleShape).border(if (a.id == s.accent) 2.dp else 0.dp, GColor.Text, CircleShape).clickable(remember { MutableInteractionSource() }, null) { state.updateSettings { it.copy(accent = a.id) } })
                    }
                }
            }
            SettingRow("Reduce motion", "Remove transitions", last = true) { GToggle(s.reduceMotion, { v -> state.updateSettings { it.copy(reduceMotion = v) } }) }
        }
        Section.Advanced -> {
            val access by rememberHostAccess(state.host)
            SettingRow("Launch mode", "Auto runs Roblox inside Ginger when Shizuku is ready, otherwise opens the Roblox app") {
                val names = mapOf("auto" to "Auto", "embedded" to "Embedded only", "external" to "Open Roblox app", "inproc" to "In-process (recommended)")
                GSelect(names[s.launchMode] ?: "Auto", names.values.toList(), { v -> state.updateSettings { it.copy(launchMode = names.entries.first { e -> e.value == v }.key) } }, Modifier.width(180.dp))
            }
            SettingRow("Shizuku", "Needed to run Roblox on a Ginger virtual display") {
                when (access) {
                    com.ginger.client.host.HostAccess.Ready -> Tag("Ready")
                    com.ginger.client.host.HostAccess.NeedsPermission -> GButton("Grant", { state.host.requestAccess { } }, height = 30.dp)
                    com.ginger.client.host.HostAccess.Unavailable -> Tag(if (state.host.shizukuInstalled()) "Not running" else "Not installed", false)
                }
            }
            SettingRow("In-process host", "No root: load Roblox's dex/resources in Ginger and attach its game activity (experimental)") {
                GButton("Probe", { state.probeInProcess() }, height = 30.dp)
            }
            SettingRow("Setup", "Replay language, launch mode, UI and terms") {
                GButton("Replay", { state.updateSettings { it.copy(setupComplete = false) } }, height = 30.dp)
            }
            InfoRow("Terms", if (s.tosAcceptedAt > 0L) "accepted" else "not accepted", if (s.tosAcceptedAt > 0L) GColor.Green else GColor.Amber)
            InfoRow("Language", s.language)
            InfoRow("Native engine", if (NativeBridge.available) "online" else "not built", if (NativeBridge.available) GColor.Green else GColor.Amber)
            InfoRow("Frame source", if (stats.attached) "display vsync" else "engine only")
            InfoRow("Luau tasks", "${stats.tasks}")
            InfoRow("Errors", "${stats.errors}", if (stats.errors == 0L) GColor.Green else GColor.Red)
            SettingRow("Build") { Text(state.engine.buildInfo().lineSequence().firstOrNull().orEmpty(), style = GType.Mid, maxLines = 1) }
            val ctx2 = androidx.compose.ui.platform.LocalContext.current
            SettingRow("Diagnostics", "Real values read from this device, Roblox and the native engine", last = true) {
                GButton("Show", { state.inprocReport = com.ginger.client.core.Diagnostics.summary(ctx2, state.engine) }, height = 30.dp)
            }
        }
        }
    }
}

@Composable
private fun NavPreview(position: String) {
    val accent = LocalAccent.current.color
    Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(10.dp)).background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(10.dp)).padding(8.dp)) {
        val bar: @Composable (Modifier) -> Unit = { m ->
            Box(m.background(accent.copy(0.22f), RoundedCornerShape(6.dp)).border(1.dp, accent.copy(0.45f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(4) { Box(Modifier.size(6.dp).background(accent, CircleShape)) }
                }
            }
        }
        when (position) {
            "right" -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().background(GColor.Card, RoundedCornerShape(6.dp)))
                bar(Modifier.width(26.dp).fillMaxHeight())
            }
            "top" -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bar(Modifier.fillMaxWidth().height(26.dp))
                Box(Modifier.fillMaxWidth().weight(1f).background(GColor.Card, RoundedCornerShape(6.dp)))
            }
            "bottom" -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().weight(1f).background(GColor.Card, RoundedCornerShape(6.dp)))
                bar(Modifier.fillMaxWidth().height(26.dp))
            }
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                bar(Modifier.width(26.dp).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight().background(GColor.Card, RoundedCornerShape(6.dp)))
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
