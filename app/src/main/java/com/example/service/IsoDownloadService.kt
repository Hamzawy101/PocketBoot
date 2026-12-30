package com.example.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.UsbForgeApplication
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.DownloadTaskStatus
import com.example.data.local.DownloadVerificationStatus
import com.example.data.repository.DownloadCompletionNotice
import com.example.usb.ActiveTaskControl
import com.example.usb.DownloadMath
import com.example.usb.IsoDownloadEngine
import com.example.usb.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class IsoDownloadService : Service() {

    companion object {
        const val CHANNEL_PROGRESS_ID = "usbforge_iso_download_progress"
        const val CHANNEL_ALERTS_ID = "usbforge_iso_download_alerts"
        const val NOTIFICATION_PROGRESS_ID = 4201
        const val NOTIFICATION_ALERT_BASE_ID = 4300

        const val ACTION_START_QUEUE = "com.example.action.ISO_START_QUEUE"
        const val ACTION_PAUSE_TASK = "com.example.action.ISO_PAUSE_TASK"
        const val ACTION_PAUSE_ALL = "com.example.action.ISO_PAUSE_ALL"
        const val ACTION_RESUME_TASK = "com.example.action.ISO_RESUME_TASK"
        const val ACTION_RESUME_ALL = "com.example.action.ISO_RESUME_ALL"
        const val ACTION_CANCEL_TASK = "com.example.action.ISO_CANCEL_TASK"

        const val EXTRA_TASK_ID = "extra_task_id"

        fun createStartQueueIntent(context: Context): Intent =
            Intent(context, IsoDownloadService::class.java).apply { action = ACTION_START_QUEUE }

        fun createPauseTaskIntent(context: Context, taskId: String): Intent =
            Intent(context, IsoDownloadService::class.java).apply {
                action = ACTION_PAUSE_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }

        fun createPauseAllIntent(context: Context): Intent =
            Intent(context, IsoDownloadService::class.java).apply { action = ACTION_PAUSE_ALL }

        fun createResumeTaskIntent(context: Context, taskId: String): Intent =
            Intent(context, IsoDownloadService::class.java).apply {
                action = ACTION_RESUME_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }

        fun createResumeAllIntent(context: Context): Intent =
            Intent(context, IsoDownloadService::class.java).apply { action = ACTION_RESUME_ALL }

        fun createCancelTaskIntent(context: Context, taskId: String): Intent =
            Intent(context, IsoDownloadService::class.java).apply {
                action = ACTION_CANCEL_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controlSignals = ConcurrentHashMap<String, ActiveTaskControl>()
    private var workerJob: Job? = null
    private var activeTaskId: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotificationUpdateMs = 0L
    private lateinit var engine: IsoDownloadEngine

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = IsoDownloadEngine(this)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as UsbForgeApplication
        val repo = app.downloadQueueRepository

        when (intent?.action) {
            ACTION_PAUSE_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (taskId != null) {
                    controlSignals[taskId] = ActiveTaskControl.PAUSE_REQUESTED
                    serviceScope.launch {
                        repo.markPaused(taskId)
                        ensureQueueWorkerRunning(app)
                    }
                }
            }

            ACTION_PAUSE_ALL -> {
                activeTaskId?.let { controlSignals[it] = ActiveTaskControl.PAUSE_REQUESTED }
                serviceScope.launch {
                    val all = repo.tasks.first()
                    all.filter { it.taskStatus == DownloadTaskStatus.QUEUED || it.taskStatus == DownloadTaskStatus.DOWNLOADING }
                        .forEach { t ->
                            controlSignals[t.taskId] = ActiveTaskControl.PAUSE_REQUESTED
                            repo.markPaused(t.taskId, "All downloads paused")
                        }
                }
            }

            ACTION_RESUME_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (taskId != null) {
                    controlSignals[taskId] = ActiveTaskControl.RUNNING
                    startForegroundSafely(
                        buildProgressNotification(
                            title = "Resuming ISO Download...",
                            detail = "Preparing transfer queue",
                            progress = 0,
                            indeterminate = true,
                            activeTaskId = taskId,
                            queuedExtra = 0
                        )
                    )
                    serviceScope.launch {
                        repo.markQueuedForResume(taskId)
                        ensureQueueWorkerRunning(app)
                    }
                }
            }

            ACTION_RESUME_ALL -> {
                serviceScope.launch {
                    val all = repo.tasks.first()
                    val resumable = all.filter {
                        it.taskStatus == DownloadTaskStatus.PAUSED || it.taskStatus == DownloadTaskStatus.FAILED
                    }
                    if (resumable.isNotEmpty()) {
                        startForegroundSafely(
                            buildProgressNotification(
                                title = "Resuming ${resumable.size} ISO Download(s)...",
                                detail = "Preparing transfer queue",
                                progress = 0,
                                indeterminate = true,
                                activeTaskId = resumable.first().taskId,
                                queuedExtra = (resumable.size - 1).coerceAtLeast(0)
                            )
                        )
                        resumable.forEach {
                            controlSignals[it.taskId] = ActiveTaskControl.RUNNING
                            repo.markQueuedForResume(it.taskId)
                        }
                        ensureQueueWorkerRunning(app)
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }

            ACTION_CANCEL_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (taskId != null) {
                    controlSignals[taskId] = ActiveTaskControl.CANCEL_REQUESTED
                    serviceScope.launch {
                        if (activeTaskId != taskId) {
                            repo.markCancelledAndRemoveStaging(taskId)
                        }
                    }
                }
            }

            ACTION_START_QUEUE, null -> {
                startForegroundSafely(
                    buildProgressNotification(
                        title = "Starting ISO Download Manager",
                        detail = "Checking download queue...",
                        progress = 0,
                        indeterminate = true,
                        activeTaskId = null,
                        queuedExtra = 0
                    )
                )
                ensureQueueWorkerRunning(app)
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureQueueWorkerRunning(app: UsbForgeApplication) {
        if (workerJob?.isActive == true) return
        val repo = app.downloadQueueRepository
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        acquireWakeLock()
        workerJob = serviceScope.launch {
            try {
                while (true) {
                    val next = repo.getNextQueuedTask() ?: break
                    activeTaskId = next.taskId
                    controlSignals[next.taskId] = ActiveTaskControl.RUNNING

                    val remainingQueued = repo.tasks.first()
                        .count { it.taskStatus == DownloadTaskStatus.QUEUED && it.taskId != next.taskId }

                    updateProgressNotification(nm, next, remainingQueued, force = true)

                    val finished = engine.executeTask(
                        initialTask = next,
                        getControlSignal = { id -> controlSignals[id] ?: ActiveTaskControl.RUNNING },
                        onTaskUpdate = { updated ->
                            repo.upsertTask(updated)
                            val queuedCount = repo.tasks.first()
                                .count { it.taskStatus == DownloadTaskStatus.QUEUED && it.taskId != updated.taskId }
                            updateProgressNotification(nm, updated, queuedCount, force = false)
                        }
                    )

                    activeTaskId = null
                    controlSignals.remove(next.taskId)

                    when (finished.taskStatus) {
                        DownloadTaskStatus.COMPLETED -> {
                            val isVerified = finished.shaVerificationStatus == DownloadVerificationStatus.VERIFIED
                            val shaMsg = DownloadMath.formatCompletionShaSummary(
                                finished.shaVerificationStatus,
                                finished.computedSha256
                            )
                            val shortMsg = if (isVerified) {
                                "${finished.fileName} saved to ${finished.targetFolderName} (SHA-256 verified)."
                            } else {
                                "${finished.fileName} saved to ${finished.targetFolderName} — NOT verified."
                            }
                            val detailedMsg = "${finished.fileName} (${formatBytes(finished.bytesDownloaded)}) saved to ${finished.targetFolderName} ($shaMsg)."
                            postAlertNotification(nm, finished.fileName.hashCode(), "ISO Download Complete", shortMsg)
                            repo.emitCompletionNotice(
                                DownloadCompletionNotice(
                                    taskId = finished.taskId,
                                    title = "ISO Download Complete",
                                    message = detailedMsg,
                                    isSuccess = true,
                                    exportedUri = finished.exportedFileUri,
                                    shortMessage = shortMsg,
                                    detailedMessage = detailedMsg
                                )
                            )
                        }
                        DownloadTaskStatus.FAILED -> {
                            val detailMsg = finished.errorMessage ?: "Download failed for ${finished.fileName}"
                            val shortMsg = "Could not download ${finished.fileName}. Tap Retry in Queue."
                            postAlertNotification(nm, finished.fileName.hashCode(), "Download Failed", shortMsg)
                            repo.emitCompletionNotice(
                                DownloadCompletionNotice(
                                    taskId = finished.taskId,
                                    title = "Download Failed",
                                    message = detailMsg,
                                    isSuccess = false,
                                    shortMessage = shortMsg,
                                    detailedMessage = detailMsg
                                )
                            )
                        }
                        else -> Unit
                    }
                }
            } finally {
                activeTaskId = null
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_PROGRESS_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_PROGRESS_ID, notification)
        }
    }

    private fun updateProgressNotification(
        nm: NotificationManager,
        task: DownloadTaskEntity,
        queuedExtra: Int,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdateMs < 450L) return
        lastNotificationUpdateMs = now

        val pct = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
        val indeterminate = task.taskStatus == DownloadTaskStatus.VERIFYING ||
            task.taskStatus == DownloadTaskStatus.EXPORTING ||
            task.totalBytes <= 0L

        val title = when (task.taskStatus) {
            DownloadTaskStatus.VERIFYING -> "Verifying SHA-256: ${task.fileName}"
            DownloadTaskStatus.EXPORTING -> "Saving to folder: ${task.fileName}"
            else -> if (pct > 0) "Downloading ${task.fileName} ($pct%)" else "Downloading ${task.fileName}"
        }

        val speedStr = DownloadMath.formatSpeed(task.speedBytesPerSec)
        val etaStr = DownloadMath.formatEta(task.etaSeconds)
        val queueSuffix = if (queuedExtra > 0) " • +$queuedExtra queued" else ""
        val detail = when (task.taskStatus) {
            DownloadTaskStatus.VERIFYING, DownloadTaskStatus.EXPORTING ->
                "${task.statusDetail.orEmpty()}$queueSuffix"
            else -> {
                val totalStr = if (task.totalBytes > 0L) formatBytes(task.totalBytes) else "..."
                "${formatBytes(task.bytesDownloaded)}/$totalStr • $speedStr • ETA $etaStr$queueSuffix"
            }
        }

        nm.notify(
            NOTIFICATION_PROGRESS_ID,
            buildProgressNotification(
                title = title,
                detail = detail,
                progress = pct,
                indeterminate = indeterminate,
                activeTaskId = task.taskId,
                queuedExtra = queuedExtra
            )
        )
    }

    private fun buildProgressNotification(
        title: String,
        detail: String,
        progress: Int,
        indeterminate: Boolean,
        activeTaskId: String?,
        queuedExtra: Int
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)

        if (activeTaskId != null) {
            val pausePi = PendingIntent.getService(
                this,
                10,
                createPauseTaskIntent(this, activeTaskId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelPi = PendingIntent.getService(
                this,
                11,
                createCancelTaskIntent(this, activeTaskId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_media_pause, if (queuedExtra > 0) "Pause" else "Pause", pausePi)
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPi)
        }
        return builder.build()
    }

    private fun postAlertNotification(nm: NotificationManager, tagSeed: Int, title: String, message: String) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ALERT_BASE_ID + (tagSeed and 0xFF), notif)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                getString(R.string.notification_channel_iso_progress_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_iso_progress_desc)
            }
            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS_ID,
                getString(R.string.notification_channel_iso_alerts_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notification_channel_iso_alerts_desc)
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(alertsChannel)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketBoot::IsoDownloadWakeLock").apply {
            acquire(2 * 60 * 60 * 1000L) // 2-hour max safety lock
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
