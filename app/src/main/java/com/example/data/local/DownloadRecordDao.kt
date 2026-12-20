package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadRecordDao {
    @Query("SELECT * FROM download_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM download_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadRecordEntity?

    @Query("SELECT * FROM download_records WHERE sourceUrl = :sourceUrl AND qualityBadge = :qualityBadge AND status = 'COMPLETED' AND isTrashed = 0 LIMIT 1")
    suspend fun findDuplicateCompleted(sourceUrl: String, qualityBadge: String): DownloadRecordEntity?

    @Query("SELECT * FROM download_records WHERE status IN ('DOWNLOADING', 'QUEUED')")
    suspend fun getActiveOrQueued(): List<DownloadRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: DownloadRecordEntity): Long

    @Query(
        "UPDATE download_records SET status = :status, downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, partialFilePath = :partialFilePath, errorMessage = :errorMessage WHERE id = :id"
    )
    suspend fun updateProgressState(
        id: Long,
        status: String,
        downloadedBytes: Long,
        totalBytes: Long,
        partialFilePath: String?,
        errorMessage: String?
    )

    @Query(
        "UPDATE download_records SET status = :status, fileUri = :fileUri, fileSizeBytes = :fileSizeBytes, downloadedBytes = :fileSizeBytes, totalBytes = :fileSizeBytes, partialFilePath = NULL, contentHash = :contentHash, errorMessage = :errorMessage WHERE id = :id"
    )
    suspend fun updateCompletion(
        id: Long,
        status: String,
        fileUri: String?,
        fileSizeBytes: Long,
        contentHash: String?,
        errorMessage: String?
    )

    @Query("UPDATE download_records SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, errorMessage: String? = null)

    @Query("UPDATE download_records SET status = 'DOWNLOADING', errorMessage = NULL WHERE id = :id AND status = 'QUEUED'")
    suspend fun markDownloadingIfQueued(id: Long): Int

    @Query(
        "UPDATE download_records SET downloadUrl = :downloadUrl, audioDownloadUrl = :audioDownloadUrl, audioExtension = :audioExtension, requiresAudioMerge = :requiresAudioMerge WHERE id = :id"
    )
    suspend fun updateStreamUrls(
        id: Long,
        downloadUrl: String,
        audioDownloadUrl: String?,
        audioExtension: String?,
        requiresAudioMerge: Boolean
    )

    @Query("UPDATE download_records SET title = :newTitle WHERE id = :id")
    suspend fun rename(id: Long, newTitle: String)

    @Query("UPDATE download_records SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE download_records SET isPrivate = :isPrivate WHERE id = :id")
    suspend fun setPrivate(id: Long, isPrivate: Boolean)

    @Query(
        "UPDATE download_records SET isPrivate = :isPrivate, fileUri = :fileUri, fileSizeBytes = :fileSizeBytes, downloadedBytes = :fileSizeBytes, totalBytes = :fileSizeBytes, contentHash = :contentHash WHERE id = :id"
    )
    suspend fun updateVaultTransferState(
        id: Long,
        isPrivate: Boolean,
        fileUri: String,
        fileSizeBytes: Long,
        contentHash: String?
    )

    @Query("UPDATE download_records SET folderName = :folderName WHERE id = :id")
    suspend fun moveToFolder(id: Long, folderName: String)

    @Query("UPDATE download_records SET isTrashed = :trashed, trashedAt = :trashedAt WHERE id = :id")
    suspend fun setTrashed(id: Long, trashed: Boolean, trashedAt: Long?)

    @Query("UPDATE download_records SET lastPlaybackPositionMs = :positionMs WHERE id = :id")
    suspend fun updatePlaybackPosition(id: Long, positionMs: Long)

    @Query("DELETE FROM download_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM download_records WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM download_records WHERE status != 'DOWNLOADING' AND isTrashed = 0")
    suspend fun clearCompletedAndFailed()

    @Query("DELETE FROM download_records WHERE isTrashed = 1 AND trashedAt IS NOT NULL AND trashedAt < :cutoffMs")
    suspend fun purgeExpiredTrash(cutoffMs: Long)
}
