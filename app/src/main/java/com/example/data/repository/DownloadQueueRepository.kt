package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.boot.IsoLibraryScanner
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.DownloadTaskStatus
import com.example.data.local.DownloadVerificationStatus
import com.example.data.local.UsbForgeDao
import com.example.usb.DistroCatalogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class DownloadCompletionNotice(
    val taskId: String,
    val title: String,
    val message: String,
    val isSuccess: Boolean,
    val exportedUri: String? = null,
    val shortMessage: String = message,
    val detailedMessage: String = message
)

class DownloadQueueRepository(
    private val context: Context,
    private val dao: UsbForgeDao
) {
    val tasks: Flow<List<DownloadTaskEntity>> = dao.getAllDownloadTasks()

    private val _completionNotice = MutableStateFlow<DownloadCompletionNotice?>(null)
    val completionNotice: StateFlow<DownloadCompletionNotice?> = _completionNotice.asStateFlow()

    val stagingDir: File
        get() = File(context.filesDir, "iso_download_staging").apply { if (!exists()) mkdirs() }

    suspend fun recoverInterruptedTasks() {
        val stale = dao.getInFlightDownloadTasks()
        for (task in stale) {
            dao.upsertDownloadTask(
                task.copy(
                    status = DownloadTaskStatus.PAUSED.name,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    statusDetail = "Paused after background interruption — tap Resume",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun enqueueDistro(
        entry: DistroCatalogEntry,
        targetFolderUri: Uri
    ): DownloadTaskEntity {
        val now = System.currentTimeMillis()
        val taskId = "${entry.id}_$now"
        val stageFile = File(stagingDir, "${taskId}_${entry.fileName}.part")
        val folderName = IsoLibraryScanner.getFolderDisplayName(targetFolderUri)
        val task = DownloadTaskEntity(
            taskId = taskId,
            entryId = entry.id,
            title = "${entry.name} ${entry.version} (${entry.edition})",
            fileName = entry.fileName,
            sourceUrl = entry.url,
            checksumUrl = entry.checksumUrl,
            expectedSha256 = entry.expectedSha256,
            computedSha256 = null,
            verificationStatus = DownloadVerificationStatus.PENDING.name,
            status = DownloadTaskStatus.QUEUED.name,
            bytesDownloaded = 0L,
            totalBytes = entry.approxSizeBytes,
            speedBytesPerSec = 0L,
            etaSeconds = -1L,
            retryCount = 0,
            stagingPath = stageFile.absolutePath,
            targetFolderUri = targetFolderUri.toString(),
            targetFolderName = folderName,
            exportedFileUri = null,
            errorMessage = null,
            statusDetail = "Queued in download manager",
            createdAt = now,
            updatedAt = now
        )
        dao.upsertDownloadTask(task)
        return task
    }

    suspend fun getTask(taskId: String): DownloadTaskEntity? = dao.getDownloadTaskById(taskId)

    suspend fun getNextQueuedTask(): DownloadTaskEntity? = dao.getNextQueuedDownloadTask()

    suspend fun upsertTask(task: DownloadTaskEntity) {
        dao.upsertDownloadTask(task.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun markPaused(taskId: String, detail: String = "Paused by user") {
        val current = dao.getDownloadTaskById(taskId) ?: return
        if (current.taskStatus.isTerminal) return
        dao.upsertDownloadTask(
            current.copy(
                status = DownloadTaskStatus.PAUSED.name,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                statusDetail = detail,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun markQueuedForResume(taskId: String, resetRetries: Boolean = true) {
        val current = dao.getDownloadTaskById(taskId) ?: return
        val stageFile = File(current.stagingPath)
        val existingBytes = if (stageFile.exists()) stageFile.length() else 0L
        dao.upsertDownloadTask(
            current.copy(
                status = DownloadTaskStatus.QUEUED.name,
                bytesDownloaded = existingBytes,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                retryCount = if (resetRetries) 0 else current.retryCount,
                errorMessage = null,
                statusDetail = if (existingBytes > 0L) "Resuming from partial download..." else "Queued...",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun markCancelledAndRemoveStaging(taskId: String, deleteTaskRow: Boolean = false) {
        val current = dao.getDownloadTaskById(taskId)
        if (current != null) {
            runCatching { File(current.stagingPath).delete() }
            if (deleteTaskRow) {
                dao.deleteDownloadTaskById(taskId)
            } else {
                dao.upsertDownloadTask(
                    current.copy(
                        status = DownloadTaskStatus.CANCELLED.name,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        statusDetail = "Cancelled",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun removeTask(taskId: String) {
        val current = dao.getDownloadTaskById(taskId)
        if (current != null) {
            runCatching { File(current.stagingPath).delete() }
        }
        dao.deleteDownloadTaskById(taskId)
    }

    suspend fun clearFinished() {
        dao.clearFinishedDownloadTasks()
    }

    fun emitCompletionNotice(notice: DownloadCompletionNotice) {
        _completionNotice.value = notice
    }

    fun clearCompletionNotice() {
        _completionNotice.value = null
    }
}
