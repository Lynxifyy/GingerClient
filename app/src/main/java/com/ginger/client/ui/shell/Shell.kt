package com.ginger.client.ui.shell

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.data.Settings
import com.ginger.client.ui.components.*
import com.ginger.client.ui.theme.*

fun Tab.icon(): ImageVector = when (this) {
    Tab.Launch -> GI.Launch
    Tab.Mods -> GI.Luau
    Tab.Studio -> GI.Studio
    Tab.Account -> GI.Account
    Tab.Logs -> GI.Terminal
    Tab.Settings -> GI.Settings
    Tab.Game -> GI.Launch
}

private val MainTabs = listOf(Tab.Launch, Tab.Mods, Tab.Studio, Tab.Account, Tab.Logs)

private fun railWidth(settings: Settings): Int = when {
    settings.navLabels -> 148
    settings.navCompact -> 44
    else -> 56
}

@Composable
private fun NavItem(state: AppState, tab: Tab, settings: Settings, horizontal: Boolean = false) {
    val on = tab == state.tab
    val accent = LocalAccent.current.color
    val source = remember { MutableInteractionSource() }
    val bg = if (on) GColor.CardHi else androidx.compose.ui.graphics.Color.Transparent
    val tint = if (on) accent else GColor.Mid
    val onClick = { state.infoOpen = false; state.go(tab) }
    if (horizontal) {
        Row(
            Modifier.height(if (settings.navCompact) 40.dp else 48.dp)
                .clip(RoundedCornerShape(10.dp)).background(bg)
                .clickable(source, null, onClick = onClick).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(tab.icon(), tab.label, Modifier.size(19.dp), tint = tint)
            if (settings.navLabels) Text(tab.label, style = GType.Body.copy(color = if (on) GColor.Text else GColor.Mid))
        }
    } else {
        Column(
            Modifier.width((railWidth(settings) - 8).dp).clip(RoundedCornerShape(10.dp)).background(bg)
                .clickable(source, null, onClick = onClick).padding(vertical = if (settings.navLabels) 8.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(tab.icon(), tab.label, Modifier.size(20.dp), tint = tint)
            if (settings.navLabels) Text(tab.label, style = GType.Label.copy(color = tint, fontSize = 10.sp))
        }
    }
}

@Composable
fun SideRail(state: AppState, settings: Settings, right: Boolean = false) {
    Column(
        Modifier.width(railWidth(settings).dp).fillMaxHeight().padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GingerMark(26.dp, Modifier.padding(top = 4.dp, bottom = 14.dp)) { state.infoOpen = true }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            MainTabs.forEach { NavItem(state, it, settings) }
        }
        Spacer(Modifier.weight(1f))
        IconBtn(GI.Info, "Info", { state.infoOpen = !state.infoOpen }, active = state.infoOpen, size = if (settings.navCompact) 38.dp else 42.dp)
        Spacer(Modifier.height(5.dp))
        NavItem(state, Tab.Settings, settings)
    }
}

@Composable
fun TopNav(state: AppState, settings: Settings) {
    Row(Modifier.fillMaxWidth().height(if (settings.navCompact) 46.dp else 54.dp), verticalAlignment = Alignment.CenterVertically) {
        GingerMark(26.dp) { state.infoOpen = true }
        Spacer(Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { MainTabs.forEach { NavItem(state, it, settings, horizontal = true) } }
        Spacer(Modifier.weight(1f))
        StatusPills(state, settings)
        Spacer(Modifier.width(6.dp))
        IconBtn(GI.Settings, "Settings", { state.go(Tab.Settings) }, active = state.tab == Tab.Settings, size = 40.dp)
        Spacer(Modifier.width(8.dp))
        GingerMark(26.dp) { state.infoOpen = true }
    }
}

@Composable
fun BottomNav(state: AppState, settings: Settings) {
    Row(
        Modifier.fillMaxWidth().height(if (settings.navCompact) 50.dp else 58.dp).padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) { MainTabs.forEach { NavItem(state, it, settings, horizontal = true) } }
        IconBtn(GI.Settings, "Settings", { state.go(Tab.Settings) }, active = state.tab == Tab.Settings, size = 42.dp)
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
fun TopBar(state: AppState, settings: Settings) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Ginger", style = GType.Body.copy(color = GColor.Mid)); Spacer(Modifier.width(14.dp))
        IconBtn(GI.Back, "Back", state::back, enabled = state.canBack, size = 28.dp)
        IconBtn(GI.Chevron, "Forward", state::forward, enabled = state.canForward, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(state.tab.label, style = GType.Body)
        Spacer(Modifier.weight(1f))
        StatusPills(state, settings)
        Spacer(Modifier.width(8.dp))
        GingerMark(24.dp) { state.infoOpen = true }
    }
}

@Composable
private fun StatusPills(state: AppState, settings: Settings) {
    if (!settings.showStatusPills) return
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    val enabled = state.enabledIds.size
    Pill({ state.go(Tab.Launch) }) {
        Dot(when {
            state.launchState is LaunchState.Launched -> GColor.Green
            state.launchState is LaunchState.Running -> LocalAccent.current.color
            state.launchState is LaunchState.Failed -> GColor.Red
            else -> GColor.Low
        })
        Text(state.bridge.robloxVersion()?.let { "Roblox $it" } ?: "Roblox not found", style = GType.Label.copy(color = GColor.Text))
    }
    Spacer(Modifier.width(8.dp))
    Pill({ state.go(Tab.Mods) }) { Icon(GI.Luau, null, Modifier.size(13.dp), tint = GColor.Mid); Text("$enabled mods", style = GType.Label.copy(color = GColor.Text)) }
    Spacer(Modifier.width(8.dp))
    Pill({ state.go(Tab.Launch) }) {
        Icon(GI.Gauge, null, Modifier.size(13.dp), tint = GColor.Mid)
        Text("${stats.fps.toInt()} fps", style = GType.Label.copy(color = GColor.Text))
    }
    Spacer(Modifier.width(8.dp))
    val meta = settings.profile(settings.profileId)
    Pill({ state.go(Tab.Account) }) {
        ProfileAvatar(settings.profileId, meta.color, meta.icon, 18.dp)
        Text(settings.profileId, style = GType.Label.copy(color = GColor.Text))
        Icon(GI.ChevronDown, null, Modifier.size(12.dp), tint = GColor.Low)
    }
}

@Composable
private fun Pill(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.height(28.dp).clip(RoundedCornerShape(8.dp)).background(GColor.Card).border(1.dp, GColor.Border, RoundedCornerShape(8.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), content = content,
    )
}
