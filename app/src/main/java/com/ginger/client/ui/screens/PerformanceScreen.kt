package com.ginger.client.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.ui.components.FrameGraph
import com.ginger.client.ui.components.GingerChip
import com.ginger.client.ui.components.GingerSlider
import com.ginger.client.ui.components.GingerSwitch
import com.ginger.client.ui.components.GlassCard
import com.ginger.client.ui.components.Metric
import com.ginger.client.ui.components.Pill
import com.ginger.client.ui.components.RingGauge
import com.ginger.client.ui.components.SectionHeader
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.Ginger

@Composable
fun PerformanceScreen(state: AppState, tablet: Boolean) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    val tickSamples by state.engine.tickMs.collectAsStateWithLifecycle()
    val frameSamples by state.engine.frameMs.collectAsStateWithLifecycle()
    val samples = if (stats.attached) frameSamples else tickSamples
    val cap = settings.effectiveCap
    val targetMs = 1000f / cap.coerceAtLeast(30)

    val header: @Composable () -> Unit = {
        SectionHeader(
            eyebrow = "Live governor",
            title = "Performance",
            subtitle = "Every frame is measured, every knob is yours.",
        )
    }

    val heroCard: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.accent) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.Center) {
                    RingGauge(
                        progress = (stats.fps / cap.coerceAtLeast(30)).toFloat(),
                        modifier = Modifier.size(112.dp),
                        color = Ginger.colors.accent,
                        stroke = 8f,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${stats.fps.toInt()}", color = Ginger.colors.textPrimary, fontSize = 30.sp, fontWeight = FontWeight.Black)
                        Text(if (stats.attached) "DISPLAY FPS" else "ENGINE FPS", color = Ginger.colors.textMuted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Metric("%.1f".format(stats.frameMs), "frame ms", Ginger.colors.mint)
                        Metric("%.1f".format(stats.p95Ms), "p95 ms", Ginger.colors.warn)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("T${stats.qualityTier}", Ginger.colors.accent)
                        Pill(if (stats.resolutionScale < 0.99f) "${(stats.resolutionScale * 100).toInt()}%" else "native", Ginger.colors.sky)
                        Pill(if (stats.thermal == 0) "cool" else "warm", if (stats.thermal == 0) Ginger.colors.mint else Ginger.colors.warn)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            FrameGraph(
                samples = samples,
                targetMs = targetMs,
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(
                    if (stats.attached) "display frame time · last 180 frames" else "engine tick time · last 120 ticks",
                    color = Ginger.colors.textMuted,
                    fontSize = 10.sp,
                )
                Spacer(Modifier.weight(1f))
                Text("target ${"%.1f".format(targetMs)} ms", color = Ginger.colors.mint, fontSize = 10.sp)
            }
        }
    }

    val controls: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.violet) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Speed, contentDescription = null, tint = Ginger.colors.violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Tuning", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            Text("FRAME CAP", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (settings.fpsUnlock) "Unlocked" else "${settings.fpsCap} fps", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("adaptive ${if (settings.adaptive) "on" else "off"}", color = Ginger.colors.textSecondary, fontSize = 11.sp)
            }
            GingerSlider(
                value = settings.fpsCap.toFloat(),
                onChange = { v -> state.updateSettings { s -> s.copy(fpsCap = v.toInt()) } },
                range = 30f..144f,
                enabled = !settings.fpsUnlock,
            )
            Text("RESOLUTION SCALE", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${(settings.resolutionScale * 100).toInt()}%", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("applied ${(stats.resolutionScale * 100).toInt()}%", color = Ginger.colors.sky, fontSize = 11.sp)
            }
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
            Spacer(Modifier.height(12.dp))
            ToggleRow("Adaptive governor", "Scale resolution to hold the target", settings.adaptive) {
                state.updateSettings { s -> s.copy(adaptive = it) }
            }
            ToggleRow("Thermal guard", "Back off before the device throttles", settings.thermalGuard) {
                state.updateSettings { s -> s.copy(thermalGuard = it) }
            }
            ToggleRow("Unlock FPS", "Push past the display cap", settings.fpsUnlock) {
                state.updateSettings { s -> s.copy(fpsUnlock = it) }
            }
        }
    }

    val governor: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.mint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Memory, contentDescription = null, tint = Ginger.colors.mint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Governor", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            ReadRow("Resolution scale", "%.2f".format(stats.resolutionScale), Ginger.colors.sky)
            ReadRow("Frame budget", "%.2f ms".format(stats.budgetMs), Ginger.colors.textSecondary)
            ReadRow("Quality tier", "T${stats.qualityTier}", Ginger.colors.accent)
            ReadRow("Thermal", when (stats.thermal) { 0 -> "cool"; 1 -> "warm"; 2 -> "hot"; else -> "critical" }, Ginger.colors.warn)
            ReadRow("Frame source", if (stats.attached) "display vsync (${stats.frames})" else "engine only", if (stats.attached) Ginger.colors.mint else Ginger.colors.textMuted)
            ReadRow("Luau tasks", "${stats.tasks}", Ginger.colors.textSecondary)
            ReadRow("Modules enabled", "${stats.modulesEnabled}", Ginger.colors.mint)
            ReadRow("Errors", "${stats.errors}", if (stats.errors == 0L) Ginger.colors.mint else Ginger.colors.danger)
            ReadRow("Ticks", "${stats.ticks}", Ginger.colors.textMuted)
        }
    }

    if (tablet) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState())) {
                header()
                Spacer(Modifier.height(16.dp))
                heroCard()
                Spacer(Modifier.height(16.dp))
                governor()
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                controls()
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            header()
            Spacer(Modifier.height(16.dp))
            heroCard()
            Spacer(Modifier.height(16.dp))
            controls()
            Spacer(Modifier.height(16.dp))
            governor()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ginger.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Ginger.colors.textMuted, fontSize = 11.sp)
        }
        GingerSwitch(checked, onChange)
    }
}

@Composable
private fun ReadRow(label: String, value: String, tint: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ginger.colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
