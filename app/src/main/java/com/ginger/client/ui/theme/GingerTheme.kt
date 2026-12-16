package com.ginger.client.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ginger.client.data.Settings

@Immutable
data class GingerColors(
    val background: Color,
    val backgroundDeep: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val stroke: Color,
    val strokeStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentDeep: Color,
    val mint: Color,
    val sky: Color,
    val violet: Color,
    val warn: Color,
    val danger: Color,
    val success: Color,
)

private val Ember = GingerColors(
    background = Color(0xFF0B0910),
    backgroundDeep = Color(0xFF060409),
    surface = Color(0xFF15111C),
    surfaceRaised = Color(0xFF1D1727),
    stroke = Color(0x22FFFFFF),
    strokeStrong = Color(0x3DFFFFFF),
    textPrimary = Color(0xFFF6F0EA),
    textSecondary = Color(0xFFB7ACBE),
    textMuted = Color(0xFF7C7185),
    accent = Color(0xFFFFB25C),
    accentSoft = Color(0xFFFFD7A8),
    accentDeep = Color(0xFFFF7A45),
    mint = Color(0xFF7CF5C4),
    sky = Color(0xFF7CC7FF),
    violet = Color(0xFFC79BFF),
    warn = Color(0xFFFFD166),
    danger = Color(0xFFFF6B6B),
    success = Color(0xFF7CF5C4),
)

private val Mint = Ember.copy(
    accent = Color(0xFF7CF5C4),
    accentSoft = Color(0xFFB9FFE2),
    accentDeep = Color(0xFF2BD69A),
    background = Color(0xFF070F0D),
    backgroundDeep = Color(0xFF030806),
    surface = Color(0xFF0F1A17),
    surfaceRaised = Color(0xFF16241F),
)

private val Violet = Ember.copy(
    accent = Color(0xFFC79BFF),
    accentSoft = Color(0xFFE4CCFF),
    accentDeep = Color(0xFF8A5CFF),
    background = Color(0xFF0B0913),
    backgroundDeep = Color(0xFF05040A),
    surface = Color(0xFF15111F),
    surfaceRaised = Color(0xFF1E1830),
)

private val Ice = Ember.copy(
    accent = Color(0xFF7CC7FF),
    accentSoft = Color(0xFFC4E6FF),
    accentDeep = Color(0xFF3B9CFF),
    background = Color(0xFF070B12),
    backgroundDeep = Color(0xFF03060B),
    surface = Color(0xFF101723),
    surfaceRaised = Color(0xFF18222F),
)

fun gingerColorsFor(accent: String): GingerColors = when (accent) {
    "mint" -> Mint
    "violet" -> Violet
    "ice" -> Ice
    else -> Ember
}

val LocalGingerColors = staticCompositionLocalOf { Ember }

@Immutable
data class GingerMotion(
    val quick: Int = 160,
    val standard: Int = 280,
    val slow: Int = 480,
    val reduce: Boolean = false,
) {
    val standardEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val emphasized: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    fun dur(base: Int): Int = if (reduce) (base / 2).coerceAtLeast(60) else base
}

val LocalGingerMotion = staticCompositionLocalOf { GingerMotion() }

private val GingerTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 44.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.03).em,
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 34.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.02).em,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.01).em,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 0.02.em,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.08.em,
    ),
)

@Composable
fun GingerTheme(settings: Settings, content: @Composable () -> Unit) {
    val colors = gingerColorsFor(settings.accent)
    val scheme = darkColorScheme(
        primary = colors.accent,
        onPrimary = Color(0xFF1A120A),
        secondary = colors.mint,
        background = colors.background,
        onBackground = colors.textPrimary,
        surface = colors.surface,
        onSurface = colors.textPrimary,
        surfaceVariant = colors.surfaceRaised,
        onSurfaceVariant = colors.textSecondary,
        outline = colors.strokeStrong,
        error = colors.danger,
    )
    val motion = GingerMotion(reduce = settings.reduceMotion)
    CompositionLocalProvider(
        LocalGingerColors provides colors,
        LocalGingerMotion provides motion,
    ) {
        MaterialTheme(colorScheme = scheme, typography = GingerTypography, content = content)
    }
}

object Ginger {
    val colors: GingerColors
        @Composable get() = LocalGingerColors.current
    val motion: GingerMotion
        @Composable get() = LocalGingerMotion.current
}
