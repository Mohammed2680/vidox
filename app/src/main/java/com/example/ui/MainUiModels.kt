package com.example.ui

import com.example.data.local.DownloadRecordEntity
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.UserPreferences
import com.example.domain.model.ActiveDownloadState
import com.example.domain.model.AudioDownloadOption
import com.example.domain.model.BatchExtractionItem
import com.example.domain.model.EXTRACTED_M4A_OPTION_ID
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform

import com.example.protection.ContentSafetyClassification
import com.example.protection.ProtectionReport
import com.example.protection.ProtectionScanStage

sealed class ExtractionUiState {
    data object Idle : ExtractionUiState()
    data object Loading : ExtractionUiState()
    data class Ready(
        val video: ExtractedVideo,
        val selectedFormatId: String,
        val recommendedFormatId: String,
        val selectedAudioFormatId: String = EXTRACTED_M4A_OPTION_ID,
        val customFileName: String,
        val customFolder: String,
        val selectedCarouselIds: Set<String> = emptySet(),
        val availableStorageBytes: Long = 0L,
        val protectionReport: ProtectionReport = ProtectionReport(ContentSafetyClassification.SAFE)
    ) : ExtractionUiState()
    data class Blocked(
        val report: ProtectionReport,
        val sourceUrl: String
    ) : ExtractionUiState()
    data class BatchReady(
        val items: List<BatchExtractionItem>
    ) : ExtractionUiState()
    data class Error(
        val message: String,
        val suggestion: String? = null,
        val title: String? = null
    ) : ExtractionUiState()
}

data class DetectedClipboardLink(
    val url: String,
    val platform: SocialPlatform
)

data class DuplicateDownloadPrompt(
    val video: ExtractedVideo,
    val format: MediaFormatOption?,
    val isAudioOnlyAction: Boolean,
    val customTitle: String,
    val folderName: String,
    val existingRecord: DownloadRecordEntity,
    val selectedAudioOption: AudioDownloadOption? = null
)

sealed class PreviewMediaTarget {
    data class LocalRecord(val record: DownloadRecordEntity) : PreviewMediaTarget()
    data class ExtractedStream(
        val title: String,
        val platform: SocialPlatform,
        val streamUrl: String,
        val mediaType: MediaType = MediaType.VIDEO,
        val thumbnailUrl: String? = null
    ) : PreviewMediaTarget()
    data class ExternalMedia(
        val uriString: String,
        val title: String,
        val mimeType: String? = null,
        val mediaType: MediaType = MediaType.VIDEO,
        val hasPersistablePermission: Boolean = false
    ) : PreviewMediaTarget()
}

enum class DownloadTabFilter {
    ACTIVE,
    COMPLETED,
    FAILED
}

enum class LibraryCategory {
    ALL,
    VIDEOS,
    IMAGES,
    AUDIO,
    FAVORITES,
    PRIVATE_VAULT,
    TRASH
}

enum class LibrarySortOrder {
    DATE_DESC,
    SIZE_DESC,
    NAME_ASC
}

data class MainUiState(
    val urlInput: String = "",
    val isBatchMode: Boolean = false,
    val detectedPlatform: SocialPlatform? = null,
    val detectedClipboardLink: DetectedClipboardLink? = null,
    val isExtractionPopupVisible: Boolean = false,
    val extractionState: ExtractionUiState = ExtractionUiState.Idle,
    val duplicatePrompt: DuplicateDownloadPrompt? = null,
    val activeDownloads: Map<Long, ActiveDownloadState> = emptyMap(),
    val records: List<DownloadRecordEntity> = emptyList(),
    val linkHistory: List<LinkHistoryEntity> = emptyList(),
    val downloadTabFilter: DownloadTabFilter = DownloadTabFilter.ACTIVE,
    val selectedDownloadIds: Set<Long> = emptySet(),
    val libraryCategory: LibraryCategory = LibraryCategory.ALL,
    val librarySortOrder: LibrarySortOrder = LibrarySortOrder.DATE_DESC,
    val libraryGridView: Boolean = false,
    val libraryOnlyDuplicates: Boolean = false,
    val libraryOnlyLargeFiles: Boolean = false,
    val librarySearchQuery: String = "",
    val selectedPlatformFilter: SocialPlatform? = null,
    val selectedFolderFilter: String? = null,
    val selectedLibraryIds: Set<Long> = emptySet(),
    val isVaultUnlocked: Boolean = false,
    val availableStorageBytes: Long = 0L,
    val preferences: UserPreferences = UserPreferences(),
    val previewTarget: PreviewMediaTarget? = null,
    val previewPlaylist: List<PreviewMediaTarget> = emptyList(),
    val previewIndex: Int = -1,
    val isDownloadActionInProgress: Boolean = false,
    val snackbarMessage: String? = null,
    val isUnsupportedPlatformNoticeVisible: Boolean = false,
    val protectionScanStage: ProtectionScanStage = ProtectionScanStage.IDLE,
    val protectionScanProgress: Float = 0f,
    val isRefreshingBlocklist: Boolean = false,
    val blocklistSyncMessage: String? = null
)
