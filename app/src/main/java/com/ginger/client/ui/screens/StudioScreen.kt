package com.ginger.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.data.LuauModule
import com.ginger.client.ui.components.GingerButton
import com.ginger.client.ui.components.GlassCard
import com.ginger.client.ui.components.Pill
import com.ginger.client.ui.components.SectionHeader
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.Ginger

private const val SNIPPET_DEFAULT = "ginger.log(1, 'hello from studio')\nprint(ginger.stats())"

@Composable
fun StudioScreen(state: AppState, tablet: Boolean) {
    val log by state.engine.log.collectAsStateWithLifecycle()
    var snippet by remember { mutableStateOf(SNIPPET_DEFAULT) }
    val consoleScroll = rememberScrollState()

    LaunchedEffect(log) {
        runCatching { consoleScroll.animateScrollTo(consoleScroll.maxValue) }
    }

    val console: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.mint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Terminal, contentDescription = null, tint = Ginger.colors.mint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Console", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                Pill("${log.lines().count { it.isNotBlank() }} lines", Ginger.colors.mint)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ginger.colors.backgroundDeep)
                    .border(1.dp, Ginger.colors.stroke, RoundedCornerShape(14.dp))
                    .verticalScroll(consoleScroll)
                    .padding(12.dp),
            ) {
                Text(
                    log.ifBlank { "no output yet — run a snippet below" },
                    color = Ginger.colors.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = snippet,
                    onValueChange = { snippet = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        color = Ginger.colors.textPrimary,
                        fontSize = 12.sp,
                    ),
                    cursorBrush = SolidColor(Ginger.colors.accent),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ginger.colors.surfaceRaised)
                        .border(1.dp, Ginger.colors.stroke, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                )
                Spacer(Modifier.width(10.dp))
                GingerButton("Run", { state.runSnippet(snippet) }, icon = Icons.Filled.PlayArrow)
            }
        }
    }

    val api: @Composable () -> Unit = {
        GlassCard(glow = Ginger.colors.violet) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Code, contentDescription = null, tint = Ginger.colors.violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("ginger API", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(10.dp))
            ApiRow("ginger.perf.set(key, value)", "fps_cap · render_scale · quality_tier · budget_ms · thermal_guard · shaders")
            ApiRow("ginger.perf.get(key)", "read a governor setting")
            ApiRow("ginger.stats()", "fps · frame_ms · p95_ms · resolution_scale · fps_cap · quality_tier · tasks")
            ApiRow("ginger.on_tick(fn)", "run fn(dt) every scheduler tick")
            ApiRow("ginger.off_tick(id)", "stop a tick callback")
            ApiRow("task.spawn(fn, ...)", "cooperative coroutine")
            ApiRow("task.wait(seconds)", "yield inside a task")
            ApiRow("task.delay(seconds, fn)", "defer work")
            ApiRow("ginger.log(level, msg)", "0 debug · 1 info · 2 warn · 3 error")
            ApiRow("ginger.version", "preloader version string")
        }
    }

    val userModules: @Composable () -> Unit = {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your modules", color = Ginger.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                GingerButton("New", {
                    state.editing = LuauModule(
                        id = "user_${System.currentTimeMillis()}",
                        name = "My module",
                        description = "A custom GingerClient module",
                        author = "You",
                        category = "Custom",
                        version = "1.0.0",
                        builtIn = false,
                        source = "ginger.log(1, 'hello')\n",
                    )
                }, icon = Icons.Filled.Add, variant = com.ginger.client.ui.components.ButtonVariant.Soft)
            }
            Spacer(Modifier.height(8.dp))
            val mine = state.modules.filter { !it.builtIn }
            if (mine.isEmpty()) {
                Text("No custom modules yet. Create one and it appears in Modules.", color = Ginger.colors.textMuted, fontSize = 12.sp)
            } else {
                mine.forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, color = Ginger.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(m.description, color = Ginger.colors.textMuted, fontSize = 11.sp, maxLines = 1)
                        }
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Edit",
                            tint = Ginger.colors.accent,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { state.editing = m },
                        )
                        Spacer(Modifier.width(14.dp))
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete",
                            tint = Ginger.colors.danger,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { state.deleteModule(m.id) },
                        )
                    }
                }
            }
        }
    }

    if (tablet) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1.15f).verticalScroll(rememberScrollState())) {
                SectionHeader(eyebrow = "Author", title = "Studio", subtitle = "Write, run and ship Luau modules.")
                Spacer(Modifier.height(16.dp))
                console()
                Spacer(Modifier.height(16.dp))
                userModules()
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                api()
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            SectionHeader(eyebrow = "Author", title = "Studio", subtitle = "Write, run and ship Luau modules.")
            Spacer(Modifier.height(16.dp))
            console()
            Spacer(Modifier.height(16.dp))
            api()
            Spacer(Modifier.height(16.dp))
            userModules()
            Spacer(Modifier.height(20.dp))
        }
    }

    state.editing?.let { module ->
        ModuleEditorDialog(state, module, onDismiss = { state.editing = null })
    }
}

@Composable
private fun ApiRow(signature: String, hint: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(signature, color = Ginger.colors.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Text(hint, color = Ginger.colors.textMuted, fontSize = 10.sp)
    }
}
