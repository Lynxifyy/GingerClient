package com.ginger.client.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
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
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.GingerButton
import com.ginger.client.ui.components.GingerChip
import com.ginger.client.ui.components.GingerSlider
import com.ginger.client.ui.components.GingerSwitch
import com.ginger.client.ui.components.GlassCard
import com.ginger.client.ui.components.HeroOrb
import com.ginger.client.ui.components.Pill
import com.ginger.client.ui.components.SectionHeader
import com.ginger.client.ui.components.StatusDot
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.shell.LaunchState
import com.ginger.client.ui.theme.Ginger

@Composable
fun LaunchScreen(state: AppState, tablet: Boolean) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()

    val hero: @Composable () -> Unit = {
        Column {
            SectionHeader(
                eyebrow = "Ready when you are",
                title = "Low-end.\nHigh fidelity.",
                subtitle = "A Luau-powered performance layer for Roblox, tuned per frame.",
            )
            Spacer(Modifier.height(22.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                HeroOrb(progress = if (state.launchState is LaunchState.Running) state.launchProgress else 0.72f, modifier = Modifier.size(230.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (val s = state.launchState) {
                        is LaunchState.Running -> {
                            Text("${(state.launchProgress * 100).toInt()}%", color = Ginger.colors.textPrimary, fontSize = 40.sp, fontWeight = FontWeight.Black)
                            Text(state.launchStep, color = Ginger.colors.textSecondary, fontSize = 12.sp)
                        }
                        is LaunchState.Launched -> {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Ginger.colors.mint, modifier = Modifier.size(42.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("Roblox launched", color = Ginger.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        is LaunchState.Failed -> {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Ginger.colors.danger, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("Launch failed", color = Ginger.colors.danger, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        else -> {
                            Text("${settings.effectiveCap}", color = Ginger.colors.textPrimary, fontSize = 46.sp, fontWeight = FontWeight.Black)
                            Text(if (settings.fpsUnlock) "FPS · UNLOCKED" else "FPS · TARGET", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            when (state.launchState) {
                is LaunchState.Running -> GingerButton(
                    text = state.launchStep,
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Filled.Bolt,
                )
                is LaunchState.Launched -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GingerButton("Launch again", { state.launch() }, Modifier.weight(1f), Icons.Filled.Refresh, variant = com.ginger.client.ui.components.ButtonVariant.Ghost)
                    GingerButton("Done", { state.resetLaunch() }, Modifier.weight(1f), Icons.Filled.CheckCircle)
                }
                is LaunchState.Failed -> Column {
                    Text(state.lastError ?: "Unknown error", color = Ginger.colors.danger, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    GingerButton("Retry launch", { state.launch() }, Modifier.fillMaxWidth(), Icons.Filled.Refresh)
                }
                else -> GingerButton("Launch Roblox", { state.launch() }, Modifier.fillMaxWidth(), Icons.Filled.PlayArrow)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Pill(if (settings.fpsUnlock) "FPS UNLOCK" else "${settings.fpsCap} CAP", Ginger.colors.accent)
                Pill(if (settings.shaders) "SHADERS ON" else "SHADERS OFF", Ginger.colors.violet)
                Pill(if (settings.luauMods) "LUAU ON" else "LUAU OFF", Ginger.colors.mint)
            }
        }
    }

    val tuning: @Composable () -> Unit = {
        Column {
            GlassCard(glow = Ginger.colors.accent) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Ginger.colors.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Quick tuning", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    StatusDot(Ginger.colors.mint, size = 6)
                }
                Spacer(Modifier.height(14.dp))
                QuickToggle("Unlock FPS", "Bypass the 60 Hz ceiling", settings.fpsUnlock) {
                    state.updateSettings { s -> s.copy(fpsUnlock = it) }
                }
                QuickToggle("Luau modules", "Run your performance scripts", settings.luauMods) {
                    state.updateSettings { s -> s.copy(luauMods = it) }
                }
                QuickToggle("Mod menu", "In-game overlay shortcut", settings.modMenu) {
                    state.updateSettings { s -> s.copy(modMenu = it) }
                }
                QuickToggle("Shaders", "RTX-lite post stack", settings.shaders) {
                    state.updateSettings { s -> s.copy(shaders = it) }
                }
                Spacer(Modifier.height(14.dp))
                Text("FRAME CAP", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (settings.fpsUnlock) "Unlocked" else "${settings.fpsCap} fps",
                        color = Ginger.colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("${stats.fps.toInt()} ${if (stats.attached) "live" else "engine"}", color = Ginger.colors.mint, fontSize = 11.sp)
                }
                GingerSlider(
                    value = settings.fpsCap.toFloat(),
                    onChange = { v -> state.updateSettings { s -> s.copy(fpsCap = v.toInt()) } },
                    range = 30f..144f,
                    enabled = !settings.fpsUnlock,
                )
                Text("RESOLUTION SCALE", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${(settings.resolutionScale * 100).toInt()}%", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Text("${stats.resolutionScale.times(100).toInt()}% applied", color = Ginger.colors.sky, fontSize = 11.sp)
                }
                GingerSlider(
                    value = settings.resolutionScale,
                    onChange = { v -> state.updateSettings { s -> s.copy(resolutionScale = (v * 100).toInt() / 100f) } },
                    range = 0.5f..1f,
                )
            }
        }
    }

    val system: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.mint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = Ginger.colors.mint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("System", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            InfoRow("Roblox", if (state.bridge.robloxInstalled()) "installed" else "not found", if (state.bridge.robloxInstalled()) Ginger.colors.mint else Ginger.colors.danger)
            InfoRow("Native engine", if (NativeBridge.available) "online" else "not built", if (NativeBridge.available) Ginger.colors.mint else Ginger.colors.warn)
            InfoRow("Frame source", if (stats.attached) "display vsync" else "engine only", if (stats.attached) Ginger.colors.mint else Ginger.colors.textMuted)
            InfoRow("Luau tasks", "${stats.tasks}", Ginger.colors.textSecondary)
            InfoRow("Quality tier", "T${stats.qualityTier}", Ginger.colors.accent)
            InfoRow("Thermal", when (stats.thermal) { 0 -> "cool"; 1 -> "warm"; 2 -> "hot"; else -> "critical" }, Ginger.colors.warn)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Ginger.colors.surfaceRaised.copy(alpha = 0.6f))
                    .padding(10.dp)
            ) {
                Text(state.engine.buildInfo(), color = Ginger.colors.textMuted, fontSize = 10.sp)
            }
        }
    }

    if (tablet) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState())) { hero() }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                tuning()
                Spacer(Modifier.height(16.dp))
                system()
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            hero()
            Spacer(Modifier.height(18.dp))
            tuning()
            Spacer(Modifier.height(16.dp))
            system()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun QuickToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ginger.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Ginger.colors.textMuted, fontSize = 11.sp)
        }
        GingerSwitch(checked, onChange)
    }
}

@Composable
private fun InfoRow(label: String, value: String, tint: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ginger.colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
