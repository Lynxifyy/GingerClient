package com.ginger.client.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import com.ginger.client.R

/**
 * Floating Ginger button drawn over Roblox when the game runs in its own app (external
 * mode). It is a normal [Settings.ACTION_MANAGE_OVERLAY_PERMISSION] overlay: no root, no
 * accessibility abuse. Tapping it opens [com.ginger.client.host.inproc.GuestOverlayActivity],
 * which hosts the same mod menu the in-process build uses.
 */
class GuestOverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private var icon: View? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Settings.canDrawOverlays(this)) showIcon() else stopSelf()
        return START_STICKY
    }

    private fun showIcon() {
        if (icon != null) return
        val size = dp(56)
        val holder = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x66101116)
                setStroke(dp(1), 0x55E8803A)
            }
        }
        val image = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(9), dp(9), dp(9), dp(9))
            contentDescription = "Open Ginger mod menu"
        }
        holder.addView(image, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }
        params = lp

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        holder.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = lp.x; startY = lp.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6)) dragged = true
                    // FLAG_LAYOUT_NO_LIMITS lets the button be dragged past every edge, where
                    // it cannot be grabbed again. Keep it fully on screen.
                    val metrics = resources.displayMetrics
                    lp.x = (startX + dx).coerceIn(0, (metrics.widthPixels - size).coerceAtLeast(0))
                    lp.y = (startY + dy).coerceIn(0, (metrics.heightPixels - size).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(holder, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) openMenu()
                    true
                }
                else -> false
            }
        }
        runCatching { windowManager.addView(holder, lp) }
        icon = holder
    }

    private fun openMenu() {
        val intent = Intent(this, com.ginger.client.host.inproc.GuestOverlayActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(intent) }
    }

    private fun removeIcon() {
        icon?.let { runCatching { windowManager.removeView(it) } }
        icon = null
    }

    override fun onDestroy() {
        removeIcon()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.overlay_channel), NotificationManager.IMPORTANCE_MIN),
            )
        }
        val open = Intent(this, com.ginger.client.host.inproc.GuestOverlayActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val stop = Intent(this, GuestOverlayService::class.java).setAction(ACTION_STOP)
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.overlay_title))
            .setContentText(getString(R.string.overlay_text))
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(android.app.PendingIntent.getActivity(this, 1, open, android.app.PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, getString(R.string.overlay_stop), android.app.PendingIntent.getService(this, 2, stop, android.app.PendingIntent.FLAG_IMMUTABLE)).build())
            .setOngoing(true)
            .build()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val CHANNEL_ID = "ginger.overlay"
        private const val NOTIFICATION_ID = 0x62
        const val ACTION_STOP = "com.ginger.client.OVERLAY_STOP"

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, GuestOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GuestOverlayService::class.java))
        }
    }
}
