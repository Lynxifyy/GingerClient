package com.ginger.client.ui.shell

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.BuildConfig
import com.ginger.client.ui.components.*
import com.ginger.client.ui.theme.*

/**
 * macOS-style "About" window. Red closes, yellow collapses the details, green toggles credits.
 * Colors follow macOS dark mode so it reads as a native window sitting on top of the client.
 */
@Composable
fun InfoWindow(visible: Boolean, robloxVersion: String, engineInfo: String, onClose: () -> Unit) {
    var compact by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val rows = listOf(
        "Version" to BuildConfig.VERSION_NAME, "Build" to BuildConfig.VERSION_CODE.toString(), "Channel" to "Stable", "Roblox" to robloxVersion, "Engine" to engineInfo.lineSequence().firstOrNull().orEmpty().take(28),
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}", "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", "ABI" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"),
    )
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(140)), exit = fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(0.4f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
        }
        AnimatedVisibility(
            visible, Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 12.dp),
            enter = fadeIn(tween(140)) + scaleIn(tween(180), 0.96f, TransformOrigin(0f, 1f)),
            exit = fadeOut(tween(100)) + scaleOut(tween(120), 0.97f, TransformOrigin(0f, 1f)),
        ) {
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.width(360.dp).shadow(30.dp, shape).clip(shape).background(Color(0xFF28282A)).border(1.dp, Color.White.copy(0.12f), shape)) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF323235)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Light(Color(0xFFFF5F57)) { onClose() }; Spacer(Modifier.width(8.dp))
                    Light(Color(0xFFFEBC2E)) { compact = !compact }; Spacer(Modifier.width(8.dp))
                    Light(Color(0xFF28C840)) { credits = !credits }
                    Text("About Ginger", style = GType.Label.copy(color = Color.White.copy(0.55f), fontSize = 12.sp), modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    Spacer(Modifier.width(52.dp))
                }
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF1A1A1C)).border(1.dp, Color.White.copy(0.1f), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Icon(GI.Logo, null, Modifier.size(36.dp), tint = LocalAccent.current.color)
                    }
                    Text("Ginger Client", style = GType.Title.copy(fontSize = 17.sp))
                    Text("Version ${BuildConfig.VERSION_NAME}", style = GType.Mid)
                    AnimatedVisibility(!compact) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.White.copy(0.05f))) {
                            rows.forEachIndexed { i, (k, v) ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Text(k, style = GType.Mid.copy(fontSize = 12.sp), modifier = Modifier.weight(1f)); Text(v, style = GType.Body.copy(fontSize = 12.sp))
                                }
                                if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 12.dp).height(1.dp).background(Color.White.copy(0.07f)))
                            }
                        }
                    }
                    AnimatedVisibility(credits) { Text("Jetpack Compose and Dear ImGui.", style = GType.Mid) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GButton("Copy info", { clip.setText(AnnotatedString(rows.joinToString("\n") { "${it.first}: ${it.second}" })) }, icon = GI.Copy, height = 32.dp)
                        GButton("Check for updates", {}, kind = BtnKind.Primary, height = 32.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Light(c: Color, onClick: () -> Unit) =
    Box(Modifier.size(12.dp).background(c, CircleShape).border(0.5.dp, Color.Black.copy(0.2f), CircleShape).clickable(remember { MutableInteractionSource() }, null, onClick = onClick))
