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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.core.NativeBridge
import com.ginger.client.ui.components.*
import com.ginger.client.ui.theme.*

fun Tab.icon(): ImageVector = when (this) {
    Tab.Launch -> GI.Launch
    Tab.Mods -> GI.Luau
    Tab.Studio -> GI.Studio
    Tab.Account -> GI.Account
    Tab.Settings -> GI.Settings
    Tab.Game -> GI.Launch
}

private val MainTabs = listOf(Tab.Launch, Tab.Mods, Tab.Studio, Tab.Account)

/** Icon-only rail: four tabs on top, Info (i in a circle) and Settings pinned to the bottom. */
@Composable
fun SideRail(state: AppState, modifier: Modifier = Modifier) {
    Column(modifier.width(56.dp).fillMaxHeight().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(GI.Logo, "Ginger", Modifier.padding(top = 4.dp, bottom = 14.dp).size(26.dp), tint = LocalAccent.current.color)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MainTabs.forEach { t -> IconBtn(t.icon(), t.label, { state.infoOpen = false; state.go(t) }, active = t == state.tab) }
        }
        Spacer(Modifier.weight(1f))
        IconBtn(GI.Info, "Info", { state.infoOpen = !state.infoOpen }, active = state.infoOpen)
        Spacer(Modifier.height(6.dp))
        IconBtn(GI.Settings, "Settings", { state.infoOpen = false; state.go(Tab.Settings) }, active = state.tab == Tab.Settings)
    }
}

@Composable
fun TopBar(state: AppState) {
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    val enabled = state.enabledIds.size
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Ginger", style = GType.Body.copy(color = GColor.Mid)); Spacer(Modifier.width(14.dp))
        IconBtn(GI.Back, "Back", state::back, enabled = state.canBack, size = 28.dp)
        IconBtn(GI.Chevron, "Forward", state::forward, enabled = state.canForward, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(state.tab.label, style = GType.Body)
        Spacer(Modifier.weight(1f))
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
        Pill({ state.go(Tab.Account) }) {
            Avatar(state.settings.profileId, 18.dp)
            Text(state.settings.profileId, style = GType.Label.copy(color = GColor.Text))
            Icon(GI.ChevronDown, null, Modifier.size(12.dp), tint = GColor.Low)
        }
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
