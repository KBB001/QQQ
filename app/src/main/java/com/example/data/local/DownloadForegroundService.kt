package com.example.data.local

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.TrackDownloadProgress
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class DownloadForegroundService : Service() {

    @Inject
    lateinit var trackDownloadManager: TrackDownloadManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isForegroundStarted = false
    private var lastNotificationUpdateAtMs = 0L
    private var lastNotifiedQueueSize = -1
    private var lastNotifiedTrackId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        observeDownloads()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            trackDownloadManager.cancelAllDownloads()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val currentIds = trackDownloadManager.downloadingIds.value
        val currentMap = trackDownloadManager.downloadProgress.value
        val notification = buildNotification(currentIds, currentMap)
        startForegroundCompat(notification)

        if (currentIds.isEmpty()) {
            stopForegroundCompat()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun observeDownloads() {
        serviceScope.launch {
            combine(
                trackDownloadManager.downloadingIds,
                trackDownloadManager.downloadProgress
            ) { ids, progressMap ->
                ids to progressMap
            }.collectLatest { (ids, progressMap) ->
                if (ids.isEmpty()) {
                    lastNotifiedQueueSize = 0
                    lastNotifiedTrackId = null
                    stopForegroundCompat()
                    stopSelf()
                } else {
                    val activeTrackId = pickActiveTrackProgress(ids, progressMap)?.trackId
                    val now = System.currentTimeMillis()
                    val shouldNotify = !isForegroundStarted ||
                        ids.size != lastNotifiedQueueSize ||
                        activeTrackId != lastNotifiedTrackId ||
                        (now - lastNotificationUpdateAtMs) >= NOTIFICATION_THROTTLE_MS
                    if (!shouldNotify) return@collectLatest

                    lastNotificationUpdateAtMs = now
                    lastNotifiedQueueSize = ids.size
                    lastNotifiedTrackId = activeTrackId
                    val notification = buildNotification(ids, progressMap)
                    if (!isForegroundStarted) {
                        startForegroundCompat(notification)
                    } else {
                        val nm = getSystemService(NotificationManager::class.java)
                        runCatching { nm?.notify(NOTIFICATION_ID, notification) }
                    }
                }
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
        }
    }

    private fun stopForegroundCompat() {
        isForegroundStarted = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Загрузки треков",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Прогресс фоновой загрузки треков для офлайн-прослушивания"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun pickActiveTrackProgress(
        downloadingIds: Set<String>,
        progressMap: Map<String, TrackDownloadProgress>
    ): TrackDownloadProgress? {
        return downloadingIds
            .mapNotNull { progressMap[it] }
            .maxByOrNull { it.downloadedBytes }
    }

    private fun buildNotification(
        downloadingIds: Set<String>,
        progressMap: Map<String, TrackDownloadProgress>
    ): Notification {
        val activeProgress = pickActiveTrackProgress(downloadingIds, progressMap)
        val remainingCount = downloadingIds.size
        val titleText = if (remainingCount > 1) {
            "Загрузка треков ($remainingCount в очереди)"
        } else {
            "Офлайн-загрузка"
        }
        val contentText = activeProgress?.let { prog ->
            if (prog.totalBytes > 0L) {
                "${prog.title} • ${prog.percent}%"
            } else {
                prog.title
            }
        } ?: "Подготовка аудиофайла..."

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            102,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hasDeterminate = activeProgress != null && activeProgress.totalBytes > 0L
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sonora)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(
                100,
                activeProgress?.percent ?: 0,
                !hasDeterminate
            )
            .addAction(
                0,
                "Отменить",
                cancelPendingIntent
            )
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_SYNC = "com.example.action.DOWNLOAD_SYNC"
        const val ACTION_CANCEL_ALL = "com.example.action.DOWNLOAD_CANCEL_ALL"
        private const val CHANNEL_ID = "sonora_downloads"
        private const val NOTIFICATION_ID = 4102
        private const val NOTIFICATION_THROTTLE_MS = 350L
    }
}
