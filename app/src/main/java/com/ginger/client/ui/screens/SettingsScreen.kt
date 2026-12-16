package com.ginger.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.BuildConfig
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.GingerChip
import com.ginger.client.ui.components.GingerSlider
import com.ginger.client.ui.components.GingerSwitch
import com.ginger.client.ui.components.GlassCard
import com.ginger.client.ui.components.Pill
import com.ginger.client.ui.components.SectionHeader
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.Ginger
import com.ginger.client.ui.theme.gingerColorsFor

@Composable
fun SettingsScreen(state: AppState, tablet: Boolean) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()

    val appearance: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.accent) {
            SectionTitle(Icons.Filled.Palette, "Appearance")
            Spacer(Modifier.height(12.dp))
            Text("ACCENT", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("ember" to "Ember", "mint" to "Mint", "violet" to "Violet", "ice" to "Ice").forEach { (id, label) ->
                    val tint = gingerColorsFor(id).accent
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(tint)
                                .border(
                                    width = if (settings.accent == id) 3.dp else 1.dp,
                                    color = if (settings.accent == id) Color.White else Ginger.colors.strokeStrong,
                                    shape = CircleShape,
                                )
                                .clickable { state.updateSettings { s -> s.copy(accent = id) } },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(label, color = if (settings.accent == id) Ginger.colors.textPrimary else Ginger.colors.textMuted, fontSize = 9.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Toggle("Reduce motion", "Calmer animations across the launcher", settings.reduceMotion) {
                state.updateSettings { s -> s.copy(reduceMotion = it) }
            }
        }
    }

    val performance: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.sky) {
            SectionTitle(Icons.Filled.Bolt, "Performance")
            Spacer(Modifier.height(12.dp))
            Text("FRAME CAP", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Text(if (settings.fpsUnlock) "Unlocked" else "${settings.fpsCap} fps", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold)
            GingerSlider(
                value = settings.fpsCap.toFloat(),
                onChange = { v -> state.updateSettings { s -> s.copy(fpsCap = v.toInt()) } },
                range = 30f..144f,
                enabled = !settings.fpsUnlock,
            )
            Text("RESOLUTION SCALE", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Text("${(settings.resolutionScale * 100).toInt()}%", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold)
            GingerSlider(
                value = settings.resolutionScale,
                onChange = { v -> state.updateSettings { s -> s.copy(resolutionScale = (v * 100).toInt() / 100f) } },
                range = 0.5f..1f,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Potato", "Low", "Balanced", "Ultra").forEach { q ->
                    GingerChip(q, settings.quality == q, { state.updateSettings { s -> s.copy(quality = q) } }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            Toggle("Adaptive governor", "Hold the target by scaling resolution", settings.adaptive) {
                state.updateSettings { s -> s.copy(adaptive = it) }
            }
            Toggle("Thermal guard", "Back off before the device throttles", settings.thermalGuard) {
                state.updateSettings { s -> s.copy(thermalGuard = it) }
            }
            Toggle("Unlock FPS", "Push past the display cap", settings.fpsUnlock) {
                state.updateSettings { s -> s.copy(fpsUnlock = it) }
            }
        }
    }

    val modules: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.mint) {
            SectionTitle(Icons.Filled.Shield, "Modules & rendering")
            Spacer(Modifier.height(12.dp))
            Toggle("Luau modules", "Run your performance scripts", settings.luauMods) {
                state.updateSettings { s -> s.copy(luauMods = it) }
            }
            Toggle("Mod menu", "In-game overlay shortcut", settings.modMenu) {
                state.updateSettings { s -> s.copy(modMenu = it) }
            }
            Toggle("Shaders", "RTX-lite post stack, even on low-end", settings.shaders) {
                state.updateSettings { s -> s.copy(shaders = it) }
            }
        }
    }

    val about: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.violet) {
            SectionTitle(Icons.Filled.Info, "About")
            Spacer(Modifier.height(10.dp))
            InfoLine("Version", BuildConfig.VERSION_NAME)
            InfoLine("Native engine", if (NativeBridge.available) "linked" else "not built")
            InfoLine("Governor", "T${stats.qualityTier} · ${"%.2f".format(stats.resolutionScale)}x")
            InfoLine("Tasks", "${stats.tasks}")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("LUAU", Ginger.colors.accent)
                Pill("RUST+C++", Ginger.colors.mint)
                Pill("OPENGL ES", Ginger.colors.violet)
            }
            Spacer(Modifier.height(10.dp))
            Text(state.engine.buildInfo(), color = Ginger.colors.textMuted, fontSize = 10.sp)
        }
    }

    if (tablet) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                SectionHeader(eyebrow = "Tune", title = "Settings", subtitle = "Make it yours.")
                Spacer(Modifier.height(16.dp))
                appearance()
                Spacer(Modifier.height(16.dp))
                performance()
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(60.dp))
                modules()
                Spacer(Modifier.height(16.dp))
                about()
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            SectionHeader(eyebrow = "Tune", title = "Settings", subtitle = "Make it yours.")
            Spacer(Modifier.height(16.dp))
            appearance()
            Spacer(Modifier.height(16.dp))
            performance()
            Spacer(Modifier.height(16.dp))
            modules()
            Spacer(Modifier.height(16.dp))
            about()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SectionTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Ginger.colors.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ginger.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Ginger.colors.textMuted, fontSize = 11.sp)
        }
        GingerSwitch(checked, onChange)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, color = Ginger.colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = Ginger.colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
