package com.picnicmode.app.lock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.picnicmode.app.PicnicModeApplication
import com.picnicmode.app.R
import com.picnicmode.app.session.SessionPolicy
import com.picnicmode.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PicnicForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private var lastBounceElapsedMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Picnic Mode is active")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startMonitoring()
        return START_STICKY
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) return
        val app = application as? PicnicModeApplication ?: return
        val container = app.container

        monitorJob = serviceScope.launch {
            while (isActive) {
                val session = container.prefs.activeSession.first()
                if (!session.isActive) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }

                val eval = container.sessionManager.tickAndAutoUnlockIfNeeded()
                if (eval != null) {
                    val remainingText = SessionPolicy.formatDuration(eval.remainingMs)
                    val notifManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    notifManager.notify(
                        NOTIFICATION_ID,
                        buildNotification("Picnic Mode active • $remainingText left"),
                    )
                    if (eval.isExpired) {
                        val launchIntent = Intent(this@PicnicForegroundService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(launchIntent)
                        break
                    }
                }

                // Fallback UsageStatsManager polling when AccessibilityService is off
                val status = container.lockController.inspectStatus()
                if (!status.isAccessibilityEnabled && status.isUsageStatsGranted) {
                    checkForegroundAppViaUsageStats(container)
                }

                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private suspend fun checkForegroundAppViaUsageStats(container: com.picnicmode.app.PicnicAppContainer) {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 3000L, now)
        val event = UsageEvents.Event()
        var topPackage: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            val isForegroundEvent = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (isForegroundEvent) {
                topPackage = event.packageName
            }
        }

        val pkg = topPackage ?: return
        if (pkg == packageName || pkg == "android") return

        val allowed = container.sessionManager.getAllowedPackages()
        if (pkg !in allowed) {
            val elapsed = SystemClock.elapsedRealtime()
            if (elapsed - lastBounceElapsedMs >= 1500L) {
                lastBounceElapsedMs = elapsed
                container.sessionManager.recordWatchdogBounce()
            }
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            startActivity(launchIntent)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Picnic Mode Session",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps Picnic Mode active and shows remaining time."
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        monitorJob?.cancel()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_START = "com.picnicmode.app.action.START_SERVICE"
        const val ACTION_STOP = "com.picnicmode.app.action.STOP_SERVICE"
        private const val CHANNEL_ID = "picnic_mode_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_INTERVAL_MS = 1000L
    }
}
