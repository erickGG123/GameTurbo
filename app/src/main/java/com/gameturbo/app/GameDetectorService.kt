package com.gameturbo.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class GameDetectorService : Service() {

    companion object {
        const val ACTION_START = "com.gameturbo.app.action.START"
        const val ACTION_STOP = "com.gameturbo.app.action.STOP"
        private const val CHANNEL_ID = "game_turbo_monitor"
        private const val NOTIF_ID = 1001
        private const val POLL_MS = 1200L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var overlayController: OverlayController? = null
    private var lastForegroundPkg: String? = null
    private var isOverlayShowing = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (_: Throwable) {
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        overlayController = OverlayController(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMonitoring()
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIF_ID, buildNotification(getString(R.string.notification_text)))
                Prefs.setServiceRunning(this, true)
                handler.removeCallbacks(pollRunnable)
                handler.post(pollRunnable)
            }
        }
        return START_STICKY
    }

    private fun tick() {
        if (!PermissionUtils.hasUsageAccess(this) || !PermissionUtils.hasOverlay(this)) {
            hideOverlay()
            return
        }

        val topPkg = getForegroundPackage() ?: return
        if (topPkg == packageName) {
            // User is inside Game Turbo settings; keep overlay hidden but don't flap state.
            hideOverlay()
            lastForegroundPkg = topPkg
            return
        }

        if (topPkg == lastForegroundPkg && isOverlayShowing) return
        lastForegroundPkg = topPkg

        val isGame = isGamePackage(topPkg)
        if (isGame) {
            showOverlay(topPkg)
        } else {
            hideOverlay()
        }
    }

    private fun getForegroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val begin = end - 10_000L

        // Prefer UsageEvents for recency.
        val events = usm.queryEvents(begin, end)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        var lastTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = event.eventType
            val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                type == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                type == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (isForegroundEvent && event.timeStamp >= lastTime) {
                lastTime = event.timeStamp
                lastPkg = event.packageName
            }
        }
        if (lastPkg != null) return lastPkg

        // Fallback: usage stats.
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, begin, end) ?: return null
        var bestPkg: String? = null
        var bestTime = 0L
        for (s in stats) {
            if (s.lastTimeUsed > bestTime) {
                bestTime = s.lastTimeUsed
                bestPkg = s.packageName
            }
        }
        return bestPkg
    }

    private fun isGamePackage(pkg: String): Boolean {
        if (Prefs.isGameSelected(this, pkg)) return true
        val pm = packageManager
        val appInfo = try {
            pm.getApplicationInfo(pkg, 0)
        } catch (_: Exception) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (appInfo.category == ApplicationInfo.CATEGORY_GAME) return true
        }
        @Suppress("DEPRECATION")
        val flags = appInfo.flags
        return (flags and ApplicationInfo.FLAG_IS_GAME) != 0
    }

    private fun showOverlay(pkg: String) {
        if (!PermissionUtils.hasOverlay(this)) return
        if (!isOverlayShowing) {
            overlayController?.show()
            isOverlayShowing = true
        }
        overlayController?.setCurrentGame(pkg)
    }

    private fun hideOverlay() {
        if (isOverlayShowing) {
            overlayController?.hide()
            isOverlayShowing = false
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val stopIntent = Intent(this, GameDetectorService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rocket)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(0, "Parar", stopPi)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun stopMonitoring() {
        handler.removeCallbacks(pollRunnable)
        hideOverlay()
        Prefs.setServiceRunning(this, false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollRunnable)
        hideOverlay()
        overlayController?.destroy()
        overlayController = null
        Prefs.setServiceRunning(this, false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
