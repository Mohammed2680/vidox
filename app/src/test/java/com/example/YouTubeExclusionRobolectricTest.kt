package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.domain.model.YouTubeUrlPolicy
import com.example.ui.ClipboardUrlValidator
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import org.robolectric.shadows.ShadowLooper
import java.util.Locale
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
    fun youTubeUrlPolicy_matchesSyncedValidatorCopyAndDetection() {
        assertEquals(ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_TITLE, YouTubeUrlPolicy.title(isArabic = false))
        assertEquals(ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_MESSAGE, YouTubeUrlPolicy.message(isArabic = false))
        assertEquals(ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_TITLE_ARABIC, YouTubeUrlPolicy.title(isArabic = true))
        assertEquals(ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_MESSAGE_ARABIC, YouTubeUrlPolicy.message(isArabic = true))

        assertTrue(YouTubeUrlPolicy.containsYouTubeUrl("https://www.youtube.com/shorts/JPAjCMI32Jc"))
        assertTrue(YouTubeUrlPolicy.containsYouTubeUrl("https://youtu.be/JPAjCMI32Jc?si=abc"))
        assertFalse(YouTubeUrlPolicy.containsYouTubeUrl("https://www.google.com/search?q=youtube.com"))
    }

    @Test
    fun clipboardValidator_ignoresYouTubeLinks_andDetectsOtherPlatforms() {
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://youtu.be/JPAjCMI32Jc?si=dHxOvp0lzSABtVAk"))
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://www.youtube.com/watch?v=JPAjCMI32Jc"))
        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://music.youtube.com/watch?v=JPAjCMI32Jc"))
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
            .addInterceptor {
                networkCalls.incrementAndGet()
                error("Network should not be called for excluded YouTube URLs")
            }
            .build()

        val service = VideoExtractorService(client)
        val urls = listOf(
            "https://youtu.be/JPAjCMI32Jc?si=dHxOvp0lzSABtVAk",
            "https://www.youtube.com/watch?v=JPAjCMI32Jc",
            "https://www.youtube.com/shorts/JPAjCMI32Jc",
            "https://youtube.com/live/JPAjCMI32Jc",
            "youtube.com/watch?v=JPAjCMI32Jc"
        )
        for (url in urls) {
            val result = service.extractVideo(url, cobaltBaseUrl = "https://custom.example.com")
            assertTrue(result is VideoExtractorService.ExtractionResult.Error)
            val err = result as VideoExtractorService.ExtractionResult.Error
            assertEquals(YouTubeUrlPolicy.UNSUPPORTED_MESSAGE_AR, err.message)
        }

        val refreshed = service.refreshYouTubeStream("https://youtu.be/JPAjCMI32Jc")
        assertTrue(refreshed is VideoExtractorService.ExtractionResult.Error)
        assertEquals(0, networkCalls.get())
    }

    @Test
    fun mainViewModelAndRepository_blockYouTubeAcrossAllInputMethods() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        prefs.setLanguage(AppLanguage.ENGLISH)

        val networkCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor {
                networkCalls.incrementAndGet()
                error("Network must not be hit for YouTube URLs")
            }
            .build()
        val extractor = VideoExtractorService(client)
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = extractor,
            mediaDownloader = MediaDownloader(context, client)
        )
        val vm = MainViewModel(repo, prefs)

        val collector = launch(Dispatchers.Unconfined) {
            vm.uiState.collect { }
        }
        suspend fun awaitCondition(predicate: (MainUiState) -> Boolean): MainUiState {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper()
                if (predicate(vm.uiState.value)) return vm.uiState.value
                delay(25L)
            }
            ShadowLooper.idleMainLooper()
            return vm.uiState.value
        }

        try {
            val initial = awaitCondition { it.preferences.language == AppLanguage.ENGLISH }
            assertEquals(AppLanguage.ENGLISH, initial.preferences.language)

            // 1. Auto clipboard monitor
            val ytWatch = "https://www.youtube.com/watch?v=JPAjCMI32Jc"
            vm.onClipboardTextChecked(ytWatch, forcePaste = false)
            var state = awaitCondition { it.isUnsupportedPlatformNoticeVisible }
            assertNull(state.detectedClipboardLink)
            assertNull(state.snackbarMessage)
            assertTrue(state.isUnsupportedPlatformNoticeVisible)

            // 2. Manual URL entry: hides YouTube detectedPlatform and shows notice immediately
            vm.clearUrlInput()
            awaitCondition { !it.isUnsupportedPlatformNoticeVisible }
            vm.onUrlInputChange("https://youtu.be/JPAjCMI32Jc?si=dHxOvp0lzSABtVAk")
            state = awaitCondition { it.isUnsupportedPlatformNoticeVisible }
            assertNull(state.detectedPlatform)
            assertTrue(state.isUnsupportedPlatformNoticeVisible)

            // 3. Paste button (forcePaste = true)
            vm.clearUrlInput()
            awaitCondition { !it.isUnsupportedPlatformNoticeVisible }
            vm.onClipboardTextChecked("https://m.youtube.com/shorts/JPAjCMI32Jc", forcePaste = true)
            state = awaitCondition { it.isUnsupportedPlatformNoticeVisible }
            assertNull(state.detectedClipboardLink)
            assertNull(state.snackbarMessage)
            assertTrue(state.isUnsupportedPlatformNoticeVisible)

            // 4. Share intent: must NOT display "Link received, extracting..."
            vm.clearUrlInput()
            awaitCondition { !it.isUnsupportedPlatformNoticeVisible }
            vm.onShareIntentUrl("https://youtube.com/live/JPAjCMI32Jc")
            state = awaitCondition { it.isUnsupportedPlatformNoticeVisible }
            assertNull(state.snackbarMessage)
            assertTrue(state.isUnsupportedPlatformNoticeVisible)

            // 5. Repository guards prevent history logging, extraction, and download queuing
            val protectedRes = repo.extractAndProtectVideo(ytWatch)
            assertTrue(protectedRes is DownloadRepository.ProtectedExtractionResult.Error)
            assertEquals(0, db.linkHistoryDao().observeAll().first().size)

            var enqueueRejected = false
            try {
                repo.enqueueDownload(
                    video = ExtractedVideo(
                        sourceUrl = ytWatch,
                        platform = SocialPlatform.YOUTUBE,
                        title = "Blocked",
                        author = "Channel",
                        formats = listOf(
                            MediaFormatOption(
                                id = "f1",
                                label = "MP4",
                                qualityBadge = "720p",
                                extension = "mp4",
                                mediaType = MediaType.VIDEO,
                                isAudioOnly = false,
                                downloadUrl = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=1"
                            )
                        )
                    ),
                    format = MediaFormatOption(
                        id = "f1",
                        label = "MP4",
                        qualityBadge = "720p",
                        extension = "mp4",
                        mediaType = MediaType.VIDEO,
                        isAudioOnly = false,
                        downloadUrl = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=1"
                    )
                )
            } catch (e: IllegalStateException) {
                enqueueRejected = true
                assertEquals(YouTubeUrlPolicy.UNSUPPORTED_MESSAGE_EN, e.message)
            }
            assertTrue(enqueueRejected)
            assertEquals(0, networkCalls.get())
            assertEquals(0, db.downloadRecordDao().observeAll().first().size)
        } finally {
            collector.cancel()
            delay(200L)
            ShadowLooper.idleMainLooper()
            db.close()
        }
    }

    @Test
    fun appLanguage_systemResolvesDeviceLocale_andManualChoicesOverride() {
        assertEquals(AppLanguage.ARABIC, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("ar-SA")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.SYSTEM.resolve(Locale.US))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.SYSTEM.resolve(Locale.FRANCE))
        assertEquals(AppLanguage.ARABIC, AppLanguage.ARABIC.resolve(Locale.US))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.ENGLISH.resolve(Locale.forLanguageTag("ar-SA")))
    }
}
