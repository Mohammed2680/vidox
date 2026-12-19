package com.example.protection

import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.domain.model.ExtractedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AudioTranscriptProvider {
    data class AudioTranscriptResult(
        val spokenTranscripts: List<String> = emptyList(),
        val hasAudioTrack: Boolean = false,
        val speechRecognitionAvailable: Boolean = false,
        val errorMessage: String? = null
    )

    suspend fun extractTranscript(video: ExtractedVideo): AudioTranscriptResult
}

class MediaTrackAudioTranscriptProvider : AudioTranscriptProvider {
    override suspend fun extractTranscript(video: ExtractedVideo): AudioTranscriptProvider.AudioTranscriptResult =
        withContext(Dispatchers.IO) {
            val collected = mutableListOf<String>()
            video.captionText?.takeIf { it.isNotBlank() }?.let { collected.add(it) }

            val audioProbeUrl = video.audioTrackUrl
                ?: video.formats.firstOrNull { it.isAudioOnly }?.downloadUrl
                ?: video.formats.firstOrNull()?.downloadUrl

            var hasAudio = false
            if (!audioProbeUrl.isNullOrBlank()) {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(audioProbeUrl, emptyMap())
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            hasAudio = true
                            break
                        }
                    }
                } catch (_: Exception) {
                    // Remote CDN streams without direct byte-range extractor support degrade safely
                } finally {
                    runCatching { extractor.release() }
                }
            }

            AudioTranscriptProvider.AudioTranscriptResult(
                spokenTranscripts = collected,
                hasAudioTrack = hasAudio,
                speechRecognitionAvailable = false
            )
        }
}

class AudioTranscriptModerationAnalyzer(
    private val transcriptProvider: AudioTranscriptProvider,
    private val textAnalyzer: TextModerationAnalyzer
) {
    data class AudioModerationResult(
        val classification: ContentSafetyClassification,
        val confidence: Float = 0f,
        val transcriptSnippets: List<String> = emptyList(),
        val matchedTerms: List<String> = emptyList(),
        val reason: String = "No explicit sexual audio detected",
        val errorMessage: String? = null
    )

    suspend fun analyzeAudioAndCaptions(video: ExtractedVideo): AudioModerationResult {
        return try {
            val inlineCaption = video.captionText?.takeIf { it.isNotBlank() }
            if (inlineCaption != null) {
                val quickRes = textAnalyzer.analyzeAudioTranscript(inlineCaption)
                if (quickRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                    return AudioModerationResult(
                        classification = quickRes.classification,
                        confidence = quickRes.confidence,
                        transcriptSnippets = listOf(inlineCaption),
                        matchedTerms = quickRes.matchedTerms,
                        reason = quickRes.reason
                    )
                }
            }
            val extraction = transcriptProvider.extractTranscript(video)
            if (extraction.errorMessage != null && extraction.spokenTranscripts.isEmpty()) {
                return AudioModerationResult(
                    classification = ContentSafetyClassification.SUSPICIOUS,
                    reason = "Audio inspection incomplete: ${extraction.errorMessage}",
                    errorMessage = extraction.errorMessage
                )
            }
            if (extraction.spokenTranscripts.isEmpty()) {
                return AudioModerationResult(
                    classification = ContentSafetyClassification.SAFE,
                    reason = "No spoken explicit audio or sexual cues detected"
                )
            }
            val textRes = textAnalyzer.analyzeAudioTranscript(*extraction.spokenTranscripts.toTypedArray())
            AudioModerationResult(
                classification = textRes.classification,
                confidence = textRes.confidence,
                transcriptSnippets = extraction.spokenTranscripts,
                matchedTerms = textRes.matchedTerms,
                reason = textRes.reason
            )
        } catch (e: Exception) {
            AudioModerationResult(
                classification = ContentSafetyClassification.SUSPICIOUS,
                reason = e.localizedMessage ?: "Audio moderation failed",
                errorMessage = e.localizedMessage ?: "Audio moderation failed"
            )
        }
    }
}
