package com.example.protection

import com.example.data.local.UserPreferences

enum class ContentSafetyClassification {
    SAFE,
    SUSPICIOUS,
    EXPLICIT_BLOCKED
}

enum class DetectionSource {
    DOMAIN_BLOCKLIST,
    REDIRECT_RESOLUTION,
    TEXT_KEYWORD,
    THUMBNAIL_VISUAL,
    VIDEO_FRAME_SCAN,
    SCENE_TRANSITION,
    ON_SCREEN_OCR,
    AUDIO_TRANSCRIPT,
    AI_MULTIMODAL,
    NETWORK_FAIL_CLOSED
}

enum class ProtectionScanStage {
    IDLE,
    CHECKING_URL,
    RESOLVING_SHORT_LINK,
    EXTRACTING_MEDIA,
    SCANNING_METADATA,
    SCANNING_THUMBNAIL,
    SCANNING_VIDEO_FRAMES,
    DEEP_SCAN_SUSPICIOUS,
    ANALYZING_AUDIO_TEXT,
    COMPLETED,
    BLOCKED
}

data class ContentProtectionSettings(
    val enabled: Boolean = true,
    val blockAdultWebsites: Boolean = true,
    val detectNudityScenes: Boolean = true,
    val detectExplicitKeywords: Boolean = true,
    val analyzeTextAndAudio: Boolean = true,
    val scanEntireVideo: Boolean = true
) {
    companion object {
        fun fromPreferences(@Suppress("UNUSED_PARAMETER") prefs: UserPreferences): ContentProtectionSettings {
            return ContentProtectionSettings(
                enabled = true,
                blockAdultWebsites = true,
                detectNudityScenes = true,
                detectExplicitKeywords = true,
                analyzeTextAndAudio = true,
                scanEntireVideo = true
            )
        }
    }
}

data class ProtectionReport(
    val classification: ContentSafetyClassification,
    val confidenceScore: Float = 0f,
    val blockReasonArabic: String? = null,
    val blockReasonEnglish: String? = null,
    val triggeredSources: Set<DetectionSource> = emptySet(),
    val matchedTerms: List<String> = emptyList(),
    val sampledTimestampsMs: List<Long> = emptyList(),
    val sceneTransitionsDetected: Int = 0,
    val denseReSamplesCount: Int = 0,
    val ocrExtractedSnippets: List<String> = emptyList(),
    val audioTranscriptSnippets: List<String> = emptyList(),
    val resolvedFinalUrl: String? = null,
    val isFailClosedNetworkBlock: Boolean = false,
    val cloudAiNoticeArabic: String? = null,
    val cloudAiNoticeEnglish: String? = null
) {
    val canPreviewAndPlay: Boolean
        get() = classification == ContentSafetyClassification.SAFE

    val canDownload: Boolean
        get() = classification == ContentSafetyClassification.SAFE

    val isBlocked: Boolean
        get() = classification == ContentSafetyClassification.EXPLICIT_BLOCKED
}
