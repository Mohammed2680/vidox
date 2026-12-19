package com.example.data.whatsapp

import android.net.Uri
import com.example.domain.model.MediaType

enum class WhatsAppSource(
    val packageName: String,
    val arabicLabel: String,
    val englishLabel: String,
    val safInitialRelativePath: String,
    val legacyRelativePaths: List<String>
) {
    WHATSAPP(
        packageName = "com.whatsapp",
        arabicLabel = "واتساب",
        englishLabel = "WhatsApp",
        safInitialRelativePath = "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
        legacyRelativePaths = listOf(
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            "WhatsApp/Media/.Statuses"
        )
    ),
    WHATSAPP_BUSINESS(
        packageName = "com.whatsapp.w4b",
        arabicLabel = "واتساب للأعمال",
        englishLabel = "WhatsApp Business",
        safInitialRelativePath = "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
        legacyRelativePaths = listOf(
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            "WhatsApp Business/Media/.Statuses"
        )
    )
}

data class WhatsAppStatusItem(
    val id: String,
    val displayName: String,
    val uri: Uri,
    val mediaType: MediaType,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val durationMs: Long = 0L,
    val source: WhatsAppSource,
    val isSaved: Boolean = false,
    val savedFileKey: String = ""
) {
    val isVideo: Boolean get() = mediaType == MediaType.VIDEO
    val isImage: Boolean get() = mediaType == MediaType.IMAGE
}

data class WhatsAppStatusLoadResult(
    val statuses: List<WhatsAppStatusItem> = emptyList(),
    val needsFolderPermission: Boolean = false,
    val errorMessage: String? = null
)

data class WhatsAppSaveResult(
    val savedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val failedCount: Int = 0,
    val savedItems: List<WhatsAppStatusItem> = emptyList(),
    val errorMessage: String? = null
)

data class WhatsAppStatusUiState(
    val selectedSource: WhatsAppSource = WhatsAppSource.WHATSAPP,
    val showingSavedTab: Boolean = false,
    val availableStatuses: List<WhatsAppStatusItem> = emptyList(),
    val savedStatuses: List<WhatsAppStatusItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val needsFolderPermission: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val whatsappTreeUri: String? = null,
    val whatsappBusinessTreeUri: String? = null
)
