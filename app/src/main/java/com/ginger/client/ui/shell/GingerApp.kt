package com.ginger.client.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.ui.screens.*
import com.ginger.client.ui.theme.*

@Composable
fun GingerApp(state: AppState) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    GingerTheme(settings) {
        Box(Modifier.fillMaxSize().background(GColor.Bg)) {
            if (state.tab == Tab.Game) GameScreen(state) else Row(Modifier.fillMaxSize().systemBarsPadding().padding(8.dp)) {
                SideRail(state)
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 4.dp)) {
                    TopBar(state)
                    Spacer(Modifier.height(8.dp))
                    AnimatedContent(
                        state.tab, Modifier.weight(1f).fillMaxWidth(), label = "tab",
                        transitionSpec = { fadeIn(tween(if (settings.reduceMotion) 0 else 140)) togetherWith fadeOut(tween(if (settings.reduceMotion) 0 else 90)) },
                    ) { tab ->
                        when (tab) {
                            Tab.Launch -> LaunchScreen(state)
                            Tab.Mods -> LuauScreen(state)
                            Tab.Studio -> StudioScreen(state)
                            Tab.Account -> AccountScreen(state)
                            Tab.Settings -> SettingsScreen(state)
                            Tab.Game -> {}
                        }
                    }
                }
            }
            InfoWindow(state.infoOpen, state.bridge.robloxVersion() ?: "not installed", state.engine.buildInfo()) { state.infoOpen = false }
        }
    }
    BackHandler(enabled = state.infoOpen || state.canBack || state.tab == Tab.Game) {
        when {
            state.infoOpen -> state.infoOpen = false
            state.tab == Tab.Game -> state.host.sendKey(android.view.KeyEvent.KEYCODE_BACK) // Back belongs to Roblox while it is on screen
            else -> state.back()
        }
    }
}
