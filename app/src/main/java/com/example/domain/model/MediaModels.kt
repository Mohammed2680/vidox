package com.example.domain.model

enum class MediaType {
    VIDEO,
    IMAGE,
    AUDIO
}

data class MediaFormatOption(
    val id: String,
    val label: String,
    val qualityBadge: String,
    val extension: String,
    val mediaType: MediaType = MediaType.VIDEO,
    val isAudioOnly: Boolean = false,
    val downloadUrl: String,
    val estimatedSizeBytes: Long? = null,
    val resolutionLabel: String? = null,
    val isWatermarkFree: Boolean = true,
    val isSizeEstimated: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val bitrateBps: Long? = null,
    val codec: String? = null,
    val requiresAudioMerge: Boolean = false,
    val audioDownloadUrl: String? = null,
    val audioExtension: String? = null,
    val audioSizeBytes: Long? = null
)

data class CarouselMediaItem(
    val id: String,
    val index: Int,
    val mediaType: MediaType,
    val downloadUrl: String,
    val thumbnailUrl: String? = null,
    val qualityBadge: String,
    val extension: String,
    val estimatedSizeBytes: Long? = null
)

data class ExtractedVideo(
    val sourceUrl: String,
    val platform: SocialPlatform,
    val title: String,
    val author: String,
    val durationSeconds: Int? = null,
    val thumbnailUrl: String? = null,
    val formats: List<MediaFormatOption>,
    val carouselItems: List<CarouselMediaItem> = emptyList(),
    val extractorNote: String? = null,
    val description: String? = null,
    val captionText: String? = null,
    val audioTrackUrl: String? = null
) {
    val isMultiItemPost: Boolean
        get() = carouselItems.size > 1
}

data class ActiveDownloadState(
    val recordId: Long,
    val title: String,
    val platform: SocialPlatform,
    val thumbnailUrl: String?,
    val qualityBadge: String,
    val mediaType: MediaType,
    val progressFraction: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long? = null
)

data class BatchExtractionItem(
    val rawUrl: String,
    val platform: SocialPlatform,
    val extracted: ExtractedVideo? = null,
    val errorMessage: String? = null,
    val isLoading: Boolean = false,
    val protectionReport: com.example.protection.ProtectionReport? = null
) {
    val isBlockedByProtection: Boolean
        get() = protectionReport != null && !protectionReport.canDownload
}

data class AudioDownloadOption(
    val id: String,
    val formatLabel: String,
    val extension: String,
    val estimatedSizeBytes: Long? = null,
    val isExtractedFromVideo: Boolean = false,
    val directFormat: MediaFormatOption? = null
)

const val EXTRACTED_M4A_OPTION_ID = "__extract_m4a__"

fun buildAudioDownloadOptions(video: ExtractedVideo): List<AudioDownloadOption> {
    val directAudio = video.formats
        .filter { it.isAudioOnly || it.mediaType == MediaType.AUDIO }
        .map { fmt ->
            val ext = fmt.extension.lowercase().ifBlank { "m4a" }
            AudioDownloadOption(
                id = fmt.id,
                formatLabel = fmt.qualityBadge.ifBlank { ext.uppercase() },
                extension = ext,
                estimatedSizeBytes = fmt.estimatedSizeBytes,
                isExtractedFromVideo = false,
                directFormat = fmt
            )
        }
        .toMutableList()

    // If adaptive video formats reference a separate direct audio stream and we didn't already list it, expose it
    val pairedAudioUrls = video.formats
        .mapNotNull { fmt ->
            val url = fmt.audioDownloadUrl?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            Triple(url, fmt.audioExtension?.lowercase().orEmpty().ifBlank { "m4a" }, fmt.audioSizeBytes)
        }
        .distinctBy { it.first }

    val existingUrls = directAudio.mapNotNull { it.directFormat?.downloadUrl }.toSet()
    pairedAudioUrls.forEachIndexed { idx, (url, ext, size) ->
        if (url !in existingUrls) {
            val synthesized = MediaFormatOption(
                id = "paired_audio_${idx}_$ext",
                label = ext.uppercase(),
                qualityBadge = "AUDIO ${ext.uppercase()}",
                extension = ext,
                mediaType = MediaType.AUDIO,
                isAudioOnly = true,
                downloadUrl = url,
                estimatedSizeBytes = size
            )
            directAudio.add(
                AudioDownloadOption(
                    id = synthesized.id,
                    formatLabel = synthesized.qualityBadge,
                    extension = ext,
                    estimatedSizeBytes = size,
                    isExtractedFromVideo = false,
                    directFormat = synthesized
                )
            )
        }
    }

    val hasMuxedVideoTrack = video.formats.any {
        !it.isAudioOnly && it.mediaType == MediaType.VIDEO && !it.requiresAudioMerge
    }
    val hasDirectM4a = directAudio.any { it.extension.equals("m4a", ignoreCase = true) }

    return if (hasMuxedVideoTrack && !hasDirectM4a) {
        directAudio + AudioDownloadOption(
            id = EXTRACTED_M4A_OPTION_ID,
            formatLabel = "M4A",
            extension = "m4a",
            estimatedSizeBytes = null,
            isExtractedFromVideo = true,
            directFormat = null
        )
    } else {
        directAudio
    }
}
