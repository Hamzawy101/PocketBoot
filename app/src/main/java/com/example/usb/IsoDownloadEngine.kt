package com.example.usb

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.DownloadTaskStatus
import com.example.data.local.DownloadVerificationStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class ActiveTaskControl {
    RUNNING,
    PAUSE_REQUESTED,
    CANCEL_REQUESTED
}

data class HttpRangeDecision(
    val appendToExisting: Boolean,
    val startingOffsetBytes: Long,
    val totalExpectedBytes: Long
)

object DownloadMath {
    val RETRY_DELAYS_MS = longArrayOf(2_000L, 5_000L, 12_000L)

    fun decideRangeResume(
        httpCode: Int,
        requestedOffset: Long,
        contentLength: Long,
        contentRangeHeader: String?
    ): HttpRangeDecision {
        val parsedTotalFromRange = parseContentRangeTotal(contentRangeHeader)
        return when (httpCode) {
            206 -> {
                val total = parsedTotalFromRange
                    ?: if (contentLength > 0L) requestedOffset + contentLength else 0L
                HttpRangeDecision(
                    appendToExisting = requestedOffset > 0L,
                    startingOffsetBytes = requestedOffset.coerceAtLeast(0L),
                    totalExpectedBytes = total
                )
            }
            else -> {
                val total = if (contentLength > 0L) contentLength else (parsedTotalFromRange ?: 0L)
                HttpRangeDecision(
                    appendToExisting = false,
                    startingOffsetBytes = 0L,
                    totalExpectedBytes = total
                )
            }
        }
    }

    fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.substringAfter('/', "").trim()
        if (slash == "*" || slash.isEmpty()) return null
        return slash.toLongOrNull()
    }

    fun estimateEtaSeconds(remainingBytes: Long, speedBytesPerSec: Long): Long {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return -1L
        return (remainingBytes / speedBytesPerSec).coerceAtLeast(1L)
    }

    fun formatEta(etaSeconds: Long): String {
        if (etaSeconds < 0L) return "--"
        if (etaSeconds < 60L) return "${etaSeconds}s"
        val mins = etaSeconds / 60L
        val secs = etaSeconds % 60L
        if (mins < 60L) return "${mins}m ${secs}s"
        val hrs = mins / 60L
        val remMins = mins % 60L
        return "${hrs}h ${remMins}m"
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0.0 MB/s"
        val mbps = bytesPerSec / (1024.0 * 1024.0)
        return if (mbps >= 0.1) {
            String.format(Locale.US, "%.1f MB/s", mbps)
        } else {
            val kbps = bytesPerSec / 1024.0
            String.format(Locale.US, "%.0f KB/s", kbps)
        }
    }

    fun isRetryableHttpCode(code: Int): Boolean = code == 408 || code == 429 || code in 500..599

    fun formatCompletionStatusDetail(
        verificationStatus: DownloadVerificationStatus,
        targetFolderName: String
    ): String {
        return when (verificationStatus) {
            DownloadVerificationStatus.VERIFIED ->
                "Verified SHA-256 & saved to $targetFolderName"
            DownloadVerificationStatus.MISMATCH ->
                "SHA-256 mismatch detected"
            DownloadVerificationStatus.COMPUTED_ONLY,
            DownloadVerificationStatus.PENDING ->
                "Saved to $targetFolderName — NOT verified (no checksum available)"
        }
    }

    fun formatCompletionShaSummary(
        verificationStatus: DownloadVerificationStatus,
        computedSha256: String?
    ): String {
        return when (verificationStatus) {
            DownloadVerificationStatus.VERIFIED ->
                "SHA-256 verified"
            DownloadVerificationStatus.MISMATCH ->
                "SHA-256 mismatch"
            DownloadVerificationStatus.COMPUTED_ONLY,
            DownloadVerificationStatus.PENDING -> {
                val prefix = computedSha256?.take(12).orEmpty()
                if (prefix.isNotEmpty()) {
                    "NOT verified — no checksum fetched (local SHA-256: $prefix...)"
                } else {
                    "NOT verified — no checksum available"
                }
            }
        }
    }
}

class IsoDownloadEngine(
    private val context: Context,
    private val client: OkHttpClient = defaultClient()
) {
    companion object {
        private const val BUFFER_SIZE = 128 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    suspend fun executeTask(
        initialTask: DownloadTaskEntity,
        getControlSignal: (String) -> ActiveTaskControl,
        onTaskUpdate: suspend (DownloadTaskEntity) -> Unit
    ): DownloadTaskEntity = withContext(Dispatchers.IO) {
        var task = initialTask
        val stageFile = File(task.stagingPath).apply { parentFile?.mkdirs() }

        // Step 1: Download with Range resume + automatic stepped retry
        var attempt = task.retryCount
        while (true) {
            when (getControlSignal(task.taskId)) {
                ActiveTaskControl.PAUSE_REQUESTED -> {
                    val paused = task.copy(
                        status = DownloadTaskStatus.PAUSED.name,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        statusDetail = "Paused"
                    )
                    onTaskUpdate(paused)
                    return@withContext paused
                }
                ActiveTaskControl.CANCEL_REQUESTED -> {
                    runCatching { stageFile.delete() }
                    val cancelled = task.copy(
                        status = DownloadTaskStatus.CANCELLED.name,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        statusDetail = "Cancelled"
                    )
                    onTaskUpdate(cancelled)
                    return@withContext cancelled
                }
                ActiveTaskControl.RUNNING -> Unit
            }

            try {
                val existingBytes = if (stageFile.exists()) stageFile.length() else 0L
                val downloadingTask = task.copy(
                    status = DownloadTaskStatus.DOWNLOADING.name,
                    bytesDownloaded = existingBytes,
                    retryCount = attempt,
                    errorMessage = null,
                    statusDetail = if (existingBytes > 0L) {
                        "Resuming from ${formatBytes(existingBytes)}..."
                    } else {
                        "Connecting to mirror..."
                    }
                )
                task = downloadingTask
                onTaskUpdate(task)

                val downloadedResult = streamWithRange(
                    task = task,
                    stageFile = stageFile,
                    getControlSignal = getControlSignal,
                    onProgress = { updated ->
                        task = updated
                        onTaskUpdate(updated)
                    }
                )
                task = downloadedResult
                if (task.taskStatus == DownloadTaskStatus.PAUSED || task.taskStatus == DownloadTaskStatus.CANCELLED) {
                    return@withContext task
                }
                break
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                val retryIdx = attempt
                val shouldRetry = (ex is IOException || ex is RetryableMirrorException) &&
                    retryIdx < DownloadMath.RETRY_DELAYS_MS.size &&
                    getControlSignal(task.taskId) == ActiveTaskControl.RUNNING

                if (shouldRetry) {
                    val delayMs = DownloadMath.RETRY_DELAYS_MS[retryIdx]
                    attempt++
                    val retryTask = task.copy(
                        status = DownloadTaskStatus.DOWNLOADING.name,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        retryCount = attempt,
                        statusDetail = "Connection interrupted — retrying (${attempt}/${DownloadMath.RETRY_DELAYS_MS.size}) in ${delayMs / 1000}s..."
                    )
                    task = retryTask
                    onTaskUpdate(retryTask)
                    delay(delayMs)
                    continue
                }

                val failed = task.copy(
                    status = DownloadTaskStatus.FAILED.name,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    retryCount = attempt,
                    errorMessage = ex.message ?: "Download failed",
                    statusDetail = ex.message ?: "Download failed"
                )
                onTaskUpdate(failed)
                return@withContext failed
            }
        }

        // Step 2: SHA-256 Verification
        task = task.copy(
            status = DownloadTaskStatus.VERIFYING.name,
            speedBytesPerSec = 0L,
            etaSeconds = -1L,
            statusDetail = "Verifying SHA-256 checksum..."
        )
        onTaskUpdate(task)

        val computedSha = computeFileSha256(stageFile)
        val expectedSha = resolveExpectedSha256(task)
        val verificationStatus = when {
            expectedSha == null -> DownloadVerificationStatus.COMPUTED_ONLY
            expectedSha.equals(computedSha, ignoreCase = true) -> DownloadVerificationStatus.VERIFIED
            else -> DownloadVerificationStatus.MISMATCH
        }

        if (verificationStatus == DownloadVerificationStatus.MISMATCH) {
            val failedHash = task.copy(
                status = DownloadTaskStatus.FAILED.name,
                computedSha256 = computedSha,
                expectedSha256 = expectedSha,
                verificationStatus = verificationStatus.name,
                errorMessage = "SHA-256 mismatch! Expected ${expectedSha?.take(12)}..., got ${computedSha.take(12)}...",
                statusDetail = "SHA-256 verification failed"
            )
            runCatching { stageFile.delete() }
            onTaskUpdate(failedHash)
            return@withContext failedHash
        }

        // Step 3: Export to Remembered SAF Folder
        task = task.copy(
            status = DownloadTaskStatus.EXPORTING.name,
            computedSha256 = computedSha,
            expectedSha256 = expectedSha,
            verificationStatus = verificationStatus.name,
            statusDetail = "Saving ${task.fileName} to ${task.targetFolderName}..."
        )
        onTaskUpdate(task)

        return@withContext try {
            val finalBytes = stageFile.length().takeIf { it > 0L } ?: task.bytesDownloaded
            val exportedUri = exportToSafFolder(
                stageFile = stageFile,
                targetFolderUri = Uri.parse(task.targetFolderUri),
                fileName = task.fileName
            )
            runCatching { stageFile.delete() }

            val done = task.copy(
                status = DownloadTaskStatus.COMPLETED.name,
                bytesDownloaded = finalBytes,
                totalBytes = task.totalBytes.takeIf { it > 0L } ?: finalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                exportedFileUri = exportedUri.toString(),
                errorMessage = null,
                statusDetail = DownloadMath.formatCompletionStatusDetail(
                    verificationStatus = verificationStatus,
                    targetFolderName = task.targetFolderName
                )
            )
            onTaskUpdate(done)
            done
        } catch (ex: Exception) {
            val failedExport = task.copy(
                status = DownloadTaskStatus.FAILED.name,
                errorMessage = "Failed saving to chosen folder: ${ex.message}",
                statusDetail = "Folder write failed — tap Retry"
            )
            onTaskUpdate(failedExport)
            failedExport
        }
    }

    private suspend fun streamWithRange(
        task: DownloadTaskEntity,
        stageFile: File,
        getControlSignal: (String) -> ActiveTaskControl,
        onProgress: suspend (DownloadTaskEntity) -> Unit
    ): DownloadTaskEntity = withContext(Dispatchers.IO) {
        val existingOffset = if (stageFile.exists()) stageFile.length() else 0L
        val reqBuilder = Request.Builder()
            .url(task.sourceUrl)
            .header("User-Agent", "PocketBoot-Android/2.0")
        if (existingOffset > 0L) {
            reqBuilder.header("Range", "bytes=$existingOffset-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 416) {
                val rangeTotal = DownloadMath.parseContentRangeTotal(resp.header("Content-Range"))
                if (rangeTotal != null && existingOffset >= rangeTotal && rangeTotal > 0L) {
                    return@withContext task.copy(
                        bytesDownloaded = rangeTotal,
                        totalBytes = rangeTotal
                    )
                }
                runCatching { stageFile.delete() }
                throw IOException("Server rejected partial range; restarting fresh")
            }

            if (DownloadMath.isRetryableHttpCode(resp.code)) {
                throw RetryableMirrorException("Mirror returned temporary HTTP ${resp.code}")
            }

            if (!resp.isSuccessful) {
                throw IllegalStateException("Mirror returned HTTP ${resp.code} ${resp.message}")
            }

            val body = resp.body ?: throw IOException("Empty HTTP response body")
            val contentLength = body.contentLength()
            val decision = DownloadMath.decideRangeResume(
                httpCode = resp.code,
                requestedOffset = existingOffset,
                contentLength = contentLength,
                contentRangeHeader = resp.header("Content-Range")
            )

            if (!decision.appendToExisting && stageFile.exists()) {
                runCatching { stageFile.delete() }
            }

            val totalBytes = if (decision.totalExpectedBytes > 0L) {
                decision.totalExpectedBytes
            } else {
                task.totalBytes
            }

            var currentBytes = decision.startingOffsetBytes
            var windowStartMs = System.currentTimeMillis()
            var windowBytes = 0L
            var smoothedSpeed = 0L
            var lastEmitMs = 0L

            FileOutputStream(stageFile, decision.appendToExisting).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(BUFFER_SIZE)
                    while (isActive) {
                        when (getControlSignal(task.taskId)) {
                            ActiveTaskControl.PAUSE_REQUESTED -> {
                                out.flush()
                                return@withContext task.copy(
                                    status = DownloadTaskStatus.PAUSED.name,
                                    bytesDownloaded = currentBytes,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = 0L,
                                    etaSeconds = -1L,
                                    statusDetail = "Paused at ${formatBytes(currentBytes)}"
                                )
                            }
                            ActiveTaskControl.CANCEL_REQUESTED -> {
                                out.flush()
                                runCatching { stageFile.delete() }
                                return@withContext task.copy(
                                    status = DownloadTaskStatus.CANCELLED.name,
                                    speedBytesPerSec = 0L,
                                    etaSeconds = -1L,
                                    statusDetail = "Cancelled"
                                )
                            }
                            ActiveTaskControl.RUNNING -> Unit
                        }

                        val read = input.read(buf)
                        if (read < 0) break
                        if (read > 0) {
                            out.write(buf, 0, read)
                            currentBytes += read
                            windowBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 350L) {
                                val elapsedMs = (now - windowStartMs).coerceAtLeast(100L)
                                val instantSpeed = (windowBytes * 1000L) / elapsedMs
                                smoothedSpeed = if (smoothedSpeed == 0L) {
                                    instantSpeed
                                } else {
                                    ((smoothedSpeed * 7L) + (instantSpeed * 3L)) / 10L
                                }
                                if (now - windowStartMs >= 2_500L) {
                                    windowStartMs = now
                                    windowBytes = 0L
                                }
                                lastEmitMs = now
                                val eta = if (totalBytes > currentBytes) {
                                    DownloadMath.estimateEtaSeconds(totalBytes - currentBytes, smoothedSpeed)
                                } else {
                                    -1L
                                }
                                onProgress(
                                    task.copy(
                                        status = DownloadTaskStatus.DOWNLOADING.name,
                                        bytesDownloaded = currentBytes,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = smoothedSpeed,
                                        etaSeconds = eta,
                                        statusDetail = "Downloading (${DownloadMath.formatSpeed(smoothedSpeed)})"
                                    )
                                )
                            }
                        }
                    }
                }
                out.flush()
            }

            task.copy(
                bytesDownloaded = currentBytes,
                totalBytes = if (totalBytes > 0L) totalBytes else currentBytes
            )
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { b ->
            String.format(Locale.US, "%02x", b.toInt() and 0xFF)
        }
    }

    private fun resolveExpectedSha256(task: DownloadTaskEntity): String? {
        val pinned = task.expectedSha256?.trim()?.lowercase(Locale.US)?.takeIf { it.length == 64 }
        if (pinned != null) return pinned
        val manifestUrl = task.checksumUrl ?: return null
        return runCatching {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", "PocketBoot-Android/2.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                ChecksumManifestParser.extractSha256ForFile(text, task.fileName)
            }
        }.getOrNull()
    }

    private fun exportToSafFolder(stageFile: File, targetFolderUri: Uri, fileName: String): Uri {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(targetFolderUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(targetFolderUri, treeDocId)

        // Delete existing matching file in target SAF folder if re-downloading cleanly
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(targetFolderUri, treeDocId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        runCatching {
            resolver.query(childrenUri, cols, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val existingName = cursor.getString(nameIdx) ?: continue
                    if (existingName.equals(fileName, ignoreCase = true)) {
                        val existingId = cursor.getString(idIdx) ?: continue
                        val existingDocUri = DocumentsContract.buildDocumentUriUsingTree(targetFolderUri, existingId)
                        DocumentsContract.deleteDocument(resolver, existingDocUri)
                        break
                    }
                }
            }
        }

        val createdUri = DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            "application/x-iso9660-image",
            fileName
        ) ?: error("Unable to create $fileName in selected folder. Re-grant folder permission.")

        resolver.openOutputStream(createdUri, "wt")?.use { out ->
            FileInputStream(stageFile).use { input ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) out.write(buf, 0, n)
                }
            }
            out.flush()
        } ?: error("Cannot open SAF output stream for $fileName")

        return createdUri
    }

    private class RetryableMirrorException(message: String) : IOException(message)
}
