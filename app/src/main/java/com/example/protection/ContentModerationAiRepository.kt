package com.example.protection

import android.graphics.Bitmap
import com.example.domain.model.ExtractedVideo

/**
 * Single AI moderation interface so VIDOX's protection pipeline cleanly routes multimodal
 * AI classification. Because Firebase AI Logic setup was declined, [DeclinedFirebaseFallbackAiRepository]
 * reports that cloud Gemini multimodal AI is inactive and requires enabling Firebase, without
 * leaking API keys or overriding on-device safety blocks.
 */
interface ContentModerationAiRepository {
    data class AiModerationAssessment(
        val recommendedClassification: ContentSafetyClassification? = null,
        val confidence: Float = 0f,
        val reason: String? = null,
        val requiresFirebaseNotice: Boolean = false,
        val noticeArabic: String? = null,
        val noticeEnglish: String? = null
    )

    suspend fun inspectMediaMultimodal(
        video: ExtractedVideo,
        sampledFrames: List<Bitmap>,
        ocrSnippets: List<String>,
        transcripts: List<String>
    ): AiModerationAssessment
}

class DeclinedFirebaseFallbackAiRepository : ContentModerationAiRepository {
    override suspend fun inspectMediaMultimodal(
        video: ExtractedVideo,
        sampledFrames: List<Bitmap>,
        ocrSnippets: List<String>,
        transcripts: List<String>
    ): ContentModerationAiRepository.AiModerationAssessment {
        return ContentModerationAiRepository.AiModerationAssessment(
            recommendedClassification = null,
            confidence = 0f,
            reason = null,
            requiresFirebaseNotice = true,
            noticeArabic = "الفحص المحلي متعدد الطبقات نشط؛ التحليل السحابي المتقدم عبر Gemini يتطلب تفعيل Firebase AI Logic.",
            noticeEnglish = "On-device multi-layer scan is active; Cloud Gemini multimodal AI requires enabling Firebase AI Logic."
        )
    }
}
