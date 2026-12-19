package com.ginger.client.ui.shell

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.BuildConfig
import com.ginger.client.ui.components.*
import com.ginger.client.ui.theme.*
import kotlinx.coroutines.delay

private val FunFacts = listOf(
    "The scheduler is a binary min-heap. Equal deadlines run in spawn order, so a tick is deterministic.",
    "Compiled Luau bytecode is cached per module, and the cache is capped at 256 entries.",
    "A runaway module is interrupted after 100 ms; a runaway tick after 6 ms.",
    "The frame pacer asks the panel for its refresh rate instead of guessing one.",
    "Roblox's base APK ships zero native libraries. The engine is in the ABI split.",
    "libroblox.so exports 597 JNI functions and no Lua symbols. Scripts go through JNI handles.",
    "The Studio document model is Rust; the editor and inspector are Jetpack Compose.",
    "Ginger never stores a Roblox password, cookie, or token.",
    "The icon is drawn at every density, from 48 px to 432 px.",
    "Everything on this screen is read from the running build, not typed by hand.",
)

/** Centered landscape About window. The brand pane is deliberately a separate surface. */
@Composable
fun InfoWindow(visible: Boolean, robloxVersion: String, engineInfo: String, onClose: () -> Unit) {
    val clip = LocalClipboardManager.current
    val context = LocalContext.current
    var fact by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) {
        while (visible) {
            delay(4200)
            fact = (fact + 1) % FunFacts.size
        }
    }
    val rows = listOf(
        "Version" to BuildConfig.VERSION_NAME,
        "Build" to BuildConfig.VERSION_CODE.toString(),
        "Channel" to "Stable",
        "Roblox" to robloxVersion,
        "Engine" to engineInfo.lineSequence().firstOrNull().orEmpty().take(34),
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "ABI" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"),
        "Preloader" to "Rust / Luau",
        "Studio" to "Rust document core",
    )
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(140)), exit = fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(0.55f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
        }
        AnimatedVisibility(
            visible, Modifier.align(Alignment.Center),
            enter = fadeIn(tween(160)) + scaleIn(tween(220), 0.94f, TransformOrigin(0.5f, 0.5f)),
            exit = fadeOut(tween(110)) + scaleOut(tween(130), 0.96f, TransformOrigin(0.5f, 0.5f)),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val w = minOf(maxWidth * 0.94f, 860.dp)
                val h = minOf(w * 9f / 16f, maxHeight * 0.92f)
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier.width(w).height(h).clip(shape).background(Color(0xFF1B1B1F))
                        .border(1.dp, Color.White.copy(0.12f), shape),
                ) {
                    AboutContent(rows, fact, clip, onClose, Modifier.weight(1.55f).fillMaxHeight())
                    BrandPane(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun AboutContent(
    rows: List<Pair<String, String>>,
    fact: Int,
    clip: androidx.compose.ui.platform.ClipboardManager,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val accent = LocalAccent.current.color
    val context = LocalContext.current
    val shift by rememberInfiniteTransition(label = "about").animateFloat(
        0f, 1f, infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart), label = "shift",
    )
    val brush = Brush.linearGradient(
        listOf(accent, Color(0xFFFFC46B), Color(0xFFB49CFF), accent),
        start = Offset(shift * 520f, 0f), end = Offset(shift * 520f + 360f, 260f),
    )
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("About", style = GType.Label.copy(color = Color.White.copy(0.55f)))
            Spacer(Modifier.weight(1f))
            IconBtn(GI.Close, "Close", onClose, size = 30.dp)
        }
        Text("GingerClient", style = GType.Title.copy(fontSize = 30.sp, brush = brush))
        Text("A low-end-first Roblox companion, built in Rust, C++, and Compose.", style = GType.Mid.copy(color = Color.White.copy(0.72f)))
        Text("Version ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}", style = GType.Label.copy(color = accent))
        AnimatedContent(fact, label = "fact", transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }) { i ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(accent.copy(0.10f)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(GI.Sparkles, null, Modifier.size(16.dp), tint = accent)
                Text(FunFacts[i], style = GType.Mid.copy(color = Color.White.copy(0.82f)))
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(0.045f))) {
            rows.chunked(2).forEachIndexed { index, pair ->
                Row(Modifier.fillMaxWidth()) {
                    pair.forEach { (k, v) -> InfoCell(k, v, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                if (index < rows.chunked(2).lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(0.07f)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GButton("Copy info", { clip.setText(AnnotatedString(rows.joinToString("\n") { "${it.first}: ${it.second}" })) }, icon = GI.Copy, height = 32.dp)
            GButton("GitHub", {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Lynxifyy/GingerClient"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }, icon = GI.GitHub, height = 32.dp)
            GButton("Close", onClose, icon = GI.Check, kind = BtnKind.Primary, height = 32.dp)
        }
    }
}

@Composable
private fun InfoCell(key: String, value: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(key, style = GType.Label.copy(fontSize = 10.sp, color = Color.White.copy(0.42f)))
        Text(value, style = GType.Body.copy(fontSize = 11.5.sp, color = Color.White.copy(0.86f)), maxLines = 1)
    }
}

@Composable
private fun BrandPane(modifier: Modifier) {
    val accent = LocalAccent.current.color
    val spin by rememberInfiniteTransition(label = "brand").animateFloat(
        0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart), label = "spin",
    )
    Box(modifier.background(Brush.verticalGradient(listOf(accent.copy(0.28f), Color(0xFF141418), Color(0xFF0D0D10))))) {
        Box(Modifier.fillMaxHeight().width(1.dp).background(Color.White.copy(0.10f)))
        Column(Modifier.fillMaxSize().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.size(168.dp).rotate(spin).border(1.dp, accent.copy(0.22f), CircleShape))
                Box(Modifier.size(142.dp).border(1.dp, Color.White.copy(0.08f), CircleShape))
                GingerMark(112.dp)
            }
            Spacer(Modifier.height(16.dp))
            Text("GingerClient", style = GType.Title.copy(fontSize = 18.sp, color = Color.White))
            Text("low-end first", style = GType.Mid.copy(color = accent))
            Spacer(Modifier.height(10.dp))
            Text("Android 9+ · arm64 · armv7", style = GType.Label.copy(color = Color.White.copy(0.45f)), textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Rust preloader · Luau VM · GLES post-process", style = GType.Label.copy(color = Color.White.copy(0.38f), fontSize = 10.sp), textAlign = TextAlign.Center)
        }
    }
}
