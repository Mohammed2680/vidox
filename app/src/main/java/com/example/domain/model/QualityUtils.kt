package com.example.domain.model

import java.util.Locale

object QualityUtils {

    /**
     * Returns the canonical short-edge resolution height (e.g. 2160 for 3840x2160
     * AND 2160 for vertical 2160x3840; 1080 for 1920x1080 AND 1080x1920).
     */
    fun effectiveHeight(width: Int?, height: Int?): Int {
        val w = (width ?: 0).coerceAtLeast(0)
        val h = (height ?: 0).coerceAtLeast(0)
        return when {
            w > 0 && h > 0 -> minOf(w, h)
            h > 0 -> h
            w > 0 -> w
            else -> 0
        }
    }

    /**
     * Generates a human-friendly, dynamic quality label for ANY actual resolution
     * returned by a platform (8K, 4K, 2K, 1080p, 720p, 480p, 360p, 240p, 144p, etc.).
     */
    fun formatQualityBadge(
        height: Int?,
        width: Int? = null,
        fps: Int? = null,
        rawQualityLabel: String? = null
    ): String {
        val effective = effectiveHeight(width, height)
        val fpsSuffix = if ((fps ?: 0) >= 48 && effective > 0) "${fps}" else ""
        if (effective <= 0) {
            return rawQualityLabel?.trim()?.takeIf { it.isNotBlank() } ?: "MP4"
        }
        val baseLabel = when {
            effective >= 4320 -> "8K (${effective}p$fpsSuffix)"
            effective >= 2160 -> "4K (${effective}p$fpsSuffix)"
            effective >= 1440 -> "2K (${effective}p$fpsSuffix)"
            else -> "${effective}p$fpsSuffix"
        }
        return baseLabel
    }

    fun formatResolutionDimensions(width: Int?, height: Int?): String? {
        val w = width ?: 0
        val h = height ?: 0
        return if (w > 0 && h > 0) "${w}×${h}" else null
    }

    /**
     * Extracts numeric pixel height from a format option for sorting & comparison.
     */
    fun resolvedHeightFor(option: MediaFormatOption): Int {
        val fromDims = effectiveHeight(option.width, option.height)
        if (fromDims > 0) return fromDims
        // Handle badges like "4K (2160p60)", "2K (1440p)", "1080p", "720p", "480p"
        val pMatch = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE).find(option.qualityBadge)
        if (pMatch != null) return pMatch.groupValues[1].toIntOrNull() ?: 0
        val badgeLower = option.qualityBadge.lowercase(Locale.US)
        return when {
            badgeLower.contains("8k") -> 4320
            badgeLower.contains("4k") -> 2160
            badgeLower.contains("2k") -> 1440
            badgeLower.contains("full hd") || badgeLower.contains("fhd") -> 1080
            badgeLower.contains("hd") -> 720
            else -> 0
        }
    }

    /**
     * Estimates byte size from bitrate (bps) and duration (seconds) only when both are known and positive.
     * Never invents placeholder sizes.
     */
    fun estimateSizeFromBitrate(bitrateBps: Long?, durationSeconds: Int?): Long? {
        val br = bitrateBps ?: return null
        val dur = durationSeconds ?: return null
        if (br <= 0L || dur <= 0) return null
        return (br * dur.toLong()) / 8L
    }

    /**
     * Combines exact/estimated video and paired audio sizes without inventing missing values.
     * Returns (totalBytes, isEstimated).
     */
    fun combineStreamSizes(
        videoSizeBytes: Long?,
        videoSizeIsEstimated: Boolean,
        audioSizeBytes: Long?,
        audioSizeIsEstimated: Boolean
    ): Pair<Long?, Boolean> {
        val v = videoSizeBytes?.takeIf { it > 0L }
        val a = audioSizeBytes?.takeIf { it > 0L }
        return when {
            v != null && a != null -> (v + a) to (videoSizeIsEstimated || audioSizeIsEstimated)
            v != null -> v to true // Combined download will also include audio stream
            else -> null to false
        }
    }

    /**
     * Checks container compatibility for stream-copy muxing with Android's MediaMuxer.
     */
    fun isMuxCompatible(videoExt: String, audioExt: String): Boolean {
        val v = videoExt.lowercase(Locale.US)
        val a = audioExt.lowercase(Locale.US)
        return when (v) {
            "mp4", "m4v", "mov" -> a == "m4a" || a == "mp4" || a == "aac"
            "webm" -> a == "webm" || a == "opus" || a == "ogg"
            else -> false
        }
    }

    /**
     * Deduplicates truly redundant video streams while preserving every distinct resolution,
     * fps tier, and container format. When a muxed stream and an adaptive video-only stream
     * share the same (height, fps, extension), the muxed stream is preferred.
     *
     * Final order: highest resolution -> higher fps -> MP4 before WebM -> muxed before adaptive -> higher bitrate.
     */
    fun sortAndDeduplicateVideoFormats(formats: List<MediaFormatOption>): List<MediaFormatOption> {
        val videoFormats = formats.filter { !it.isAudioOnly && it.mediaType == MediaType.VIDEO }
        val nonVideoFormats = formats.filter { it.isAudioOnly || it.mediaType != MediaType.VIDEO }

        val sortedVideos = videoFormats.sortedWith(
            compareByDescending<MediaFormatOption> { resolvedHeightFor(it) }
                .thenByDescending { it.fps ?: 0 }
                .thenBy { containerPriority(it.extension) }
                .thenBy { if (it.requiresAudioMerge) 1 else 0 }
                .thenByDescending { it.bitrateBps ?: 0L }
        )

        val seenKeys = mutableSetOf<String>()
        val dedupedVideos = mutableListOf<MediaFormatOption>()
        for (fmt in sortedVideos) {
            val h = resolvedHeightFor(fmt)
            val fpsKey = if ((fmt.fps ?: 0) >= 48) fmt.fps else 30
            val extKey = fmt.extension.lowercase(Locale.US).ifBlank { "mp4" }
            val key = if (h > 0) {
                "${h}_${fpsKey}_$extKey"
            } else {
                // Keep distinct URLs when resolution metadata is unknown
                "url_${fmt.downloadUrl}"
            }
            if (seenKeys.add(key)) {
                dedupedVideos.add(fmt)
            }
        }

        return dedupedVideos + nonVideoFormats
    }

    /**
     * Picks the single highest-quality video format option for highlighting with "Best Quality".
     */
    fun pickBestVideoFormat(formats: List<MediaFormatOption>): MediaFormatOption? {
        return formats
            .filter { !it.isAudioOnly && it.mediaType == MediaType.VIDEO }
            .maxWithOrNull(
                compareBy<MediaFormatOption> { resolvedHeightFor(it) }
                    .thenBy { it.fps ?: 0 }
                    .thenBy { if (!it.requiresAudioMerge) 1 else 0 }
                    .thenBy { if (it.extension.equals("mp4", ignoreCase = true)) 1 else 0 }
                    .thenBy { it.bitrateBps ?: 0L }
            )
    }

    /**
     * Attempts to parse width/height dimensions embedded in common CDN video URLs
     * (e.g. Twitter/X `/vid/avc1/1280x720/`, Pinterest `/720p/`, Reddit `DASH_1080.mp4`).
     */
    fun parseDimensionsFromUrl(url: String): Pair<Int, Int>? {
        val whMatch = Regex("""(?:^|[/_-])(\d{3,4})x(\d{3,4})(?:[/_.-]|$)""").find(url)
        if (whMatch != null) {
            val w = whMatch.groupValues[1].toIntOrNull() ?: 0
            val h = whMatch.groupValues[2].toIntOrNull() ?: 0
            if (w in 100..8192 && h in 100..8192) {
                return w to h
            }
        }
        val dashMatch = Regex("""DASH_(\d{3,4})\.mp4""", RegexOption.IGNORE_CASE).find(url)
        if (dashMatch != null) {
            val h = dashMatch.groupValues[1].toIntOrNull() ?: 0
            if (h in 100..4320) return 0 to h
        }
        val pMatch = Regex("""(?:^|[/_-])(\d{3,4})p(?:[/_.-]|$)""", RegexOption.IGNORE_CASE).find(url)
        if (pMatch != null) {
            val h = pMatch.groupValues[1].toIntOrNull() ?: 0
            if (h in 100..4320) return 0 to h
        }
        return null
    }

    private fun containerPriority(extension: String): Int {
        return when (extension.lowercase(Locale.US)) {
            "mp4" -> 0
            "mov", "m4v" -> 1
            "webm" -> 2
            else -> 3
        }
    }
}
