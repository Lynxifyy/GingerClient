package com.ginger.client.ui.shell

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ginger.client.R
import kotlinx.coroutines.delay

/**
 * The first-frame brand surface. It deliberately uses the same mark language
 * as the launch overlay: a mostly transparent icon with a white/orange rim,
 * and colour returning from the bottom as progress advances.
 */
@Composable
fun BrandSplash(fullscreen: Boolean) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(850); visible = false }
    val activity = LocalView.current.context.findActivity()
    LaunchedEffect(Unit) { activity?.applyImmersive(true) }
    DisposableEffect(Unit) { onDispose { activity?.applyImmersive(fullscreen) } }
    var target by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { target = 1f }
    val fill by animateFloatAsState(target, tween(850, easing = LinearEasing), label = "brand-fill")
    if (!visible) return
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF1A120D), Color(0xFF0B0C10), Color(0xFF08090B)), radius = 1400f)
        ),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(0.18f), CircleShape))
            Box(Modifier.size(176.dp).border(1.5.dp, Color(0xFFF5A742).copy(0.58f), CircleShape))
            val mark = painterResource(R.drawable.ginger_mark)
            Image(
                mark, null,
                Modifier.fillMaxSize().padding(30.dp).alpha(0.31f),
                colorFilter = ColorFilter.tint(Color.White),
            )
            Image(
                mark, null,
                Modifier.fillMaxSize().padding(30.dp).drawWithContent {
                    clipRect(top = size.height * (1f - fill)) { this@drawWithContent.drawContent() }
                },
                colorFilter = ColorFilter.tint(Color(0xFFF5A742)),
            )
        }
    }
}
