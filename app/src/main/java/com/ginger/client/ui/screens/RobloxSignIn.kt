package com.ginger.client.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ginger.client.ui.components.GButton
import com.ginger.client.ui.components.Panel
import com.ginger.client.ui.theme.GColor
import com.ginger.client.ui.theme.GType
import kotlinx.coroutines.delay

/**
 * Roblox's own sign-in page in a WebView. The user never types a username into Ginger:
 * Roblox authenticates them, and only then does Ginger read the session cookie.
 * The cookie is handed straight to [onCookie] and never logged.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RobloxSignInDialog(onCookie: (String) -> Unit, onDismiss: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var delivered by remember { mutableStateOf(false) }

    fun readCookie(): String? {
        val raw = CookieManager.getInstance().getCookie("https://www.roblox.com") ?: return null
        return raw.split(';').map { it.trim() }.firstOrNull { it.startsWith(".ROBLOSECURITY=") }
            ?.substringAfter('=')?.takeIf { it.isNotBlank() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Panel(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sign in to Roblox", style = GType.Title)
                        Text("Roblox handles the login. Ginger only receives the session after Roblox accepts it.", style = GType.Label.copy(color = GColor.Low))
                    }
                    GButton("Close", onDismiss, height = 32.dp)
                }
                Spacer(Modifier.height(8.dp))
                AndroidView(
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color.White),
                    factory = { ctx ->
                        // A cookie left over from an earlier session was delivered before the
                        // user typed anything. Start from a clean jar so only the session this
                        // login creates can be read.
                        CookieManager.getInstance().apply { removeAllCookies(null); flush() }
                        WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.WHITE)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (delivered || url == null) return
                                    if (url.contains("/login") || url.contains("newlogin")) return
                                    readCookie()?.let { delivered = true; onCookie(it) }
                                }
                            }
                            loadUrl("https://www.roblox.com/login")
                            web = this
                        }
                    },
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        while (!delivered) {
            delay(700)
            val url = web?.url.orEmpty()
            if (url.contains("/login") || url.contains("newlogin")) continue
            readCookie()?.let { delivered = true; onCookie(it) }
        }
    }
    DisposableEffect(Unit) {
        onDispose { web?.destroy(); web = null }
    }
}
