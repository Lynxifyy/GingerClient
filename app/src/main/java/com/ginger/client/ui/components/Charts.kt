package com.ginger.client.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.ginger.client.ui.theme.GColor
import com.ginger.client.ui.theme.LocalAccent

/** Frame-time history. One line, faint area, one dashed-looking target rule. Nothing decorative. */
@Composable
fun FrameGraph(samples: FloatArray, targetMs: Float, modifier: Modifier = Modifier, maxMs: Float = 40f) {
    val accent = LocalAccent.current.color
    Canvas(modifier) {
        val w = size.width; val top = 4.dp.toPx(); val bottom = size.height - 4.dp.toPx()
        val usable = (bottom - top).coerceAtLeast(1f)
        for (i in 1..3) { val y = top + usable * i / 4f; drawLine(GColor.Border, Offset(0f, y), Offset(w, y), 1f) }
        val ty = bottom - (targetMs / maxMs).coerceIn(0f, 1f) * usable
        drawLine(GColor.Green.copy(alpha = 0.7f), Offset(0f, ty), Offset(w, ty), 1.5f)
        if (samples.size < 2) return@Canvas
        val step = w / (samples.size - 1).toFloat()
        val line = Path(); val area = Path()
        samples.forEachIndexed { i, v ->
            val x = i * step; val y = bottom - (v / maxMs).coerceIn(0f, 1f) * usable
            if (i == 0) { line.moveTo(x, y); area.moveTo(x, bottom); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }
        }
        area.lineTo(w, bottom); area.close()
        drawPath(area, Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent), startY = top, endY = bottom))
        drawPath(line, accent, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
