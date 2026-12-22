package com.ginger.client.host.inproc.launch

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.ginger.client.R
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * The ginger mark as a vessel: a transparent, outlined silhouette that fills from the
 * bottom as the launch progresses.
 *
 * Three pre-rendered layers share one canvas size, so they line up exactly:
 *  - `ginger_glow`        soft halo behind the mark
 *  - `ginger_silhouette`  the mark's shape (white, alpha only); clips the liquid
 *  - `ginger_outline`     a pixel-aligned ring around the shape
 *
 * Nothing here reads the launcher icon bitmap, which has an opaque disc behind it and
 * turned into a flat grey circle when tinted.
 */
class GingerFillView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    enum class State { LOADING, FAILED, DONE }

    private val silhouette: Bitmap = decode(R.drawable.ginger_silhouette)
    private val outline: Bitmap = decode(R.drawable.ginger_outline)
    private val glow: Bitmap = decode(R.drawable.ginger_glow)

    // Pixel art: keep hard edges when scaling.
    private val bitmapPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val ghostPaint = Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN); alpha = 22 }
    private val outlinePaint = Paint().apply { isFilterBitmap = false }
    private val glowPaint = Paint().apply { isFilterBitmap = true }
    private val backWave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }
    private val frontWave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val surfaceLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }

    private val dst = RectF()
    private val wavePath = Path()

    private var target = 0f
    private var shown = 0f
    private var lastFrameNs = 0L
    private var phase = 0f
    private var breathe = 1f
    private var animator: ValueAnimator? = null

    var state: State = State.LOADING
        set(value) {
            if (field == value) return
            field = value
            applyColors()
            invalidate()
        }

    private var accent = LP.EMBER
    private var accentLight = LP.EMBER_LIGHT

    init {
        contentDescription = "Launch progress 0 percent"
        applyColors()
    }

    /** 0..1. The liquid eases toward this value rather than jumping. */
    fun setProgress(value: Float) {
        target = value.coerceIn(0f, 1f)
        contentDescription = "Launch progress ${(target * 100).toInt()} percent"
        postInvalidateOnAnimation()
    }

    val displayedProgress: Float get() = shown

    private fun applyColors() {
        when (state) {
            State.LOADING -> { accent = LP.EMBER; accentLight = LP.EMBER_LIGHT }
            State.FAILED -> { accent = LP.RED; accentLight = Color.parseColor("#FF8D94") }
            State.DONE -> { accent = LP.GREEN; accentLight = Color.parseColor("#8CF0B8") }
        }
        outlinePaint.colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
        glowPaint.colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
        surfaceLine.color = LP.alpha(accentLight, 0.95f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3600
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedFraction
                // Waves freeze when the launch has failed; the outline keeps breathing gently.
                if (state != State.FAILED) phase = (t * 2f * PI).toFloat()
                breathe = 0.78f + 0.22f * (0.5f + 0.5f * sin(t * 2f * PI).toFloat())
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val aspect = silhouette.height.toFloat() / silhouette.width
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val width = if (wMode == MeasureSpec.UNSPECIFIED) context.dp(260) else w
        var height = (width * aspect).toInt()
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED && height > h) height = h
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0.016f else ((now - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNs = now
        shown += (target - shown) * (1f - exp(-dt * 5f))
        if (kotlin.math.abs(target - shown) < 0.0005f) shown = target

        // Fit the shared canvas inside the view, preserving aspect.
        val scale = min(width / silhouette.width.toFloat(), height / silhouette.height.toFloat())
        val w = silhouette.width * scale
        val h = silhouette.height * scale
        dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)

        // 1. halo
        glowPaint.alpha = (60 * breathe * (0.4f + 0.6f * shown)).toInt()
        canvas.drawBitmap(glow, null, dst, glowPaint)

        // 2. ghost of the mark, so the empty vessel reads as the logo
        canvas.drawBitmap(silhouette, null, dst, ghostPaint)

        // 3. liquid, clipped to the silhouette
        if (shown > 0.001f) {
            val layer = canvas.saveLayer(dst, null)
            canvas.drawBitmap(silhouette, null, dst, bitmapPaint)
            val amp = dst.height() * 0.018f
            val top = dst.bottom + amp * 2f - shown * (dst.height() + amp * 4f)
            backWave.shader = LinearGradient(0f, dst.top, 0f, dst.bottom, LP.alpha(accentLight, 0.55f), LP.alpha(accent, 0.55f), Shader.TileMode.CLAMP)
            frontWave.shader = LinearGradient(0f, dst.top, 0f, dst.bottom, accentLight, accent, Shader.TileMode.CLAMP)
            // The back wave always sits above the front wave, so the front region is a subset
            // of it and SRC_ATOP never paints outside the silhouette.
            buildWave(top - amp * 3.2f, amp * 1.2f, phase * 0.8f + 1.7f, dst.left, dst.right, dst.bottom)
            canvas.drawPath(wavePath, backWave)
            buildWave(top, amp, phase, dst.left, dst.right, dst.bottom)
            canvas.drawPath(wavePath, frontWave)
            surfaceLine.strokeWidth = context.dpf(1.6f)
            buildSurface(top, amp, phase, dst.left, dst.right)
            canvas.drawPath(wavePath, surfaceLine)
            canvas.restoreToCount(layer)
        }

        // 4. outline on top
        outlinePaint.alpha = (255 * breathe).toInt()
        canvas.drawBitmap(outline, null, dst, outlinePaint)

        if (shown != target) postInvalidateOnAnimation()
    }

    private fun buildWave(level: Float, amp: Float, ph: Float, left: Float, right: Float, bottom: Float) {
        wavePath.reset()
        wavePath.moveTo(left, bottom + amp * 8f)
        wavePath.lineTo(left, level)
        val steps = 28
        for (i in 0..steps) {
            val x = left + (right - left) * i / steps
            val y = level + amp * sin((i.toFloat() / steps) * 2f * PI.toFloat() * 1.6f + ph)
            wavePath.lineTo(x, y)
        }
        wavePath.lineTo(right, bottom + amp * 8f)
        wavePath.close()
    }

    private fun buildSurface(level: Float, amp: Float, ph: Float, left: Float, right: Float) {
        wavePath.reset()
        val steps = 28
        for (i in 0..steps) {
            val x = left + (right - left) * i / steps
            val y = level + amp * sin((i.toFloat() / steps) * 2f * PI.toFloat() * 1.6f + ph)
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
    }

    private fun decode(res: Int): Bitmap {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        return BitmapFactory.decodeResource(resources, res, opts)
    }
}

/**
 * Full-screen launch loading state. It owns nothing but presentation: the icon fill, a
 * percentage, one status line and two quick links. The log and logcat live in their own
 * screens (`LaunchLogScreen`, `MiniLogcat`) and are opened through the callbacks.
 */
class LaunchLoadingScreen(context: Context) : FrameLayout(context) {
    var onOpenLog: () -> Unit = {}
    var onOpenLogcat: () -> Unit = {}
    var onOpenRoblox: () -> Unit = {}

    private val icon = GingerFillView(context)
    private val heading = label(context, "LAUNCHING ROBLOX", 11f, LP.alpha(LP.EMBER_LIGHT, 0.85f), LP.SANS_MEDIUM, 0.2f)
    private val percent = TextView(context).apply {
        typeface = LP.SANS_LIGHT
        includeFontPadding = false
        gravity = Gravity.CENTER
    }
    private val status = label(context, "Starting host…", 13.5f, LP.MID).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }
    private val fallbackNote = label(context, "", 12f, LP.MID).apply { gravity = Gravity.CENTER; visibility = GONE }
    private val detailsButton = pillButton(context, "View details", ButtonKind.SECONDARY, Glyph.LIST) { onOpenLog() }.apply { visibility = GONE }
    private val openRobloxButton = pillButton(context, "Open Roblox", ButtonKind.PRIMARY, Glyph.PLAY) { onOpenRoblox() }.apply { visibility = GONE }
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

    private var percentValue = 0
    private var state = GingerFillView.State.LOADING

    init {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#101116"), LP.BG_DEEP))
        column.addView(icon, lp(context.dp(260), WRAP))
        column.addView(heading, lp(WRAP, WRAP).apply { topMargin = context.dp(26) })
        column.addView(percent, lp(WRAP, WRAP).apply { topMargin = context.dp(6) })
        column.addView(status, lp(context.dp(360), WRAP).apply { topMargin = context.dp(10) })
        column.addView(fallbackNote, lp(context.dp(360), WRAP).apply { topMargin = context.dp(6) })
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(detailsButton)
            addView(openRobloxButton, lp(WRAP, WRAP).apply { marginStart = context.dp(10) })
        }
        column.addView(buttons, lp(WRAP, WRAP).apply { topMargin = context.dp(18) })
        addView(column, LayoutParams(WRAP, WRAP, Gravity.CENTER))

        val quick = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(iconButton(context, Glyph.TERMINAL, "Open logcat", 40, LP.LOW) { onOpenLogcat() })
            addView(iconButton(context, Glyph.LIST, "Open launch log", 40, LP.LOW) { onOpenLog() })
        }
        addView(quick, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, context.dp(14), context.dp(14), 0) })

        addView(
            label(context, "GingerClient · in-process host", 10.5f, LP.LOW, LP.SANS, 0.06f),
            LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = context.dp(18) },
        )
        renderPercent()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Scale the mark with the screen: ~44% of the short side, within sensible bounds.
        val side = (min(w, h) * 0.44f).toInt().coerceIn(context.dp(150), context.dp(320))
        val params = icon.layoutParams
        if (params.width != side) { params.width = side; icon.layoutParams = params }
        renderPercent()
    }

    fun setProgress(fraction: Float) {
        percentValue = (fraction.coerceIn(0f, 1f) * 100).toInt()
        icon.setProgress(fraction)
        renderPercent()
    }

    fun setStatus(text: String) {
        status.text = text
    }

    fun setState(next: GingerFillView.State, headline: String? = null) {
        state = next
        icon.state = next
        when (next) {
            GingerFillView.State.LOADING -> {
                heading.text = headline ?: "LAUNCHING ROBLOX"
                heading.setTextColor(LP.alpha(LP.EMBER_LIGHT, 0.85f))
                status.setTextColor(LP.MID)
                detailsButton.visibility = GONE
                openRobloxButton.visibility = GONE
            }
            GingerFillView.State.FAILED -> {
                heading.text = headline ?: "LAUNCH FAILED"
                heading.setTextColor(LP.RED)
                status.setTextColor(LP.alpha(LP.RED, 0.85f))
                detailsButton.visibility = VISIBLE
                openRobloxButton.visibility = VISIBLE
            }
            GingerFillView.State.DONE -> {
                heading.text = headline ?: "ROBLOX IS RUNNING"
                heading.setTextColor(LP.GREEN)
                status.setTextColor(LP.MID)
                detailsButton.visibility = GONE
                openRobloxButton.visibility = GONE
            }
        }
        renderPercent()
    }

    /** Shows "Opening Roblox in Ns" while the failure fallback counts down; null hides it. */
    fun setFallbackSeconds(seconds: Int?) {
        fallbackNote.visibility = if (seconds == null) GONE else VISIBLE
        if (seconds != null) fallbackNote.text = "Opening Roblox normally in ${seconds}s"
    }

    private fun renderPercent() {
        val big = (min(width, height).takeIf { it > 0 } ?: context.dp(600)) / 12f
        val bigPx = big.coerceIn(context.dpf(34f), context.dpf(54f))
        val color = if (state == GingerFillView.State.FAILED) LP.RED else LP.TEXT
        val text = SpannableStringBuilder("$percentValue%").apply {
            setSpan(AbsoluteSizeSpan(bigPx.toInt()), 0, length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(AbsoluteSizeSpan((bigPx * 0.42f).toInt()), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(color), 0, length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(LP.LOW), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        percent.text = text
    }
}
