package com.ginger.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.data.Settings
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.*

private data class WizardLanguage(val name: String, val native: String, val code: String)
private val Languages = listOf(
    WizardLanguage("English", "English", "en"),
    WizardLanguage("Spanish", "Español", "es"),
    WizardLanguage("Portuguese", "Português", "pt"),
    WizardLanguage("French", "Français", "fr"),
    WizardLanguage("German", "Deutsch", "de"),
    WizardLanguage("Japanese", "日本語", "ja"),
    WizardLanguage("Korean", "한국어", "ko"),
    WizardLanguage("Chinese", "中文", "zh"),
)

private data class LaunchModeChoice(val id: String, val title: String, val sub: String)

private val LaunchModes = listOf(
    LaunchModeChoice("inproc", "In-process host", "No root, no Shizuku. Roblox runs in Ginger's guest process. Best for testing and low-end devices."),
    LaunchModeChoice("auto", "Automatic", "Use the embedded display when Shizuku is available, otherwise open the Roblox app."),
    LaunchModeChoice("embedded", "Embedded display", "Shizuku virtual display. Ginger owns the window and the GLES compositor."),
    LaunchModeChoice("external", "External app", "Open the installed Roblox app directly. The simplest, most compatible path."),
)

/**
 * Five-page first-run setup. It is intentionally independent of the shell so a fresh install
 * never shows an empty launch grid before the user has chosen a mode and accepted the terms.
 */
@Composable
fun SetupWizard(state: AppState) {
    val context = LocalContext.current
    val s = state.settings
    val needsTermsOnly = s.setupComplete && s.tosVersion < com.ginger.client.data.SettingsRepository.TOS_VERSION
    var page by rememberSaveable { mutableIntStateOf(if (needsTermsOnly) 4 else 0) }
    var language by rememberSaveable { mutableStateOf(s.language) }
    var launchMode by rememberSaveable { mutableStateOf(s.launchMode) }
    var density by rememberSaveable { mutableStateOf(s.density) }
    var navPosition by rememberSaveable { mutableStateOf(s.navPosition) }
    var navLabels by rememberSaveable { mutableStateOf(s.navLabels) }
    var fullscreen by rememberSaveable { mutableStateOf(s.fullscreen) }
    var accent by rememberSaveable { mutableStateOf(s.accent) }
    var background by rememberSaveable { mutableStateOf(s.background) }
    var quality by rememberSaveable { mutableStateOf(s.quality) }
    var fpsCap by rememberSaveable { mutableFloatStateOf(s.fpsCap.toFloat()) }
    var fpsUnlock by rememberSaveable { mutableStateOf(s.fpsUnlock) }
    var adaptive by rememberSaveable { mutableStateOf(s.adaptive) }
    var thermal by rememberSaveable { mutableStateOf(s.thermalGuard) }
    var shaders by rememberSaveable { mutableStateOf(s.shaders) }
    var luauMods by rememberSaveable { mutableStateOf(s.luauMods) }
    var modMenu by rememberSaveable { mutableStateOf(s.modMenu) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    val tos = remember {
        runCatching {
            context.assets.open("terms_of_use.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("Terms of Use are unavailable in this build. Do not continue unless you accept the project licence and Roblox's Terms of Use.")
    }

    fun finish() {
        state.updateSettings {
            it.copy(
                language = language,
                launchMode = launchMode,
                density = density,
                navPosition = navPosition,
                navLabels = navLabels,
                fullscreen = fullscreen,
                accent = accent,
                background = background,
                quality = quality,
                fpsCap = fpsCap.toInt(),
                fpsUnlock = fpsUnlock,
                adaptive = adaptive,
                thermalGuard = thermal,
                shaders = shaders,
                luauMods = luauMods,
                modMenu = modMenu,
                setupComplete = true,
                tosAcceptedAt = System.currentTimeMillis(),
                tosVersion = com.ginger.client.data.SettingsRepository.TOS_VERSION,
            )
        }
    }

    Column(
        Modifier.fillMaxSize().background(GColor.Bg)
            .windowInsetsPadding(WindowInsets.systemGestures.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GingerMark(34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Set up GingerClient", style = GType.Title.copy(fontSize = 18.sp))
                Text("A few choices before your first launch", style = GType.Mid)
            }
            Text("${page + 1} / 5", style = GType.Label.copy(color = GColor.Low))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(5) { i ->
                Box(
                    Modifier.weight(1f).height(3.dp).clip(CircleShape)
                        .background(if (i <= page) LocalAccent.current.color else GColor.Border),
                )
            }
        }
        Spacer(Modifier.height(18.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                0 -> LanguagePage(language) { language = it }
                1 -> LaunchModePage(launchMode) { launchMode = it }
                2 -> UiPage(density, navPosition, navLabels, fullscreen, accent, background,
                    onDensity = { density = it }, onNav = { navPosition = it }, onLabels = { navLabels = it },
                    onFullscreen = { fullscreen = it }, onAccent = { accent = it }, onBackground = { background = it })
                3 -> PerformancePage(quality, fpsCap, fpsUnlock, adaptive, thermal, shaders, luauMods, modMenu,
                    onQuality = { quality = it }, onCap = { fpsCap = it }, onUnlock = { fpsUnlock = it },
                    onAdaptive = { adaptive = it }, onThermal = { thermal = it }, onShaders = { shaders = it },
                    onLuau = { luauMods = it }, onMenu = { modMenu = it })
                else -> TermsPage(tos, accepted) { accepted = it }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (page > 0) GButton("Back", { page-- }, icon = GI.Back, height = 40.dp)
            Spacer(Modifier.weight(1f))
            if (page < 4) {
                GButton("Continue", { page++ }, icon = GI.Chevron, kind = BtnKind.Primary, height = 40.dp)
            } else {
                GButton(
                    "Agree and start", { finish() },
                    icon = GI.Check, kind = BtnKind.Primary, enabled = accepted, height = 40.dp,
                )
            }
        }
    }
}

@Composable
private fun Page(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = GType.Title.copy(fontSize = 20.sp))
            Text(subtitle, style = GType.Mid)
        }
        content()
    }
}

@Composable
private fun LanguagePage(selected: String, onSelect: (String) -> Unit) {
    Page("Choose your language", "The interface uses this preference. This build ships English text; additional translations can be dropped into resources without changing your choice.") {
        Languages.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { lang ->
                    val on = lang.name == selected
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(GRadius.Card))
                            .background(if (on) GColor.CardHi else GColor.Card)
                            .border(1.dp, if (on) LocalAccent.current.color.copy(0.65f) else GColor.Border, RoundedCornerShape(GRadius.Card))
                            .clickable(remember { MutableInteractionSource() }, null) { onSelect(lang.name) }
                            .padding(14.dp),
                    ) {
                        Text(lang.native, style = GType.Body.copy(color = GColor.Text, fontWeight = FontWeight.Medium))
                        Text(lang.name, style = GType.Label.copy(color = GColor.Low))
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LaunchModePage(selected: String, onSelect: (String) -> Unit) {
    Page("How should Roblox launch?", "You can change this later in Settings. In-process is the default for this build because it needs no root and no Shizuku.") {
        LaunchModes.forEach { mode ->
            val on = mode.id == selected
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(GRadius.Card))
                    .background(if (on) GColor.CardHi else GColor.Card)
                    .border(1.dp, if (on) LocalAccent.current.color.copy(0.65f) else GColor.Border, RoundedCornerShape(GRadius.Card))
                    .clickable(remember { MutableInteractionSource() }, null) { onSelect(mode.id) }
                    .padding(14.dp),
                verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.padding(top = 3.dp).size(14.dp).clip(CircleShape).border(1.dp, if (on) LocalAccent.current.color else GColor.BorderHi, CircleShape), contentAlignment = Alignment.Center) {
                    if (on) Box(Modifier.size(7.dp).background(LocalAccent.current.color, CircleShape))
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(mode.title, style = GType.Body.copy(fontWeight = FontWeight.Medium))
                    Text(mode.sub, style = GType.Mid.copy(fontSize = 11.5.sp))
                }
            }
        }
    }
}

@Composable
private fun UiPage(
    density: String, navPosition: String, navLabels: Boolean, fullscreen: Boolean,
    accent: String, background: String,
    onDensity: (String) -> Unit, onNav: (String) -> Unit, onLabels: (Boolean) -> Unit,
    onFullscreen: (Boolean) -> Unit, onAccent: (String) -> Unit, onBackground: (String) -> Unit,
) {
    Page("Make it yours", "These controls are live and can be changed later from Settings.") {
        val densityNames = mapOf("compact" to "Compact", "comfortable" to "Comfortable", "spacious" to "Spacious")
        val densityKeys = densityNames.entries.associate { (k, v) -> v to k }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp)) {
                // The stored value is lowercase; offering the capitalised names and storing them
                // as-is made the choice fail validation and silently revert to Comfortable.
                SettingRow("Density") {
                    GSelect(
                        densityNames[density] ?: "Comfortable", densityNames.values.toList(),
                        { v -> onDensity(densityKeys[v] ?: "comfortable") }, Modifier.width(150.dp),
                    )
                }
                SettingRow("Navigation") { GSelect(navPosition.replaceFirstChar { it.uppercase() }, listOf("Left", "Right", "Top", "Bottom"), { onNav(it.lowercase()) }, Modifier.width(130.dp)) }
                SettingRow("Navigation labels") { GToggle(navLabels, onLabels) }
                SettingRow("Fullscreen", "Hide system bars and draw under the cutout", last = true) { GToggle(fullscreen, onFullscreen) }
            }
        }
        Text("Accent", style = GType.Label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Accents.all.forEach { a ->
                GChip(a.name, a.id == accent) { onAccent(a.id) }
            }
        }
        Text("Background", style = GType.Label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GChip("Solid", background == "solid") { onBackground("solid") }
            GChip("Gradient", background == "gradient") { onBackground("gradient") }
        }
    }
}

@Composable
private fun PerformancePage(
    quality: String, fpsCap: Float, fpsUnlock: Boolean, adaptive: Boolean, thermal: Boolean,
    shaders: Boolean, luauMods: Boolean, modMenu: Boolean,
    onQuality: (String) -> Unit, onCap: (Float) -> Unit, onUnlock: (Boolean) -> Unit,
    onAdaptive: (Boolean) -> Unit, onThermal: (Boolean) -> Unit, onShaders: (Boolean) -> Unit,
    onLuau: (Boolean) -> Unit, onMenu: (Boolean) -> Unit,
) {
    Page("Performance defaults", "Start conservative on a low-end phone. The governor can raise quality when frame time has headroom.") {
        Labeled("Quality preset") { GSelect(quality, listOf("Potato", "Low", "Balanced", "Ultra"), onQuality, Modifier.fillMaxWidth()) }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp)) {
                SettingRow("FPS unlock", "Request the display's highest refresh rate") { GToggle(fpsUnlock, onUnlock) }
                SettingRow("Adaptive resolution", "Trade pixels for frame time when p95 exceeds budget") { GToggle(adaptive, onAdaptive) }
                SettingRow("Thermal guard", "Back off before the device throttles") { GToggle(thermal, onThermal) }
                SettingRow("Shaders", "Host GLES3 post-process on the embedded display") { GToggle(shaders, onShaders) }
                SettingRow("Luau mods", "Enable bundled host-side modules") { GToggle(luauMods, onLuau) }
                SettingRow("Mod menu", "Show the floating Ginger button during a launch", last = true) { GToggle(modMenu, onMenu) }
            }
        }
        Row { Text("Frame cap", style = GType.Body, modifier = Modifier.weight(1f)); Text("${fpsCap.toInt()} fps", style = GType.Mid) }
        GSlider(
            fpsCap.coerceIn(Settings.FPS_CAP_MIN.toFloat(), Settings.FPS_CAP_MAX.toFloat()),
            { onCap(it) }, Modifier.fillMaxWidth(),
            Settings.FPS_CAP_MIN.toFloat()..Settings.FPS_CAP_MAX.toFloat(),
        )
        Text("These are caps and budgets, not promises. Actual frame rate depends on the device, thermal state, and the experience.", style = GType.Label.copy(color = GColor.Low))
    }
}

@Composable
private fun TermsPage(text: String, accepted: Boolean, onAccepted: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Terms of Use", style = GType.Title.copy(fontSize = 20.sp))
        Text("Read the full agreement. The last section covers your own scripts and exploits.", style = GType.Mid)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val scroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(GRadius.Card)).background(GColor.Card).border(1.dp, GColor.Border, RoundedCornerShape(GRadius.Card))) {
                Text(
                    text,
                    style = GType.Mid.copy(fontSize = 12.sp, lineHeight = 18.sp, color = GColor.Text.copy(0.86f)),
                    modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp),
                )
                ScrollPill(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 10.dp, horizontal = 5.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(GRadius.Field)).background(if (accepted) GColor.CardHi else GColor.Card)
                .border(1.dp, if (accepted) LocalAccent.current.color.copy(0.6f) else GColor.Border, RoundedCornerShape(GRadius.Field))
                .clickable(remember { MutableInteractionSource() }, null) { onAccepted(!accepted) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (accepted) LocalAccent.current.color else Color.Transparent).border(1.dp, if (accepted) LocalAccent.current.color else GColor.BorderHi, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                if (accepted) Icon(GI.Check, null, Modifier.size(14.dp), tint = Color(0xFF16100B))
            }
            Text("I have read and agree to the Terms of Use, including the risk disclaimer for my own scripts and exploits.", style = GType.Body.copy(fontSize = 12.sp))
        }
    }
}

/** A draggable scrollbar pill: visual position plus a real drag target. */
@Composable
private fun ScrollPill(state: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.width(8.dp)) {
        val viewport = state.viewportSize.coerceAtLeast(1)
        val content = (state.maxValue + viewport).coerceAtLeast(1)
        val thumbFraction = (viewport.toFloat() / content).coerceIn(0.08f, 1f)
        val travel = 1f - thumbFraction
        val offset = if (state.maxValue > 0) (state.value.toFloat() / state.maxValue) * travel else 0f
        val trackHeight = maxHeight
        val heightPx = with(density) { trackHeight.toPx() }.coerceAtLeast(1f)
        Box(
            Modifier.fillMaxSize().clip(CircleShape).background(GColor.Border)
                .pointerInput(state.maxValue, viewport) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        state.dispatchRawDelta(drag.y * content / heightPx)
                    }
                },
        ) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(thumbFraction)
                    .offset(y = trackHeight * offset)
                    .clip(CircleShape).background(GColor.Mid),
            )
        }
    }
}
