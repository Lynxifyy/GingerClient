package com.ginger.client.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.core.NativeBridge
import com.ginger.client.data.Experience
import com.ginger.client.data.Settings
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun LaunchScreen(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(state.experienceQuery) {
        val q = state.experienceQuery
        if (q.isBlank()) { state.searchExperiences(""); return@LaunchedEffect }
        delay(350)
        state.searchExperiences(q)
    }
    val searching = state.experienceQuery.isNotBlank()
    val shown = if (searching) state.searchResults else state.experiences
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GField(state.experienceQuery, { state.experienceQuery = it }, Modifier.weight(1f), "Search all of Roblox", GI.Search)
                    GButton("Add experience", { adding = true }, Modifier.height(38.dp), GI.Plus)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (searching) "Results" else "Discover", style = GType.Title)
                    Text("${shown.size} experiences", style = GType.Label)
                    if (state.searchLoading) CircularProgressIndicator(Modifier.size(14.dp), color = LocalAccent.current.color, strokeWidth = 2.dp)
                    Spacer(Modifier.weight(1f))
                    if (!searching) Text("Your library", style = GType.Label.copy(color = GColor.Low))
                }
                state.searchError?.let { Text(it, style = GType.Label.copy(color = GColor.Amber)) }
                if (shown.isEmpty() && !state.searchLoading) Box(Modifier.fillMaxSize()) { Watermark(Modifier.align(Alignment.Center)) }
                LazyVerticalGrid(
                    GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { if (it.placeId != 0L) "p${it.placeId}" else "u${it.universeId}" }) { g ->
                        ExperienceCard(g, state.selectedPlace == g.placeId && g.placeId != 0L) { state.selectExperience(g) }
                    }
                    if (searching && state.searchNext != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            GButton("Load more results", { state.loadMoreSearch() }, Modifier.fillMaxWidth(), GI.Download)
                        }
                    }
                }
            }
        }
        SidePanel(300.dp) {
            SegTabs(listOf("Launch", "Perf", "Console"), tab, { tab = it }, Modifier.fillMaxWidth())
            when (tab) { 0 -> LaunchPanel(state); 1 -> PerfPanel(state); else -> ConsolePanel(state) }
        }
    }
    if (adding) AddExperienceDialog(state) { adding = false }
}

@Composable
private fun ExperienceCard(g: Experience, selected: Boolean, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GCard(Modifier.fillMaxWidth().aspectRatio(1f), selected = selected, onClick = onClick) {
            Thumb(g.name, Modifier.fillMaxSize().padding(6.dp), 34, g.placeId.takeIf { it != 0L }, g.universeId)
            if (g.playing > 0) Box(Modifier.align(Alignment.BottomEnd).padding(9.dp)) { Tag("${count(g.playing)} playing") }
        }
        Spacer(Modifier.height(2.dp))
        Text(g.name, style = GType.Title.copy(fontSize = 13.sp), maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(g.creator.ifBlank { "Place ${g.placeId}" }, style = GType.Mid, maxLines = 1, modifier = Modifier.weight(1f, false)); if (g.verified) Verified()
        }
        Text(if (g.lastPlayed == 0L) "Not played yet" else relative(g.lastPlayed), style = GType.Label.copy(color = GColor.Low))
    }
}

private fun count(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fK".format(n / 1_000.0)
    else -> "$n"
}

private fun relative(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60000
    return when { m < 1 -> "Just now"; m < 60 -> "${m}m ago"; m < 1440 -> "${m / 60}h ago"; else -> "${m / 1440}d ago" }
}

@Composable
private fun ColumnScope.LaunchPanel(state: AppState) {
    val s = state.settings
    val game = state.experiences.firstOrNull { it.placeId == state.selectedPlace }
        ?: state.searchResults.firstOrNull { it.placeId == state.selectedPlace }
    if (game != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(game.name, Modifier.size(48.dp), 16, game.placeId.takeIf { it != 0L }, game.universeId)
            Column(Modifier.weight(1f)) {
                Text(game.name, style = GType.Title, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(game.creator.ifBlank { "Place ${game.placeId}" }, style = GType.Mid, maxLines = 1); if (game.verified) Verified()
                }
            }
            IconBtn(GI.Trash, "Remove", { state.removeExperience(game.placeId) }, size = 32.dp)
        }
    } else Text("Pick an experience, or launch Roblox to its home screen.", style = GType.Mid)
    HDivider()
    Labeled("Profile") {
        val meta = s.profile(s.profileId)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(s.profileId, meta.color, meta.icon, 26.dp)
            GSelect(s.profileId, s.profileList, { p -> state.updateSettings { it.copy(profileId = p) } }, Modifier.weight(1f))
        }
    }
    Labeled("Quality") { GSelect(s.quality, listOf("Potato", "Low", "Balanced", "Ultra"), { q -> state.updateSettings { it.copy(quality = q) } }, Modifier.fillMaxWidth()) }
    Column {
        SettingRow("FPS unlock") { GToggle(s.fpsUnlock, { v -> state.updateSettings { it.copy(fpsUnlock = v) } }) }
        SettingRow("Luau mods") { GToggle(s.luauMods, { v -> state.updateSettings { it.copy(luauMods = v) } }) }
        SettingRow("Mod menu", last = true) { GToggle(s.modMenu, { v -> state.updateSettings { it.copy(modMenu = v) } }) }
    }
    Spacer(Modifier.weight(1f))
    HostNotice(state)
    val running = state.launchState is LaunchState.Running
    // Resolved once per launch mode: a missing libroblox.so used to open the guest and
    // fail minutes into the boot instead of saying so up front.
    val blocker = remember(s.launchMode, s.setupComplete) {
        when {
            !state.bridge.robloxInstalled() -> "Roblox is not installed"
            s.launchMode == "inproc" -> state.bridge.embeddedBlocker()
            s.launchMode == "auto" && state.host.access() != com.ginger.client.host.HostAccess.Ready ->
                state.bridge.embeddedBlocker()
            s.launchMode == "embedded" && state.host.access() != com.ginger.client.host.HostAccess.Ready ->
                "Embedded mode needs Shizuku running and granted. See Settings > Advanced."
            else -> null
        }
    }
    if (running) {
        val p by animateFloatAsState(state.launchProgress, slow(), label = "p")
        Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(GColor.Border)) { Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(LocalAccent.current.color)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Dot(when (state.launchState) { LaunchState.Launched -> GColor.Green; LaunchState.Running -> LocalAccent.current.color; LaunchState.Failed -> GColor.Red; else -> GColor.Low })
        Text(
            when (state.launchState) {
                LaunchState.Running -> state.launchStep
                LaunchState.Launched -> "Roblox launched"
                LaunchState.Failed -> state.lastError ?: "Launch failed"
                else -> blocker ?: "Ready"
            },
            style = GType.Mid, maxLines = 2,
        )
    }
    GButton(
        when (state.launchState) { LaunchState.Running -> "Launching"; LaunchState.Launched -> "Launch again"; LaunchState.Failed -> "Retry"; else -> "Launch Roblox" },
        { state.launch() }, Modifier.fillMaxWidth(), GI.Launch, BtnKind.Primary, enabled = !running && blocker == null, height = 40.dp,
    )
    if (blocker != null && !running) Text(blocker, style = GType.Label.copy(color = GColor.Amber), maxLines = 3)
    if (state.launchState is LaunchState.Launched) {
        if (state.host.isActive) GButton("Open game", { state.go(Tab.Game) }, Modifier.fillMaxWidth(), GI.Launch, height = 34.dp)
        GButton(if (state.host.isActive) "Stop Roblox" else "Done", state::stopGame, Modifier.fillMaxWidth(), height = 34.dp)
    }
}

@Composable
private fun ColumnScope.PerfPanel(state: AppState) {
    val s = state.settings
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    val tick by state.engine.tickMs.collectAsStateWithLifecycle()
    val frames by state.engine.frameMs.collectAsStateWithLifecycle()
    val samples = if (stats.attached) frames else tick
    val target = if (s.effectiveCap <= 0) 0f else 1000f / s.effectiveCap
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column { Text("${stats.fps.toInt()}", style = GType.Title.copy(fontSize = 26.sp)); Text(if (stats.attached) "display fps" else "engine fps", style = GType.Label) }
        Column { Text("%.1f".format(stats.frameMs), style = GType.Title.copy(fontSize = 26.sp, color = GColor.Green)); Text("frame ms", style = GType.Label) }
        Column { Text("%.1f".format(stats.p95Ms), style = GType.Title.copy(fontSize = 26.sp, color = GColor.Amber)); Text("p95 ms", style = GType.Label) }
    }
    FrameGraph(samples, target, Modifier.fillMaxWidth().height(90.dp))
    Text("target ${"%.1f".format(target)} ms", style = GType.Label.copy(color = GColor.Green))
    HDivider()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row { Text("Frame cap", style = GType.Body, modifier = Modifier.weight(1f)); Text(if (s.fpsUnlock) "Unlocked" else "${s.fpsCap}", style = GType.Mid) }
        GSlider(s.fpsCap.toFloat(), { v -> state.updateSettings { it.copy(fpsCap = v.toInt()) } }, Modifier.fillMaxWidth(), Settings.FPS_CAP_MIN.toFloat()..Settings.FPS_CAP_MAX.toFloat())
        Row { Text("Resolution scale", style = GType.Body, modifier = Modifier.weight(1f)); Text("${(s.resolutionScale * 100).toInt()}%", style = GType.Mid) }
        GSlider(s.resolutionScale, { v -> state.updateSettings { it.copy(resolutionScale = (v * 100).toInt() / 100f) } }, Modifier.fillMaxWidth(), 0.5f..1f)
    }
    Column {
        SettingRow("Adaptive governor") { GToggle(s.adaptive, { v -> state.updateSettings { it.copy(adaptive = v) } }) }
        SettingRow("Thermal guard", last = true) { GToggle(s.thermalGuard, { v -> state.updateSettings { it.copy(thermalGuard = v) } }) }
    }
}

@Composable
private fun ColumnScope.ConsolePanel(state: AppState) {
    val log by state.engine.log.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    LaunchedEffect(log) { runCatching { scroll.animateScrollTo(scroll.maxValue) } }
    Box(Modifier.weight(1f).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(GRadius.Field)).background(GColor.Field).border(1.dp, GColor.Border, androidx.compose.foundation.shape.RoundedCornerShape(GRadius.Field)).verticalScroll(scroll).padding(10.dp)) {
        Text(log.ifBlank { if (NativeBridge.available) "no output yet" else "native engine not built" }, style = GType.Mono.copy(color = GColor.Mid))
    }
}

@Composable
private fun AddExperienceDialog(state: AppState, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Dialog(onClose) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Add experience", style = GType.Title)
                Text("Paste a place id or a roblox.com/games link.", style = GType.Mid)
                GField(text, { text = it }, Modifier.fillMaxWidth(), "Place id or link")
                state.addExperienceError?.let { Text(it, style = GType.Label.copy(color = GColor.Red)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GButton("Cancel", { state.addExperienceError = null; onClose() })
                    GButton("Add", { state.addExperience(text); if (state.addExperienceError == null) onClose() }, kind = BtnKind.Primary)
                }
            }
        }
    }
}
