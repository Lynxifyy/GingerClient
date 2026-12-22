package com.ginger.client.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.data.RobloxApi
import com.ginger.client.ui.components.*
import com.ginger.client.ui.theme.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Experience icon from the public thumbnails API, or tinted initials while loading or offline. */
@Composable
fun Thumb(name: String, modifier: Modifier = Modifier, fontSize: Int = 30, placeId: Long? = null, universeId: Long = 0L) {
    val hue = ((name.hashCode() and 0x7fffffff) % 360).toFloat()
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, placeId, universeId) {
        value = when {
            universeId != 0L -> withContext(Dispatchers.IO) { RobloxApi.iconForUniverse(universeId)?.asImageBitmap() }
            placeId != null -> withContext(Dispatchers.IO) { RobloxApi.icon(placeId)?.asImageBitmap() }
            else -> null
        }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color.hsv(hue, 0.28f, 0.20f)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.split(' ').take(2).joinToString("") { it.take(1) }.uppercase(), style = GType.Title.copy(fontSize = fontSize.sp, color = Color.hsv(hue, 0.35f, 0.62f)))
    }
}

@Composable
fun Labeled(label: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(label, style = GType.Label); content() }

@Composable
fun SidePanel(width: Dp, content: @Composable ColumnScope.() -> Unit) =
    Panel(Modifier.width(width).fillMaxHeight()) { Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }

/** Read-only value row used in info panels. */
@Composable
fun InfoRow(label: String, value: String, tint: Color = GColor.Mid, last: Boolean = false) =
    SettingRow(label, last = last) { Text(value, style = GType.Mid.copy(color = tint)) }

/** Luau syntax highlighting. */
class LuauHighlight(private val kw: Color, private val str: Color, private val num: Color, private val com: Color) : VisualTransformation {
    private val keywords = setOf("local", "function", "end", "if", "then", "else", "elseif", "for", "in", "do", "while", "return", "nil", "true", "false", "and", "or", "not", "repeat", "until", "break", "continue")
    private val token = Regex("--[^\n]*|\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)*'|\\b\\d+(?:\\.\\d+)?\\b|\\b[A-Za-z_]\\w*\\b")
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val out = buildAnnotatedString {
            var last = 0
            for (m in token.findAll(s)) {
                append(s.substring(last, m.range.first)); last = m.range.last + 1
                val v = m.value
                val c = when { v.startsWith("--") -> com; v.startsWith("\"") || v.startsWith("'") -> str; v[0].isDigit() -> num; v in keywords -> kw; else -> Color.Unspecified }
                if (c == Color.Unspecified) append(v) else withStyle(SpanStyle(color = c)) { append(v) }
            }
            append(s.substring(last))
        }
        return TransformedText(out, OffsetMapping.Identity)
    }
}

@Composable
fun LuauEditor(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, readOnly: Boolean = false) {
    val hl = remember { LuauHighlight(Color(0xFFD9895B), Color(0xFF8CC98A), Color(0xFFD6B26A), GColor.Low) }
    val shape = RoundedCornerShape(GRadius.Field)
    Box(modifier.clip(shape).background(GColor.Field).border(1.dp, GColor.Border, shape).padding(12.dp)) {
        BasicTextField(
            value, onChange, Modifier.fillMaxSize().verticalScroll(rememberScrollState()), readOnly = readOnly,
            textStyle = GType.Mono, visualTransformation = hl, cursorBrush = SolidColor(LocalAccent.current.color),
        )
    }
}

@Composable
fun rememberHostAccess(host: com.ginger.client.host.RobloxHost): State<com.ginger.client.host.HostAccess> {
    val access = remember(host) { mutableStateOf(host.access()) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // Shizuku's binder was pinged every second even in the background. Poll only while
    // the screen is actually in front of the user.
    LaunchedEffect(host, owner) {
        owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                access.value = host.access()
                delay(1500)
            }
        }
    }
    return access
}

/** Explains what embedded mode still needs and offers the next step. Hidden when it is ready or switched off. */
@Composable
fun HostNotice(state: com.ginger.client.ui.shell.AppState) {
    val access by rememberHostAccess(state.host)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (state.settings.launchMode == "external" || access == com.ginger.client.host.HostAccess.Ready) return
    val (text, action, run) = when (access) {
        com.ginger.client.host.HostAccess.NeedsPermission -> Triple("Allow Ginger in Shizuku to run Roblox inside the app.", "Grant access", { state.host.requestAccess { } })
        else -> if (state.host.shizukuInstalled())
            Triple("Start Shizuku (wireless debugging or root) to run Roblox inside the app.", "Open Shizuku", { state.host.shizukuLaunchIntent()?.let { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit })
        else Triple("Running Roblox inside the app needs Shizuku.", "Get Shizuku", { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://shizuku.rikka.app/download/")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); Unit })
    }
    GCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = GType.Mid)
            Text(if (state.settings.launchMode == "auto") "Until then, Roblox opens as a normal app." else "Embedded only is on, so launch is blocked until this is done.", style = GType.Label.copy(color = GColor.Low))
            GButton(action, { run() }, height = 32.dp)
        }
    }
}
