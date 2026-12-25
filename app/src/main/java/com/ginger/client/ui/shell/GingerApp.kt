package com.ginger.client.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.data.Settings
import com.ginger.client.ui.screens.*
import com.ginger.client.ui.theme.*

@Composable
fun GingerApp(state: AppState) {
    val settings by state.settingsRepo.settings.collectAsStateWithLifecycle()
    GingerTheme(settings) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * settings.fontScale)) {
            ApplyWindowChrome(settings.fullscreen)
            val background = if (settings.background == "gradient") {
                Brush.verticalGradient(listOf(Color(0xFF1A120D), GColor.Bg, Color(0xFF08090B)))
            } else SolidColor(GColor.Bg)
            if (!settings.setupComplete || settings.tosVersion < com.ginger.client.data.SettingsRepository.TOS_VERSION) {
                SetupWizard(state)
            } else {
                Box(Modifier.fillMaxSize().background(background)) {
                    if (state.tab == Tab.Game) {
                        GameScreen(state)
                    } else {
                        val outer = Modifier.fillMaxSize()
                            .windowInsetsPadding(WindowInsets.systemGestures.union(WindowInsets.navigationBars))
                            .padding(8.dp)
                        when (settings.navPosition) {
                            "right" -> Row(outer) { MainContent(state, settings, Modifier.weight(1f)); SideRail(state, settings, right = true) }
                            "top" -> Column(outer) { TopNav(state, settings); MainContent(state, settings, Modifier.weight(1f).fillMaxWidth(), showTopBar = false) }
                            "bottom" -> Column(outer) { MainContent(state, settings, Modifier.weight(1f).fillMaxWidth()); BottomNav(state, settings) }
                            else -> Row(outer) { SideRail(state, settings); MainContent(state, settings, Modifier.weight(1f)) }
                        }
                    }
                    InfoWindow(state.infoOpen, state.bridge.robloxVersion() ?: "not installed", state.engine.buildInfo()) { state.infoOpen = false }
                    BrandSplash(settings.fullscreen)
                    LaunchProgressOverlay(state)
                }
            }
        }
    }
    BackHandler(enabled = settings.setupComplete && settings.tosVersion >= com.ginger.client.data.SettingsRepository.TOS_VERSION && (state.infoOpen || state.canBack || state.tab == Tab.Game)) {
        when {
            state.infoOpen -> state.infoOpen = false
            state.tab == Tab.Game -> state.host.sendKey(android.view.KeyEvent.KEYCODE_BACK)
            else -> state.back()
        }
    }
}

@Composable
private fun MainContent(state: AppState, settings: Settings, modifier: Modifier = Modifier, showTopBar: Boolean = true) {
    Column(modifier.fillMaxHeight().padding(start = 4.dp)) {
        if (showTopBar) TopBar(state, settings)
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
                Tab.Logs -> LogsScreen(state)
                Tab.Settings -> SettingsScreen(state)
                Tab.Game -> {}
            }
        }
    }
}
