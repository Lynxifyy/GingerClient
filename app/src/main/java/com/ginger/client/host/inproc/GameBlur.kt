package com.ginger.client.host.inproc

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Real blur of the game's own pixels.
 *
 * `View.setRenderEffect` cannot blur a SurfaceView, and applying it to the decor also
 * blurred the menu living in that decor. Instead the current game frame is copied with
 * [PixelCopy], blurred (GPU effect on API 31+, running-sum box blur below), and shown as
 * a layer underneath the menu, which stays sharp.
 */
class GameBlur(private val activity: Activity, private val container: FrameLayout) {
    private var layer: ImageView? = null
    private var bitmap: Bitmap? = null
    private var generation = 0

    fun show(source: View?, radiusPx: Float) {
        if (source == null || layer != null) return
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return
        val request = ++generation
        capture(source) { captured ->
            if (request != generation) {
                captured.recycle()
                return@capture
            }
            val scaled = scaleDown(captured)
            if (scaled !== captured) captured.recycle()
            val blurRadius = radiusPx / SCALE
            if (Build.VERSION.SDK_INT < 31) boxBlur(scaled, blurRadius.toInt().coerceAtLeast(2))
            val view = ImageView(activity).apply {
                setImageBitmap(scaled)
                scaleType = ImageView.ScaleType.FIT_XY
                setBackgroundColor(Color.BLACK)
                alpha = 0f
                if (Build.VERSION.SDK_INT >= 31) {
                    setRenderEffect(RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP))
                }
            }
            bitmap = scaled
            layer = view
            container.addView(view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.animate().alpha(1f).setDuration(160).start()
        }
    }

    fun hide() {
        generation++
        val view = layer ?: return
        layer = null
        view.animate().alpha(0f).setDuration(120).withEndAction {
            (view.parent as? ViewGroup)?.removeView(view)
            if (Build.VERSION.SDK_INT >= 31) view.setRenderEffect(null)
            bitmap?.recycle()
            bitmap = null
        }.start()
    }

    private fun capture(source: View, onReady: (Bitmap) -> Unit) {
        val surface = findSurface(source)
        if (surface != null && Build.VERSION.SDK_INT >= 24) {
            val width = surface.width
            val height = surface.height
            if (width > 0 && height > 0) {
                val frame = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
                if (frame != null) {
                    PixelCopy.request(surface, frame, { result ->
                        if (result == PixelCopy.SUCCESS) onReady(frame) else {
                            frame.recycle()
                            drawHierarchy(source, onReady)
                        }
                    }, Handler(Looper.getMainLooper()))
                    return
                }
            }
        }
        drawHierarchy(source, onReady)
    }

    /** TextureView and plain views draw into the hierarchy, so a software pass captures them. */
    private fun drawHierarchy(source: View, onReady: (Bitmap) -> Unit) {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return
        val frame = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
        runCatching { source.draw(Canvas(frame)) }
            .onSuccess { onReady(frame) }
            .onFailure { frame.recycle() }
    }

    private fun findSurface(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findSurface(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun scaleDown(source: Bitmap): Bitmap {
        val width = (source.width / SCALE).coerceAtLeast(1)
        val height = (source.height / SCALE).coerceAtLeast(1)
        if (width == source.width && height == source.height) return source
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun boxBlur(source: Bitmap, radius: Int) {
        val width = source.width
        val height = source.height
        if (radius <= 0 || width < 3 || height < 3) return
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        repeat(3) { blurPass(pixels, width, height, radius) }
        source.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun blurPass(pixels: IntArray, width: Int, height: Int, radius: Int) {
        val scratch = IntArray(pixels.size)
        val span = radius * 2 + 1
        // Horizontal running sum.
        for (y in 0 until height) {
            var r = 0; var g = 0; var b = 0
            val row = y * width
            for (x in -radius..radius) {
                val p = pixels[row + x.coerceIn(0, width - 1)]
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (x in 0 until width) {
                scratch[row + x] = (0xFF shl 24) or ((r / span) shl 16) or ((g / span) shl 8) or (b / span)
                val out = pixels[row + (x - radius).coerceIn(0, width - 1)]
                val into = pixels[row + (x + radius + 1).coerceIn(0, width - 1)]
                r += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (into and 0xFF) - (out and 0xFF)
            }
        }
        // Vertical running sum.
        for (x in 0 until width) {
            var r = 0; var g = 0; var b = 0
            for (y in -radius..radius) {
                val p = scratch[y.coerceIn(0, height - 1) * width + x]
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (y in 0 until height) {
                pixels[y * width + x] = (0xFF shl 24) or ((r / span) shl 16) or ((g / span) shl 8) or (b / span)
                val out = scratch[(y - radius).coerceIn(0, height - 1) * width + x]
                val into = scratch[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                r += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (into and 0xFF) - (out and 0xFF)
            }
        }
    }

    private companion object {
        const val SCALE = 4
    }
}
