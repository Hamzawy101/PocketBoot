package com.example.usb

import android.content.Context
import android.net.Uri
import com.example.data.local.AppSettings
import com.example.data.local.FlashHistoryEntity
import com.example.data.repository.HistoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import com.example.logs.AppLogBuffer
import java.security.MessageDigest
import java.util.Arrays
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.min

class UsbFlashEngine(
    private val context: Context,
    private val usbDeviceManager: UsbDeviceManager,
    private val historyRepository: HistoryRepository
) {
    private val _progressState = MutableStateFlow<FlashProgressState>(FlashProgressState.Idle)
    val progressState: StateFlow<FlashProgressState> = _progressState.asStateFlow()

    @Volatile
    private var cancelRequested = false

    fun requestCancel() {
        cancelRequested = true
    }

    fun resetState() {
        if (_progressState.value !is FlashProgressState.Active) {
            _progressState.value = FlashProgressState.Idle
        }
    }

    private data class PayloadStreamHandle(
        val inputStream: InputStream,
        val totalBytesHint: Long,
        val isExactSizeKnown: Boolean,
        val compressedBytesRead: (() -> Long)? = null,
        val compressedTotalBytes: Long = -1L,
        private val closeables: List<Closeable>
    ) : Closeable {
        override fun close() {
            runCatching { inputStream.close() }
            closeables.asReversed().forEach { runCatching { it.close() } }
        }
    }

    private class CountingInputStream(source: InputStream) : FilterInputStream(source) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0L) bytesRead += skipped
            return skipped
        }
    }

    private class BoundedInputStream(
        source: InputStream,
        private val maxBytes: Long
    ) : FilterInputStream(source) {
        private var remaining = maxBytes

        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = super.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val capped = min(len.toLong(), remaining).toInt()
            val n = super.read(b, off, capped)
            if (n > 0) remaining -= n
            return n
        }
    }

    suspend fun flashImage(
        deviceInfo: UsbDeviceInfo,
        image: ImageAnalysisResult,
        flashMode: FlashMode,
        settings: AppSettings,
        options: FlashOptions = FlashOptions()
    ) = withContext(Dispatchers.IO) {
        cancelRequested = false
        val startTimeMs = System.currentTimeMillis()
        var bytesWritten = 0L
        var verified = false
        val warnings = mutableListOf<String>()

        val engineLabel = if (options.engineKind == FlashEngineKind.BALENA_ETCHER) {
            "balenaEtcher: ${flashMode.label}"
        } else {
            "Rufus: ${flashMode.label}"
        }

        _progressState.value = FlashProgressState.Active(
            phase = "Initializing USB BOT",
            detail = "Claiming SCSI Mass Storage interface on ${deviceInfo.productName}...",
            progress = 0f,
            bytesProcessed = 0L,
            totalBytes = image.estimatedPayloadBytes.coerceAtLeast(image.sizeBytes).coerceAtLeast(1L),
            speedMbps = 0.0,
            etaSeconds = 0L,
            targetDeviceName = deviceInfo.productName,
            imageName = image.displayName,
            stepIndex = 1,
            totalSteps = if (options.engineKind == FlashEngineKind.BALENA_ETCHER) 3 else 1
        )

        try {
            val rawDevice = usbDeviceManager.getRawDevice(deviceInfo.deviceId)
                ?: throw IllegalStateException("Target USB device disconnected.")
            val connection = usbDeviceManager.openDeviceConnection(deviceInfo.deviceId)
                ?: throw IllegalStateException("USB permission missing or denied for ${deviceInfo.productName}.")

            val session = UsbMassStorageDriver.openSession(
                device = rawDevice,
                connection = connection,
                reopenConnection = { usbDeviceManager.openDeviceConnection(deviceInfo.deviceId) },
                warningListener = { warn ->
                    AppLogBuffer.log("UsbBOT", warn)
                    synchronized(warnings) { warnings.add(warn) }
                },
                isCancelled = { cancelRequested },
                isDeviceAttached = { usbDeviceManager.getRawDevice(deviceInfo.deviceId) != null }
            ).getOrThrow()
            session.use { scsi ->
                val driveInfo = scsi.probeDrive()
                if (!driveInfo.isReady) {
                    throw IllegalStateException("USB drive media is not ready (${driveInfo.senseSummary}).")
                }

                if (options.engineKind == FlashEngineKind.BALENA_ETCHER) {
                    val res = executeEtcherFlash(
                        scsi = scsi,
                        driveInfo = driveInfo,
                        image = image,
                        deviceInfo = deviceInfo,
                        settings = settings,
                        options = options,
                        startTimeMs = startTimeMs
                    )
                    bytesWritten = res.first
                    verified = res.second
                    synchronized(warnings) { warnings.addAll(res.third) }
                } else {
                    val res = executeRufusFlash(
                        scsi = scsi,
                        driveInfo = driveInfo,
                        image = image,
                        flashMode = flashMode,
                        deviceInfo = deviceInfo,
                        settings = settings,
                        options = options,
                        startTimeMs = startTimeMs
                    )
                    bytesWritten = res.first
                    verified = res.second
                    synchronized(warnings) { warnings.addAll(res.third) }
                }

                if (settings.autoSyncCache && !cancelRequested) {
                    _progressState.value = FlashProgressState.Active(
                        phase = "Flushing SCSI Write Cache",
                        detail = "Issuing SYNCHRONIZE CACHE (10) to commit blocks safely...",
                        progress = 1f,
                        bytesProcessed = bytesWritten,
                        totalBytes = bytesWritten.coerceAtLeast(1L),
                        speedMbps = 0.0,
                        etaSeconds = 0L,
                        targetDeviceName = deviceInfo.productName,
                        imageName = image.displayName
                    )
                    scsi.synchronizeCache()
                }
            }

            if (cancelRequested) {
                throw CancellationException("Aborted by user")
            }

            val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            val avgMbps = (bytesWritten / (1024.0 * 1024.0)) / (durationMs / 1000.0)

            historyRepository.recordFlashOperation(
                FlashHistoryEntity(
                    imageName = image.displayName,
                    imageUri = image.uriString,
                    imageKind = image.detectedKind.label,
                    imageSizeBytes = image.sizeBytes,
                    targetDeviceName = deviceInfo.productName,
                    targetVidPid = deviceInfo.vidPidHex,
                    flashMode = engineLabel,
                    status = "SUCCESS",
                    bytesWritten = bytesWritten,
                    averageSpeedMbps = avgMbps,
                    verified = verified,
                    durationMs = durationMs
                )
            )

            _progressState.value = FlashProgressState.Completed(
                imageName = image.displayName,
                targetDeviceName = deviceInfo.productName,
                bytesWritten = bytesWritten,
                averageSpeedMbps = avgMbps,
                durationMs = durationMs,
                verified = verified,
                warnings = warnings
            )
        } catch (ce: CancellationException) {
            val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            historyRepository.recordFlashOperation(
                FlashHistoryEntity(
                    imageName = image.displayName,
                    imageUri = image.uriString,
                    imageKind = image.detectedKind.label,
                    imageSizeBytes = image.sizeBytes,
                    targetDeviceName = deviceInfo.productName,
                    targetVidPid = deviceInfo.vidPidHex,
                    flashMode = engineLabel,
                    status = "CANCELLED",
                    bytesWritten = bytesWritten,
                    averageSpeedMbps = 0.0,
                    verified = false,
                    durationMs = durationMs,
                    errorMessage = "Aborted by user"
                )
            )
            _progressState.value = FlashProgressState.Cancelled
        } catch (e: Exception) {
            val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            val msg = e.message ?: "Unknown USB transfer error"
            historyRepository.recordFlashOperation(
                FlashHistoryEntity(
                    imageName = image.displayName,
                    imageUri = image.uriString,
                    imageKind = image.detectedKind.label,
                    imageSizeBytes = image.sizeBytes,
                    targetDeviceName = deviceInfo.productName,
                    targetVidPid = deviceInfo.vidPidHex,
                    flashMode = engineLabel,
                    status = "FAILED",
                    bytesWritten = bytesWritten,
                    averageSpeedMbps = 0.0,
                    verified = false,
                    durationMs = durationMs,
                    errorMessage = msg
                )
            )
            _progressState.value = FlashProgressState.Failed(
                imageName = image.displayName,
                targetDeviceName = deviceInfo.productName,
                reason = msg
            )
        }
    }

    // -------------------------------------------------------------------------
    // balenaEtcher 3-Step Pipeline
    // -------------------------------------------------------------------------

    private suspend fun executeEtcherFlash(
        scsi: UsbMassStorageDriver.ScsiSession,
        driveInfo: ScsiDriveInfo,
        image: ImageAnalysisResult,
        deviceInfo: UsbDeviceInfo,
        settings: AppSettings,
        options: FlashOptions,
        startTimeMs: Long
    ): Triple<Long, Boolean, List<String>> = coroutineScope {
        val warnings = mutableListOf<String>()

        if (driveInfo.totalBytes > 256L * 1024L * 1024L * 1024L && !options.allowLargeDriveEtcher) {
            throw IllegalStateException(
                "Large drive guard: ${deviceInfo.productName} (${formatBytes(driveInfo.totalBytes)}) exceeds 256 GB. Enable Large Drive override in Step 2 to continue."
            )
        }
        validateImageBeforeDestructiveStep(
            image = image,
            flashMode = FlashMode.RAW_DD,
            driveTotalBytes = driveInfo.totalBytes,
            probeImageReadable = { verifyImageStreamReadable(image) }
        )

        val (bytesWritten, sourceSha256) = streamPayloadWithDigest(
            scsi = scsi,
            driveInfo = driveInfo,
            image = image,
            deviceInfo = deviceInfo,
            settings = settings,
            startTimeMs = startTimeMs,
            phaseTitle = if (image.archiveContainer != ImageArchiveContainer.NONE &&
                image.archiveContainer != ImageArchiveContainer.FIXED_VHD
            ) {
                "Step 2/3: Decompressing & Flashing"
            } else {
                "Step 2/3: Flashing Image"
            },
            stepIndex = 2,
            totalSteps = 3
        )

        if (image.archiveContainer == ImageArchiveContainer.FIXED_VHD) {
            warnings.add("Stripped 512-byte Microsoft VHD 'conectix' footer and wrote exact virtual disk sectors.")
        } else if (image.archiveContainer != ImageArchiveContainer.NONE) {
            val inner = image.innerEntryName?.let { " ($it)" } ?: ""
            warnings.add("Decompressed ${image.archiveContainer.label}$inner on-the-fly (${formatBytes(bytesWritten)} written).")
        }

        var verified = false
        if ((options.verifyEtcherWrite || settings.verifyAfterFlash) && !cancelRequested) {
            scsi.synchronizeCache()
            verified = verifyWrittenDigest(
                scsi = scsi,
                driveInfo = driveInfo,
                deviceInfo = deviceInfo,
                image = image,
                bytesWritten = bytesWritten,
                expectedSha256 = sourceSha256,
                settings = settings,
                stepIndex = 3,
                totalSteps = 3
            )
            if (verified) {
                warnings.add("SHA-256 read-back validation passed (${sourceSha256.take(12)}...).")
            }
        }

        Triple(bytesWritten, verified, warnings)
    }

    // -------------------------------------------------------------------------
    // Rufus Engine (Full Feature Suite)
    // -------------------------------------------------------------------------

    private suspend fun executeRufusFlash(
        scsi: UsbMassStorageDriver.ScsiSession,
        driveInfo: ScsiDriveInfo,
        image: ImageAnalysisResult,
        flashMode: FlashMode,
        deviceInfo: UsbDeviceInfo,
        settings: AppSettings,
        options: FlashOptions,
        startTimeMs: Long
    ): Triple<Long, Boolean, List<String>> = coroutineScope {
        val warnings = mutableListOf<String>()
        var bytesWritten = 0L
        var verified = false
        val totalSteps = if (options.badBlocksPasses > 0) 2 else 1
        var currentStep = 1

        // 0. Validate image readability and fit BEFORE any destructive step (including bad blocks check)
        validateImageBeforeDestructiveStep(
            image = image,
            flashMode = flashMode,
            driveTotalBytes = driveInfo.totalBytes,
            probeImageReadable = { verifyImageStreamReadable(image) }
        )

        // 1. Optional Bad Blocks Check BEFORE formatting/writing
        if (options.badBlocksPasses in 1..4) {
            val summary = runBadBlocksCheck(
                scsi = scsi,
                driveInfo = driveInfo,
                deviceInfo = deviceInfo,
                image = image,
                passes = options.badBlocksPasses,
                stepIndex = currentStep,
                totalSteps = totalSteps
            )
            warnings.add(summary.description)
            currentStep++
        }

        if (cancelRequested) throw CancellationException("Aborted by user")

        // If !quickFormat on partition-based modes (except WINDOWS_UEFI_FAT32, which validates BEFORE erasing),
        // clear critical metadata regions first
        if (!options.quickFormat && flashMode != FlashMode.RAW_DD && flashMode != FlashMode.WINDOWS_UEFI_FAT32) {
            zeroMetadataRegion(scsi, driveInfo, deviceInfo, image, currentStep, totalSteps)
        }

        when (flashMode) {
            FlashMode.NON_BOOTABLE_FORMAT -> {
                val volLabel = options.volumeLabel.ifBlank { "USBFORGE" }
                _progressState.value = FlashProgressState.Active(
                    phase = "Formatting ${options.partitionScheme.label} + ${options.fileSystem.label}",
                    detail = "Writing partition table and ${options.fileSystem.label} metadata on ${deviceInfo.productName}...",
                    progress = 0.45f,
                    bytesProcessed = 0L,
                    totalBytes = 1024L * 1024L,
                    speedMbps = 0.0,
                    etaSeconds = 0L,
                    targetDeviceName = deviceInfo.productName,
                    imageName = image.displayName,
                    stepIndex = currentStep,
                    totalSteps = totalSteps
                )
                val formatOutcome = formatNonBootableWithVerification(
                    device = scsi,
                    options = options.copy(volumeLabel = volLabel),
                    verifyAfterFlash = settings.verifyAfterFlash,
                    isCancelled = { !isActive || cancelRequested }
                )
                bytesWritten = formatOutcome.first
                verified = formatOutcome.second
                warnings.add("Formatted ${deviceInfo.productName} cleanly as Non-Bootable ${options.partitionScheme.label} + ${options.fileSystem.label}.")
                if (verified) {
                    warnings.add("Read-back comparison verified partition table and ${options.fileSystem.label} metadata.")
                }
            }

            FlashMode.WINDOWS_UEFI_FAT32 -> {
                val result = executeWindowsUefiFat32Flash(
                    scsi = scsi,
                    driveInfo = driveInfo,
                    image = image,
                    deviceInfo = deviceInfo,
                    options = options,
                    verifyAfterFlash = settings.verifyAfterFlash,
                    startTimeMs = startTimeMs,
                    stepIndex = currentStep,
                    totalSteps = totalSteps
                )
                bytesWritten = result.bytesWritten
                verified = result.verified
                warnings.addAll(result.warnings)
                if (options.imageOption == RufusImageOption.WINDOWS_TO_GO) {
                    warnings.add("Configured for Windows To Go workflow (enable Windows Setup customizations if bypassing hardware/OOBE prompts).")
                }
            }

            FlashMode.RAW_DD -> {
                val (written, sha256) = streamPayloadWithDigest(
                    scsi = scsi,
                    driveInfo = driveInfo,
                    image = image,
                    deviceInfo = deviceInfo,
                    settings = settings,
                    startTimeMs = startTimeMs,
                    phaseTitle = "Flashing Raw DD Sectors",
                    stepIndex = currentStep,
                    totalSteps = totalSteps
                )
                bytesWritten = written
                if (settings.verifyAfterFlash && !cancelRequested) {
                    scsi.synchronizeCache()
                    verified = verifyWrittenDigest(
                        scsi = scsi,
                        driveInfo = driveInfo,
                        deviceInfo = deviceInfo,
                        image = image,
                        bytesWritten = bytesWritten,
                        expectedSha256 = sha256,
                        settings = settings,
                        stepIndex = currentStep,
                        totalSteps = totalSteps
                    )
                }
                if (options.persistenceSizeMb > 0 && !cancelRequested) {
                    val persProfile = Ext2PersistenceFormatter.resolveProfile(image.osHint, image.displayName)
                    _progressState.value = FlashProgressState.Active(
                        phase = "Creating Persistent Storage",
                        detail = "Formatting ${options.persistenceSizeMb} MB ext2 (${persProfile.defaultLabel}) partition...",
                        progress = 0.98f,
                        bytesProcessed = bytesWritten,
                        totalBytes = bytesWritten.coerceAtLeast(1L),
                        speedMbps = 0.0,
                        etaSeconds = 0L,
                        targetDeviceName = deviceInfo.productName,
                        imageName = image.displayName,
                        stepIndex = currentStep,
                        totalSteps = totalSteps
                    )
                    val persRes = Ext2PersistenceFormatter.createPersistencePartition(
                        device = scsi,
                        imageSizeBytes = bytesWritten,
                        requestedPersistenceMb = options.persistenceSizeMb,
                        profile = persProfile
                    )
                    if (persRes != null) {
                        val confNote = if (persRes.wrotePersistenceConf) " with /persistence.conf" else ""
                        val tableNote = if (persRes.usedGpt) "GPT" else "MBR"
                        warnings.add(
                            "Created ${formatBytes(persRes.sectorCount * 512L)} Linux ext2 persistence partition (${persRes.volumeLabel}$confNote, $tableNote, ${persRes.groupCount} block groups) at LBA ${persRes.startLba}."
                        )
                    } else {
                        warnings.add(
                            "Skipped persistence partition: insufficient trailing space or no free MBR/GPT slot after DD image."
                        )
                    }
                }
            }
        }

        Triple(bytesWritten, verified, warnings)
    }

    private suspend fun runBadBlocksCheck(
        scsi: UsbMassStorageDriver.ScsiSession,
        driveInfo: ScsiDriveInfo,
        deviceInfo: UsbDeviceInfo,
        image: ImageAnalysisResult,
        passes: Int,
        stepIndex: Int,
        totalSteps: Int
    ): BadBlocksSummary = coroutineScope {
        runBadBlocksVerification(
            device = scsi,
            totalBlocks = driveInfo.totalBlocks,
            blockSize = driveInfo.blockSize.coerceAtLeast(512),
            passes = passes,
            isCancelled = { !isActive || cancelRequested },
            onProgress = { phase, detail, progress, processed, total ->
                _progressState.value = FlashProgressState.Active(
                    phase = phase,
                    detail = detail,
                    progress = progress,
                    bytesProcessed = processed,
                    totalBytes = total,
                    speedMbps = 0.0,
                    etaSeconds = 0L,
                    targetDeviceName = deviceInfo.productName,
                    imageName = image.displayName,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps
                )
            }
        )
    }

    private fun zeroMetadataRegion(
        device: BlockDevice,
        driveInfo: ScsiDriveInfo,
        deviceInfo: UsbDeviceInfo,
        image: ImageAnalysisResult,
        stepIndex: Int,
        totalSteps: Int
    ) {
        val blockSize = driveInfo.blockSize.coerceAtLeast(512)
        val wipeBytes = min(driveInfo.totalBytes, 16L * 1024L * 1024L)
        val chunkBlocks = (65536 / blockSize).coerceIn(1, 128)
        val chunkBytes = chunkBlocks * blockSize
        val zeros = ByteArray(chunkBytes)
        var offset = 0L
        var lba = 0L
        while (offset < wipeBytes && !cancelRequested) {
            device.writeSectors(lba, zeros)
            offset += chunkBytes
            lba += chunkBlocks
            if (lba % 512L == 0L) {
                _progressState.value = FlashProgressState.Active(
                    phase = "Full Format Pre-Zero",
                    detail = "Clearing old filesystem structures (LBA $lba)...",
                    progress = (offset.toFloat() / wipeBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f),
                    bytesProcessed = offset,
                    totalBytes = wipeBytes,
                    speedMbps = 0.0,
                    etaSeconds = 0L,
                    targetDeviceName = deviceInfo.productName,
                    imageName = image.displayName,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Shared Streaming & Hashing Helpers
    // -------------------------------------------------------------------------

    private fun verifyImageStreamReadable(image: ImageAnalysisResult) {
        openPayloadStream(image).use { handle ->
            val probe = ByteArray(1)
            val read = handle.inputStream.read(probe)
            if (read <= 0) {
                throw IllegalStateException("Selected image '${image.displayName}' is empty or unreadable.")
            }
        }
    }

    private fun openPayloadStream(image: ImageAnalysisResult): PayloadStreamHandle {
        val uri = Uri.parse(image.uriString)
        val raw = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open image stream for reading.")
        val closeables = mutableListOf<Closeable>(raw)
        val buffered = BufferedInputStream(raw, 65536)
        closeables.add(buffered)

        return when (image.archiveContainer) {
            ImageArchiveContainer.NONE -> PayloadStreamHandle(
                inputStream = buffered,
                totalBytesHint = image.sizeBytes,
                isExactSizeKnown = image.sizeBytes > 0L,
                closeables = closeables
            )
            ImageArchiveContainer.FIXED_VHD -> {
                val diskBytes = (image.sizeBytes - 512L).coerceAtLeast(0L)
                val bounded = BoundedInputStream(buffered, diskBytes)
                closeables.add(bounded)
                PayloadStreamHandle(
                    inputStream = bounded,
                    totalBytesHint = diskBytes,
                    isExactSizeKnown = diskBytes > 0L,
                    closeables = closeables
                )
            }
            ImageArchiveContainer.GZIP -> {
                val counting = CountingInputStream(buffered)
                val gz = GZIPInputStream(counting, 65536)
                closeables.add(gz)
                // RFC 1952 gzip ISIZE is 32-bit mod 2^32 (wraps at 4 GiB), so never treat it as exact size.
                // Track compressed bytes consumed against the archive file size for smooth progress.
                PayloadStreamHandle(
                    inputStream = gz,
                    totalBytesHint = -1L,
                    isExactSizeKnown = false,
                    compressedBytesRead = { counting.bytesRead },
                    compressedTotalBytes = image.sizeBytes,
                    closeables = closeables
                )
            }
            ImageArchiveContainer.XZ -> {
                val counting = CountingInputStream(buffered)
                val xz = XZInputStream(counting)
                closeables.add(xz)
                PayloadStreamHandle(
                    inputStream = xz,
                    totalBytesHint = image.estimatedPayloadBytes,
                    isExactSizeKnown = false,
                    compressedBytesRead = { counting.bytesRead },
                    compressedTotalBytes = image.sizeBytes,
                    closeables = closeables
                )
            }
            ImageArchiveContainer.ZIP -> {
                val zis = ZipInputStream(buffered)
                closeables.add(zis)
                var entry = zis.nextEntry
                while (entry != null && entry.isDirectory) {
                    entry = zis.nextEntry
                }
                if (entry == null) {
                    closeables.asReversed().forEach { runCatching { it.close() } }
                    throw IllegalStateException("ZIP archive contains no flashable disk image file.")
                }
                val entrySize = if (entry.size > 0L) entry.size else image.estimatedPayloadBytes
                PayloadStreamHandle(
                    inputStream = zis,
                    totalBytesHint = entrySize,
                    isExactSizeKnown = entry.size > 0L,
                    closeables = closeables
                )
            }
        }
    }

    private suspend fun streamPayloadWithDigest(
        scsi: UsbMassStorageDriver.ScsiSession,
        driveInfo: ScsiDriveInfo,
        image: ImageAnalysisResult,
        deviceInfo: UsbDeviceInfo,
        settings: AppSettings,
        startTimeMs: Long,
        phaseTitle: String,
        stepIndex: Int,
        totalSteps: Int
    ): Pair<Long, String> = coroutineScope {
        val blockSize = driveInfo.blockSize.coerceAtLeast(512)
        val requestedBufBytes = settings.writeBufferKb * 1024
        var lastEmitMs = 0L

        openPayloadStream(image).use { handle ->
            val totalHint = handle.totalBytesHint
            val compressedReader = handle.compressedBytesRead
            val compressedTotal = handle.compressedTotalBytes
            val useCompressedProgress = compressedReader != null && compressedTotal > 0L

            streamInputToDeviceWithDigest(
                inputStream = handle.inputStream,
                device = scsi,
                totalBlocks = driveInfo.totalBlocks,
                blockSize = blockSize,
                writeBufferBytes = requestedBufBytes,
                totalBytesHint = totalHint,
                isExactSizeKnown = handle.isExactSizeKnown,
                isCancelled = { !isActive || cancelRequested },
                onProgress = { written, lba ->
                    val now = System.currentTimeMillis()
                    val compressedRead = compressedReader?.invoke() ?: -1L
                    val isFinalEmit = (useCompressedProgress && compressedRead >= compressedTotal) ||
                        (!useCompressedProgress && totalHint > 0L && written >= totalHint)
                    if (now - lastEmitMs >= 200L || isFinalEmit) {
                        lastEmitMs = now
                        val elapsedSec = ((now - startTimeMs) / 1000.0).coerceAtLeast(0.1)
                        val speedMbps = (written / (1024.0 * 1024.0)) / elapsedSec
                        val progressSnapshot = computeStreamProgress(
                            writtenBytes = written,
                            totalHintBytes = totalHint,
                            compressedReadBytes = compressedRead,
                            compressedTotalBytes = compressedTotal,
                            elapsedSeconds = elapsedSec
                        )

                        val detailText = if (useCompressedProgress) {
                            "Writing LBA $lba (${formatBytes(written)} written • ${formatBytes(progressSnapshot.processedBytes)} / ${formatBytes(progressSnapshot.totalBytes)} compressed)"
                        } else {
                            "Writing LBA $lba (${formatBytes(written)}" +
                                (if (totalHint > 0L) " / ${formatBytes(totalHint)}" else "") + ")"
                        }

                        _progressState.value = FlashProgressState.Active(
                            phase = phaseTitle,
                            detail = detailText,
                            progress = progressSnapshot.fraction,
                            bytesProcessed = progressSnapshot.processedBytes,
                            totalBytes = progressSnapshot.totalBytes.coerceAtLeast(1L),
                            speedMbps = speedMbps,
                            etaSeconds = progressSnapshot.etaSeconds,
                            targetDeviceName = deviceInfo.productName,
                            imageName = image.displayName,
                            stepIndex = stepIndex,
                            totalSteps = totalSteps
                        )
                    }
                }
            )
        }
    }

    private suspend fun verifyWrittenDigest(
        scsi: BlockDevice,
        driveInfo: ScsiDriveInfo,
        deviceInfo: UsbDeviceInfo,
        image: ImageAnalysisResult,
        bytesWritten: Long,
        expectedSha256: String,
        settings: AppSettings,
        stepIndex: Int,
        totalSteps: Int
    ): Boolean = coroutineScope {
        val blockSize = driveInfo.blockSize.coerceAtLeast(512)
        val alignedChunkBytes = ((settings.writeBufferKb * 1024 / blockSize).coerceIn(1, 256)) * blockSize
        val totalToVerify = bytesWritten.coerceAtLeast(1L)
        val targetDigest = MessageDigest.getInstance("SHA-256")

        var verifiedBytes = 0L
        var lba = 0L
        val verifyStartMs = System.currentTimeMillis()
        var lastEmitMs = 0L

        while (verifiedBytes < bytesWritten && isActive && !cancelRequested) {
            val remainingBytes = bytesWritten - verifiedBytes
            val chunkBytes = min(alignedChunkBytes.toLong(), remainingBytes).toInt()
            val sectorCount = ((chunkBytes + blockSize - 1) / blockSize).coerceAtLeast(1)
            val driveData = scsi.readSectors(lba, sectorCount)
            targetDigest.update(driveData, 0, chunkBytes)

            verifiedBytes += chunkBytes
            lba += sectorCount

            val now = System.currentTimeMillis()
            if (now - lastEmitMs >= 200L || verifiedBytes >= bytesWritten) {
                lastEmitMs = now
                val elapsedSec = ((now - verifyStartMs) / 1000.0).coerceAtLeast(0.1)
                val speedMbps = (verifiedBytes / (1024.0 * 1024.0)) / elapsedSec
                val rem = (bytesWritten - verifiedBytes).coerceAtLeast(0L)
                val eta = if (speedMbps > 0.05) (rem / (speedMbps * 1024.0 * 1024.0)).toLong() else 0L

                _progressState.value = FlashProgressState.Active(
                    phase = if (totalSteps == 3) "Step 3/3: Verifying SHA-256" else "Verifying Written Sectors",
                    detail = "Reading back LBA $lba (${formatBytes(verifiedBytes)} / ${formatBytes(totalToVerify)})...",
                    progress = (verifiedBytes.toFloat() / totalToVerify.toFloat()).coerceIn(0f, 1f),
                    bytesProcessed = verifiedBytes,
                    totalBytes = totalToVerify,
                    speedMbps = speedMbps,
                    etaSeconds = eta,
                    targetDeviceName = deviceInfo.productName,
                    imageName = image.displayName,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps
                )
            }
        }

        if (!cancelRequested && verifiedBytes >= bytesWritten) {
            val actualSha256 = targetDigest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                throw IllegalStateException(
                    "EVALIDATION: Verification mismatch! Expected SHA-256 ${expectedSha256.take(12)}..., got ${actualSha256.take(12)}... Target drive may have bad or counterfeit flash cells."
                )
            }
            return@coroutineScope true
        }
        false
    }

    private suspend fun executeWindowsUefiFat32Flash(
        scsi: UsbMassStorageDriver.ScsiSession,
        driveInfo: ScsiDriveInfo,
        image: ImageAnalysisResult,
        deviceInfo: UsbDeviceInfo,
        options: FlashOptions,
        verifyAfterFlash: Boolean,
        startTimeMs: Long,
        stepIndex: Int,
        totalSteps: Int
    ): OpticalDeployResult = coroutineScope {
        val uri = Uri.parse(image.uriString)
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { fis ->
                deployOpticalImageToFat32(
                    channel = fis.channel,
                    device = scsi,
                    imageDisplayName = image.displayName,
                    targetDeviceName = deviceInfo.productName,
                    options = options,
                    verifyAfterFlash = verifyAfterFlash,
                    startTimeMs = startTimeMs,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps,
                    wimMaxPartBytes = WimSplitter.DEFAULT_MAX_PART_BYTES,
                    isCancelled = { !isActive || cancelRequested },
                    preEraseHook = {
                        if (!options.quickFormat) {
                            zeroMetadataRegion(scsi, driveInfo, deviceInfo, image, stepIndex, totalSteps)
                        }
                    },
                    onProgress = { state -> _progressState.value = state }
                )
            }
        } ?: throw IllegalStateException("Unable to open ISO file descriptor.")
    }

    data class OpticalDeployResult(
        val bytesWritten: Long,
        val verified: Boolean,
        val warnings: List<String>
    )

    internal data class BadBlocksSummary(
        val isSampled: Boolean,
        val bytesTested: Long,
        val totalDriveBytes: Long,
        val sampleCount: Int,
        val passes: Int,
        val description: String
    )

    internal data class StreamProgressSnapshot(
        val processedBytes: Long,
        val totalBytes: Long,
        val fraction: Float,
        val etaSeconds: Long,
        val isCompressedProgress: Boolean
    )

    companion object {
        private const val FULL_BAD_BLOCKS_LIMIT_BYTES = 64L * 1024L * 1024L
        private const val BAD_BLOCKS_SAMPLE_COUNT = 256

        internal fun computeStreamProgress(
            writtenBytes: Long,
            totalHintBytes: Long,
            compressedReadBytes: Long,
            compressedTotalBytes: Long,
            elapsedSeconds: Double
        ): StreamProgressSnapshot {
            val safeElapsed = elapsedSeconds.coerceAtLeast(0.1)
            return if (compressedReadBytes >= 0L && compressedTotalBytes > 0L) {
                val clampedRead = compressedReadBytes.coerceAtMost(compressedTotalBytes)
                val fraction = (clampedRead.toFloat() / compressedTotalBytes.toFloat()).coerceIn(0f, 1f)
                val rateBytesPerSec = clampedRead.toDouble() / safeElapsed
                val remaining = (compressedTotalBytes - clampedRead).coerceAtLeast(0L)
                val eta = if (rateBytesPerSec > 1024.0 && remaining > 0L) {
                    (remaining / rateBytesPerSec).toLong()
                } else 0L
                StreamProgressSnapshot(
                    processedBytes = clampedRead,
                    totalBytes = compressedTotalBytes,
                    fraction = fraction,
                    etaSeconds = eta,
                    isCompressedProgress = true
                )
            } else {
                val displayTotal = if (totalHintBytes > 0L) totalHintBytes else writtenBytes.coerceAtLeast(1L)
                val fraction = if (totalHintBytes > 0L) {
                    (writtenBytes.toFloat() / totalHintBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val rateBytesPerSec = writtenBytes.toDouble() / safeElapsed
                val remaining = if (totalHintBytes > 0L) (totalHintBytes - writtenBytes).coerceAtLeast(0L) else 0L
                val eta = if (rateBytesPerSec > 1024.0 && remaining > 0L) {
                    (remaining / rateBytesPerSec).toLong()
                } else 0L
                StreamProgressSnapshot(
                    processedBytes = writtenBytes,
                    totalBytes = displayTotal,
                    fraction = fraction,
                    etaSeconds = eta,
                    isCompressedProgress = false
                )
            }
        }

        internal fun validateImageBeforeDestructiveStep(
            image: ImageAnalysisResult,
            flashMode: FlashMode,
            driveTotalBytes: Long,
            probeImageReadable: () -> Unit
        ) {
            if (flashMode == FlashMode.NON_BOOTABLE_FORMAT) {
                return
            }
            val knownPayloadBytes = when (image.archiveContainer) {
                // Never trust gzip ISIZE (32-bit wrapped) or unknown XZ uncompressed size for capacity rejection.
                ImageArchiveContainer.GZIP, ImageArchiveContainer.XZ -> -1L
                ImageArchiveContainer.FIXED_VHD -> if (image.estimatedPayloadBytes > 0L) {
                    image.estimatedPayloadBytes
                } else {
                    (image.sizeBytes - 512L).coerceAtLeast(0L)
                }
                ImageArchiveContainer.ZIP -> image.estimatedPayloadBytes
                ImageArchiveContainer.NONE -> image.estimatedPayloadBytes.coerceAtLeast(image.sizeBytes)
            }
            if (knownPayloadBytes > 0L && driveTotalBytes < knownPayloadBytes) {
                throw IllegalStateException(
                    "Target drive (${formatBytes(driveTotalBytes)}) is smaller than image (${formatBytes(knownPayloadBytes)}). Aborting before touching drive."
                )
            }
            probeImageReadable()
        }

        internal fun streamInputToDeviceWithDigest(
            inputStream: InputStream,
            device: BlockDevice,
            totalBlocks: Long,
            blockSize: Int,
            writeBufferBytes: Int,
            totalBytesHint: Long,
            isExactSizeKnown: Boolean,
            isCancelled: () -> Boolean = { false },
            onProgress: (written: Long, lba: Long) -> Unit = { _, _ -> }
        ): Pair<Long, String> {
            val safeBlockSize = blockSize.coerceAtLeast(512)
            val alignedChunkBytes = ((writeBufferBytes / safeBlockSize).coerceIn(1, 256)) * safeBlockSize
            val digest = MessageDigest.getInstance("SHA-256")

            var written = 0L
            var lba = 0L
            val buf = ByteArray(alignedChunkBytes)

            while (!isCancelled()) {
                var filled = 0
                while (filled < alignedChunkBytes) {
                    val read = inputStream.read(buf, filled, alignedChunkBytes - filled)
                    if (read < 0) break
                    filled += read
                }
                if (filled == 0) break

                digest.update(buf, 0, filled)
                val sectorCount = (filled + safeBlockSize - 1) / safeBlockSize
                if (lba + sectorCount > totalBlocks) {
                    throw IllegalStateException(
                        "Image exceeded target USB drive capacity (${formatBytes(totalBlocks * safeBlockSize)}) at LBA $lba."
                    )
                }
                val writeSize = sectorCount * safeBlockSize
                val payload = if (writeSize == buf.size) {
                    if (filled < writeSize) {
                        Arrays.fill(buf, filled, writeSize, 0.toByte())
                    }
                    buf
                } else {
                    val copy = buf.copyOf(writeSize)
                    if (filled < writeSize) {
                        Arrays.fill(copy, filled, writeSize, 0.toByte())
                    }
                    copy
                }
                device.writeSectors(lba, payload)

                written += filled
                lba += sectorCount
                onProgress(written, lba)
            }

            if (!isCancelled()) {
                if (written == 0L) {
                    throw IllegalStateException("Image stream contained 0 bytes of payload.")
                }
                if (isExactSizeKnown && totalBytesHint > 0L && written < totalBytesHint) {
                    throw IllegalStateException(
                        "Short read from image stream: read $written of $totalBytesHint bytes."
                    )
                }
            }

            val shaHex = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            return written to shaHex
        }

        internal fun fillPositionDependentPattern(dst: ByteArray, pass: Int, lba: Long) {
            var state = lba xor (pass.toLong() * -0x61C8864680B583EBL) xor 0x243F6A8885A308D3L
            var i = 0
            while (i < dst.size) {
                // SplitMix64 mixer keyed by (pass, lba, offset) so aliased/fake-capacity blocks never match.
                state += -0x61C8864680B583EBL
                var z = state
                z = (z xor (z ushr 30)) * -0x40A7B892E31B1A47L
                z = (z xor (z ushr 27)) * -0x6B2FB644ECCEEE15L
                z = z xor (z ushr 31)
                val remaining = min(8, dst.size - i)
                for (b in 0 until remaining) {
                    dst[i + b] = ((z ushr (b * 8)) and 0xFFL).toByte()
                }
                i += remaining
            }
        }

        internal fun runBadBlocksVerification(
            device: BlockDevice,
            totalBlocks: Long,
            blockSize: Int,
            passes: Int,
            isCancelled: () -> Boolean = { false },
            onProgress: (phase: String, detail: String, progress: Float, processed: Long, total: Long) -> Unit = { _, _, _, _, _ -> }
        ): BadBlocksSummary {
            val safeBlockSize = blockSize.coerceAtLeast(512)
            val totalDriveBytes = totalBlocks * safeBlockSize.toLong()
            val chunkBlocks = (65536 / safeBlockSize).coerceIn(8, 128).coerceAtMost(totalBlocks.coerceAtLeast(1L).toInt())
            val chunkBytes = chunkBlocks * safeBlockSize

            val maxStartLba = (totalBlocks - chunkBlocks).coerceAtLeast(0L)
            val isSampled = totalDriveBytes > FULL_BAD_BLOCKS_LIMIT_BYTES
            val sampleCount = if (!isSampled) {
                (totalBlocks / chunkBlocks).coerceAtLeast(1L).toInt()
            } else {
                BAD_BLOCKS_SAMPLE_COUNT
            }
            val sampledLbas = LongArray(sampleCount) { idx ->
                when {
                    sampleCount == 1 -> 0L
                    !isSampled -> (idx.toLong() * chunkBlocks).coerceAtMost(maxStartLba)
                    else -> ((maxStartLba * idx) / (sampleCount - 1).coerceAtLeast(1)).coerceAtMost(maxStartLba)
                }
            }
            val bytesTested = sampleCount.toLong() * chunkBytes.toLong()
            val pctTested = if (totalDriveBytes > 0L) {
                ((bytesTested.toDouble() / totalDriveBytes.toDouble()) * 100.0).coerceAtMost(100.0)
            } else {
                0.0
            }
            val labelPrefix = if (isSampled) "Quick Sample Test" else "Full Bad Blocks Test"
            val totalOpsPerPass = sampleCount * 2L
            val writeBuf = ByteArray(chunkBytes)
            val expectedBuf = ByteArray(chunkBytes)

            for (pass in 1..passes) {
                if (isCancelled()) throw CancellationException("Aborted")

                // Phase 1: Write ALL blocks with unique position-dependent patterns BEFORE reading any back.
                for (idx in 0 until sampleCount) {
                    if (isCancelled()) throw CancellationException("Aborted")
                    val lba = sampledLbas[idx]
                    fillPositionDependentPattern(writeBuf, pass, lba)
                    device.writeSectors(lba, writeBuf)

                    if (idx % 8 == 0 || idx == sampleCount - 1) {
                        val doneInPass = idx + 1L
                        val overallPct = (((pass - 1) * totalOpsPerPass + doneInPass).toFloat() / (passes * totalOpsPerPass).toFloat()).coerceIn(0f, 1f)
                        onProgress(
                            "$labelPrefix (Pass $pass/$passes — Writing)",
                            "Writing pattern to LBA $lba (${idx + 1}/$sampleCount blocks)...",
                            overallPct,
                            (idx + 1L) * chunkBytes,
                            bytesTested
                        )
                    }
                }

                // Flush write cache so read-back tests actual NAND/media, not volatile controller cache.
                device.synchronizeCache()

                // Phase 2: Read back and verify ALL written blocks against their exact position-dependent pattern.
                for (idx in 0 until sampleCount) {
                    if (isCancelled()) throw CancellationException("Aborted")
                    val lba = sampledLbas[idx]
                    fillPositionDependentPattern(expectedBuf, pass, lba)
                    val readBack = device.readSectors(lba, chunkBlocks)
                    for (bIdx in expectedBuf.indices) {
                        if (readBack[bIdx] != expectedBuf[bIdx]) {
                            throw IllegalStateException(
                                String.format(
                                    Locale.US,
                                    "Bad block or fake/aliased capacity detected on pass %d/%d at LBA %d (expected 0x%02X, got 0x%02X)",
                                    pass,
                                    passes,
                                    lba + (bIdx / safeBlockSize),
                                    expectedBuf[bIdx].toInt() and 0xFF,
                                    readBack[bIdx].toInt() and 0xFF
                                )
                            )
                        }
                    }

                    if (idx % 8 == 0 || idx == sampleCount - 1) {
                        val doneInPass = sampleCount + idx + 1L
                        val overallPct = (((pass - 1) * totalOpsPerPass + doneInPass).toFloat() / (passes * totalOpsPerPass).toFloat()).coerceIn(0f, 1f)
                        onProgress(
                            "$labelPrefix (Pass $pass/$passes — Verifying)",
                            "Verifying LBA $lba (${idx + 1}/$sampleCount blocks)...",
                            overallPct,
                            (idx + 1L) * chunkBytes,
                            bytesTested
                        )
                    }
                }
            }

            val description = if (isSampled) {
                String.format(
                    Locale.US,
                    "Quick sample test passed: %s of %s (%.2f%%) checked across %d pass(es), 0 errors.",
                    formatBytes(bytesTested),
                    formatBytes(totalDriveBytes),
                    pctTested,
                    passes
                )
            } else {
                String.format(
                    Locale.US,
                    "Bad blocks test passed: %s of %s (%.2f%%) checked across %d pass(es), 0 errors.",
                    formatBytes(bytesTested),
                    formatBytes(totalDriveBytes),
                    pctTested,
                    passes
                )
            }

            return BadBlocksSummary(
                isSampled = isSampled,
                bytesTested = bytesTested,
                totalDriveBytes = totalDriveBytes,
                sampleCount = sampleCount,
                passes = passes,
                description = description
            )
        }

        internal fun formatNonBootableWithVerification(
            device: BlockDevice,
            options: FlashOptions,
            verifyAfterFlash: Boolean,
            isCancelled: () -> Boolean = { false }
        ): Pair<Long, Boolean> {
            val volLabel = options.volumeLabel.ifBlank { "USBFORGE" }
            val verifier = if (verifyAfterFlash) VerifyingBlockDevice(device) else null
            val targetDevice: BlockDevice = verifier ?: device

            when (options.fileSystem) {
                RufusFileSystem.FAT32 -> {
                    val fmt = Fat32Formatter(targetDevice, targetDevice.totalBlocks, targetDevice.blockSize)
                    fmt.formatFat32(
                        volumeLabel = volLabel,
                        partitionScheme = options.partitionScheme,
                        clusterSizeKb = options.clusterSize.kb,
                        addOldBiosFixes = options.addOldBiosFixes,
                        rufusMbrBiosId = options.rufusMbrBiosId
                    )
                    if (options.createExtendedLabelIcon) {
                        fmt.writeByteArrayFile("autorun.inf", WindowsUnattendBuilder.buildAutorunInf(volLabel).toByteArray(Charsets.US_ASCII))
                    }
                    fmt.flushAllMetadata()
                }
                RufusFileSystem.EXFAT -> {
                    ExFatFormatter(targetDevice, targetDevice.totalBlocks, targetDevice.blockSize).formatExFat(
                        volumeLabel = volLabel,
                        partitionScheme = options.partitionScheme,
                        clusterSizeKb = options.clusterSize.kb,
                        addOldBiosFixes = options.addOldBiosFixes,
                        rufusMbrBiosId = options.rufusMbrBiosId
                    )
                }
            }

            val didVerify = if (verifier != null && !isCancelled()) {
                verifier.verifyWrittenSectorsReadBack(isCancelled)
            } else {
                false
            }
            return (1024L * 1024L) to didVerify
        }

        internal fun deployOpticalImageToFat32(
            channel: java.nio.channels.FileChannel,
            device: BlockDevice,
            imageDisplayName: String,
            targetDeviceName: String,
            options: FlashOptions,
            verifyAfterFlash: Boolean = true,
            startTimeMs: Long = System.currentTimeMillis(),
            stepIndex: Int = 1,
            totalSteps: Int = 1,
            wimMaxPartBytes: Long = WimSplitter.DEFAULT_MAX_PART_BYTES,
            isCancelled: () -> Boolean = { false },
            preEraseHook: () -> Unit = {},
            onProgress: (FlashProgressState.Active) -> Unit = {}
        ): OpticalDeployResult {
            val warnings = mutableListOf<String>()

            // 1. PRE-ERASE CHECKS: format support & filesystem readability
            if (device.blockSize != 512) {
                throw IllegalStateException(
                    "Unsupported sector size (${device.blockSize} B): FAT32 UEFI formatter requires 512-byte sectors."
                )
            }
            if (device.totalBlocks <= 65536L) {
                throw IllegalStateException(
                    "Target drive (${formatBytes(device.totalBlocks * device.blockSize)}) is too small for FAT32 partition layout."
                )
            }

            val opticalReader = OpticalReaderFactory.openBestReader(channel)
                ?: throw IllegalStateException(
                    "No UDF (ECMA-167) or ISO9660/Joliet filesystem found. Switch to DD Image mode if this is a raw disk image."
                )

            val entries = opticalReader.listAllEntries()
            val dirs = entries.filter { it.isDirectory }
            val files = entries.filter { !it.isDirectory }
            if (files.isEmpty() && dirs.isEmpty()) {
                throw IllegalStateException("Optical image contains no readable files or directories.")
            }

            // 2. PRE-ERASE CHECK: validate every file > 4 GiB (split non-solid install.wim -> .swm; NEVER skip files)
            val wimSplitPlans = HashMap<String, Pair<SeekableByteSource, WimSplitter.WimSplitPlan>>()
            for (file in files) {
                if (file.sizeBytes > WimSplitter.FAT32_MAX_FILE_BYTES ||
                    (wimMaxPartBytes < WimSplitter.DEFAULT_MAX_PART_BYTES &&
                        file.fullPath.equals("sources/install.wim", ignoreCase = true) &&
                        file.sizeBytes > wimMaxPartBytes)
                ) {
                    if (file.fullPath.equals("sources/install.wim", ignoreCase = true)) {
                        val wimSource = opticalReader.openSeekableSource(file)
                        val plan = WimSplitter.planSplit(
                            source = wimSource,
                            baseFileName = file.name,
                            maxPartBytes = wimMaxPartBytes
                        )
                        wimSplitPlans[file.fullPath] = wimSource to plan
                    } else {
                        throw IllegalStateException(
                            "File '${file.fullPath}' (${formatBytes(file.sizeBytes)}) exceeds FAT32's 4 GiB limit and cannot be split. Aborting before erasing drive."
                        )
                    }
                }
            }

            // 3. PRE-ERASE CHECK: exact capacity & cluster budget check
            val layout = Fat32Formatter.estimatePartitionLayout(
                totalBlocks = device.totalBlocks,
                blockSize = device.blockSize,
                partitionScheme = options.partitionScheme,
                clusterSizeKb = options.clusterSize.kb,
                addOldBiosFixes = options.addOldBiosFixes
            )
            val clusterSize = layout.clusterSizeBytes.toLong()
            var requiredClusters = (dirs.size.toLong() + 2L) // directory clusters + root slack
            var totalPayload = 0L
            for (file in files) {
                val splitInfo = wimSplitPlans[file.fullPath]
                if (splitInfo != null) {
                    for (part in splitInfo.second.parts) {
                        totalPayload += part.exactSizeBytes
                        requiredClusters += (part.exactSizeBytes + clusterSize - 1L) / clusterSize
                    }
                } else {
                    totalPayload += file.sizeBytes
                    if (file.sizeBytes > 0L) {
                        requiredClusters += (file.sizeBytes + clusterSize - 1L) / clusterSize
                    }
                }
            }
            if (options.windowsOptions.hasAnyCustomization) requiredClusters += 1L
            if (options.createExtendedLabelIcon) requiredClusters += 1L

            if (requiredClusters > layout.usableClusters) {
                throw IllegalStateException(
                    "Target drive capacity (${formatBytes(layout.usableDataBytes)} usable FAT32 space) is insufficient for extracted image (${formatBytes(totalPayload)} across $requiredClusters clusters). Aborting before erasing drive."
                )
            }

            // All pre-checks passed -> now safe to erase/format the drive
            preEraseHook()

            val volLabel = options.volumeLabel.ifBlank { "WIN_USB" }
            val safeTotalPayload = totalPayload.coerceAtLeast(1L)
            onProgress(
                FlashProgressState.Active(
                    phase = "Formatting ${options.partitionScheme.label} + FAT32",
                    detail = "Writing ${options.partitionScheme.label} tables, FAT32 filesystem & cluster map (${opticalReader.formatName})...",
                    progress = 0.02f,
                    bytesProcessed = 0L,
                    totalBytes = safeTotalPayload,
                    speedMbps = 0.0,
                    etaSeconds = 0L,
                    targetDeviceName = targetDeviceName,
                    imageName = imageDisplayName,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps
                )
            )

            val metaDataStartLba = 2048L + 32L + (2L * layout.fatSizeSectors)
            val metaRecorder = if (verifyAfterFlash) {
                VerifyingBlockDevice(device, skipRecordingFromLba = metaDataStartLba)
            } else {
                null
            }
            val formatterDevice: BlockDevice = metaRecorder ?: device

            val formatter = Fat32Formatter(formatterDevice)
            formatter.formatFat32(
                volumeLabel = volLabel,
                partitionScheme = options.partitionScheme,
                clusterSizeKb = options.clusterSize.kb,
                addOldBiosFixes = options.addOldBiosFixes,
                rufusMbrBiosId = options.rufusMbrBiosId
            )

            for (dir in dirs) {
                if (isCancelled()) throw CancellationException("Aborted")
                formatter.createDirectoryPath(dir.fullPath)
            }

            var bytesWritten = 0L
            var lastEmitMs = 0L
            fun reportProgress(delta: Long, detailPath: String) {
                bytesWritten += delta
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 200L) {
                    lastEmitMs = now
                    val elapsedSec = ((now - startTimeMs) / 1000.0).coerceAtLeast(0.1)
                    val speedMbps = (bytesWritten / (1024.0 * 1024.0)) / elapsedSec
                    val remaining = (safeTotalPayload - bytesWritten).coerceAtLeast(0L)
                    val eta = if (speedMbps > 0.05) (remaining / (speedMbps * 1024.0 * 1024.0)).toLong() else 0L
                    onProgress(
                        FlashProgressState.Active(
                            phase = "Extracting ${opticalReader.formatName} Boot & OS Files",
                            detail = detailPath,
                            progress = (bytesWritten.toFloat() / safeTotalPayload.toFloat()).coerceIn(0.03f, 0.94f),
                            bytesProcessed = min(bytesWritten, safeTotalPayload),
                            totalBytes = safeTotalPayload,
                            speedMbps = speedMbps,
                            etaSeconds = eta,
                            targetDeviceName = targetDeviceName,
                            imageName = imageDisplayName,
                            stepIndex = stepIndex,
                            totalSteps = totalSteps
                        )
                    )
                }
            }

            for (file in files) {
                if (isCancelled()) throw CancellationException("Aborted")
                val splitPair = wimSplitPlans[file.fullPath]
                if (splitPair != null) {
                    val (wimSource, plan) = splitPair
                    val parentDir = file.fullPath.substringBeforeLast('/', "")
                    for (part in plan.parts) {
                        if (isCancelled()) throw CancellationException("Aborted")
                        val partPath = if (parentDir.isEmpty()) part.fileName else "$parentDir/${part.fileName}"
                        formatter.writeStreamFile(
                            fullPath = partPath,
                            expectedSizeBytes = part.exactSizeBytes,
                            onBytesProgress = { delta -> reportProgress(delta, partPath) }
                        ) { emit ->
                            WimSplitter.streamPart(wimSource, plan, part, emit = emit)
                        }
                    }
                    warnings.add(
                        "Split ${file.fullPath} (${formatBytes(file.sizeBytes)}) into ${plan.totalParts} FAT32-compatible .swm parts (${plan.parts.joinToString { it.fileName }})."
                    )
                } else {
                    formatter.writeFileFromReader(opticalReader, file) { delta ->
                        reportProgress(delta, file.fullPath)
                    }
                }
            }

            if (options.windowsOptions.hasAnyCustomization) {
                val xml = WindowsUnattendBuilder.buildAutounattendXml(options.windowsOptions)
                formatter.writeByteArrayFile("autounattend.xml", xml.toByteArray(Charsets.UTF_8))
                warnings.add("Injected Windows autounattend.xml with your custom Setup & OOBE options.")
            }

            if (options.createExtendedLabelIcon) {
                val autorun = WindowsUnattendBuilder.buildAutorunInf(volLabel)
                formatter.writeByteArrayFile("autorun.inf", autorun.toByteArray(Charsets.US_ASCII))
            }

            onProgress(
                FlashProgressState.Active(
                    phase = "Finalizing FAT32 Tables",
                    detail = "Writing directory LFN clusters, FAT1/FAT2 mirrors, and FSInfo...",
                    progress = 0.96f,
                    bytesProcessed = safeTotalPayload,
                    totalBytes = safeTotalPayload,
                    speedMbps = 0.0,
                    etaSeconds = 0L,
                    targetDeviceName = targetDeviceName,
                    imageName = imageDisplayName,
                    stepIndex = stepIndex,
                    totalSteps = totalSteps
                )
            )
            formatter.flushAllMetadata()

            var didVerify = false
            if (verifyAfterFlash && !isCancelled()) {
                onProgress(
                    FlashProgressState.Active(
                        phase = "Verifying Written Metadata & Files",
                        detail = "Reading back partition tables, FAT mirrors, and extracted file SHA-256 checksums...",
                        progress = 0.99f,
                        bytesProcessed = safeTotalPayload,
                        totalBytes = safeTotalPayload,
                        speedMbps = 0.0,
                        etaSeconds = 0L,
                        targetDeviceName = targetDeviceName,
                        imageName = imageDisplayName,
                        stepIndex = stepIndex,
                        totalSteps = totalSteps
                    )
                )
                val metaOk = metaRecorder?.verifyWrittenSectorsReadBack(isCancelled) == true
                val filesOk = formatter.verifyWrittenFilesReadBack(isCancelled)
                didVerify = metaOk && filesOk
                if (didVerify) {
                    warnings.add("Verified partition metadata and extracted file SHA-256 checksums via read-back.")
                }
            }

            return OpticalDeployResult(
                bytesWritten = bytesWritten,
                verified = didVerify,
                warnings = warnings
            )
        }
    }
}
