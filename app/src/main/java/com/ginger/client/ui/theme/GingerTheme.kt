package com.ginger.client.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.data.Settings

/** Neutral, low-contrast dark. Color is used for meaning (state, status), not decoration. */
object GColor {
    val Bg = Color(0xFF0C0D10)
    val Surface = Color(0xFF121316)
    val Card = Color(0xFF191A1F)
    val CardHi = Color(0xFF1F2026)
    val Field = Color(0xFF16171B)
    val Border = Color(0xFF23252B)
    val BorderHi = Color(0xFF30323A)
    val Text = Color(0xFFE9E9ED)
    val Mid = Color(0xFF9395A0)
    /** Hint text and icon tint. 4.6:1 or better on every surface below (WCAG AA at 11 sp). */
    val Low = Color(0xFF888A94)
    val Green = Color(0xFF3FD07E)
    val GreenBg = Color(0xFF3FD07E).copy(alpha = 0.12f)
    val Blue = Color(0xFF4C8DFF)
    val Red = Color(0xFFF0555F)
    val Amber = Color(0xFFE5B454)
}

/** One accent: primary action, toggles that are on, selection. `id` matches Settings.accent. */
data class Accent(val id: String, val name: String, val color: Color)
object Accents {
    val all = listOf(
        Accent("ember", "Ginger", Color(0xFFE8803A)),
        Accent("ice", "Blue", Color(0xFF4C8DFF)),
        Accent("mint", "Green", Color(0xFF3FD07E)),
        Accent("violet", "Violet", Color(0xFF9A7BFF)),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all[0]
}
val LocalAccent = compositionLocalOf { Accents.all[0] }
val LocalReduceMotion = compositionLocalOf { false }

object GRadius { val Card = 12.dp; val Panel = 14.dp; val Field = 8.dp }

/** Every state change animates the same way: 140 ms ease-out (0 ms with reduce motion). */
@Composable fun <T> quick(): TweenSpec<T> = tween(if (LocalReduceMotion.current) 0 else 140, easing = FastOutSlowInEasing)
@Composable fun <T> slow(): TweenSpec<T> = tween(if (LocalReduceMotion.current) 0 else 240, easing = FastOutSlowInEasing)

// Bundle Inter in res/font and swap this for FontFamily(Font(R.font.inter_regular), ...) for the intended look.
private val Sans = FontFamily.SansSerif

object GType {
    val Title = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = GColor.Text)
    val Body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, color = GColor.Text)
    val Mid = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, color = GColor.Mid)
    val Label = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = GColor.Mid)
    val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 17.sp, color = GColor.Text)
}

@Composable
fun GingerTheme(settings: Settings, content: @Composable () -> Unit) {
    val accent = Accents.byId(settings.accent)
    val scheme = darkColorScheme(primary = accent.color, background = GColor.Bg, surface = GColor.Surface, onBackground = GColor.Text, onSurface = GColor.Text)
    CompositionLocalProvider(LocalAccent provides accent, LocalReduceMotion provides settings.reduceMotion) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
