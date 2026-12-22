package com.ginger.client.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ginger.client.host.HostState
import com.ginger.client.host.RobloxHost
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*

/** Full-bleed page that shows the Roblox virtual display and forwards touch into it. */
@Composable
fun GameScreen(state: AppState) {
    val host = state.host
    val hs by host.state.collectAsStateWithLifecycle()
    val stats by state.engine.stats.collectAsStateWithLifecycle()
    val aspect = if (host.displayHeight > 0) host.displayWidth.toFloat() / host.displayHeight else 16f / 9f
    var bar by remember { mutableStateOf(true) }

    // The native governor and the Luau modules write into these stats; the host follows them
    // so "quality tier" and "shaders off" are real during a session instead of a label.
    LaunchedEffect(hs, stats.shaders, stats.sharpen) {
        if (hs is HostState.Running) { host.setShaders(stats.shaders); host.setSharpen(stats.sharpen) }
    }
    LaunchedEffect(hs, stats.resolutionScale) {
        if (hs is HostState.Running) host.setRenderScale(stats.resolutionScale)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { GameSurface(it, host) },
            modifier = Modifier.align(Alignment.Center).aspectRatio(aspect),
            // The display does not exist when the page is first composed, so the surface
            // buffer size has to follow it afterwards.
            update = { view -> view.syncBufferSize() },
        )
        when (val s = hs) {
            is HostState.Starting -> Overlay(s.step)
            is HostState.Failed -> Overlay("Embedded launch failed: ${s.reason}")
            HostState.Ended -> Overlay("Roblox closed")
            HostState.Idle -> Overlay("No session")
            HostState.Running -> {}
        }
        // Floating controls. Collapsed to a single button so they never cover the game.
        Row(
            Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)
                .background(GColor.Surface.copy(alpha = 0.88f), RoundedCornerShape(12.dp)).border(1.dp, GColor.Border, RoundedCornerShape(12.dp)).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(GI.Logo, "Ginger", { bar = !bar }, size = 34.dp)
            if (bar) {
                IconBtn(GI.Back, "Back to launcher", { state.go(Tab.Launch) }, size = 34.dp)
                IconBtn(GI.Cursor, "Android back", { host.sendKey(KeyEvent.KEYCODE_BACK) }, size = 34.dp)
                Text("${stats.fps.toInt()} fps", style = GType.Label.copy(color = GColor.Text), modifier = Modifier.padding(horizontal = 8.dp))
                IconBtn(GI.Stop, "Stop Roblox", { state.stopGame() }, size = 34.dp)
            }
        }
    }
}

@Composable
private fun BoxScope.Overlay(text: String) {
    Box(Modifier.align(Alignment.Center).background(GColor.Surface.copy(alpha = 0.92f), RoundedCornerShape(12.dp)).border(1.dp, GColor.Border, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(text, style = GType.Body)
    }
}

/**
 * The SurfaceView whose Surface the virtual display draws into. Its buffer is fixed at the
 * display size so Android scales it to whatever the layout gives it, and touch coordinates
 * are mapped back to display pixels.
 */
@SuppressLint("ViewConstructor")
private class GameSurface(context: Context, private val host: RobloxHost) : SurfaceView(context), SurfaceHolder.Callback {
    private var fixedWidth = 0
    private var fixedHeight = 0

    init {
        holder.setFormat(PixelFormat.RGBA_8888)
        syncBufferSize()
        holder.addCallback(this)
        isFocusable = false
    }

    /**
     * Matches the surface buffer to the virtual display so the frame is not resampled twice.
     * The display usually does not exist yet when the page is composed, hence the update hook.
     */
    fun syncBufferSize() {
        val w = host.displayWidth
        val h = host.displayHeight
        if (w <= 0 || h <= 0 || (w == fixedWidth && h == fixedHeight)) return
        fixedWidth = w
        fixedHeight = h
        runCatching { holder.setFixedSize(w, h) }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = host.attachSurface(holder.surface)
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = host.attachSurface(holder.surface)
    override fun surfaceDestroyed(holder: SurfaceHolder) = host.attachSurface(null)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        host.sendTouch(event, width, height)
        return true
    }
}
