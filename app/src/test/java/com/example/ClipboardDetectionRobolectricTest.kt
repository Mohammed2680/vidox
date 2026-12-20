package com.example

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.domain.model.SocialPlatform
import com.example.ui.ClipboardAutoReader
import com.example.ui.ClipboardProbeResult
import com.example.ui.ClipboardUrlValidator
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardDetectionRobolectricTest {

    @Test
    fun socialPlatformDetectFromUrl_matchesHostStrictly() {
        assertEquals(SocialPlatform.TIKTOK, SocialPlatform.detectFromUrl("https://vm.tiktok.com/YSJJPGLfSv/"))
        assertEquals(SocialPlatform.TIKTOK, SocialPlatform.detectFromUrl("https://www.tiktok.com/@user/video/123"))
        assertEquals(SocialPlatform.INSTAGRAM, SocialPlatform.detectFromUrl("https://www.instagram.com/reel/AbCdEf/"))
        assertEquals(SocialPlatform.YOUTUBE, SocialPlatform.detectFromUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(SocialPlatform.YOUTUBE, SocialPlatform.detectFromUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(SocialPlatform.X_TWITTER, SocialPlatform.detectFromUrl("https://x.com/user/status/123456"))
        assertEquals(SocialPlatform.X_TWITTER, SocialPlatform.detectFromUrl("https://t.co/AbCdEf"))
        assertEquals(SocialPlatform.FACEBOOK, SocialPlatform.detectFromUrl("https://fb.watch/xyz/"))
        assertEquals(SocialPlatform.REDDIT, SocialPlatform.detectFromUrl("https://www.reddit.com/r/videos/comments/abc/title/"))
        assertEquals(SocialPlatform.THREADS, SocialPlatform.detectFromUrl("https://www.threads.net/@user/post/abc"))
        assertEquals(SocialPlatform.PINTEREST, SocialPlatform.detectFromUrl("https://pin.it/abc"))
        assertEquals(SocialPlatform.SNAPCHAT, SocialPlatform.detectFromUrl("https://t.snapchat.com/abc"))

        // Substring spoofs and unrelated hosts must NOT match social platforms
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://best.com/article"))
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://microsoft.com/en-us"))
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://not-tiktok.com/video/1"))
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://www.google.com/search?q=youtube.com"))
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://tiktok.com.evil.site/video/1"))
        assertEquals(SocialPlatform.DIRECT, SocialPlatform.detectFromUrl("https://example.com/reddit.com"))
    }

    @Test
    fun youtubeDetector_recognizesCommonHostsAndPathsWithoutMatchingSpoofs() {
        val youtubeUrls = listOf(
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
        youtubeUrls.forEach { input ->
            assertNotNull("Expected YouTube URL to be detected: $input", ClipboardUrlValidator.extractYouTubeUrl(input))
        }

        listOf(
            "https://not-youtube.com/watch?v=clip123",
            "https://youtube.com.evil.example/watch?v=clip123",
            "https://example.com/youtube.com/watch?v=clip123",
            "I love youtube.com and videos"
        ).forEach { input ->
            assertNull("Lookalike or plain-text mention must not be detected: $input", ClipboardUrlValidator.extractYouTubeUrl(input))
        }

        assertNull(ClipboardUrlValidator.validateSupportedMediaUrl("https://youtube.com/shorts/clip123"))
        assertEquals("Unsupported Platform", ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_TITLE)
        assertEquals(
            "VIDOX does not currently support YouTube links due to restrictions and policies imposed by the YouTube platform. Please use a link from one of the supported platforms.",
            ClipboardUrlValidator.UNSUPPORTED_YOUTUBE_MESSAGE
        )
    }

    @Test
    fun validator_ignoresOrdinaryTextNumbersEmailsMalformedAndUnsupportedUrls() {
        val ignoredInputs = listOf(
            null,
            "",
            "    ",
            "Hello, how are you today?",
            "مرحبا كيف حالك",
            "Ahmed Ali",
            "Dr.Ahmed",
            "hello.world",
            "john.co",
            "v1.0.2",
            "+967 771 234 567",
            "0501234567",
            "123456789",
            "asdkj123!@#$%^&*()",
            "contact@x.com",
            "user@tiktok.com",
            "I love tiktok.com and youtube.com",
            "http://",
            "https://",
            "https://...",
            "htp://tiktok.com/@user/video/1",
            "https://tiktok.com:99999/video/1",
            "https://192.168.1.1/video.mp4",
            "https://user@x.com/status/1",
            "https://www.google.com",
            "https://www.google.com/search?q=cat+video",
            "https://example.com/article",
            "https://best.com/blog/post",
            "https://www.tiktok.com/",
            "https://www.youtube.com/",
            "https://x.com",
            "https://www.instagram.com/"
        )

        ignoredInputs.forEach { sample ->
            assertNull("Expected ignored input to return null: [$sample]", ClipboardUrlValidator.validateSupportedMediaUrl(sample))
        }
    }

    @Test
    fun validator_acceptsValidSupportedMediaUrlsAndShareSnippets() {
        val tikTok = ClipboardUrlValidator.validateSupportedMediaUrl("https://vm.tiktok.com/YSJJPGLfSv/.")
        assertNotNull(tikTok)
        assertEquals("https://vm.tiktok.com/YSJJPGLfSv/", tikTok?.url)
        assertEquals(SocialPlatform.TIKTOK, tikTok?.platform)

        val sharedSnippet = ClipboardUrlValidator.validateSupportedMediaUrl(
            "شاهد هذا الفيديو الرائع https://www.instagram.com/reel/C12345678!"
        )
        assertNotNull(sharedSnippet)
        assertEquals("https://www.instagram.com/reel/C12345678", sharedSnippet?.url)
        assertEquals(SocialPlatform.INSTAGRAM, sharedSnippet?.platform)

        val schemeLess = ClipboardUrlValidator.validateSupportedMediaUrl("vm.tiktok.com/YSJJPGLfSv/")
        assertNotNull(schemeLess)
        assertEquals("https://vm.tiktok.com/YSJJPGLfSv/", schemeLess?.url)
        assertEquals(SocialPlatform.TIKTOK, schemeLess?.platform)

        val directMp4 = ClipboardUrlValidator.validateSupportedMediaUrl("https://cdn.example.com/media/clip.mp4?token=abc")
        assertNotNull(directMp4)
        assertEquals(SocialPlatform.DIRECT, directMp4?.platform)

        // Canonical keys match across www., scheme casing, and trailing slash
        assertEquals(
            ClipboardUrlValidator.canonicalKey("https://www.tiktok.com/@user/video/123/"),
            ClipboardUrlValidator.canonicalKey("HTTPS://tiktok.com/@user/video/123")
        )
    }

    @Test
    fun autoReader_skipsSensitiveNonTextAndUnclassifiedOnAndroid12Plus() {
        val reader = ClipboardAutoReader()

        val imageDesc = ClipDescription("img", arrayOf("image/png"))
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.SKIP_AND_RECORD,
            reader.evaluateDescription(imageDesc, Build.VERSION_CODES.UPSIDE_DOWN_CAKE, 0L)
        )

        val sensitiveDesc = ClipDescription("pw", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)).apply {
            extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.SKIP_AND_RECORD,
            reader.evaluateDescription(sensitiveDesc, Build.VERSION_CODES.UPSIDE_DOWN_CAKE, 0L)
        )

        // On API 31+, a freshly created ClipDescription defaults to CLASSIFICATION_NOT_COMPLETE,
        // which MUST wait/retry instead of calling getPrimaryClip() prematurely.
        val plainTextDesc = ClipDescription("text", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN))
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.CLASSIFICATION_PENDING,
            reader.evaluateDescription(plainTextDesc, Build.VERSION_CODES.S, 0L)
        )

        // All Android 12+ classification outcomes:
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.CLASSIFICATION_PENDING,
            reader.evaluateClassification(ClipDescription.CLASSIFICATION_NOT_COMPLETE, 0f)
        )
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.SKIP_AND_RECORD,
            reader.evaluateClassification(ClipDescription.CLASSIFICATION_NOT_PERFORMED, 0f)
        )
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.SKIP_AND_RECORD,
            reader.evaluateClassification(ClipDescription.CLASSIFICATION_COMPLETE, 0.0f)
        )
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.SKIP_AND_RECORD,
            reader.evaluateClassification(ClipDescription.CLASSIFICATION_COMPLETE, 0.25f)
        )
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.READ_CLIP,
            reader.evaluateClassification(ClipDescription.CLASSIFICATION_COMPLETE, 0.9f)
        )

        // Pre-Android 12 (API 30) has no OS paste toast, so it may read text clips once per change.
        assertEquals(
            ClipboardAutoReader.DescriptionDecision.READ_CLIP,
            reader.evaluateDescription(plainTextDesc, Build.VERSION_CODES.R, 0L)
        )
    }

    @Test
    @Config(sdk = [30])
    fun autoReader_readsOncePerTimestampOnApi30() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val reader = ClipboardAutoReader()

        cm.setPrimaryClip(ClipData.newPlainText("link", "https://vm.tiktok.com/YSJJPGLfSv/"))
        val first = reader.probe(context)
        assert(first is ClipboardProbeResult.CandidateText)

        // Probing again without clipboard change returns Unchanged (no redundant read)
        val second = reader.probe(context)
        assertEquals(ClipboardProbeResult.Unchanged, second)
    }

    @Test
    fun viewModel_notifiesOnceWithExactMessage_andIgnoresOrdinaryText() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context)
        )
        val vm = MainViewModel(repo, prefs)

        val collectJob = CoroutineScope(Dispatchers.IO).launch {
            vm.uiState.collect {}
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

        // Ordinary text, phone numbers, unsupported sites must never notify or show banner
        listOf(
            "Hello world",
            "Ahmed Ali",
            "+967 771 234 567",
            "https://google.com",
            "https://best.com/post",
            "not a url !@#",
            ""
        ).forEach { noise ->
            vm.onClipboardTextChecked(noise, forcePaste = false)
            ShadowLooper.idleMainLooper()
            assertNull(vm.uiState.value.detectedClipboardLink)
            assertNull(vm.uiState.value.snackbarMessage)
        }

        val previousLocale = Locale.getDefault()
        try {
            assertEquals(AppLanguage.SYSTEM, awaitCondition { it.preferences.language == AppLanguage.SYSTEM }.preferences.language)
            Locale.setDefault(Locale.forLanguageTag("ar-SA"))

            val url = "https://www.tiktok.com/@vidox/video/987654321"
            vm.onClipboardTextChecked(url, forcePaste = false)
            val arabicState = awaitCondition { it.detectedClipboardLink != null }
            assertEquals(ClipboardUrlValidator.NOTIFICATION_ARABIC, arabicState.snackbarMessage)
            assertEquals(SocialPlatform.TIKTOK, arabicState.detectedClipboardLink?.platform)

            // Duplicate notification suppressed (even with variant without www. and with trailing slash)
            vm.consumeSnackbar()
            vm.dismissDetectedClipboardLink()
            awaitCondition { it.detectedClipboardLink == null && it.snackbarMessage == null }

            vm.onClipboardTextChecked("https://tiktok.com/@vidox/video/987654321/", forcePaste = false)
            ShadowLooper.idleMainLooper()
            assertNull(vm.uiState.value.detectedClipboardLink)
            assertNull(vm.uiState.value.snackbarMessage)

            Locale.setDefault(Locale.forLanguageTag("en-US"))
            val url2 = "https://www.instagram.com/reel/NEWREEL123/"
            vm.onClipboardTextChecked(url2, forcePaste = false)
            val englishState = awaitCondition { it.detectedClipboardLink?.url == url2 }
            assertEquals(ClipboardUrlValidator.NOTIFICATION_ENGLISH, englishState.snackbarMessage)
            assertEquals(SocialPlatform.INSTAGRAM, englishState.detectedClipboardLink?.platform)
        } finally {
            Locale.setDefault(previousLocale)
            collectJob.cancel()
            db.close()
        }
    }

    @Test
    fun viewModel_blocksYoutubeFromClipboardManualAndShareInputs() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context)
        )
        var extractionCalls = 0
        val vm = MainViewModel(
            repository = repo,
            preferencesRepository = prefs,
            extractionRunner = { _, _, _, _ ->
                extractionCalls++
                DownloadRepository.ProtectedExtractionResult.Error("Unexpected extraction")
            }
        )
        val collectJob = CoroutineScope(Dispatchers.IO).launch { vm.uiState.collect {} }

        suspend fun awaitState(predicate: (MainUiState) -> Boolean): MainUiState {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper()
                if (predicate(vm.uiState.value)) return vm.uiState.value
                delay(25L)
            }
            ShadowLooper.idleMainLooper()
            return vm.uiState.value
        }

        vm.onClipboardTextChecked("https://youtube.com/watch?v=clip123", forcePaste = false)
        var state = awaitState { it.isUnsupportedPlatformNoticeVisible }
        assertNull(state.snackbarMessage)
        assertNull(state.detectedClipboardLink)
        assertFalse(state.isExtractionPopupVisible)
        assertFalse(state.extractionState is com.example.ui.ExtractionUiState.Loading)
        assertEquals(0, extractionCalls)

        vm.dismissUnsupportedPlatformNotice()
        awaitState { !it.isUnsupportedPlatformNoticeVisible }
        vm.onClipboardTextChecked("https://youtu.be/clip123", forcePaste = true)
        state = awaitState { it.isUnsupportedPlatformNoticeVisible && it.urlInput == "https://youtu.be/clip123" }
        assertNull(state.snackbarMessage)
        assertEquals(0, extractionCalls)

        vm.dismissUnsupportedPlatformNotice()
        awaitState { !it.isUnsupportedPlatformNoticeVisible }
        vm.onUrlInputChange("https://www.youtube.com/shorts/clip123")
        state = awaitState { it.isUnsupportedPlatformNoticeVisible }
        assertNull(state.snackbarMessage)
        assertFalse(state.isExtractionPopupVisible)

        vm.dismissUnsupportedPlatformNotice()
        awaitState { !it.isUnsupportedPlatformNoticeVisible }
        vm.analyzeCurrentUrl()
        state = awaitState { it.isUnsupportedPlatformNoticeVisible }
        assertFalse(state.isExtractionPopupVisible)
        assertEquals(0, extractionCalls)

        vm.dismissUnsupportedPlatformNotice()
        awaitState { !it.isUnsupportedPlatformNoticeVisible }
        vm.onShareIntentUrl("https://m.youtube.com/live/clip123")
        state = awaitState { it.isUnsupportedPlatformNoticeVisible }
        assertNull(state.snackbarMessage)
        assertEquals(0, extractionCalls)

        vm.dismissUnsupportedPlatformNotice()
        awaitState { !it.isUnsupportedPlatformNoticeVisible }
        vm.onUrlInputChange("https://www.tiktok.com/@vidox/video/123456")
        state = awaitState { it.urlInput.contains("tiktok.com") }
        assertFalse(state.isUnsupportedPlatformNoticeVisible)

        collectJob.cancel()
        db.close()
    }
}
