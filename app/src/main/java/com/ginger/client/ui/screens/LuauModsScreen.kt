package com.ginger.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ginger.client.data.LuauModule
import com.ginger.client.ui.components.GingerButton
import com.ginger.client.ui.components.GingerChip
import com.ginger.client.ui.components.GingerSwitch
import com.ginger.client.ui.components.GlassCard
import com.ginger.client.ui.components.Pill
import com.ginger.client.ui.components.SectionHeader
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.Ginger

private val categories = listOf("All", "Performance", "Visual", "Utility", "World", "Custom")

@Composable
fun LuauModsScreen(state: AppState, tablet: Boolean) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }

    val filtered = state.modules.filter { m ->
        (category == "All" || m.category.equals(category, ignoreCase = true) || (category == "Custom" && !m.builtIn)) &&
            (query.isBlank() || m.name.contains(query, ignoreCase = true) || m.description.contains(query, ignoreCase = true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = if (tablet) 24.dp else 20.dp, vertical = 8.dp)) {
        SectionHeader(
            eyebrow = "Luau runtime",
            title = "Modules",
            subtitle = "${state.modules.size} modules · ${state.enabledIds.size} enabled",
            trailing = {
                GingerButton("New", {
                    state.editing = LuauModule(
                        id = "user_${System.currentTimeMillis()}",
                        name = "My module",
                        description = "A custom GingerClient module",
                        author = "You",
                        category = "Custom",
                        version = "1.0.0",
                        builtIn = false,
                        source = DEFAULT_SOURCE,
                    )
                }, icon = Icons.Filled.Add, variant = com.ginger.client.ui.components.ButtonVariant.Soft)
            },
        )
        Spacer(Modifier.height(14.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Ginger.colors.surfaceRaised.copy(alpha = 0.8f))
                .border(1.dp, Ginger.colors.stroke, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = Ginger.colors.textMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = Ginger.colors.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(Ginger.colors.accent),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Search modules", color = Ginger.colors.textMuted, fontSize = 14.sp)
                    inner()
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.forEach { cat ->
                GingerChip(cat, category == cat, { category = cat })
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (tablet) 300.dp else 280.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(filtered, key = { it.id }) { module ->
                ModuleCard(
                    module = module,
                    enabled = module.id in state.enabledIds,
                    onToggle = { state.toggleModule(module.id, it) },
                    onEdit = { state.editing = module },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    state.editing?.let { module ->
        ModuleEditorDialog(state, module, onDismiss = { state.editing = null })
    }
}

@Composable
private fun ModuleCard(module: LuauModule, enabled: Boolean, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    GlassCard(glow = if (enabled) Ginger.colors.accent else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (enabled) Brush.linearGradient(listOf(Ginger.colors.accent, Ginger.colors.accentDeep))
                        else Brush.linearGradient(listOf(Ginger.colors.surfaceRaised, Ginger.colors.surface))
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Code,
                    contentDescription = null,
                    tint = if (enabled) Color(0xFF1A120A) else Ginger.colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(module.name, color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("${module.author} · v${module.version}", color = Ginger.colors.textMuted, fontSize = 10.sp)
            }
            GingerSwitch(enabled, onToggle)
        }
        Spacer(Modifier.height(10.dp))
        Text(module.description, color = Ginger.colors.textSecondary, fontSize = 12.sp, maxLines = 2)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(module.category.uppercase(), if (module.builtIn) Ginger.colors.violet else Ginger.colors.mint)
            if (module.builtIn) {
                Spacer(Modifier.width(6.dp))
                Pill("BUILT-IN", Ginger.colors.textMuted)
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit", tint = Ginger.colors.accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("Edit", color = Ginger.colors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun ModuleEditorDialog(state: AppState, original: LuauModule, onDismiss: () -> Unit) {
    var name by remember(original.id) { mutableStateOf(original.name) }
    var description by remember(original.id) { mutableStateOf(original.description) }
    var source by remember(original.id) { mutableStateOf(original.source) }
    var category by remember(original.id) { mutableStateOf(original.category) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.verticalGradient(listOf(Ginger.colors.surfaceRaised, Ginger.colors.surface)))
                    .border(1.dp, Ginger.colors.strokeStrong, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Edit module", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Black, fontSize = 20.sp)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Ginger.colors.textSecondary)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Field("NAME", name) { name = it }
                Spacer(Modifier.height(8.dp))
                Field("DESCRIPTION", description) { description = it }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Performance", "Visual", "Utility", "World", "Custom").forEach { c ->
                        GingerChip(c, category == c, { category = c })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("SOURCE", color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Ginger.colors.backgroundDeep)
                        .border(1.dp, Ginger.colors.stroke, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                ) {
                    BasicTextField(
                        value = source,
                        onValueChange = { source = it },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Ginger.colors.textPrimary,
                        ),
                        cursorBrush = SolidColor(Ginger.colors.accent),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GingerButton("Run", {
                        state.runSnippet(source)
                    }, Modifier.weight(1f), Icons.Filled.PlayArrow, variant = com.ginger.client.ui.components.ButtonVariant.Soft)
                    if (!original.builtIn) {
                        GingerButton("Delete", {
                            state.deleteModule(original.id)
                            onDismiss()
                        }, icon = Icons.Filled.Delete, variant = com.ginger.client.ui.components.ButtonVariant.Ghost)
                    }
                    GingerButton("Save", {
                        state.saveModule(original.copy(name = name, description = description, category = category, source = source))
                        onDismiss()
                    }, Modifier.weight(1f), Icons.Filled.Save)
                }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Column {
        Text(label, color = Ginger.colors.textMuted, fontSize = 10.sp, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Ginger.colors.textPrimary, fontSize = 14.sp),
            cursorBrush = SolidColor(Ginger.colors.accent),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Ginger.colors.backgroundDeep)
                .border(1.dp, Ginger.colors.stroke, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

private const val DEFAULT_SOURCE = """-- GingerClient module
-- The `ginger` API is available inside every module.

ginger.log(1, "module loaded")

ginger.on_tick(function(dt)
    -- runs every scheduler tick
end)

-- Performance controls
-- ginger.perf.set("fps_cap", 120)
-- ginger.perf.set("resolution_scale", 0.85)
"""
