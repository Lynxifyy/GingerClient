package com.ginger.client.host.inproc

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class RingItem(val title: String, val subtitle: String, val tint: Int)

/**
 * Hold-to-open control surface. The four Ginger modules start as one icon, then split
 * into a Saturn-ring orbit. Horizontal drag or the left/right arrows rotate the ring;
 * the selected bubble is the one that opens. This is a host view over the Roblox window,
 * not a Roblox UI injection.
 */
class GuestRingMenu(
    context: Context,
    private val items: List<RingItem>,
    private val onPick: (Int) -> Unit,
    private val onDismiss: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E61A1B20") }
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.4f) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f) }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(12f)
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A9ABB6"); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = dp(9f)
    }
    private val centerTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(15f)
    }
    private val centerSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9395A0"); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = dp(10f)
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(2f); strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#E9E9ED")
    }
    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66000000") }
    private val path = Path()
    private val hit = RectF()

    private var progress = 0f
    private var rotation = 0f
    private var selected = 0
    private var downX = 0f
    private var lastX = 0f
    private var downY = 0f
    private var dragging = false
    private var moved = false
    private var rotationAnimator: ValueAnimator? = null
    private var openAnimator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun open() {
        openAnimator?.cancel()
        openAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360
            interpolator = DecelerateInterpolator(1.7f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun close() {
        openAnimator?.cancel()
        openAnimator = ValueAnimator.ofFloat(progress, 0f).apply {
            duration = 180
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress <= 0f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * 0.53f
        val radiusX = minOf(w * 0.38f, dp(390f))
        val radiusY = minOf(h * 0.18f, dp(155f))
        val p = progress

        canvas.drawRect(0f, 0f, w, h, scrim)

        // Saturn rings behind the bubbles.
        for (i in 0..2) {
            val k = 1f + i * 0.16f
            ring.color = Color.argb((18 - i * 4).coerceAtLeast(4), 232, 128, 58)
            canvas.drawOval(cx - radiusX * k, cy - radiusY * k, cx + radiusX * k, cy + radiusY * k, ring)
        }

        val positions = FloatArray(items.size * 2)
        for (i in items.indices) {
            val angle = Math.toRadians((-90.0 + (i - rotation) * 90.0))
            val tx = cx + cos(angle).toFloat() * radiusX
            val ty = cy + sin(angle).toFloat() * radiusY
            val startX = w - dp(40f)
            val startY = dp(42f)
            val x = startX + (tx - startX) * p
            val y = startY + (ty - startY) * p
            positions[i * 2] = x
            positions[i * 2 + 1] = y

            val isSelected = i == ((selected % items.size) + items.size) % items.size
            val scale = if (isSelected) 1.12f else 0.82f
            val r = dp(38f) * scale * p
            val tint = items[i].tint
            glow.color = Color.argb(if (isSelected) 58 else 22, Color.red(tint), Color.green(tint), Color.blue(tint))
            canvas.drawCircle(x, y, r + dp(10f), glow)
            bubbleFill.color = if (isSelected) Color.parseColor("#F0202127") else Color.parseColor("#D91A1B20")
            canvas.drawCircle(x, y, r, bubbleFill)
            bubbleStroke.color = if (isSelected) tint else Color.argb(110, Color.red(tint), Color.green(tint), Color.blue(tint))
            bubbleStroke.strokeWidth = if (isSelected) dp(2f) else dp(1.2f)
            canvas.drawCircle(x, y, r, bubbleStroke)

            val old = title.textSize
            title.textSize = dp(if (isSelected) 12.5f else 10.5f) * p.coerceAtLeast(0.2f)
            canvas.drawText(items[i].title, x, y + dp(1f), title)
            title.textSize = old
            sub.textSize = dp(8.5f) * p.coerceAtLeast(0.2f)
            canvas.drawText(items[i].subtitle, x, y + dp(14f), sub)
        }

        // Center readout and arrows.
        val active = items[((selected % items.size) + items.size) % items.size]
        canvas.drawText(active.title, cx, cy - dp(2f), centerTitle)
        canvas.drawText("tap to open", cx, cy + dp(16f), centerSub)
        drawArrow(canvas, cx - dp(58f), cy + radiusY + dp(34f), false)
        drawArrow(canvas, cx + dp(58f), cy + radiusY + dp(34f), true)
        canvas.drawText("${((selected % items.size) + items.size) % items.size + 1}/${items.size}", cx, cy + radiusY + dp(40f), centerSub)
    }

    private fun drawArrow(canvas: Canvas, x: Float, y: Float, right: Boolean) {
        val s = dp(8f)
        path.reset()
        if (right) {
            path.moveTo(x - s, y - s); path.lineTo(x + s, y); path.lineTo(x - s, y + s)
        } else {
            path.moveTo(x + s, y - s); path.lineTo(x - s, y); path.lineTo(x + s, y + s)
        }
        canvas.drawPath(path, arrow)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; lastX = event.x; downY = event.y
                dragging = false; moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = lastX - event.x
                if (abs(event.x - downX) > dp(8f) || abs(event.y - downY) > dp(8f)) moved = true
                if (moved) {
                    dragging = true
                    rotation -= dx / (width.coerceAtLeast(1) * 0.30f)
                    invalidate()
                }
                lastX = event.x
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    snapToNearest()
                    return true
                }
                val cx = width / 2f
                val cy = height * 0.53f
                val radiusX = minOf(width * 0.38f, dp(390f))
                val radiusY = minOf(height * 0.18f, dp(155f))
                val arrowY = cy + radiusY + dp(34f)
                if (event.y in arrowY - dp(30f)..arrowY + dp(30f)) {
                    if (event.x < cx - dp(20f)) { select(selected - 1); return true }
                    if (event.x > cx + dp(20f)) { select(selected + 1); return true }
                }
                // Bubble hit test.
                for (i in items.indices) {
                    val angle = Math.toRadians((-90.0 + (i - rotation) * 90.0))
                    val bx = cx + cos(angle).toFloat() * radiusX
                    val by = cy + sin(angle).toFloat() * radiusY
                    val r = dp(52f)
                    if (event.x in bx - r..bx + r && event.y in by - r..by + r) {
                        val current = ((selected % items.size) + items.size) % items.size
                        if (i == current) { onPick(i); return true }
                        select(i); return true
                    }
                }
                if (!moved) onDismiss()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun select(index: Int) {
        selected = index
        animateRotationTo(index.toFloat())
    }

    private fun snapToNearest() {
        val nearest = rotation.roundToInt()
        selected = nearest
        animateRotationTo(nearest.toFloat())
    }

    private fun animateRotationTo(target: Float) {
        rotationAnimator?.cancel()
        rotationAnimator = ValueAnimator.ofFloat(rotation, target).apply {
            duration = 220
            addUpdateListener { rotation = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        rotationAnimator?.cancel(); openAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
