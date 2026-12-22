package com.ginger.client.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import com.ginger.client.R

/**
 * Keeps the process (and therefore the native engine + Luau scheduler) alive
 * while Roblox is in the foreground. It intentionally owns no state; the
 * engine lives in the app process.
 */
class LaunchService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GingerClient::engine")
            .apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        holdWakeLock()
        return START_STICKY
    }

    /**
     * Bounded, and re-armed on every start. An unbounded lock held by a service that never
     * stops is a battery bug on a phone that is supposed to be for low-end devices.
     */
    private fun holdWakeLock() {
        val lock = wakeLock ?: return
        runCatching {
            if (lock.isHeld) lock.release()
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.launch_service_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.launch_service_title))
            .setContentText(getString(R.string.launch_service_text))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "ginger.engine"
        private const val NOTIFICATION_ID = 0x61
        private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
    }
}
