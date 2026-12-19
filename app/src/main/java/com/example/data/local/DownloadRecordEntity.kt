package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(tableName = "download_records")
data class DownloadRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceUrl: String,
    val downloadUrl: String,
    val platformName: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String? = null,
    val qualityBadge: String,
    val extension: String,
    val mediaType: String = MediaType.VIDEO.name,
    val isAudioOnly: Boolean,
    val extractAudioFromVideo: Boolean = false,
    val requiresAudioMerge: Boolean = false,
    val audioDownloadUrl: String? = null,
    val audioExtension: String? = null,
    val targetResolutionHeight: Int? = null,
    val fileUri: String? = null,
    val partialFilePath: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val status: String = DownloadStatus.QUEUED.name,
    val errorMessage: String? = null,
    val folderName: String = "VIDOX",
    val isFavorite: Boolean = false,
    val isPrivate: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val lastPlaybackPositionMs: Long = 0L,
    val durationSeconds: Int? = null,
    val contentHash: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val platform: SocialPlatform
        get() = SocialPlatform.entries.firstOrNull { it.name == platformName } ?: SocialPlatform.DIRECT

    val downloadStatus: DownloadStatus
        get() = DownloadStatus.entries.firstOrNull { it.name == status } ?: DownloadStatus.FAILED

    val resolvedMediaType: MediaType
        get() = MediaType.entries.firstOrNull { it.name == mediaType }
            ?: if (isAudioOnly) MediaType.AUDIO else MediaType.VIDEO
}
