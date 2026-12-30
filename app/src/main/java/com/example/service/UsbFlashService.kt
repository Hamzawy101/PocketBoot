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
import com.example.data.local.AppSettings
import com.example.usb.ClusterSizeChoice
import com.example.usb.FlashEngineKind
import com.example.usb.FlashMode
import com.example.usb.FlashOptions
import com.example.usb.FlashProgressState
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageArchiveContainer
import com.example.usb.ImageKind
import com.example.usb.PartitionSchemeChoice
import com.example.usb.RufusBootSelection
import com.example.usb.RufusFileSystem
import com.example.usb.RufusImageOption
import com.example.usb.UsbDeviceInfo
import com.example.usb.WindowsCustomOptions
import com.example.usb.formatBytes
import com.example.logs.AppLogBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

class UsbFlashService : Service() {

    companion object {
        const val CHANNEL_ID = "usbforge_flash_channel"
        const val NOTIFICATION_ID = 4001

        const val ACTION_START_FLASH = "com.example.action.START_FLASH"
        const val ACTION_ABORT_FLASH = "com.example.action.ABORT_FLASH"

        internal const val WAKE_LOCK_LEASE_MS = 10 * 60 * 1000L
        internal const val WAKE_LOCK_RENEW_INTERVAL_MS = 5 * 60 * 1000L

        private const val EXTRA_DEVICE_ID = "extra_device_id"
        private const val EXTRA_IMAGE_URI = "extra_image_uri"
        private const val EXTRA_IMAGE_NAME = "extra_image_name"
        private const val EXTRA_IMAGE_SIZE = "extra_image_size"
        private const val EXTRA_IMAGE_KIND = "extra_image_kind"
        private const val EXTRA_ARCHIVE_CONTAINER = "extra_archive_container"
        private const val EXTRA_INNER_ENTRY_NAME = "extra_inner_entry_name"
        private const val EXTRA_PAYLOAD_BYTES = "extra_payload_bytes"
        private const val EXTRA_FLASH_MODE = "extra_flash_mode"

        private const val EXTRA_ENGINE_KIND = "extra_engine_kind"
        private const val EXTRA_BOOT_SELECTION = "extra_boot_selection"
        private const val EXTRA_IMAGE_OPTION = "extra_image_option"
        private const val EXTRA_PART_SCHEME = "extra_part_scheme"
        private const val EXTRA_FILE_SYSTEM = "extra_file_system"
        private const val EXTRA_CLUSTER_KB = "extra_cluster_kb"
        private const val EXTRA_VOLUME_LABEL = "extra_volume_label"
        private const val EXTRA_QUICK_FORMAT = "extra_quick_format"
        private const val EXTRA_BAD_BLOCKS_PASSES = "extra_bad_blocks_passes"
        private const val EXTRA_OLD_BIOS_FIXES = "extra_old_bios_fixes"
        private const val EXTRA_RUFUS_MBR_BIOS_ID = "extra_rufus_mbr_bios_id"
        private const val EXTRA_EXTENDED_LABEL = "extra_extended_label"
        private const val EXTRA_PERSIST_MB = "extra_persist_mb"
        private const val EXTRA_VERIFY_ETCHER = "extra_verify_etcher"
        private const val EXTRA_ALLOW_LARGE_ETCHER = "extra_allow_large_etcher"

        private const val EXTRA_WIN_BYPASS_TPM = "extra_win_bypass_tpm"
        private const val EXTRA_WIN_BYPASS_MSA = "extra_win_bypass_msa"
        private const val EXTRA_WIN_NO_BITLOCKER = "extra_win_no_bitlocker"
        private const val EXTRA_WIN_NO_PRIVACY = "extra_win_no_privacy"
        private const val EXTRA_WIN_LOCAL_USER = "extra_win_local_user"
        private const val EXTRA_WIN_USERNAME = "extra_win_username"
        private const val EXTRA_WIN_SET_REGIONAL = "extra_win_set_regional"
        private const val EXTRA_WIN_REGIONAL_TAG = "extra_win_regional_tag"

        fun createStartIntent(
            context: Context,
            device: UsbDeviceInfo,
            image: ImageAnalysisResult,
            mode: FlashMode,
            options: FlashOptions = FlashOptions()
        ): Intent = Intent(context, UsbFlashService::class.java).apply {
            action = ACTION_START_FLASH
            putExtra(EXTRA_DEVICE_ID, device.deviceId)
            putExtra(EXTRA_IMAGE_URI, image.uriString)
            putExtra(EXTRA_IMAGE_NAME, image.displayName)
            putExtra(EXTRA_IMAGE_SIZE, image.sizeBytes)
            putExtra(EXTRA_IMAGE_KIND, image.detectedKind.name)
            putExtra(EXTRA_ARCHIVE_CONTAINER, image.archiveContainer.name)
            putExtra(EXTRA_INNER_ENTRY_NAME, image.innerEntryName)
            putExtra(EXTRA_PAYLOAD_BYTES, image.estimatedPayloadBytes)
            putExtra(EXTRA_FLASH_MODE, mode.name)

            putExtra(EXTRA_ENGINE_KIND, options.engineKind.name)
            putExtra(EXTRA_BOOT_SELECTION, options.bootSelection.name)
            putExtra(EXTRA_IMAGE_OPTION, options.imageOption.name)
            putExtra(EXTRA_PART_SCHEME, options.partitionScheme.name)
            putExtra(EXTRA_FILE_SYSTEM, options.fileSystem.name)
            putExtra(EXTRA_CLUSTER_KB, options.clusterSize.kb)
            putExtra(EXTRA_VOLUME_LABEL, options.volumeLabel)
            putExtra(EXTRA_QUICK_FORMAT, options.quickFormat)
            putExtra(EXTRA_BAD_BLOCKS_PASSES, options.badBlocksPasses)
            putExtra(EXTRA_OLD_BIOS_FIXES, options.addOldBiosFixes)
            putExtra(EXTRA_RUFUS_MBR_BIOS_ID, options.rufusMbrBiosId)
            putExtra(EXTRA_EXTENDED_LABEL, options.createExtendedLabelIcon)
            putExtra(EXTRA_PERSIST_MB, options.persistenceSizeMb)
            putExtra(EXTRA_VERIFY_ETCHER, options.verifyEtcherWrite)
            putExtra(EXTRA_ALLOW_LARGE_ETCHER, options.allowLargeDriveEtcher)

            putExtra(EXTRA_WIN_BYPASS_TPM, options.windowsOptions.bypassTpmSecureBootRam)
            putExtra(EXTRA_WIN_BYPASS_MSA, options.windowsOptions.bypassMicrosoftAccount)
            putExtra(EXTRA_WIN_NO_BITLOCKER, options.windowsOptions.disableBitLocker)
            putExtra(EXTRA_WIN_NO_PRIVACY, options.windowsOptions.disableDataCollection)
            putExtra(EXTRA_WIN_LOCAL_USER, options.windowsOptions.createLocalUser)
            putExtra(EXTRA_WIN_USERNAME, options.windowsOptions.localUsername)
            putExtra(EXTRA_WIN_SET_REGIONAL, options.windowsOptions.setRegionalOptions)
            putExtra(EXTRA_WIN_REGIONAL_TAG, options.windowsOptions.regionalLocaleTag)
        }

        fun createAbortIntent(context: Context): Intent =
            Intent(context, UsbFlashService::class.java).apply {
                action = ACTION_ABORT_FLASH
            }

        internal interface WakeLockLease {
            val isHeld: Boolean
            fun acquire(timeoutMs: Long)
            fun release()
        }

        internal class RenewingWakeLockController(
            private val leaseMs: Long = WAKE_LOCK_LEASE_MS,
            private val renewIntervalMs: Long = WAKE_LOCK_RENEW_INTERVAL_MS
        ) {
            private var activeLease: WakeLockLease? = null
            private var renewJob: Job? = null

            fun acquireAndRenew(scope: CoroutineScope, leaseProvider: () -> WakeLockLease) {
                val lease = activeLease ?: leaseProvider().also { activeLease = it }
                if (!lease.isHeld) {
                    lease.acquire(leaseMs)
                }
                if (renewJob?.isActive == true) return
                renewJob = scope.launch {
                    while (isActive) {
                        delay(renewIntervalMs)
                        if (!isActive) break
                        activeLease?.acquire(leaseMs)
                    }
                }
            }

            fun release() {
                renewJob?.cancel()
                renewJob = null
                val lease = activeLease
                activeLease = null
                runCatching {
                    if (lease?.isHeld == true) lease.release()
                }
            }
        }

        internal interface TimeoutController {
            fun logTimeout(message: String)
            fun requestCancel()
            fun cancelObserverAndFlash()
            fun postTimeoutNotification(title: String, text: String)
            fun releaseWakeLock()
            fun detachAndStop(startId: Int)
        }

        internal fun handleForegroundServiceTimeout(
            startId: Int,
            fgsType: Int?,
            controller: TimeoutController
        ) {
            val typeLabel = fgsType?.let { "fgsType=$it" } ?: "legacy"
            val msg = "Android foreground service timeout reached (startId=$startId, $typeLabel). Cancelling active flash and stopping service."
            controller.logTimeout(msg)
            controller.requestCancel()
            controller.cancelObserverAndFlash()
            controller.postTimeoutNotification(
                title = "Flash Timed Out",
                text = "System time limit reached for background USB transfer. Operation was cancelled."
            )
            controller.releaseWakeLock()
            controller.detachAndStop(startId)
        }

        internal enum class StartDecision {
            STARTED,
            REJECTED_ALREADY_RUNNING,
            ABORT_REQUESTED,
            ABORT_NO_ACTIVE_FLASH,
            INVALID_REQUEST
        }

        internal interface FlashServiceController {
            val isFlashRunning: Boolean
            fun ensureForeground(title: String, text: String, indeterminate: Boolean, ongoing: Boolean)
            fun resetProgressState()
            fun requestCancel()
            fun acquireWakeLock()
            fun observeProgress()
            fun launchFlash()
            fun stopAndClearForeground()
            fun logWarning(message: String)
        }

        internal fun dispatchStartAction(
            action: String?,
            hasUri: Boolean,
            hasDevice: Boolean,
            imageName: String,
            deviceName: String?,
            controller: FlashServiceController
        ): StartDecision {
            return when (action) {
                ACTION_ABORT_FLASH -> {
                    controller.ensureForeground(
                        title = "Aborting USB Operation",
                        text = "Cancelling active flash...",
                        indeterminate = true,
                        ongoing = false
                    )
                    if (controller.isFlashRunning) {
                        controller.requestCancel()
                        StartDecision.ABORT_REQUESTED
                    } else {
                        controller.stopAndClearForeground()
                        StartDecision.ABORT_NO_ACTIVE_FLASH
                    }
                }

                ACTION_START_FLASH -> {
                    if (controller.isFlashRunning) {
                        controller.ensureForeground(
                            title = "USB Operation in Progress",
                            text = "A flash operation is already running.",
                            indeterminate = true,
                            ongoing = true
                        )
                        controller.logWarning("Rejected concurrent flash request for $imageName: flash already running.")
                        return StartDecision.REJECTED_ALREADY_RUNNING
                    }

                    if (!hasUri || !hasDevice) {
                        controller.ensureForeground(
                            title = "Preparing USB Operation",
                            text = "Image or target USB device is unavailable.",
                            indeterminate = false,
                            ongoing = false
                        )
                        controller.logWarning(
                            "Rejected flash request: missing ${if (!hasUri) "image URI" else "target USB device"}."
                        )
                        controller.stopAndClearForeground()
                        return StartDecision.INVALID_REQUEST
                    }

                    controller.ensureForeground(
                        title = "Preparing USB Operation",
                        text = "$imageName → ${deviceName ?: "USB Device"}",
                        indeterminate = true,
                        ongoing = true
                    )
                    controller.resetProgressState()
                    controller.acquireWakeLock()
                    controller.observeProgress()
                    controller.launchFlash()
                    StartDecision.STARTED
                }

                else -> {
                    controller.ensureForeground(
                        title = "PocketBoot Service",
                        text = "No pending USB operation.",
                        indeterminate = false,
                        ongoing = false
                    )
                    controller.stopAndClearForeground()
                    StartDecision.INVALID_REQUEST
                }
            }
        }

        internal fun observeProgressState(
            progressFlow: StateFlow<FlashProgressState>,
            scope: CoroutineScope,
            onActive: (FlashProgressState.Active) -> Unit,
            onCompleted: (FlashProgressState.Completed) -> Unit,
            onFailed: (FlashProgressState.Failed) -> Unit,
            onCancelled: () -> Unit
        ): Job = scope.launch {
            progressFlow.collectLatest { state ->
                when (state) {
                    is FlashProgressState.Active -> onActive(state)
                    is FlashProgressState.Completed -> onCompleted(state)
                    is FlashProgressState.Failed -> onFailed(state)
                    FlashProgressState.Cancelled -> onCancelled()
                    FlashProgressState.Idle -> Unit
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var flashJob: Job? = null
    private var observerJob: Job? = null
    private val wakeLockController = RenewingWakeLockController()
    private var lastNotification: Notification? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as UsbForgeApplication
        val action = intent?.action
        val uriString = intent?.getStringExtra(EXTRA_IMAGE_URI)
        val imageName = intent?.getStringExtra(EXTRA_IMAGE_NAME) ?: "image.iso"
        val deviceId = intent?.getIntExtra(EXTRA_DEVICE_ID, -1) ?: -1
        val deviceInfo = if (action == ACTION_START_FLASH && deviceId != -1) {
            app.usbDeviceManager.devices.value.firstOrNull { it.deviceId == deviceId }
        } else {
            null
        }

        val controller = object : FlashServiceController {
            override val isFlashRunning: Boolean
                get() = flashJob?.isActive == true || app.flashEngine.progressState.value is FlashProgressState.Active

            override fun ensureForeground(title: String, text: String, indeterminate: Boolean, ongoing: Boolean) {
                val notif = if (isFlashRunning && lastNotification != null) {
                    lastNotification!!
                } else {
                    buildProgressNotification(
                        title = title,
                        text = text,
                        progress = 0,
                        indeterminate = indeterminate,
                        ongoing = ongoing
                    )
                }
                startForegroundCompat(notif)
            }

            override fun resetProgressState() {
                app.flashEngine.resetState()
            }

            override fun requestCancel() {
                app.flashEngine.requestCancel()
            }

            override fun acquireWakeLock() {
                this@UsbFlashService.acquireWakeLock()
            }

            override fun observeProgress() {
                this@UsbFlashService.observeProgress(app)
            }

            override fun launchFlash() {
                val safeIntent = intent ?: return
                val safeUri = uriString ?: return
                val safeDevice = deviceInfo ?: return

                val imageSize = safeIntent.getLongExtra(EXTRA_IMAGE_SIZE, 0L)
                val kindName = safeIntent.getStringExtra(EXTRA_IMAGE_KIND) ?: ImageKind.UNKNOWN.name
                val containerName = safeIntent.getStringExtra(EXTRA_ARCHIVE_CONTAINER) ?: ImageArchiveContainer.NONE.name
                val innerEntryName = safeIntent.getStringExtra(EXTRA_INNER_ENTRY_NAME)
                val payloadBytes = safeIntent.getLongExtra(EXTRA_PAYLOAD_BYTES, imageSize)
                val modeName = safeIntent.getStringExtra(EXTRA_FLASH_MODE) ?: FlashMode.RAW_DD.name

                val kind = runCatching { ImageKind.valueOf(kindName) }.getOrDefault(ImageKind.UNKNOWN)
                val container = runCatching { ImageArchiveContainer.valueOf(containerName) }
                    .getOrDefault(ImageArchiveContainer.NONE)
                val mode = runCatching { FlashMode.valueOf(modeName) }.getOrDefault(FlashMode.RAW_DD)

                val analysis = ImageAnalysisResult(
                    uriString = safeUri,
                    displayName = imageName,
                    sizeBytes = imageSize,
                    detectedKind = kind,
                    osHint = "",
                    partitionHint = "",
                    bootable = true,
                    hasLargeInstallWim = false,
                    installWimSizeBytes = 0L,
                    recommendedMode = mode,
                    notes = emptyList(),
                    archiveContainer = container,
                    innerEntryName = innerEntryName,
                    estimatedPayloadBytes = payloadBytes
                )

                val engineKind = runCatching {
                    FlashEngineKind.valueOf(safeIntent.getStringExtra(EXTRA_ENGINE_KIND) ?: FlashEngineKind.RUFUS.name)
                }.getOrDefault(FlashEngineKind.RUFUS)
                val bootSel = runCatching {
                    RufusBootSelection.valueOf(safeIntent.getStringExtra(EXTRA_BOOT_SELECTION) ?: RufusBootSelection.DISK_OR_ISO.name)
                }.getOrDefault(RufusBootSelection.DISK_OR_ISO)
                val imgOpt = runCatching {
                    RufusImageOption.valueOf(safeIntent.getStringExtra(EXTRA_IMAGE_OPTION) ?: RufusImageOption.ISO_EXTRACT.name)
                }.getOrDefault(RufusImageOption.ISO_EXTRACT)
                val scheme = runCatching {
                    PartitionSchemeChoice.valueOf(safeIntent.getStringExtra(EXTRA_PART_SCHEME) ?: PartitionSchemeChoice.GPT.name)
                }.getOrDefault(PartitionSchemeChoice.GPT)
                val fs = runCatching {
                    RufusFileSystem.valueOf(safeIntent.getStringExtra(EXTRA_FILE_SYSTEM) ?: RufusFileSystem.FAT32.name)
                }.getOrDefault(RufusFileSystem.FAT32)
                val clusterKb = safeIntent.getIntExtra(EXTRA_CLUSTER_KB, 0)
                val cluster = ClusterSizeChoice.entries.firstOrNull { it.kb == clusterKb }
                    ?: ClusterSizeChoice.AUTO

                val options = FlashOptions(
                    engineKind = engineKind,
                    bootSelection = bootSel,
                    imageOption = imgOpt,
                    partitionScheme = scheme,
                    fileSystem = fs,
                    clusterSize = cluster,
                    volumeLabel = safeIntent.getStringExtra(EXTRA_VOLUME_LABEL) ?: "USBFORGE",
                    quickFormat = safeIntent.getBooleanExtra(EXTRA_QUICK_FORMAT, true),
                    badBlocksPasses = safeIntent.getIntExtra(EXTRA_BAD_BLOCKS_PASSES, 0),
                    addOldBiosFixes = safeIntent.getBooleanExtra(EXTRA_OLD_BIOS_FIXES, false),
                    rufusMbrBiosId = safeIntent.getBooleanExtra(EXTRA_RUFUS_MBR_BIOS_ID, false),
                    createExtendedLabelIcon = safeIntent.getBooleanExtra(EXTRA_EXTENDED_LABEL, false),
                    persistenceSizeMb = safeIntent.getIntExtra(EXTRA_PERSIST_MB, 0),
                    verifyEtcherWrite = safeIntent.getBooleanExtra(EXTRA_VERIFY_ETCHER, true),
                    allowLargeDriveEtcher = safeIntent.getBooleanExtra(EXTRA_ALLOW_LARGE_ETCHER, false),
                    windowsOptions = WindowsCustomOptions(
                        bypassTpmSecureBootRam = safeIntent.getBooleanExtra(EXTRA_WIN_BYPASS_TPM, false),
                        bypassMicrosoftAccount = safeIntent.getBooleanExtra(EXTRA_WIN_BYPASS_MSA, false),
                        disableBitLocker = safeIntent.getBooleanExtra(EXTRA_WIN_NO_BITLOCKER, false),
                        disableDataCollection = safeIntent.getBooleanExtra(EXTRA_WIN_NO_PRIVACY, false),
                        createLocalUser = safeIntent.getBooleanExtra(EXTRA_WIN_LOCAL_USER, false),
                        localUsername = safeIntent.getStringExtra(EXTRA_WIN_USERNAME) ?: "Admin",
                        setRegionalOptions = safeIntent.getBooleanExtra(EXTRA_WIN_SET_REGIONAL, false),
                        regionalLocaleTag = safeIntent.getStringExtra(EXTRA_WIN_REGIONAL_TAG) ?: ""
                    )
                )

                flashJob = serviceScope.launch {
                    val settings: AppSettings = app.settingsRepository.settingsFlow.first()
                    try {
                        app.flashEngine.flashImage(safeDevice, analysis, mode, settings, options)
                    } finally {
                        releaseWakeLock()
                    }
                }
            }

            override fun stopAndClearForeground() {
                releaseWakeLock()
                lastNotification = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            override fun logWarning(message: String) {
                AppLogBuffer.log("FlashService", message)
            }
        }

        dispatchStartAction(
            action = action,
            hasUri = uriString != null,
            hasDevice = deviceInfo != null,
            imageName = imageName,
            deviceName = deviceInfo?.productName,
            controller = controller
        )
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        lastNotification = notification
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun observeProgress(app: UsbForgeApplication) {
        observerJob?.cancel()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        observerJob = observeProgressState(
            progressFlow = app.flashEngine.progressState,
            scope = serviceScope,
            onActive = { state ->
                val pct = (state.progress * 100f).toInt().coerceIn(0, 100)
                val speedText = String.format(Locale.US, "%.1f MB/s", state.speedMbps)
                val notif = buildProgressNotification(
                    title = "${state.phase} ($pct%)",
                    text = "${formatBytes(state.bytesProcessed)} / ${formatBytes(state.totalBytes)} • $speedText",
                    progress = pct,
                    indeterminate = state.progress <= 0f,
                    ongoing = true
                )
                lastNotification = notif
                nm.notify(NOTIFICATION_ID, notif)
            },
            onCompleted = { state ->
                val notif = buildProgressNotification(
                    title = "Flash Complete: ${state.imageName}",
                    text = "${formatBytes(state.bytesWritten)} written to ${state.targetDeviceName}" +
                        if (state.verified) " (Verified)" else "",
                    progress = 100,
                    indeterminate = false,
                    ongoing = false
                )
                releaseWakeLock()
                lastNotification = null
                stopForeground(STOP_FOREGROUND_DETACH)
                nm.notify(NOTIFICATION_ID + 1, notif)
                stopSelf()
            },
            onFailed = { state ->
                val notif = buildProgressNotification(
                    title = "Flash Failed: ${state.imageName}",
                    text = state.reason,
                    progress = 0,
                    indeterminate = false,
                    ongoing = false
                )
                releaseWakeLock()
                lastNotification = null
                stopForeground(STOP_FOREGROUND_DETACH)
                nm.notify(NOTIFICATION_ID + 1, notif)
                stopSelf()
            },
            onCancelled = {
                releaseWakeLock()
                lastNotification = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        )
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)

        if (ongoing) {
            builder.setProgress(100, progress, indeterminate)
            val abortPi = PendingIntent.getService(
                this,
                1,
                createAbortIntent(this),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Abort", abortPi)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_flash_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_flash_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onTimeout(startId: Int) {
        onServiceTimeout(startId, fgsType = null)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onServiceTimeout(startId, fgsType = fgsType)
    }

    private fun onServiceTimeout(startId: Int, fgsType: Int?) {
        val app = application as UsbForgeApplication
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        handleForegroundServiceTimeout(
            startId = startId,
            fgsType = fgsType,
            controller = object : TimeoutController {
                override fun logTimeout(message: String) {
                    AppLogBuffer.log("FlashService", message)
                }

                override fun requestCancel() {
                    app.flashEngine.requestCancel()
                }

                override fun cancelObserverAndFlash() {
                    observerJob?.cancel()
                    observerJob = null
                    flashJob?.cancel()
                }

                override fun postTimeoutNotification(title: String, text: String) {
                    val notif = buildProgressNotification(
                        title = title,
                        text = text,
                        progress = 0,
                        indeterminate = false,
                        ongoing = false
                    )
                    nm.notify(NOTIFICATION_ID + 1, notif)
                }

                override fun releaseWakeLock() {
                    this@UsbFlashService.releaseWakeLock()
                }

                override fun detachAndStop(startId: Int) {
                    lastNotification = null
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf(startId)
                }
            }
        )
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLockController.acquireAndRenew(serviceScope) {
            val raw = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketBoot::FlashWakeLock")
            // Use non-reference-counted lock so periodic acquire(leaseMs) renews the lease instead of stacking holds.
            raw.setReferenceCounted(false)
            object : WakeLockLease {
                override val isHeld: Boolean get() = raw.isHeld
                override fun acquire(timeoutMs: Long) {
                    raw.acquire(timeoutMs)
                }
                override fun release() {
                    raw.release()
                }
            }
        }
    }

    private fun releaseWakeLock() {
        wakeLockController.release()
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
