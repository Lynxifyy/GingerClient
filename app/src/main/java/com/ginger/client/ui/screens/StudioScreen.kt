package com.ginger.client.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.core.NativeBridge
import com.ginger.client.data.LuauModule
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*

/**
 * The Studio tab: the document Studio first, the Luau script workspace second.
 * Both are Studio; they are different halves of it.
 */
@Composable
fun StudioScreen(state: AppState) {
    var mode by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SegTabs(listOf("Document", "Scripts"), mode, { mode = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp))
        if (mode == 0) StudioDocument(state) else ScriptsWorkspace(state)
    }
}

/** Script workspace: Explorer, editor, and Output / API. Everything here talks to the live Luau engine. */
@Composable
private fun ScriptsWorkspace(state: AppState) {
    // Three fixed panels (210 + 300 dp) do not fit a phone: the editor collapsed to zero
    // width. Narrow screens get one pane at a time.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < 720.dp) {
            var pane by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegTabs(listOf("Editor", "Explorer", "Output"), pane, { pane = it }, Modifier.fillMaxWidth())
                Panel(Modifier.weight(1f).fillMaxWidth()) {
                    when (pane) {
                        0 -> Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val t = state.studioTarget
                            if (t == null) Scratch(state) else ModuleEditor(state, t, Modifier.weight(1f)) { state.studioTarget = null }
                        }
                        1 -> Explorer(state)
                        else -> OutputPanel(state)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(Modifier.width(210.dp).fillMaxHeight()) { Explorer(state) }
                Panel(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val t = state.studioTarget
                        if (t == null) Scratch(state) else ModuleEditor(state, t, Modifier.weight(1f)) { state.studioTarget = null }
                    }
                }
                Panel(Modifier.width(300.dp).fillMaxHeight()) { OutputPanel(state) }
            }
        }
    }
}

@Composable
private fun ColumnScope.Scratch(state: AppState) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text("Scratch.luau", style = GType.Title, modifier = Modifier.weight(1f)); Tag("Not saved", false) }
    LuauEditor(state.studioDraft, { state.studioDraft = it }, Modifier.weight(1f).fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GButton("Run", { state.runSnippet(state.studioDraft) }, icon = GI.Play, kind = BtnKind.Primary)
        GButton("Run on server", { state.runOnServer(state.studioDraft) }, icon = GI.Cube)
        if (state.studioPlaying) GButton("Stop", { state.stopStudio() }, icon = GI.Stop)
        else GButton("Play", { state.playStudio() }, icon = GI.Play)
    }
    if (state.studioPlayLog.isNotBlank()) {
        // Server and client lines from the document runtime, separate from the
        // client VM's output above.
        val scroll = rememberScrollState()
        LaunchedEffect(state.studioPlayLog, scroll.maxValue) { runCatching { scroll.animateScrollTo(scroll.maxValue) } }
        Box(
            Modifier.weight(0.45f).fillMaxWidth().clip(RoundedCornerShape(GRadius.Field))
                .background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(GRadius.Field))
                .verticalScroll(scroll).padding(8.dp),
        ) {
            Text(state.studioPlayLog, style = GType.Mono.copy(color = GColor.Mid, fontSize = 11.sp))
        }
    }
}

@Composable
private fun Explorer(state: AppState) {
    val (mine, builtIn) = state.modules.partition { !it.builtIn }
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Explorer", style = GType.Label, modifier = Modifier.weight(1f))
                IconBtn(GI.Plus, "New module", {
                    val m = LuauModule("user_${System.currentTimeMillis()}", "My module", "A custom GingerClient module", "You", "Custom", "1.0.0", false, "ginger.log(1, 'hello')\n")
                    state.saveModule(m); state.studioTarget = m
                }, size = 30.dp)
            }
        }
        item { Node("Scratch", GI.Script, state.studioTarget == null) { state.studioTarget = null } }
        item { Text("Your modules", style = GType.Label, modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp)) }
        if (mine.isEmpty()) item { Text("None yet", style = GType.Label.copy(color = GColor.Low), modifier = Modifier.padding(start = 12.dp)) }
        items(mine, key = { it.id }) { m -> Node(m.name, GI.Script, state.studioTarget?.id == m.id) { state.studioTarget = m } }
        item { Text("Built in", style = GType.Label, modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp)) }
        items(builtIn, key = { it.id }) { m -> Node(m.name, GI.Cube, state.studioTarget?.id == m.id) { state.studioTarget = m } }
    }
}

@Composable
private fun Node(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    val acc = LocalAccent.current.color
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (selected) acc.copy(0.18f) else Color.Transparent)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = if (selected) acc else GColor.Mid)
        Text(label, style = GType.Body.copy(color = if (selected) GColor.Text else GColor.Mid), maxLines = 1)
    }
}

@Composable
private fun OutputPanel(state: AppState) {
    val log by state.engine.log.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    // maxValue is 0 until the text has been laid out, so follow both.
    LaunchedEffect(log, scroll.maxValue) { runCatching { scroll.animateScrollTo(scroll.maxValue) } }
    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SegTabs(listOf("Output", "API"), state.studioOutputTab, { state.studioOutputTab = it }, Modifier.fillMaxWidth())
        if (state.studioOutputTab == 0) {
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(GRadius.Field)).background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(GRadius.Field)).verticalScroll(scroll).padding(10.dp)) {
                Text(log.ifBlank { if (NativeBridge.available) "no output yet, run a snippet" else "native engine not built" }, style = GType.Mono.copy(color = GColor.Mid))
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(Api) { (sig, desc) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(sig, style = GType.Mono.copy(color = LocalAccent.current.color, fontSize = 11.sp))
                        Text(desc, style = GType.Label)
                    }
                    HDivider()
                }
            }
        }
    }
}


private val Api = listOf(
    "ginger.perf.set(key, value)" to "fps_cap, render_scale, quality_tier, budget_ms, thermal_guard, shaders",
    "ginger.perf.get(key)" to "read a governor setting",
    "ginger.stats()" to "fps, frame_ms, p95_ms, resolution_scale, fps_cap, quality_tier, tasks",
    "ginger.on_tick(fn)" to "run fn(dt) every scheduler tick",
    "ginger.off_tick(id)" to "stop a tick callback",
    "task.spawn(fn, ...)" to "cooperative coroutine",
    "task.wait(seconds)" to "yield inside a task",
    "task.delay(seconds, fn)" to "defer work",
    "ginger.log(level, msg)" to "0 debug, 1 info, 2 warn, 3 error",
    "ginger.version" to "preloader version string",
)
