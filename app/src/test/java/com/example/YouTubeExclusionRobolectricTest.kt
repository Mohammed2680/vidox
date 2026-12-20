package com.example

import com.example.data.network.VideoExtractorService
import com.example.domain.model.SocialPlatform
import com.example.ui.ClipboardUrlValidator
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeExclusionRobolectricTest {

    @Test
    fun supportedPlatforms_excludesYouTube_andKeepsOtherPlatforms() {
        val supported = SocialPlatform.supportedForDownload
        assertFalse(supported.contains(SocialPlatform.YOUTUBE))
        assertFalse(supported.contains(SocialPlatform.DIRECT))
        assertTrue(supported.contains(SocialPlatform.TIKTOK))
        assertTrue(supported.contains(SocialPlatform.INSTAGRAM))
        assertTrue(supported.contains(SocialPlatform.X_TWITTER))
        assertTrue(supported.contains(SocialPlatform.FACEBOOK))
        assertTrue(supported.contains(SocialPlatform.REDDIT))
        assertTrue(supported.contains(SocialPlatform.THREADS))
        assertTrue(supported.contains(SocialPlatform.PINTEREST))
        assertTrue(supported.contains(SocialPlatform.SNAPCHAT))
        assertEquals(8, supported.size)
        assertFalse(SocialPlatform.YOUTUBE.isDownloadSupported)
    }

    @Test
    fun clipboardValidator_ignoresYouTubeLinks_andDetectsOtherPlatforms() {
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://youtu.be/JPAjCMI32Jc?si=dHxOvp0lzSABtVAk"))
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://www.youtube.com/watch?v=JPAjCMI32Jc"))
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("youtube.com/shorts/JPAjCMI32Jc"))

        val tiktok = ClipboardUrlValidator.validateSupportedMediaUrl("https://www.tiktok.com/@creator/video/7400000000000000099")
        assertNotNull(tiktok)
        assertEquals(SocialPlatform.TIKTOK, tiktok?.platform)

        val instagram = ClipboardUrlValidator.validateSupportedMediaUrl("https://www.instagram.com/reel/C12345678/")
        assertNotNull(instagram)
        assertEquals(SocialPlatform.INSTAGRAM, instagram?.platform)
    }

    @Test
    fun extractVideo_rejectsYouTubeImmediatelyWithoutNetworkCalls() = runBlocking {
        val networkCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalls.incrementAndGet()
                error("Network should not be called for excluded YouTube URLs")
            }
            .build()

        val service = VideoExtractorService(client)
        val urls = listOf(
            "https://youtu.be/JPAjCMI32Jc?si=dHxOvp0lzSABtVAk",
            "https://www.youtube.com/watch?v=JPAjCMI32Jc",
            "https://www.youtube.com/shorts/JPAjCMI32Jc"
        )
        for (url in urls) {
            val result = service.extractVideo(url, cobaltBaseUrl = "https://custom.example.com")
            assertTrue(result is VideoExtractorService.ExtractionResult.Error)
            val err = result as VideoExtractorService.ExtractionResult.Error
            assertTrue(err.message.contains("غير مدعوم حالياً"))
        }

        val refreshed = service.refreshYouTubeStream("https://youtu.be/JPAjCMI32Jc")
        assertTrue(refreshed is VideoExtractorService.ExtractionResult.Error)
        assertEquals(0, networkCalls.get())
    }
}
