package com.example.data.repository

import com.example.data.local.FlashHistoryEntity
import com.example.data.local.SavedImageEntity
import com.example.data.local.UsbForgeDao
import kotlinx.coroutines.flow.Flow

class HistoryRepository(private val dao: UsbForgeDao) {
    val flashHistory: Flow<List<FlashHistoryEntity>> = dao.getAllFlashHistory()
    val savedImages: Flow<List<SavedImageEntity>> = dao.getAllSavedImages()

    suspend fun recordFlashOperation(entry: FlashHistoryEntity): Long {
        return dao.insertFlashHistory(entry)
    }

    suspend fun deleteHistoryItem(id: Long) {
        dao.deleteFlashHistoryById(id)
    }

    suspend fun clearHistory() {
        dao.clearFlashHistory()
    }

    suspend fun saveAnalyzedImage(image: SavedImageEntity) {
        dao.upsertSavedImage(image)
    }

    suspend fun removeSavedImage(uri: String) {
        dao.deleteSavedImageByUri(uri)
    }
}
