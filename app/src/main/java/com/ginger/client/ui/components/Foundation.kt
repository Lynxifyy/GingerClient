package com.ginger.client.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.ui.theme.Ginger

@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Ginger.colors
    val reduce = Ginger.motion.reduce
    val transition = rememberInfiniteTransition(label = "aurora")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reduce) 40000 else 22000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift",
    )
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(c.background, c.backgroundDeep)))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r1 = size.minDimension * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.accent.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(w * (0.16f + 0.10f * drift), h * 0.10f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(w * (0.16f + 0.10f * drift), h * 0.10f),
            )
            val r2 = size.minDimension * 0.7f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.violet.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * (0.86f - 0.08f * drift), h * 0.42f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(w * (0.86f - 0.08f * drift), h * 0.42f),
            )
            val r3 = size.minDimension * 0.9f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.mint.copy(alpha = 0.07f), Color.Transparent),
                    center = Offset(w * 0.5f, h * (1.02f - 0.05f * drift)),
                    radius = r3,
                ),
                radius = r3,
                center = Offset(w * 0.5f, h * (1.02f - 0.05f * drift)),
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    glow: Color? = null,
    corner: Int = 26,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ginger.colors
    val shape = RoundedCornerShape(corner.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(c.surfaceRaised.copy(alpha = 0.94f), c.surface.copy(alpha = 0.90f))
                )
            )
            .border(1.dp, Brush.verticalGradient(listOf(c.strokeStrong, c.stroke)), shape)
            .drawBehind {
                if (glow != null) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(glow.copy(alpha = 0.16f), Color.Transparent),
                            center = Offset(size.width * 0.85f, 0f),
                            radius = size.width * 0.7f,
                        ),
                        radius = size.width * 0.7f,
                        center = Offset(size.width * 0.85f, 0f),
                    )
                }
            }
    ) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

enum class ButtonVariant { Primary, Ghost, Soft }

@Composable
fun GingerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    variant: ButtonVariant = ButtonVariant.Primary,
) {
    val c = Ginger.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    val shape = RoundedCornerShape(18.dp)
    val bg: Brush = when (variant) {
        ButtonVariant.Primary -> Brush.horizontalGradient(listOf(c.accent, c.accentDeep))
        ButtonVariant.Soft -> Brush.horizontalGradient(listOf(c.accent.copy(alpha = 0.22f), c.accentDeep.copy(alpha = 0.18f)))
        ButtonVariant.Ghost -> Brush.horizontalGradient(listOf(c.surfaceRaised, c.surface))
    }
    val fg = when (variant) {
        ButtonVariant.Primary -> Color(0xFF1A120A)
        ButtonVariant.Soft -> c.accentSoft
        ButtonVariant.Ghost -> c.textPrimary
    }
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.45f }
            .clip(shape)
            .background(bg)
            .border(1.dp, if (variant == ButtonVariant.Primary) Color.Transparent else c.stroke, shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
fun GingerSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Ginger.colors
    val p by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "switch",
    )
    val track = lerp(c.surfaceRaised, c.accent, p)
    Box(
        modifier
            .size(width = 50.dp, height = 30.dp)
            .clip(CircleShape)
            .background(track)
            .border(1.dp, if (checked) c.accent.copy(alpha = 0.5f) else c.strokeStrong, CircleShape)
            .clickable(enabled = enabled) { onChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = (3f + 20f * p).dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (checked) Color(0xFF1A120A) else c.textMuted)
        )
    }
}

@Composable
fun GingerSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
) {
    val c = Ginger.colors
    val span = (range.endInclusive - range.start).takeIf { it != 0f } ?: 1f
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(range, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o ->
                    onChange(range.start + (o.x / size.width.toFloat()).coerceIn(0f, 1f) * span)
                }
            }
            .pointerInput(range, enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures { change, _ ->
                    change.consume()
                    onChange(range.start + (change.position.x / size.width.toFloat()).coerceIn(0f, 1f) * span)
                }
            }
    ) {
        val cy = size.height / 2f
        val pad = 12.dp.toPx()
        val trackW = (size.width - pad * 2).coerceAtLeast(1f)
        val trackH = 5.dp.toPx()
        drawRoundRect(
            color = c.strokeStrong,
            topLeft = Offset(pad, cy - trackH / 2),
            size = Size(trackW, trackH),
            cornerRadius = CornerRadius(trackH / 2),
        )
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(c.accentDeep, c.accent)),
            topLeft = Offset(pad, cy - trackH / 2),
            size = Size(trackW * frac, trackH),
            cornerRadius = CornerRadius(trackH / 2),
        )
        val knobX = pad + trackW * frac
        drawCircle(c.accent.copy(alpha = 0.22f), radius = 13.dp.toPx(), center = Offset(knobX, cy))
        drawCircle(c.accent, radius = 9.dp.toPx(), center = Offset(knobX, cy))
        drawCircle(Color.White.copy(alpha = 0.55f), radius = 3.dp.toPx(), center = Offset(knobX, cy))
    }
}

@Composable
fun GingerChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ginger.colors
    val shape = CircleShape
    Box(
        modifier
            .clip(shape)
            .background(if (selected) c.accent.copy(alpha = 0.18f) else c.surfaceRaised.copy(alpha = 0.7f))
            .border(1.dp, if (selected) c.accent.copy(alpha = 0.55f) else c.stroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            color = if (selected) c.accentSoft else c.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
fun StatusDot(color: Color, pulse: Boolean = true, size: Int = 8) {
    val transition = rememberInfiniteTransition(label = "dot")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (Ginger.motion.reduce) 4000 else 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotAlpha",
    )
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = if (pulse) alpha else 1f))
    )
}

@Composable
fun SectionHeader(
    eyebrow: String,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Ginger.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(eyebrow.uppercase(), color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text(title, color = c.textPrimary, fontWeight = FontWeight.Black, fontSize = 28.sp, letterSpacing = (-0.5).sp)
            if (subtitle != null) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = c.textSecondary, fontSize = 13.sp)
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun Metric(value: String, label: String, tint: Color? = null, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val c = Ginger.colors
    Column(modifier) {
        Text(value, color = tint ?: c.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = align)
        Text(label.uppercase(), color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
    }
}

@Composable
fun Pill(text: String, tint: Color, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier
            .clip(shape)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    }
}

@Composable
fun RingGauge(progress: Float, modifier: Modifier = Modifier, color: Color? = null, track: Color? = null, stroke: Float = 7f) {
    val c = Ginger.colors
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = tween(Ginger.motion.dur(600)), label = "gauge")
    Canvas(modifier) {
        val s = stroke.dp.toPx()
        val inset = s / 2f
        val arcSize = Size((size.width - s).coerceAtLeast(1f), (size.height - s).coerceAtLeast(1f))
        drawArc(
            color = track ?: c.strokeStrong,
            startAngle = 135f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = s, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
        drawArc(
            color = color ?: c.accent,
            startAngle = 135f,
            sweepAngle = 270f * animated,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = s, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}
