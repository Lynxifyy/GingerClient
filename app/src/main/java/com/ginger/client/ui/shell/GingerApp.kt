package com.ginger.client.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.AuroraBackground
import com.ginger.client.ui.components.StatusDot
import com.ginger.client.ui.screens.LaunchScreen
import com.ginger.client.ui.screens.LuauModsScreen
import com.ginger.client.ui.screens.PerformanceScreen
import com.ginger.client.ui.screens.SettingsScreen
import com.ginger.client.ui.screens.StudioScreen
import com.ginger.client.ui.theme.Ginger
import com.ginger.client.ui.theme.GingerTheme

private data class NavItem(val tab: Tab, val icon: ImageVector) {
    val label: String get() = tab.label
}

private val navItems = listOf(
    NavItem(Tab.Launch, Icons.Filled.RocketLaunch),
    NavItem(Tab.Performance, Icons.Filled.Speed),
    NavItem(Tab.Mods, Icons.Filled.Code),
    NavItem(Tab.Studio, Icons.Filled.FolderOpen),
    NavItem(Tab.Settings, Icons.Filled.Tune),
)

@Composable
fun GingerApp(state: AppState) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    GingerTheme(settings) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tablet = maxWidth >= 700.dp
            AuroraBackground {
                if (tablet) TabletScaffold(state) else PhoneScaffold(state)
            }
        }
    }
}

@Composable
private fun ScreenHost(state: AppState, tablet: Boolean) {
    when (state.tab) {
        Tab.Launch -> LaunchScreen(state, tablet)
        Tab.Performance -> PerformanceScreen(state, tablet)
        Tab.Mods -> LuauModsScreen(state, tablet)
        Tab.Studio -> StudioScreen(state, tablet)
        Tab.Settings -> SettingsScreen(state, tablet)
    }
}

@Composable
private fun PhoneScaffold(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        StatusStrip(state, Modifier.statusBarsPadding(), compact = true)
        Box(Modifier.weight(1f)) {
            ScreenHost(state, tablet = false)
        }
        BottomBar(state, Modifier.navigationBarsPadding())
    }
}

@Composable
private fun TabletScaffold(state: AppState) {
    Row(Modifier.fillMaxSize()) {
        SideRail(state, Modifier.statusBarsPadding().navigationBarsPadding())
        Column(Modifier.weight(1f)) {
            StatusStrip(state, Modifier.statusBarsPadding().padding(start = 4.dp))
            Box(Modifier.weight(1f)) {
                ScreenHost(state, tablet = true)
            }
        }
    }
}

@Composable
private fun StatusStrip(state: AppState, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = Ginger.colors
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(c.accent, c.accentDeep))),
            contentAlignment = Alignment.Center,
        ) {
            Text("G", color = Color(0xFF1A120A), fontWeight = FontWeight.Black, fontSize = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("GingerClient", color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (NativeBridge.available) c.mint else c.danger, pulse = NativeBridge.available, size = 6)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (NativeBridge.available) "engine online" else "engine offline",
                    color = c.textMuted,
                    fontSize = 10.sp,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 8.dp)) {
            MiniStat(Icons.Filled.Bolt, "${stats.fps.toInt()}", "FPS", c.accent)
            if (!compact) {
                MiniStat(Icons.Filled.Thermostat, thermalLabel(stats.thermal), "THERM", thermalColor(stats.thermal))
                MiniStat(Icons.Filled.Speed, "${stats.resolutionScale.times(100).toInt()}%", "RES", c.sky)
            }
        }
    }
}

private fun thermalLabel(t: Int) = when (t) {
    0 -> "cool"
    1 -> "warm"
    2 -> "hot"
    else -> "max"
}

@Composable
private fun thermalColor(t: Int): Color = when (t) {
    0 -> Ginger.colors.mint
    1 -> Ginger.colors.warn
    2 -> Ginger.colors.danger
    else -> Ginger.colors.danger
}

@Composable
private fun MiniStat(icon: ImageVector, value: String, label: String, tint: Color) {
    val c = Ginger.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Column {
            Text(value, color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(label, color = c.textMuted, fontSize = 8.sp, letterSpacing = 0.8.sp)
        }
    }
}

@Composable
private fun BottomBar(state: AppState, modifier: Modifier = Modifier) {
    val c = Ginger.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(c.surfaceRaised.copy(alpha = 0.96f), c.surface.copy(alpha = 0.96f))))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navItems.forEach { item ->
            val selected = state.tab == item.tab
            val tint by animateFloatAsState(if (selected) 1f else 0f, tween(Ginger.motion.dur(220)), label = "nav")
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { state.tab = item.tab }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.16f * tint))
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                ) {
                    Icon(
                        item.icon,
                        contentDescription = item.label,
                        tint = if (selected) c.accent else c.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    item.label,
                    color = if (selected) c.textPrimary else c.textMuted,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun SideRail(state: AppState, modifier: Modifier = Modifier) {
    val c = Ginger.colors
    Column(
        modifier
            .width(104.dp)
            .padding(horizontal = 10.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(c.accent, c.accentDeep))),
            contentAlignment = Alignment.Center,
        ) {
            Text("G", color = Color(0xFF1A120A), fontWeight = FontWeight.Black, fontSize = 26.sp)
        }
        Spacer(Modifier.height(28.dp))
        navItems.forEach { item ->
            val selected = state.tab == item.tab
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (selected) c.accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { state.tab = item.tab }
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    item.icon,
                    contentDescription = item.label,
                    tint = if (selected) c.accent else c.textMuted,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    item.label,
                    color = if (selected) c.textPrimary else c.textMuted,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
