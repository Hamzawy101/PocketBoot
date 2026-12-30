package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UsbForgeDao {
    @Query("SELECT * FROM flash_history ORDER BY timestamp DESC")
    fun getAllFlashHistory(): Flow<List<FlashHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlashHistory(entry: FlashHistoryEntity): Long

    @Query("DELETE FROM flash_history WHERE id = :id")
    suspend fun deleteFlashHistoryById(id: Long)

    @Query("DELETE FROM flash_history")
    suspend fun clearFlashHistory()

    @Query("SELECT * FROM saved_images ORDER BY addedAt DESC")
    fun getAllSavedImages(): Flow<List<SavedImageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedImage(image: SavedImageEntity)

    @Query("DELETE FROM saved_images WHERE uri = :uri")
    suspend fun deleteSavedImageByUri(uri: String)

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun getAllDownloadTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getDownloadTaskById(taskId: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status = 'QUEUED' ORDER BY createdAt ASC LIMIT 1")
    suspend fun getNextQueuedDownloadTask(): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status IN ('DOWNLOADING', 'VERIFYING', 'EXPORTING')")
    suspend fun getInFlightDownloadTasks(): List<DownloadTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadTask(task: DownloadTaskEntity)

    @Query("DELETE FROM download_tasks WHERE taskId = :taskId")
    suspend fun deleteDownloadTaskById(taskId: String)

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearFinishedDownloadTasks()
}

