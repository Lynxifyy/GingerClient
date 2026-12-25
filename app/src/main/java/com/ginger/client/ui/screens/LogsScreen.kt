package com.ginger.client.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.core.HostStatus
import com.ginger.client.diag.Diag
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.theme.*

/**
 * Logs without a PC: what the app recorded itself, this process's own logcat,
 * the last crash, and what the native host sees in this process.
 */
@Composable
fun LogsScreen(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    var host by remember { mutableStateOf(HostStatus.json()) }
    val clipboard = LocalClipboardManager.current
    val body = when (tab) {
        0 -> Diag.appLog
        1 -> Diag.deviceLog
        2 -> Diag.crashLog
        else -> host
    }
    val scroll = rememberScrollState()
    LaunchedEffect(body, scroll.maxValue) { runCatching { scroll.animateScrollTo(scroll.maxValue) } }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegTabs(listOf("App", "Device", "Crash", "Host"), tab, { tab = it }, Modifier.weight(1f))
            IconBtn(GI.Refresh, "Refresh host", { host = HostStatus.json() }, size = 34.dp)
            IconBtn(GI.Copy, "Copy all", { clipboard.setText(AnnotatedString(Diag.export())) }, size = 34.dp)
            IconBtn(GI.Download, "Share all", { share(state.appContext, Diag.export()) }, size = 34.dp)
            IconBtn(GI.Close, "Clear", { Diag.clear() }, size = 34.dp)
        }
        Text(
            when (tab) {
                0 -> "in-process ring, written by the app and by native code"
                1 -> Diag.deviceNote
                2 -> if (Diag.crashLog.isBlank()) "no uncaught exception this session" else "last uncaught exception"
                else -> "native host, this process"
            },
            style = GType.Label,
        )
        Panel(Modifier.weight(1f).fillMaxWidth()) {
            Box(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(10.dp),
            ) {
                Text(
                    body.ifBlank { emptyHint(tab) },
                    style = GType.Mono.copy(color = GColor.Mid, fontSize = 11.sp),
                )
            }
        }
    }
}

private fun emptyHint(tab: Int): String = when (tab) {
    0 -> "nothing logged yet"
    1 -> "waiting for logcat"
    2 -> "no crash"
    else -> "{}"
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching {
        context.startActivity(
            Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
