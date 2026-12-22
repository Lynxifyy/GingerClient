package com.ginger.client.host.inproc.launch

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Design tokens for the in-process launch UI. They mirror `GColor` in the Compose theme
 * (neutral dark, colour only for meaning) because this UI is built from plain Views: it
 * runs inside the guest process, before any Compose host exists.
 */
object LP {
    val BG = Color.parseColor("#0C0D10")
    val BG_DEEP = Color.parseColor("#08090B")
    val SURFACE = Color.parseColor("#121316")
    val CARD = Color.parseColor("#16171B")
    val CARD_HI = Color.parseColor("#1F2026")
    val FIELD = Color.parseColor("#101114")
    val BORDER = Color.parseColor("#23252B")
    val BORDER_HI = Color.parseColor("#30323A")
    val TEXT = Color.parseColor("#E9E9ED")
    val MID = Color.parseColor("#9395A0")
    val LOW = Color.parseColor("#5B5D67")
    val EMBER = Color.parseColor("#E8803A")
    val EMBER_LIGHT = Color.parseColor("#FFB25C")
    val GREEN = Color.parseColor("#3FD07E")
    val BLUE = Color.parseColor("#4C8DFF")
    val RED = Color.parseColor("#F0555F")
    val AMBER = Color.parseColor("#E5B454")

    val MONO: Typeface = Typeface.MONOSPACE
    val SANS: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val SANS_MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val SANS_LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

    fun alpha(color: Int, a: Float): Int = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}

fun Context.dpf(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
fun Context.dp(v: Int): Int = dpf(v.toFloat()).toInt()

fun roundRect(context: Context, fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 1f): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpf(radiusDp)
        setColor(fill)
        if (strokeColor != 0) setStroke(context.dpf(strokeDp).toInt().coerceAtLeast(1), strokeColor)
    }

/** Rounded surface with a ripple, so every tappable element gives feedback. */
fun pressable(context: Context, fill: Int, radiusDp: Float, strokeColor: Int = 0, ripple: Int = LP.alpha(Color.WHITE, 0.14f)): Drawable {
    val content = roundRect(context, fill, radiusDp, strokeColor)
    val mask = roundRect(context, Color.BLACK, radiusDp)
    return RippleDrawable(ColorStateList.valueOf(ripple), content, mask)
}

fun label(
    context: Context,
    text: CharSequence,
    sizeSp: Float,
    color: Int,
    typeface: Typeface = LP.SANS,
    letterSpacing: Float = 0f,
): TextView = TextView(context).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    this.typeface = typeface
    this.letterSpacing = letterSpacing
    includeFontPadding = false
}

fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight)

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

enum class Glyph { BACK, COPY, SHARE, TERMINAL, LIST, PLAY, CLOSE, SAVE, TRASH, PAUSE, EXPAND, COLLAPSE, WARN, CHECK, ERROR }

/** Vector glyphs drawn on a 24x24 grid. No drawable resources, so every icon tints and scales cleanly. */
class GlyphDrawable(private val glyph: Glyph, tint: Int) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f
        color = tint
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = tint }
    private val path = Path()
    private val rect = RectF()

    fun setGlyphColor(color: Int) {
        stroke.color = color
        fill.color = color
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val s = minOf(b.width(), b.height()) / 24f
        canvas.save()
        canvas.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f)
        canvas.scale(s, s)
        path.reset()
        when (glyph) {
            Glyph.BACK -> { path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f); canvas.drawPath(path, stroke) }
            Glyph.COPY -> {
                rect.set(9f, 9f, 19f, 19f); canvas.drawRoundRect(rect, 2.5f, 2.5f, stroke)
                path.moveTo(5f, 15f); path.lineTo(5f, 7f); path.quadTo(5f, 5f, 7f, 5f); path.lineTo(15f, 5f)
                canvas.drawPath(path, stroke)
            }
            Glyph.SHARE -> {
                canvas.drawCircle(6f, 12f, 2.3f, stroke); canvas.drawCircle(18f, 6f, 2.3f, stroke); canvas.drawCircle(18f, 18f, 2.3f, stroke)
                canvas.drawLine(8f, 11f, 16f, 7f, stroke); canvas.drawLine(8f, 13f, 16f, 17f, stroke)
            }
            Glyph.TERMINAL -> {
                rect.set(3f, 5f, 21f, 19f); canvas.drawRoundRect(rect, 3f, 3f, stroke)
                path.moveTo(7f, 10f); path.lineTo(10f, 12.5f); path.lineTo(7f, 15f); canvas.drawPath(path, stroke)
                canvas.drawLine(12f, 15f, 16f, 15f, stroke)
            }
            Glyph.LIST -> {
                canvas.drawLine(5f, 7f, 19f, 7f, stroke); canvas.drawLine(5f, 12f, 19f, 12f, stroke); canvas.drawLine(5f, 17f, 14f, 17f, stroke)
            }
            Glyph.PLAY -> {
                path.moveTo(8f, 5.5f); path.lineTo(18.5f, 12f); path.lineTo(8f, 18.5f); path.close()
                canvas.drawPath(path, fill); canvas.drawPath(path, stroke)
            }
            Glyph.CLOSE -> { canvas.drawLine(6f, 6f, 18f, 18f, stroke); canvas.drawLine(18f, 6f, 6f, 18f, stroke) }
            Glyph.SAVE -> {
                canvas.drawLine(12f, 4f, 12f, 15f, stroke)
                path.moveTo(7.5f, 11f); path.lineTo(12f, 15.5f); path.lineTo(16.5f, 11f); canvas.drawPath(path, stroke)
                path.reset(); path.moveTo(5f, 17f); path.lineTo(5f, 19f); path.lineTo(19f, 19f); path.lineTo(19f, 17f); canvas.drawPath(path, stroke)
            }
            Glyph.TRASH -> {
                canvas.drawLine(4.5f, 7f, 19.5f, 7f, stroke)
                path.moveTo(9f, 7f); path.lineTo(9f, 5f); path.lineTo(15f, 5f); path.lineTo(15f, 7f); canvas.drawPath(path, stroke)
                path.reset(); path.moveTo(6.8f, 7f); path.lineTo(7.8f, 19f); path.lineTo(16.2f, 19f); path.lineTo(17.2f, 7f); canvas.drawPath(path, stroke)
            }
            Glyph.PAUSE -> {
                rect.set(7f, 5f, 10.5f, 19f); canvas.drawRoundRect(rect, 1.2f, 1.2f, fill)
                rect.set(13.5f, 5f, 17f, 19f); canvas.drawRoundRect(rect, 1.2f, 1.2f, fill)
            }
            Glyph.EXPAND -> {
                path.moveTo(14f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 10f)
                path.moveTo(10f, 20f); path.lineTo(4f, 20f); path.lineTo(4f, 14f)
                canvas.drawPath(path, stroke)
                canvas.drawLine(20f, 4f, 13.5f, 10.5f, stroke); canvas.drawLine(4f, 20f, 10.5f, 13.5f, stroke)
            }
            Glyph.COLLAPSE -> {
                path.moveTo(20f, 10f); path.lineTo(14f, 10f); path.lineTo(14f, 4f)
                path.moveTo(4f, 14f); path.lineTo(10f, 14f); path.lineTo(10f, 20f)
                canvas.drawPath(path, stroke)
                canvas.drawLine(14f, 10f, 20.5f, 3.5f, stroke); canvas.drawLine(10f, 14f, 3.5f, 20.5f, stroke)
            }
            Glyph.WARN -> {
                path.moveTo(12f, 4f); path.lineTo(21f, 19.5f); path.lineTo(3f, 19.5f); path.close(); canvas.drawPath(path, stroke)
                canvas.drawLine(12f, 10f, 12f, 14f, stroke); canvas.drawCircle(12f, 16.9f, 0.95f, fill)
            }
            Glyph.CHECK -> { path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f); canvas.drawPath(path, stroke) }
            Glyph.ERROR -> {
                canvas.drawCircle(12f, 12f, 9f, stroke)
                canvas.drawLine(9f, 9f, 15f, 15f, stroke); canvas.drawLine(15f, 9f, 9f, 15f, stroke)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { stroke.alpha = alpha; fill.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { stroke.colorFilter = colorFilter; fill.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Square icon button with a circular ripple. */
fun iconButton(
    context: Context,
    glyph: Glyph,
    description: String,
    sizeDp: Int = 40,
    tint: Int = LP.MID,
    onClick: () -> Unit,
): ImageView = ImageView(context).apply {
    val pad = context.dp((sizeDp * 0.27f).toInt())
    setPadding(pad, pad, pad, pad)
    setImageDrawable(GlyphDrawable(glyph, tint))
    contentDescription = description
    background = RippleDrawable(
        ColorStateList.valueOf(LP.alpha(Color.WHITE, 0.14f)),
        null,
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.BLACK) },
    )
    layoutParams = LinearLayout.LayoutParams(context.dp(sizeDp), context.dp(sizeDp))
    setOnClickListener { onClick() }
}

enum class ButtonKind { PRIMARY, SECONDARY, GHOST, DANGER }

/** Labelled button with an optional leading glyph. */
fun pillButton(
    context: Context,
    text: String,
    kind: ButtonKind = ButtonKind.SECONDARY,
    glyph: Glyph? = null,
    heightDp: Int = 40,
    onClick: () -> Unit,
): LinearLayout {
    val (fill, stroke, ink) = when (kind) {
        ButtonKind.PRIMARY -> Triple(LP.EMBER, 0, Color.parseColor("#1A0E05"))
        ButtonKind.SECONDARY -> Triple(LP.CARD_HI, LP.BORDER_HI, LP.TEXT)
        ButtonKind.GHOST -> Triple(Color.TRANSPARENT, LP.BORDER, LP.MID)
        ButtonKind.DANGER -> Triple(LP.alpha(LP.RED, 0.14f), LP.alpha(LP.RED, 0.45f), LP.RED)
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = context.dp(heightDp)
        setPadding(context.dp(14), 0, context.dp(14), 0)
        background = pressable(context, fill, 10f, stroke, if (kind == ButtonKind.PRIMARY) LP.alpha(Color.BLACK, 0.18f) else LP.alpha(Color.WHITE, 0.12f))
        isClickable = true
        isFocusable = true
        contentDescription = text
        if (glyph != null) {
            addView(ImageView(context).apply { setImageDrawable(GlyphDrawable(glyph, ink)) }, LinearLayout.LayoutParams(context.dp(16), context.dp(16)).apply { marginEnd = context.dp(8) })
        }
        addView(label(context, text, 13f, ink, LP.SANS_MEDIUM))
        setOnClickListener { onClick() }
    }
}

/** A 1dp hairline. */
fun hairline(context: Context, vertical: Boolean = false): View = View(context).apply {
    setBackgroundColor(LP.BORDER)
    layoutParams = if (vertical) LinearLayout.LayoutParams(1, MATCH) else LinearLayout.LayoutParams(MATCH, 1)
}
