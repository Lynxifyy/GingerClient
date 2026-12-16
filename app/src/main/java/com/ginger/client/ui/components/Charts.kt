package com.ginger.client.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.ginger.client.ui.theme.Ginger

@Composable
fun FrameGraph(
    samples: FloatArray,
    targetMs: Float,
    modifier: Modifier = Modifier,
    maxMs: Float = 40f,
) {
    val c = Ginger.colors
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val top = 4.dp.toPx()
        val bottom = h - 4.dp.toPx()
        val usable = (bottom - top).coerceAtLeast(1f)
        val cap = maxMs.coerceAtLeast(1f)

        // Horizontal guide lines.
        for (i in 1..3) {
            val y = top + usable * i / 4f
            drawLine(c.stroke.copy(alpha = 0.5f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }

        // Target frame-time line.
        val ty = bottom - (targetMs / cap).coerceIn(0f, 1f) * usable
        drawLine(
            c.mint.copy(alpha = 0.7f),
            Offset(0f, ty),
            Offset(w, ty),
            strokeWidth = 1.5f,
        )

        if (samples.isEmpty()) return@Canvas
        val n = samples.size
        val step = if (n > 1) w / (n - 1).toFloat() else w
        val line = Path()
        val area = Path()
        var firstX = 0f
        samples.forEachIndexed { i, raw ->
            val v = raw.coerceIn(0f, cap)
            val x = i * step
            val y = bottom - (v / cap) * usable
            if (i == 0) {
                line.moveTo(x, y)
                area.moveTo(x, bottom)
                area.lineTo(x, y)
                firstX = x
            } else {
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
            if (i == n - 1) area.lineTo(x, bottom)
        }
        area.lineTo(firstX, bottom)
        area.close()

        drawPath(
            path = area,
            brush = Brush.verticalGradient(
                listOf(c.accent.copy(alpha = 0.28f), Color.Transparent),
                startY = top,
                endY = bottom,
            ),
        )
        drawPath(
            path = line,
            brush = Brush.horizontalGradient(listOf(c.accentDeep, c.accent, c.accentSoft)),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
fun Sparkline(samples: FloatArray, modifier: Modifier = Modifier, color: Color? = null) {
    val c = Ginger.colors
    Canvas(modifier) {
        if (samples.size < 2) return@Canvas
        val max = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val step = size.width / (samples.size - 1).toFloat()
        val path = Path()
        samples.forEachIndexed { i, v ->
            val x = i * step
            val y = size.height - (v / max).coerceIn(0f, 1f) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color ?: c.accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun HeroOrb(progress: Float, modifier: Modifier = Modifier) {
    val c = Ginger.colors
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (Ginger.motion.reduce) 40000 else 9000, easing = LinearEasing),
        ),
        label = "spin",
    )
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(c.accent.copy(alpha = 0.30f), c.accentDeep.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = r,
                ),
                radius = r,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = c.strokeStrong,
                radius = r * 0.86f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(c.accent, c.mint, c.violet, c.accent)),
                startAngle = spin,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.86f, cy - r * 0.86f),
                size = Size(r * 1.72f, r * 1.72f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = c.accent,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(cx - r * 0.70f, cy - r * 0.70f),
                size = Size(r * 1.40f, r * 1.40f),
                style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.9f), c.accent.copy(alpha = 0.4f), Color.Transparent),
                    center = Offset(cx - r * 0.15f, cy - r * 0.2f),
                    radius = r * 0.35f,
                ),
                radius = r * 0.32f,
                center = Offset(cx - r * 0.15f, cy - r * 0.2f),
            )
        }
    }
}
