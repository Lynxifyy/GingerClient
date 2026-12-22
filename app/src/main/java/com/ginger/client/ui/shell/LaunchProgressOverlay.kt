package com.ginger.client.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.R
import com.ginger.client.ui.components.BtnKind
import com.ginger.client.ui.components.GButton
import com.ginger.client.ui.theme.GColor
import com.ginger.client.ui.theme.GType
import com.ginger.client.ui.theme.LocalAccent

/** Full-screen launch handoff: outlined mark fills with progress, launch log stays readable. */
@Composable
fun LaunchProgressOverlay(state: AppState) {
    val visible = state.launchState is LaunchState.Running || state.launchState is LaunchState.Failed
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        val activity = LocalView.current.context.findActivity()
        LaunchedEffect(Unit) { activity?.applyImmersive(true) }
        DisposableEffect(Unit) { onDispose { activity?.applyImmersive(state.settings.fullscreen) } }
        val accent = LocalAccent.current.color
        val progress by animateFloatAsState(state.launchProgress.coerceIn(0f, 1f), tween(260), label = "launch-progress")
        val failed = state.launchState is LaunchState.Failed
        var showLog by remember { mutableStateOf(false) }
        BackHandler { if (showLog) showLog = false else if (failed) state.resetLaunch() else state.stopGame() }
        if (showLog) {
            Column(Modifier.fillMaxSize().background(GColor.Bg).padding(18.dp)) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Launch log", style = GType.Title.copy(fontSize = 16.sp))
                    Spacer(Modifier.weight(1f))
                    GButton("Back to loading", { showLog = false }, icon = com.ginger.client.ui.theme.GI.Back, height = 32.dp)
                }
                Spacer(Modifier.height(10.dp))
                LaunchLogPanel(state, Modifier.fillMaxSize())
            }
        } else {
            Column(
                Modifier.fillMaxSize().background(GColor.Bg.copy(0.985f)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .background(accent.copy(0.035f))
                            .border(1.dp, Color.White.copy(0.18f), CircleShape),
                    )
                    Box(Modifier.size(196.dp).border(1.5.dp, Color(0xFFF5A742).copy(0.58f), CircleShape))
                    val mark = painterResource(R.drawable.ginger_mark)
                    Image(
                        mark, null,
                        Modifier.fillMaxSize().padding(28.dp).alpha(0.31f),
                        colorFilter = ColorFilter.tint(Color.White),
                    )
                    Image(
                        mark, null,
                        Modifier.fillMaxSize().padding(28.dp).drawWithContent {
                            clipRect(top = size.height * (1f - progress)) { this@drawWithContent.drawContent() }
                        },
                        colorFilter = ColorFilter.tint(accent),
                    )
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = GType.Title.copy(fontSize = 28.sp, color = Color.White),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    if (failed) "Launch failed" else "Launching Roblox",
                    style = GType.Title.copy(fontSize = 20.sp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (failed) state.lastError ?: "The launch stopped." else state.launchStep.ifBlank { "Preparing" },
                    style = GType.Mid.copy(color = if (failed) GColor.Red else GColor.Mid),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.fillMaxWidth(0.74f).height(4.dp).clip(CircleShape).background(GColor.Border),
                ) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(if (failed) GColor.Red else accent))
                }
                Spacer(Modifier.height(20.dp))
                if (failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GButton("Retry", { state.launch() }, icon = com.ginger.client.ui.theme.GI.Refresh, kind = BtnKind.Primary)
                        GButton("Close", { state.resetLaunch() }, icon = com.ginger.client.ui.theme.GI.Close)
                    }
                } else {
                    Text("Back to cancel", style = GType.Label.copy(color = GColor.Low))
                }
                Spacer(Modifier.height(10.dp))
                GButton("Launch log", { showLog = true }, icon = com.ginger.client.ui.theme.GI.Terminal, kind = BtnKind.Ghost)
            }
        }
    }
}

@Composable
private fun LaunchLogPanel(state: AppState, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(GColor.Card).border(1.dp, GColor.Border, shape).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Launch log", style = GType.Title.copy(fontSize = 14.sp))
            Spacer(Modifier.weight(1f))
            Text("${state.launchLog.size} lines", style = GType.Label.copy(color = GColor.Low))
        }
        Spacer(Modifier.height(10.dp))
        val listState = rememberLazyListState()
        LaunchedEffect(state.launchLog.size) {
            if (state.launchLog.isNotEmpty()) listState.animateScrollToItem(state.launchLog.lastIndex)
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(state.launchLog) { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(line.at, style = GType.Mono.copy(fontSize = 10.sp, color = GColor.Low))
                    Text(
                        "${(line.pct * 100).toInt().coerceIn(0, 100).toString().padStart(3)}%",
                        style = GType.Mono.copy(fontSize = 10.sp, color = if (line.error) GColor.Red else LocalAccent.current.color),
                    )
                    Text(
                        line.text,
                        style = GType.Mono.copy(fontSize = 10.sp, color = if (line.error) GColor.Red else GColor.Mid),
                    )
                }
            }
        }
    }
}
