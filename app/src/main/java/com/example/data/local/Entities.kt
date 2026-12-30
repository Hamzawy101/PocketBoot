package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "flash_history")
data class FlashHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val imageName: String,
    val imageUri: String,
    val imageKind: String,
    val imageSizeBytes: Long,
    val targetDeviceName: String,
    val targetVidPid: String,
    val flashMode: String,
    val status: String,
    val bytesWritten: Long,
    val averageSpeedMbps: Double,
    val verified: Boolean,
    val durationMs: Long,
    val errorMessage: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_images")
data class SavedImageEntity(
    @PrimaryKey val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val detectedKind: String,
    val osHint: String,
    val partitionHint: String,
    val bootable: Boolean,
    val hasLargeWim: Boolean,
    val recommendedMode: String,
    val addedAt: Long = System.currentTimeMillis()
)

enum class DownloadTaskStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    EXPORTING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    val isActiveOrPending: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == VERIFYING || this == EXPORTING
}

enum class DownloadVerificationStatus {
    PENDING,
    VERIFIED,
    MISMATCH,
    COMPUTED_ONLY
}

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val taskId: String,
    val entryId: String,
    val title: String,
    val fileName: String,
    val sourceUrl: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    val computedSha256: String? = null,
    val verificationStatus: String = DownloadVerificationStatus.PENDING.name,
    val status: String = DownloadTaskStatus.QUEUED.name,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val retryCount: Int = 0,
    val stagingPath: String,
    val targetFolderUri: String,
    val targetFolderName: String,
    val exportedFileUri: String? = null,
    val errorMessage: String? = null,
    val statusDetail: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val taskStatus: DownloadTaskStatus
        get() = runCatching { DownloadTaskStatus.valueOf(status) }.getOrDefault(DownloadTaskStatus.FAILED)

    val shaVerificationStatus: DownloadVerificationStatus
        get() = runCatching { DownloadVerificationStatus.valueOf(verificationStatus) }
            .getOrDefault(DownloadVerificationStatus.PENDING)

    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

