package com.example

import com.example.domain.model.SocialPlatform
import com.example.ui.ClipboardUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeUrlDetectionUnitTest {

    @Test
    fun detectsCommonYouTubeHostsAndVideoPaths() {
        val inputs = listOf(
            "https://youtube.com/watch?v=clip123",
            "https://www.youtube.com/watch?v=clip123",
            "https://m.youtube.com/watch?v=clip123",
            "https://youtu.be/clip123",
            "https://youtube.com/shorts/clip123",
            "https://www.youtube.com/live/clip123",
            "www.youtube.com/shorts/clip123",
            "m.youtube.com/live/clip123",
            "youtu.be/clip123",
            "Watch this: https://youtube.com/watch?v=clip123."
        )

        inputs.forEach { input ->
            assertNotNull("Expected YouTube URL to be detected: $input", ClipboardUrlValidator.extractYouTubeUrl(input))
        }
    }

    @Test
    fun rejectsLookalikeHostsAndLeavesSupportedPlatformsUnchanged() {
        listOf(
            "https://not-youtube.com/watch?v=clip123",
            "https://youtube.com.evil.example/watch?v=clip123",
            "https://example.com/youtube.com/watch?v=clip123",
            "I love youtube.com and videos"
        ).forEach { input ->
            assertNull("Lookalike or plain-text mention must not match: $input", ClipboardUrlValidator.extractYouTubeUrl(input))
        }

        val tiktokUrl = "https://www.tiktok.com/@vidox/video/123456"
        assertNull(ClipboardUrlValidator.extractYouTubeUrl(tiktokUrl))
        assertEquals(SocialPlatform.TIKTOK, ClipboardUrlValidator.validateSupportedMediaUrl(tiktokUrl)?.platform)
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://youtube.com/shorts/clip123"))
    }

    @Test
    fun unsupportedNoticeProvidesExactArabicAndEnglishCopy() {
        assertEquals("❗منصة غير مدعومة", ClipboardUrlValidator.unsupportedYoutubeTitle(isArabic = true))
        assertEquals(
            "لا يدعم VIDOX حاليًا روابط يوتيوب بسبب القيود والسياسات التي تفرضها منصة يوتيوب. يُرجى استخدام رابط من إحدى المنصات المدعومة",
            ClipboardUrlValidator.unsupportedYoutubeMessage(isArabic = true)
        )
        assertEquals("Unsupported Platform", ClipboardUrlValidator.unsupportedYoutubeTitle(isArabic = false))
        assertEquals(
            "VIDOX does not currently support YouTube links due to restrictions and policies imposed by the YouTube platform. Please use a link from one of the supported platforms.",
            ClipboardUrlValidator.unsupportedYoutubeMessage(isArabic = false)
        )
    }
}
