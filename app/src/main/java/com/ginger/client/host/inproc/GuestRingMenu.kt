package com.ginger.client.host.inproc

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.ginger.client.R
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
 *
 * The bubbles are depth sorted, so the rear one is drawn behind the orbit trail and the
 * front one sits on top of it. Each bubble shows one quadrant of the Ginger icon, so the
 * four pieces reassemble into the mark when the ring closes.
 */
class GuestRingMenu(
    context: Context,
    private val items: List<RingItem>,
    private val onPick: (Int) -> Unit,
    private val onDismiss: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val specular = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A9ABB6")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val centerTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(16f)
    }
    private val centerSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9395A0")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = dp(10f)
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#E9E9ED")
    }
    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#72000000") }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val path = Path()
    private val src = Rect()
    private val dst = RectF()

    private val icon: Bitmap? = runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.ic_launcher_foreground)
    }.getOrNull()

    private var progress = 0f
    private var rotation = 0f
    private var selected = 0
    private var downX = 0f
    private var lastX = 0f
    private var downY = 0f
    private var dragging = false
    private var moved = false
    private var originX = 0f
    private var originY = 0f
    private var rotationAnimator: ValueAnimator? = null
    private var openAnimator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    /** Bursts from the button the user actually pressed, not from a fixed corner. */
    fun open(anchorX: Float = width - dp(40f), anchorY: Float = dp(42f)) {
        originX = anchorX
        originY = anchorY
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

    private fun angleOf(index: Int): Double = Math.toRadians(90.0 + (index - rotation) * 90.0)

    private fun ringGeometry(): FloatArray {
        val w = width.toFloat()
        val h = height.toFloat()
        return floatArrayOf(
            w / 2f,
            h * 0.52f,
            minOf(w * 0.36f, dp(360f)),
            minOf(h * 0.16f, dp(140f)),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress <= 0f) return
        val p = progress
        val w = width.toFloat()
        val h = height.toFloat()
        val (cx, cy, radiusX, radiusY) = ringGeometry().let { listOf(it[0], it[1], it[2], it[3]) }
        val current = ((selected % items.size) + items.size) % items.size

        canvas.drawRect(0f, 0f, w, h, scrim)

        drawOrbit(canvas, cx, cy, radiusX, radiusY, p, current)

        // Depth sort: the bubble with the smallest y is the rear one.
        val order = items.indices.sortedBy { sin(angleOf(it)) }
        val base = dp(36f)
        for (i in order) {
            val angle = angleOf(i)
            val tx = cx + cos(angle).toFloat() * radiusX
            val ty = cy + sin(angle).toFloat() * radiusY
            val x = originX + (tx - originX) * p
            val y = originY + (ty - originY) * p
            val depth = ((sin(angle).toFloat() + 1f) / 2f).coerceIn(0f, 1f)
            val isSelected = i == current
            val scale = (0.78f + 0.22f * depth) * if (isSelected) 1.14f else 1f
            val r = base * scale * p.coerceAtLeast(0.15f)
            val tint = items[i].tint
            val desaturated = Color.rgb(
                (Color.red(tint) * 0.28f + 140 * 0.72f).roundToInt(),
                (Color.green(tint) * 0.28f + 142 * 0.72f).roundToInt(),
                (Color.blue(tint) * 0.28f + 150 * 0.72f).roundToInt(),
            )
            val edge = if (isSelected) tint else desaturated
            drawBubble(canvas, x, y, r, edge, isSelected, depth, i)
            drawLabel(canvas, x, y, r, i, isSelected, p)
        }

        val fade = ((p - 0.4f) / 0.6f).coerceIn(0f, 1f)
        if (fade > 0f) {
            centerTitle.alpha = (255 * fade).toInt()
            centerSub.alpha = (255 * fade * 0.9f).toInt()
            arrow.alpha = (255 * fade).toInt()
            canvas.drawText(items[current].title, cx, cy - dp(2f), centerTitle)
            canvas.drawText("tap to open", cx, cy + dp(16f), centerSub)
            drawArrow(canvas, cx - dp(62f), cy + radiusY + dp(46f), false)
            drawArrow(canvas, cx + dp(62f), cy + radiusY + dp(46f), true)
            canvas.drawText("${current + 1}/${items.size}", cx, cy + radiusY + dp(50f), centerSub)
        }
        centerTitle.alpha = 255
        centerSub.alpha = 255
        arrow.alpha = 255
    }

    private fun drawOrbit(canvas: Canvas, cx: Float, cy: Float, radiusX: Float, radiusY: Float, p: Float, current: Int) {
        val top = cy - radiusY
        val bottom = cy + radiusY
        val shader = LinearGradient(
            0f, top, 0f, bottom,
            intArrayOf(Color.TRANSPARENT, Color.argb((70 * p).toInt(), 232, 128, 58), Color.argb((30 * p).toInt(), 232, 128, 58)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        orbit.shader = shader
        orbit.strokeWidth = dp(1.2f)
        canvas.drawOval(cx - radiusX, top, cx + radiusX, bottom, orbit)
        orbit.shader = null
        // The active node gets a short accent trail instead of three concentric ovals.
        val a = angleOf(current)
        orbit.color = Color.argb((140 * p).toInt(), Color.red(items[current].tint), Color.green(items[current].tint), Color.blue(items[current].tint))
        orbit.strokeWidth = dp(2.2f)
        canvas.drawArc(
            cx - radiusX, top, cx + radiusX, bottom,
            Math.toDegrees(a).toFloat() - 26f, 52f, false, orbit,
        )
    }

    private fun drawBubble(canvas: Canvas, x: Float, y: Float, r: Float, edge: Int, isSelected: Boolean, depth: Float, index: Int) {
        if (isSelected) {
            glow.shader = RadialGradient(
                x, y, r + dp(16f),
                intArrayOf(Color.argb(90, Color.red(edge), Color.green(edge), Color.blue(edge)), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(x, y, r + dp(16f), glow)
            glow.shader = null
        }
        // Frosted glass: a radial gradient that is brighter at the top, plus a hairline rim.
        bubbleFill.shader = RadialGradient(
            x, y - r * 0.55f, r * 1.8f,
            intArrayOf(
                Color.argb((235 * (0.55f + 0.45f * depth)).toInt(), 38, 40, 48),
                Color.argb((220 * (0.5f + 0.5f * depth)).toInt(), 18, 19, 24),
            ),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, r, bubbleFill)
        bubbleFill.shader = null
        bubbleRim.color = if (isSelected) edge else Color.argb(70, 255, 255, 255)
        bubbleRim.strokeWidth = if (isSelected) dp(1.8f) else dp(1f)
        canvas.drawCircle(x, y, r, bubbleRim)
        specular.color = Color.argb(if (isSelected) 150 else 70, 255, 255, 255)
        specular.strokeWidth = dp(1.4f)
        canvas.drawArc(x - r * 0.82f, y - r * 0.82f, x + r * 0.82f, y + r * 0.82f, 208f, 62f, false, specular)

        drawIconQuadrant(canvas, x, y, r * 0.62f, index, if (isSelected) 255 else 190)
    }

    private fun drawIconQuadrant(canvas: Canvas, x: Float, y: Float, size: Float, index: Int, alpha: Int) {
        val bmp = icon ?: return
        val half = bmp.width / 2f
        val col = index % 2
        val row = index / 2
        src.set((col * half).toInt(), (row * half).toInt(), ((col + 1) * half).toInt(), ((row + 1) * half).toInt())
        dst.set(x - size, y - size, x + size, y + size)
        iconPaint.alpha = alpha
        canvas.save()
        path.reset()
        path.addCircle(x, y, size * 0.98f, Path.Direction.CW)
        canvas.clipPath(path)
        canvas.drawBitmap(bmp, src, dst, iconPaint)
        canvas.restore()
        iconPaint.alpha = 255
    }

    private fun drawLabel(canvas: Canvas, x: Float, y: Float, r: Float, index: Int, isSelected: Boolean, p: Float) {
        title.textSize = dp(if (isSelected) 12.5f else 10.5f) * p.coerceAtLeast(0.2f)
        title.alpha = if (isSelected) 255 else 170
        canvas.drawText(items[index].title, x, y + r + dp(15f), title)
        title.alpha = 255
        if (!isSelected) return
        sub.textSize = dp(8.5f) * p.coerceAtLeast(0.2f)
        canvas.drawText(items[index].subtitle, x, y + r + dp(27f), sub)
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
                val (cx, cy, radiusX, radiusY) = ringGeometry().let { listOf(it[0], it[1], it[2], it[3]) }
                val arrowY = cy + radiusY + dp(46f)
                if (event.y in arrowY - dp(30f)..arrowY + dp(30f)) {
                    if (event.x < cx - dp(20f)) { select(selected - 1); return true }
                    if (event.x > cx + dp(20f)) { select(selected + 1); return true }
                }
                for (i in items.indices) {
                    val angle = angleOf(i)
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
