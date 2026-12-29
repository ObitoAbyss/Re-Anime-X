package com.obitoabyss.reanimex.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.obitoabyss.reanimex.MainActivity
import com.obitoabyss.reanimex.R
import com.obitoabyss.reanimex.web.DownloadStatus
import java.util.Locale

/**
 * Dedicated Android Foreground Service + Throttled DownloadNotifier (Aniyomi pattern).
 * Keeps active HLS episode downloads alive when backgrounded or screen-off, throttles
 * SystemUI progress updates to ~1.25/sec with `setOnlyAlertOnce(true)`, and exposes
 * Pause/Resume + Cancel actions directly in the notification shade.
 */
class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_TOGGLE -> {
                onPauseToggleRequested?.invoke()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_ALL -> {
                onCancelAllRequested?.invoke()
                stopSelfClean()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopSelfClean()
                return START_NOT_STICKY
            }
        }

        val title = intent?.getStringExtra(EXTRA_TITLE) ?: lastTitle
        val ep = intent?.getStringExtra(EXTRA_EP) ?: lastEp
        val pct = intent?.getIntExtra(EXTRA_PCT, lastPct) ?: lastPct
        val speedBps = intent?.getLongExtra(EXTRA_SPEED_BPS, lastSpeedBps) ?: lastSpeedBps
        val remaining = intent?.getIntExtra(EXTRA_REMAINING, lastRemaining) ?: lastRemaining
        val statusName = intent?.getStringExtra(EXTRA_STATUS) ?: lastStatus.name
        val status = runCatching { DownloadStatus.valueOf(statusName) }.getOrDefault(DownloadStatus.DOWNLOADING)

        lastTitle = title
        lastEp = ep
        lastPct = pct
        lastSpeedBps = speedBps
        lastRemaining = remaining
        lastStatus = status

        val isPaused = status == DownloadStatus.PAUSED
        val notif = buildProgressNotification(this, title, ep, pct, speedBps, remaining, status)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (isPaused) {
            if (isForegroundRunning) {
                runCatching { stopForeground(STOP_FOREGROUND_DETACH) }
                isForegroundRunning = false
            }
            nm.notify(NOTIF_ID_PROGRESS, notif)
        } else if (!isForegroundRunning) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID_PROGRESS, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID_PROGRESS, notif)
            }
            isForegroundRunning = true
        } else {
            nm.notify(NOTIF_ID_PROGRESS, notif)
        }
        return START_NOT_STICKY
    }

    private fun stopSelfClean() {
        isForegroundRunning = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID_PROGRESS)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onTimeoutPauseRequested?.invoke()
        postTimeoutPausedNotification(this)
        isForegroundRunning = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID_PROGRESS)
        stopSelf(startId)
    }

    override fun onDestroy() {
        isForegroundRunning = false
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_PROGRESS = "reanimex_download_progress"
        const val CHANNEL_DONE = "reanimex_download_done"
        private const val NOTIF_ID_PROGRESS = 4501
        private const val NOTIF_ID_TIMEOUT = 4502
        private const val NOTIF_ID_DONE_BASE = 4600

        private const val ACTION_UPDATE = "com.obitoabyss.reanimex.dl.UPDATE"
        private const val ACTION_PAUSE_TOGGLE = "com.obitoabyss.reanimex.dl.PAUSE_TOGGLE"
        private const val ACTION_CANCEL_ALL = "com.obitoabyss.reanimex.dl.CANCEL_ALL"
        private const val ACTION_STOP = "com.obitoabyss.reanimex.dl.STOP"

        private const val EXTRA_TITLE = "title"
        private const val EXTRA_EP = "ep"
        private const val EXTRA_PCT = "pct"
        private const val EXTRA_SPEED_BPS = "speed_bps"
        private const val EXTRA_REMAINING = "remaining"
        private const val EXTRA_STATUS = "status"

        @Volatile var isForegroundRunning: Boolean = false
        @Volatile var onPauseToggleRequested: (() -> Unit)? = null
        @Volatile var onTimeoutPauseRequested: (() -> Unit)? = null
        @Volatile var onCancelAllRequested: (() -> Unit)? = null

        @Volatile private var lastNotifyMs: Long = 0L
        @Volatile private var lastTitle: String = "Downloading episode"
        @Volatile private var lastEp: String = "1"
        @Volatile private var lastPct: Int = 0
        @Volatile private var lastSpeedBps: Long = 0L
        @Volatile private var lastRemaining: Int = 1
        @Volatile private var lastStatus: DownloadStatus = DownloadStatus.DOWNLOADING

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
                val ch = NotificationChannel(
                    CHANNEL_PROGRESS,
                    "Episode Downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Live progress bar for active offline episode downloads"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
                val ch = NotificationChannel(
                    CHANNEL_DONE,
                    "Download Completed",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifies when offline episodes finish downloading or fail"
                }
                nm.createNotificationChannel(ch)
            }
        }

        /**
         * Starts or updates the foreground download notification, throttled to at most 1 update / 800ms
         * unless `force = true` (used on state transitions like PAUSED / PACKING_MKV / start).
         */
        fun updateProgress(
            context: Context,
            title: String,
            ep: String,
            pct: Int,
            speedBps: Long,
            remainingCount: Int,
            status: DownloadStatus,
            force: Boolean = false
        ) {
            val now = System.currentTimeMillis()
            if (!force && isForegroundRunning && (now - lastNotifyMs) < 800L) return
            lastNotifyMs = now

            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title.ifBlank { "Episode" })
                putExtra(EXTRA_EP, ep.ifBlank { "1" })
                putExtra(EXTRA_PCT, pct.coerceIn(0, 100))
                putExtra(EXTRA_SPEED_BPS, speedBps.coerceAtLeast(0L))
                putExtra(EXTRA_REMAINING, remainingCount.coerceAtLeast(0))
                putExtra(EXTRA_STATUS, status.name)
            }
            runCatching {
                if (!isForegroundRunning) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            if (!isForegroundRunning) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIF_ID_PROGRESS)
                return
            }
            runCatching {
                val intent = Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            }
        }

        fun postCompletionSummary(
            context: Context,
            title: String,
            ep: String,
            failed: Boolean = false,
            errorMsg: String? = null
        ) {
            ensureChannels(context)
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("reanimex_open_downloads", true)
                }
                val pi = PendingIntent.getActivity(
                    context,
                    4601,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notifTitle = if (failed) "Download failed · Ep $ep" else "Download complete · Ep $ep"
                val notifText = if (failed) {
                    "$title — ${errorMsg ?: "Tap to retry"}"
                } else {
                    "$title is ready to watch offline"
                }
                val notif = NotificationCompat.Builder(context, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_stat_reanimex)
                    .setContentTitle(notifTitle)
                    .setContentText(notifText)
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                nm.notify(NOTIF_ID_DONE_BASE + ((title.hashCode() + ep.hashCode()) and 0x7F), notif)
            }
        }

        private fun buildProgressNotification(
            context: Context,
            title: String,
            ep: String,
            pct: Int,
            speedBps: Long,
            remaining: Int,
            status: DownloadStatus
        ): Notification {
            ensureChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("reanimex_open_downloads", true)
            }
            val openPi = PendingIntent.getActivity(
                context,
                4501,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val pauseIntent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_TOGGLE
            }
            val pausePi = PendingIntent.getService(
                context,
                4503,
                pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cancelIntent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ALL
            }
            val cancelPi = PendingIntent.getService(
                context,
                4504,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isPaused = status == DownloadStatus.PAUSED
            val isPacking = status == DownloadStatus.PACKING_MKV
            val speedStr = formatSpeed(speedBps)
            val queueSuffix = if (remaining > 1) " · ${remaining - 1} queued" else ""
            val contentText = when {
                isPaused -> "Paused at $pct%$queueSuffix"
                isPacking -> "Packaging MKV…$queueSuffix"
                speedStr.isNotEmpty() -> "$pct% · $speedStr$queueSuffix"
                else -> "$pct%$queueSuffix"
            }

            return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_stat_reanimex)
                .setContentTitle("$title · Ep $ep")
                .setContentText(contentText)
                .setOnlyAlertOnce(true)
                .setOngoing(!isPaused)
                .setSilent(true)
                .setContentIntent(openPi)
                .setProgress(100, pct, isPacking || (pct == 0 && !isPaused))
                .addAction(0, if (isPaused) "Resume" else "Pause", pausePi)
                .addAction(0, "Cancel", cancelPi)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        private fun formatSpeed(bps: Long): String {
            if (bps <= 0L) return ""
            val mb = bps / (1024.0 * 1024.0)
            return if (mb >= 1.0) {
                String.format(Locale.US, "%.1f MB/s", mb)
            } else {
                String.format(Locale.US, "%.0f KB/s", bps / 1024.0)
            }
        }
    
        private fun postTimeoutPausedNotification(context: Context) {
            runCatching {
                ensureChannels(context)
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openPi = PendingIntent.getActivity(
                    context,
                    4510,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notif = NotificationCompat.Builder(context, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_stat_reanimex)
                    .setContentTitle("Downloads paused (Android 6h background limit)")
                    .setContentText("Tap to open Re:anime X and resume your queue.")
                    .setContentIntent(openPi)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID_TIMEOUT, notif)
            }
        }
}
}
