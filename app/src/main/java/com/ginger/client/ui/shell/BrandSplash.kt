package com.ginger.client.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.ui.components.GingerMark
import com.ginger.client.ui.theme.GColor
import com.ginger.client.ui.theme.GType
import com.ginger.client.ui.theme.LocalAccent
import kotlinx.coroutines.delay

/** In-app brand splash. The platform splash covers process start; this covers the first frame. */
@Composable
fun BrandSplash() {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(850); visible = false }
    AnimatedVisibility(visible, exit = fadeOut(tween(320))) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Color(0xFF2A1B12), GColor.Bg, Color(0xFF08090B)), radius = 1400f)
            ),
            contentAlignment = Alignment.Center,
        ) {
            val pulse by rememberInfiniteTransition(label = "splash").animateFloat(
                0.92f, 1.04f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "pulse",
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GingerMark(92.dp, Modifier.rotate(pulse * 2f - 2f))
                Text("GingerClient", style = GType.Title.copy(fontSize = 24.sp, color = GColor.Text))
                Text("low-end first", style = GType.Mid.copy(fontSize = 12.sp, color = LocalAccent.current.color))
                Spacer(Modifier.height(8.dp))
                CircularProgressIndicator(Modifier.size(18.dp), color = LocalAccent.current.color, strokeWidth = 2.dp)
            }
        }
    }
}
