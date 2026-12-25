package com.ginger.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.studio.StudioNode
import com.ginger.client.studio.StudioState
import com.ginger.client.studio.StudioViewport
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.*
import org.json.JSONObject

/**
 * The document Studio: the tree, the 3D view, the inspector, the script editor
 * and Play, all against one document in `studio_core`.
 */
@Composable
fun StudioDocument(state: AppState) {
    val doc = state.studioDoc
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < 780.dp) {
            var pane by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioToolbar(state, doc, compact = true)
                SegTabs(listOf("Tree", "3D", "Props", "Script"), pane, { pane = it }, Modifier.fillMaxWidth())
                Panel(Modifier.weight(1f).fillMaxWidth()) {
                    when (pane) {
                        0 -> StudioTree(doc)
                        1 -> StudioViewport(doc.tree, doc.selectedId, { doc.select(it) })
                        2 -> StudioInspector(doc)
                        else -> StudioScript(doc)
                    }
                }
                if (state.studioPlayLog.isNotBlank()) PlayLog(state, Modifier.height(110.dp))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioToolbar(state, doc, compact = false)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Panel(Modifier.width(230.dp).fillMaxHeight()) { StudioTree(doc) }
                    Panel(Modifier.weight(1f).fillMaxHeight()) {
                        Column(Modifier.fillMaxSize()) {
                            StudioViewport(doc.tree, doc.selectedId, { doc.select(it) }, Modifier.weight(1f))
                            if (state.studioPlayLog.isNotBlank()) PlayLog(state, Modifier.height(130.dp))
                        }
                    }
                    Panel(Modifier.width(300.dp).fillMaxHeight()) {
                        Column(Modifier.fillMaxSize()) {
                            StudioInspector(doc, Modifier.weight(1f))
                            HDivider()
                            StudioScript(doc, Modifier.weight(0.8f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioToolbar(state: AppState, doc: StudioState, compact: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        // Nine actions do not fit a phone: the action strip scrolls, Play stays put.
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(GI.Plus, "New document", { doc.newDocument() }, size = 32.dp)
            IconBtn(GI.Folder, "Open", { doc.loadLocal() }, size = 32.dp)
            IconBtn(GI.Download, "Save", { doc.saveLocal() }, size = 32.dp)
            IconBtn(GI.Refresh, "Refresh", { doc.refresh() }, size = 32.dp)
            GButton("Undo", { doc.undo() }, height = 32.dp)
            GButton("Redo", { doc.redo() }, height = 32.dp)
            GButton("Part", { doc.create("Part", service(doc, "Workspace")) }, icon = GI.Cube, height = 32.dp)
            GButton("Script", { doc.create("Script", service(doc, "ServerScriptService")) }, icon = GI.Luau, height = 32.dp)
            if (!compact) Text(doc.status, style = GType.Label, maxLines = 1)
        }
        if (state.studioPlaying) {
            GButton("Stop", { state.stopStudio() }, icon = GI.Stop, kind = BtnKind.Primary, height = 32.dp)
        } else {
            GButton("Play", { state.playStudio() }, icon = GI.Play, kind = BtnKind.Primary, height = 32.dp)
        }
    }
}

private fun service(doc: StudioState, className: String): Long? {
    val rows = mutableListOf<Pair<StudioNode, Int>>()
    doc.tree?.walk(rows)
    return rows.firstOrNull { it.first.className == className }?.first?.id
}

@Composable
private fun StudioTree(doc: StudioState) {
    val rows = remember(doc.tree) {
        val out = mutableListOf<Pair<StudioNode, Int>>()
        doc.tree?.walk(out)
        out
    }
    if (rows.isEmpty()) {
        Text("Empty document", style = GType.Label, modifier = Modifier.padding(12.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(6.dp)) {
        items(rows.size) { i ->
            val (node, depth) = rows[i]
            val selected = doc.selectedId == node.id
            val accent = LocalAccent.current.color
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .background(if (selected) accent.copy(0.18f) else Color.Transparent)
                    .clickable { doc.select(node.id) }
                    .padding(start = (6 + depth * 12).dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(classIcon(node.className), null, Modifier.size(14.dp), tint = if (selected) accent else GColor.Mid)
                Text(
                    node.name,
                    style = GType.Body.copy(color = if (selected) GColor.Text else GColor.Mid),
                    maxLines = 1,
                )
            }
        }
    }
}

private fun classIcon(className: String): ImageVector = when (className) {
    "Script", "LocalScript", "ModuleScript" -> GI.Luau
    "Part", "SpawnLocation", "MeshPart" -> GI.Cube
    "Workspace", "Players", "Lighting", "Terrain", "ReplicatedStorage", "ServerScriptService", "ServerStorage", "StarterGui", "SoundService" -> GI.Layers
    else -> GI.Cube
}

@Composable
private fun StudioInspector(doc: StudioState, modifier: Modifier = Modifier) {
    val o = remember(doc.selectedJson) { runCatching { JSONObject(doc.selectedJson) }.getOrNull() }
    if (o == null || o.length() == 0) {
        Text("Select an instance", style = GType.Label, modifier = modifier.padding(12.dp))
        return
    }
    val id = o.optLong("id")
    val currentName = o.optString("name")
    var name by remember(id, currentName) { mutableStateOf(currentName) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(o.optString("class"), style = GType.Label)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            GField(name, { name = it }, Modifier.weight(1f), hint = "Name")
            IconBtn(GI.Check, "Rename", { doc.rename(id, name) }, size = 32.dp)
        }
        val props = o.optJSONObject("props") ?: JSONObject()
        props.keys().asSequence().sorted().forEach { key ->
            PropRow(key, props.opt(key)) { doc.set(id, key, it) }
        }
        HDivider()
        GButton("Delete", { doc.delete(id) }, icon = GI.Close)
    }
}

@Composable
private fun PropRow(key: String, value: Any?, onCommit: (String) -> Unit) {
    when (value) {
        is Boolean -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(key, style = GType.Body, modifier = Modifier.weight(1f))
            GToggle(value, { onCommit(if (it) "true" else "false") })
        }
        is Number -> ScalarProp(key, value.toString(), mono = true, onCommit)
        is String -> ScalarProp(key, value, mono = false, onCommit) { JSONObject.quote(it) }
        is JSONObject -> {
            val x = value.optDouble("x", Double.NaN)
            val y = value.optDouble("y", Double.NaN)
            val z = value.optDouble("z", Double.NaN)
            if (!x.isNaN() && !y.isNaN() && !z.isNaN()) VectorProp(key, x, y, z, onCommit) else ReadOnlyProp(key, value.toString())
        }
        else -> ReadOnlyProp(key, value?.toString() ?: "nil")
    }
}

@Composable
private fun ScalarProp(key: String, initial: String, mono: Boolean, onCommit: (String) -> Unit, encode: (String) -> String = { it }) {
    var text by remember(key, initial) { mutableStateOf(initial) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(key, style = GType.Label, modifier = Modifier.width(86.dp), maxLines = 1)
        GField(text, { text = it }, Modifier.weight(1f), hint = key, mono = mono)
        IconBtn(GI.Check, "Set $key", { onCommit(encode(text)) }, size = 30.dp)
    }
}

@Composable
private fun VectorProp(key: String, x: Double, y: Double, z: Double, onCommit: (String) -> Unit) {
    var xs by remember(key, x) { mutableStateOf(x.toString()) }
    var ys by remember(key, y) { mutableStateOf(y.toString()) }
    var zs by remember(key, z) { mutableStateOf(z.toString()) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(key, style = GType.Label)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            GField(xs, { xs = it }, Modifier.weight(1f), hint = "X", mono = true)
            GField(ys, { ys = it }, Modifier.weight(1f), hint = "Y", mono = true)
            GField(zs, { zs = it }, Modifier.weight(1f), hint = "Z", mono = true)
            IconBtn(GI.Check, "Set $key", {
                onCommit("""{"x":${xs.toDoubleOrNull() ?: 0.0},"y":${ys.toDoubleOrNull() ?: 0.0},"z":${zs.toDoubleOrNull() ?: 0.0}}""")
            }, size = 30.dp)
        }
    }
}

@Composable
private fun ReadOnlyProp(key: String, value: String) {
    Row {
        Text(key, style = GType.Label, modifier = Modifier.width(86.dp), maxLines = 1)
        Text(value, style = GType.Mono.copy(color = GColor.Mid, fontSize = 11.sp), maxLines = 2)
    }
}

@Composable
private fun StudioScript(doc: StudioState, modifier: Modifier = Modifier) {
    val o = remember(doc.selectedJson) { runCatching { JSONObject(doc.selectedJson) }.getOrNull() }
    val cls = o?.optString("class").orEmpty()
    val isScript = cls == "Script" || cls == "LocalScript" || cls == "ModuleScript"
    if (o == null || !isScript) {
        Text("Select a Script, LocalScript or ModuleScript", style = GType.Label, modifier = modifier.padding(12.dp))
        return
    }
    val id = o.optLong("id")
    val source = o.optString("source")
    var draft by remember(id, source) { mutableStateOf(source) }
    Column(modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$cls · ${o.optString("name")}", style = GType.Label, modifier = Modifier.weight(1f), maxLines = 1)
            GButton("Save", { doc.set(id, "Source", JSONObject.quote(draft)) }, icon = GI.Check, height = 30.dp)
        }
        LuauEditor(draft, { draft = it }, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun PlayLog(state: AppState, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(state.studioPlayLog, scroll.maxValue) { runCatching { scroll.animateScrollTo(scroll.maxValue) } }
    Box(
        modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(GRadius.Field))
            .background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(GRadius.Field))
            .verticalScroll(scroll).padding(8.dp),
    ) {
        Text(state.studioPlayLog, style = GType.Mono.copy(color = GColor.Mid, fontSize = 11.sp))
    }
}
