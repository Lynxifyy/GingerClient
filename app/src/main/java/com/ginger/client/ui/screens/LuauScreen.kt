package com.ginger.client.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ginger.client.data.LuauModule
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*
import com.ginger.client.ui.theme.moduleVisual

@Composable
fun LuauScreen(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var selected by remember { mutableStateOf(state.modules.firstOrNull()?.id) }
    val cats = remember(state.modules) { listOf("All", "Enabled") + state.modules.map { it.category }.distinct() }
    val shown = state.modules.filter { m ->
        (filter == "All" || (filter == "Enabled" && m.id in state.enabledIds) || m.category == filter) &&
            (query.isBlank() || m.name.contains(query, true) || m.description.contains(query, true))
    }
    val current = state.modules.firstOrNull { it.id == selected }

    // A 340 dp side panel next to a weighted list left a phone with a 20 dp grid.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val singlePane = maxWidth < 620.dp
        if (singlePane && current != null) {
            Panel(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconBtn(GI.Back, "Back to modules", { selected = null }, size = 32.dp)
                        SegTabs(listOf("Editor", "Details"), tab, { tab = it }, Modifier.weight(1f))
                    }
                    if (tab == 0) ModuleEditor(state, current, Modifier.weight(1f)) { selected = null }
                    else Details(state, current)
                }
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GField(query, { query = it }, Modifier.weight(1f), "Search modules", GI.Search)
                            GButton("New module", {
                                val m = newModule()
                                state.saveModule(m); selected = m.id; tab = 0
                            }, Modifier.height(38.dp), GI.Plus, BtnKind.Primary)
                        }
                        // Category chips scroll instead of running off the right edge.
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) { cats.forEach { GChip(it, filter == it) { filter = it } } }
                        ModuleGrid(state, shown, selected) { selected = it; tab = 0 }
                    }
                }
                if (!singlePane) SidePanel(340.dp) { EditorPane(state, current, tab, { tab = it }) { selected = null } }
            }
        }
    }
}

@Composable
private fun ModuleGrid(state: AppState, shown: List<LuauModule>, selected: String?, onSelect: (String) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(shown, key = { it.id }) { m ->
            Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val vis = moduleVisual(m.id, m.name, m.category, m.icon, m.color)
                GCard(Modifier.fillMaxWidth().aspectRatio(1.25f), selected = selected == m.id, onClick = { onSelect(m.id) }) {
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            ModuleBadge(vis.icon, vis.color, 34.dp)
                            Column(Modifier.weight(1f)) {
                                Text(m.name, style = GType.Title.copy(fontSize = 13.sp), maxLines = 1)
                                Text(m.category, style = GType.Label.copy(color = vis.color))
                            }
                            if (m.id in state.enabledIds) Tag("On")
                        }
                        Text(m.description.ifBlank { m.source.lineSequence().firstOrNull().orEmpty() }, style = GType.Mid.copy(fontSize = 10.5.sp), maxLines = 3)
                        Spacer(Modifier.weight(1f))
                        Text(m.source.lineSequence().firstOrNull().orEmpty(), style = GType.Mono.copy(fontSize = 9.sp, color = GColor.Low), maxLines = 1)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.name, style = GType.Title.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.weight(1f))
                    GToggle(m.id in state.enabledIds, { state.toggleModule(m.id, it) })
                }
                Text("${m.author} · v${m.version}${if (m.builtIn) "" else " · yours"}", style = GType.Mid, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ColumnScope.EditorPane(state: AppState, current: LuauModule?, tab: Int, onTab: (Int) -> Unit, onClose: () -> Unit) {
    SegTabs(listOf("Editor", "Details"), tab, onTab, Modifier.fillMaxWidth())
    if (current == null) Box(Modifier.weight(1f).fillMaxWidth()) { Watermark(Modifier.align(Alignment.Center), 56.dp) }
    else if (tab == 0) ModuleEditor(state, current, Modifier.weight(1f), onClose)
    else Details(state, current)
}

private fun newModule() = LuauModule(
    id = "user_${System.currentTimeMillis()}", name = "My module", description = "A custom GingerClient module", author = "You",
    category = "Custom", version = "1.0.0", builtIn = false, source = "ginger.log(1, 'hello')\n",
)

/** Edit, run and save one module. Built-ins are read-only; "Duplicate" makes an editable copy. */
@Composable
fun ColumnScope.ModuleEditor(state: AppState, module: LuauModule, modifier: Modifier = Modifier, onDeleted: () -> Unit = {}) {
    var src by remember(module.id, module.source) { mutableStateOf(module.source) }
    val vis = moduleVisual(module.id, module.name, module.category, module.icon, module.color)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        ModuleBadge(vis.icon, vis.color, 30.dp)
        Text("${module.name}.luau", style = GType.Title, modifier = Modifier.weight(1f), maxLines = 1)
        if (module.builtIn) Tag("Built in", false)
    }
    LuauEditor(src, { src = it }, modifier.fillMaxWidth(), readOnly = module.builtIn)
    Text("In-game VM: ${state.gameVmStatus}", style = GType.Mid, maxLines = 2)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GButton("Run", { state.runSnippet(src) }, icon = GI.Play, kind = BtnKind.Primary)
        GButton("Run in game", { state.runInGame(src) }, icon = GI.Play)
        if (module.builtIn) {
            GButton("Duplicate", { state.saveModule(module.copy(id = "user_${System.currentTimeMillis()}", name = "${module.name} copy", builtIn = false, author = "You", source = src)) }, icon = GI.Copy)
        } else {
            GButton("Save", { state.saveModule(module.copy(source = src)) }, icon = GI.Check)
            IconBtn(GI.Trash, "Delete", { state.deleteModule(module.id); onDeleted() }, size = 36.dp)
        }
        IconBtn(GI.Refresh, "Find the game VM", { state.attachGameVm() }, size = 36.dp)
    }
}

@Composable
private fun ColumnScope.Details(state: AppState, m: LuauModule) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumb(m.name, Modifier.size(48.dp), 16)
        Column { Text(m.name, style = GType.Title); Text(m.author, style = GType.Mid) }
    }
    Text(m.description.ifBlank { "No description." }, style = GType.Mid)
    Column {
        InfoRow("Version", m.version)
        InfoRow("Category", m.category)
        InfoRow("Size", "${m.source.length} bytes")
        SettingRow("Status", last = true) { Tag(if (m.id in state.enabledIds) "Enabled" else "Disabled", m.id in state.enabledIds) }
    }
}
