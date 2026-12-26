package com.mutesee.feature.downloads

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
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mutesee.MainActivity
import com.mutesee.R
import com.mutesee.ZeroApp
import com.mutesee.data.AppLogger
import com.mutesee.data.download.DownloadStatus
import com.mutesee.data.download.DownloadTaskEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Foreground service that keeps downloads running and shows queue progress. */
class DownloadService : Service() {
    private val engine by lazy { (application as ZeroApp).container.downloadEngine }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private var hadWork = false
    private var finishedShown = false
    private var lastNotifyTask = ""
    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundInternal()
        if (collector == null) {
            collector = scope.launch {
                engine.onServiceStarted()
                engine.tasks.collect { tasks ->
                    val active = tasks.filter { DownloadStatus.isActive(it.status) }
                    if (active.isNotEmpty()) {
                        hadWork = true
                        notifyProgress(active)
                    } else if (hadWork) {
                        // Paused tasks are unfinished: stop quietly instead of announcing "done".
                        val pending = tasks.any { DownloadStatus.isPending(it.status) }
                        if (!pending && !finishedShown) {
                            finishedShown = true
                            notifyFinished(tasks)
                        }
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_DETACH)
                        stopSelf()
                    } else {
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        } else {
            scope.launch { engine.onServiceStarted() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundInternal() {
        val notification = baseBuilder()
            .setContentTitle(getString(R.string.download_notification_preparing))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun notifyProgress(active: List<DownloadTaskEntity>) {
        val current = active.firstOrNull { it.status == DownloadStatus.DOWNLOADING } ?: active.first()
        val now = SystemClock.elapsedRealtime()
        if (current.id == lastNotifyTask && now - lastNotifyAt < 600L) return
        lastNotifyTask = current.id
        lastNotifyAt = now
        val position = active.indexOf(current).coerceAtLeast(0) + 1
        val builder = baseBuilder()
            .setContentTitle(
                getString(R.string.download_notification_progress, position, active.size, current.title),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        val total = current.totalBytes
        if (total > 0L) {
            val done = current.progressBytes.coerceIn(0L, total)
            val percent = ((done * 100L) / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, percent, false)
            builder.setContentText(
                getString(
                    R.string.download_notification_bytes,
                    formatBytes(done),
                    formatBytes(total),
                ),
            )
        } else {
            builder.setProgress(0, 0, true)
            builder.setContentText(formatBytes(current.progressBytes))
        }
        post(builder.build())
    }

    private fun notifyFinished(tasks: List<DownloadTaskEntity>) {
        val completed = tasks.count { it.status == DownloadStatus.COMPLETED }
        val failed = tasks.count { it.status == DownloadStatus.FAILED }
        val notification = baseBuilder()
            .setContentTitle(getString(R.string.download_notification_done_title))
            .setContentText(getString(R.string.download_notification_done_text, completed, failed))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        post(notification)
    }

    private fun baseBuilder(): NotificationCompat.Builder {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mutesee)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
    }

    private fun post(notification: Notification) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }.onFailure {
            AppLogger.w("Download", "notification update failed: ${it.message}")
        }
    }

    private fun formatBytes(bytes: Long): String =
        Formatter.formatShortFileSize(this, bytes.coerceAtLeast(0L))

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "mutesee_downloads"
        const val NOTIFICATION_ID = 4202

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DownloadService::class.java),
                )
            }.onFailure {
                AppLogger.w("Download", "cannot start download service: ${it.message}")
            }
        }
    }
}
