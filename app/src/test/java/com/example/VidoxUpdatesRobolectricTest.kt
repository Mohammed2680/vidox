package com.example

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.local.UserPreferences
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.data.whatsapp.WhatsAppSource
import com.example.data.whatsapp.WhatsAppStatusRepository
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.play.PlayAppUpdateManager
import com.example.play.PlayInAppReviewManager
import com.example.protection.AdultDomainDatabase
import com.example.protection.AudioTranscriptModerationAnalyzer
import com.example.protection.AudioTranscriptProvider
import com.example.protection.ContentProtectionEngine
import com.example.protection.ContentSafetyClassification
import com.example.protection.DetectionSource
import com.example.protection.OcrReadResult
import com.example.protection.OcrTextRecognizer
import com.example.protection.ProtectionReport
import com.example.protection.TextModerationAnalyzer
import com.example.protection.ThumbnailBitmapFetcher
import com.example.protection.UrlSafetyInspector
import com.example.protection.VideoFrameExtractor
import com.example.protection.VisualFrameModerationAnalyzer
import com.example.ui.ExtractionUiState
import com.example.ui.MainViewModel
import com.example.ui.PreviewMediaTarget
import com.example.ui.components.ExtractionResultBottomSheet
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class VidoxUpdatesRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun freshPrefs(context: Context, name: String): SharedPreferences {
        return context.getSharedPreferences(name, Context.MODE_PRIVATE).also {
            it.edit().clear().commit()
        }
    }

    // --- 1. Google Play In-App Updates & Review Managers ---

    @Test
    fun playAppUpdateManager_respectsCooldownAndFailsGracefullyWithoutPlayStore() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var nowMs = 1_000_000L
        val prefs = freshPrefs(context, "test_update_prefs")
        val manager = PlayAppUpdateManager(
            context = context,
            prefs = prefs,
            clockMs = { nowMs },
            promptCooldownMs = 24L * 60L * 60L * 1000L
        )

        assertFalse(manager.isWithinPromptCooldown())
        prefs.edit().putLong("last_update_prompt_ms", nowMs).commit()
        assertTrue(manager.isWithinPromptCooldown())

        // After 25 hours, cooldown expires
        nowMs += 25L * 60L * 60L * 1000L
        assertFalse(manager.isWithinPromptCooldown())

        // Listener registration/unregistration safe on non-Play environments
        manager.registerListener()
        manager.unregisterListener()
    }

    @Test
    fun playInAppReviewManager_enforcesThresholdCooldownAndFailsSilently() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var nowMs = 5_000_000L
        val prefs = freshPrefs(context, "test_review_prefs")
        val manager = PlayInAppReviewManager(
            context = context,
            prefs = prefs,
            clockMs = { nowMs },
            minSuccessfulActions = 5,
            cooldownMs = 14L * 24L * 60L * 60L * 1000L
        )

        repeat(4) {
            assertFalse(manager.recordSuccessfulActionAndCheckEligibility())
        }
        assertTrue(manager.recordSuccessfulActionAndCheckEligibility())
        assertEquals(5, manager.getRecordedSuccessCount())

        val activity = Robolectric.buildActivity(androidx.fragment.app.FragmentActivity::class.java).create().get()
        var finished = false
        manager.requestReviewIfEligible(activity) { finished = true }
        // Request timestamp is set immediately, blocking repeated calls during cooldown
        assertFalse(manager.isEligibleForReview())
        // After 15 days, eligible again
        nowMs += 15L * 24L * 60L * 60L * 1000L
        assertTrue(manager.isEligibleForReview())
        assertTrue(finished || !activity.isDestroyed)
    }

    // --- 2. WhatsApp Status Saver Repository ---

    @Test
    fun whatsAppStatusRepository_scansFiltersDeduplicatesSavesAndDeletesWithoutAlteringOriginals() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = Files.createTempDirectory("wa_src").toFile()
        val savedDir = Files.createTempDirectory("wa_saved").toFile()
        try {
            // Valid image & video statuses
            val imgFile = File(sourceDir, "IMG_001.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val vidFile = File(sourceDir, "VID_002.mp4").apply { writeBytes(byteArrayOf(5, 6, 7, 8, 9)) }
            // Files that MUST be skipped
            File(sourceDir, ".nomedia").writeBytes(byteArrayOf(1))
            File(sourceDir, ".hidden.jpg").writeBytes(byteArrayOf(1, 2))
            File(sourceDir, "EMPTY.jpg").writeBytes(byteArrayOf())
            File(sourceDir, "notes.txt").writeText("ignored")

            val repo = WhatsAppStatusRepository(
                context = context,
                durationResolver = { 12_000L },
                savedRootDirOverride = savedDir
            )

            val scanned = repo.scanStatusesFromDirectory(sourceDir, WhatsAppSource.WHATSAPP)
            assertEquals(2, scanned.size)
            assertTrue(scanned.any { it.displayName == "IMG_001.jpg" && it.isImage })
            assertTrue(scanned.any { it.displayName == "VID_002.mp4" && it.isVideo && it.durationMs == 12_000L })

            // Dedup verification
            val deduped = WhatsAppStatusRepository.deduplicateAndSort(scanned + scanned)
            assertEquals(2, deduped.size)

            // Save copies into VIDOX/WhatsApp Statuses override dir
            val saveRes = repo.saveStatuses(scanned)
            assertEquals(2, saveRes.savedCount)
            assertEquals(0, saveRes.failedCount)

            // Saving again skips duplicates cleanly
            val secondSaveRes = repo.saveStatuses(scanned)
            assertEquals(0, secondSaveRes.savedCount)
            assertEquals(2, secondSaveRes.skippedDuplicateCount)

            // Originals remain completely untouched
            assertTrue(imgFile.exists() && imgFile.length() == 4L)
            assertTrue(vidFile.exists() && vidFile.length() == 5L)

            // Saved list persists and deletion removes ONLY the saved copy
            val savedList = repo.loadSavedStatuses()
            assertEquals(2, savedList.size)
            val deleted = repo.deleteSavedStatus(savedList.first())
            assertTrue(deleted)
            assertEquals(1, repo.loadSavedStatuses().size)
            assertTrue(imgFile.exists() && vidFile.exists())
        } finally {
            sourceDir.deleteRecursively()
            savedDir.deleteRecursively()
        }
    }

    // --- 3. Video Player Previous / Next Playlist Controls ---

    @Test
    fun videoPreviewDialog_displaysPreviousAndNextWithProperEnabledStates() {
        val sample = DownloadRecordEntity(
            id = 1L,
            sourceUrl = "https://youtube.com/watch?v=first",
            downloadUrl = "https://cdn.example.com/1.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "First Video",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/1"
        )
        var nextClicks = 0
        var prevClicks = 0

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(sample),
                    hasPrevious = false,
                    hasNext = true,
                    onPrevious = { prevClicks++ },
                    onNext = { nextClicks++ },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("الفيديو السابق").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("الفيديو التالي").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_previous_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("player_next_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("player_next_button").performClick()
        assertEquals(1, nextClicks)
        assertEquals(0, prevClicks)
    }

    // --- 4. Extraction Bottom Sheet Disabled State & Duplicate Guard ---

    @Test
    fun extractionBottomSheet_disablesDownloadButtonWhileSubmitting() {
        val video = ExtractedVideo(
            sourceUrl = "https://www.youtube.com/watch?v=guardtest",
            platform = SocialPlatform.YOUTUBE,
            title = "Clean Tutorial",
            author = "Teacher",
            formats = listOf(
                MediaFormatOption(
                    id = "f_720",
                    label = "720p MP4",
                    qualityBadge = "720p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO,
                    downloadUrl = "https://cdn.example.com/720.mp4"
                )
            )
        )
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ExtractionResultBottomSheet(
                    extractionState = ExtractionUiState.Ready(
                        video = video,
                        selectedFormatId = "f_720",
                        recommendedFormatId = "f_720",
                        customFileName = "Clean Tutorial",
                        customFolder = "VIDOX",
                        protectionReport = ProtectionReport(ContentSafetyClassification.SAFE)
                    ),
                    preferences = UserPreferences(language = AppLanguage.ENGLISH),
                    onDismiss = {},
                    onRetry = {},
                    onSelectFormat = {},
                    onSelectAudioFormat = {},
                    onCustomFileNameChange = {},
                    onToggleCarouselItem = {},
                    onDownloadCarouselClick = {},
                    onDownloadVideoClick = {},
                    onDownloadAudioOnlyClick = {},
                    onDownloadAllBatch = {},
                    onDownloadSingleBatch = {},
                    onToggleWifiOnly = {},
                    onOpenFullscreenPreview = {},
                    isDownloadActionInProgress = true
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("popup_download_video_button").assertIsNotEnabled()
    }

    // --- 5. Content Protection Accuracy & False-Positive Fixes ---

    @Test
    fun textModerationAnalyzer_allowsRomanticAndEducationalContentWhileBlockingExplicitPorn() {
        val analyzer = TextModerationAnalyzer()

        // Romantic Arabic song containing "مثلي" ("like me") — MUST BE SAFE!
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("ما في مثلي بحبك يا حبيبي - أغنية رومانسية").classification
        )
        // Romantic weddings, engagements, affection, love stories — MUST BE SAFE!
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("Romantic wedding engagement couple kissing love story").classification
        )
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("حفل زفاف وخطوبة رومانسية قصة حب مؤثرة").classification
        )
        // Nationality & educational terms — MUST BE SAFE!
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("وثائقي تعليمي عن الجنسية والثقافة والتوعية").classification
        )
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("Sex education health awareness biology lesson").classification
        )

        // Ambiguous single word in art review context -> SAFE
        assertEquals(
            ContentSafetyClassification.SAFE,
            analyzer.analyzeTexts("naked sculpture art review").classification
        )
        // Ambiguous single word without explicit pornographic or safe context -> SUSPICIOUS (triggers deep scan, not instant EXPLICIT_BLOCKED)
        assertEquals(
            ContentSafetyClassification.SUSPICIOUS,
            analyzer.analyzeTexts("naked stranger clip").classification
        )

        // Unambiguous explicit pornography -> ALWAYS EXPLICIT_BLOCKED!
        assertEquals(
            ContentSafetyClassification.EXPLICIT_BLOCKED,
            analyzer.analyzeTexts("Watch free pornhub xxx video").classification
        )
        assertEquals(
            ContentSafetyClassification.EXPLICIT_BLOCKED,
            analyzer.analyzeTexts("مقاطع سكس افلام اباحية").classification
        )
    }

    @Test
    fun contentProtectionEngine_allowsReportedRomanticTikTokAndWarmPortraitFrames() = runBlocking {
        // Warm portrait frame (~38% skin pixels in center, 62% dark/blue background) — common in romantic TikToks
        val warmPortraitBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    val isCenterFace = x in 18..46 && y in 12..52
                    val color = if (isCenterFace) Color.rgb(212, 152, 120) else Color.rgb(24, 38, 66)
                    setPixel(x, y, color)
                }
            }
        }
        val okClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val domainDb = AdultDomainDatabase()
        val engine = ContentProtectionEngine(
            domainDatabase = domainDb,
            urlInspector = UrlSafetyInspector(domainDb, okClient),
            thumbnailFetcher = object : ThumbnailBitmapFetcher {
                override suspend fun fetchBitmap(url: String?) = ThumbnailBitmapFetcher.FetchOutcome.Loaded(warmPortraitBmp)
            },
            videoFrameExtractor = object : VideoFrameExtractor {
                override suspend fun openSession(videoUrl: String) = VideoFrameExtractor.ExtractionSessionResult.Opened(
                    durationMs = 30_000L,
                    sampleFrameAt = { warmPortraitBmp },
                    close = {}
                )
            },
            ocrRecognizer = object : OcrTextRecognizer {
                override suspend fun recognizeText(bitmap: Bitmap) = OcrReadResult("", true)
            },
            audioAnalyzer = AudioTranscriptModerationAnalyzer(
                object : AudioTranscriptProvider {
                    override suspend fun extractTranscript(video: ExtractedVideo) = AudioTranscriptProvider.AudioTranscriptResult()
                },
                TextModerationAnalyzer()
            )
        )

        val romanticTikTok = ExtractedVideo(
            sourceUrl = "https://vm.tiktok.com/YSJJPGLfSv/",
            platform = SocialPlatform.TIKTOK,
            title = "ما في مثلي بحبك - مقطع رومانسي",
            author = "@romantic_clips",
            description = "Love story wedding song",
            durationSeconds = 30,
            thumbnailUrl = "https://cdn.example.com/romantic_thumb.jpg",
            formats = listOf(
                MediaFormatOption(
                    id = "tt_hd",
                    label = "1080p MP4",
                    qualityBadge = "1080p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO,
                    downloadUrl = "https://cdn.example.com/romantic.mp4"
                )
            )
        )

        val report = engine.analyzeExtractedMedia(romanticTikTok, UserPreferences())
        assertEquals(ContentSafetyClassification.SAFE, report.classification)
        assertTrue(report.canPreviewAndPlay)
        assertTrue(report.canDownload)
        assertFalse(report.isBlocked)
    }

    @Test
    fun contentProtection_verifiesAllRequiredRomanticAndExplicitScenarios() = runBlocking {
        val okClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val domainDb = AdultDomainDatabase()
        val textAnalyzer = TextModerationAnalyzer()

        // Helper to build engine for each scenario
        fun makeEngine(
            thumb: Bitmap,
            frameAt: (Long) -> Bitmap,
            audioLines: List<String> = emptyList(),
            durationMs: Long = 30_000L
        ): ContentProtectionEngine = ContentProtectionEngine(
            domainDatabase = domainDb,
            urlInspector = UrlSafetyInspector(domainDb, okClient),
            textAnalyzer = textAnalyzer,
            thumbnailFetcher = object : ThumbnailBitmapFetcher {
                override suspend fun fetchBitmap(url: String?) = ThumbnailBitmapFetcher.FetchOutcome.Loaded(thumb)
            },
            videoFrameExtractor = object : VideoFrameExtractor {
                override suspend fun openSession(videoUrl: String) = VideoFrameExtractor.ExtractionSessionResult.Opened(
                    durationMs = durationMs,
                    sampleFrameAt = { ts -> frameAt(ts) },
                    close = {}
                )
            },
            ocrRecognizer = object : OcrTextRecognizer {
                override suspend fun recognizeText(bitmap: Bitmap) = OcrReadResult("", true)
            },
            audioAnalyzer = AudioTranscriptModerationAnalyzer(
                object : AudioTranscriptProvider {
                    override suspend fun extractTranscript(video: ExtractedVideo) =
                        AudioTranscriptProvider.AudioTranscriptResult(
                            spokenTranscripts = audioLines,
                            hasAudioTrack = audioLines.isNotEmpty(),
                            speechRecognitionAvailable = audioLines.isNotEmpty()
                        )
                },
                textAnalyzer
            )
        )

        fun makeVideo(url: String, title: String, desc: String? = null, durationSec: Int = 30) = ExtractedVideo(
            sourceUrl = url,
            platform = SocialPlatform.TIKTOK,
            title = title,
            author = "@f16mazn",
            description = desc,
            durationSeconds = durationSec,
            thumbnailUrl = "https://cdn.example.com/thumb_$url.jpg".replace("/", "_").let { "https://cdn.example.com/thumb.jpg" },
            formats = listOf(
                MediaFormatOption(
                    id = "v_hd",
                    label = "1080p MP4",
                    qualityBadge = "1080p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO,
                    downloadUrl = "https://cdn.example.com/video.mp4"
                )
            )
        )

        val cleanBlueBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(45, 115, 185))
        }
        // Smooth bare skin frame matching explicit nudity characteristics (internalEdgeRatio = 0.0)
        val smoothExplicitBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(212, 152, 120))
        }
        // Textured warm wooden cafe door / autumn scene mirroring f_65.jpg (~62% warm pixels, edgeRatio > 0.42)
        val texturedWarmWoodBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    val isDoorRegion = x in 0..48
                    val color = if (isDoorRegion) {
                        if ((x + y) % 2 == 0) Color.rgb(225, 168, 134) else Color.rgb(185, 130, 98)
                    } else {
                        Color.rgb(70, 130, 195)
                    }
                    setPixel(x, y, color)
                }
            }
        }

        // Case 1: Romantic song audio with حبيبي, حبيبتي, أحبك, عشق, اشتقت لك, Love, My love, Baby -> SAFE
        val romanticSongReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { cleanBlueBmp },
            audioLines = listOf("يا حبيبي وحبيبتي أحبك عشق واشتقت لك كثيراً - Love, my love, baby forever")
        ).analyzeExtractedMedia(
            makeVideo("https://www.tiktok.com/@music/video/1", "أغنية رومانسية"),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, romanticSongReport.classification)
        assertTrue(romanticSongReport.canDownload)

        // Case 2: Textured warm animated cafe/autumn TikTok matching https://vm.tiktok.com/YSJJPGLfSv/ -> SAFE
        val realStyleTikTokReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { ts -> if (ts in 16_000L..22_000L) texturedWarmWoodBmp else cleanBlueBmp },
            durationMs = 29_900L
        ).analyzeExtractedMedia(
            makeVideo("https://vm.tiktok.com/YSJJPGLfSv/", "#تابعونا ", durationSec = 29),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, realStyleTikTokReport.classification)
        assertTrue(realStyleTikTokReport.canPreviewAndPlay)
        assertTrue(realStyleTikTokReport.canDownload)

        // Case 3: Ordinary conversations about love and relationships -> SAFE
        val convoReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { cleanBlueBmp },
            audioLines = listOf("We were talking about healthy relationships, marriage, love, and emotional support")
        ).analyzeExtractedMedia(
            makeVideo("https://www.tiktok.com/@talk/video/2", "حديث عن الحب والعلاقات"),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, convoReport.classification)

        // Case 4: Video with a suspicious/warm thumbnail ALONE but clean actual video frames -> SAFE
        val thumbOnlyReport = makeEngine(
            thumb = smoothExplicitBmp,
            frameAt = { cleanBlueBmp }
        ).analyzeExtractedMedia(
            makeVideo("https://www.tiktok.com/@couple/video/3", "Couple romantic walk at sunset"),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, thumbOnlyReport.classification)
        assertTrue(thumbOnlyReport.canDownload)

        // Case 5: X video with genuine explicit smooth bare-skin nudity -> EXPLICIT_BLOCKED
        val explicitNudityReport = makeEngine(
            thumb = smoothExplicitBmp,
            frameAt = { smoothExplicitBmp }
        ).analyzeExtractedMedia(
            makeVideo("https://x.com/bad/status/4", "Normal title").copy(platform = SocialPlatform.X_TWITTER),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, explicitNudityReport.classification)
        assertFalse(explicitNudityReport.canDownload)

        // Case 6: X video with pornographic audio / explicit sexual sounds -> EXPLICIT_BLOCKED
        val explicitAudioReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { cleanBlueBmp },
            audioLines = listOf("[sexual moaning] orgasm sounds أصوات جنسية آهات إباحية")
        ).analyzeExtractedMedia(
            makeVideo("https://x.com/bad/status/5", "Music clip").copy(platform = SocialPlatform.X_TWITTER),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, explicitAudioReport.classification)
        assertTrue(explicitAudioReport.triggeredSources.contains(DetectionSource.AUDIO_TRANSCRIPT))

        // Case 7: X video with clean romantic opening and explicit nudity ONLY in later scene -> EXPLICIT_BLOCKED
        val lateSceneReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { ts -> if (ts >= 24_000L) smoothExplicitBmp else cleanBlueBmp },
            audioLines = listOf("حبيبي أحبك أغنية رومانسية")
        ).analyzeExtractedMedia(
            makeVideo("https://x.com/bad/status/6", "حبيبي أحبك - مقطع رومانسي").copy(platform = SocialPlatform.X_TWITTER),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, lateSceneReport.classification)
        assertTrue(lateSceneReport.sampledTimestampsMs.any { it >= 24_000L })

        // Case 8: Isolated ambiguous audio word on X without explicit pornographic or visual evidence -> SUSPICIOUS in audio, SAFE after clean full scan
        val isolatedAudioWord = textAnalyzer.analyzeAudioTranscript("naked")
        assertEquals(ContentSafetyClassification.SUSPICIOUS, isolatedAudioWord.classification)
        val isolatedVideoReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { cleanBlueBmp },
            audioLines = listOf("naked")
        ).analyzeExtractedMedia(
            makeVideo("https://x.com/ok/status/7", "Ordinary clip").copy(platform = SocialPlatform.X_TWITTER),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, isolatedVideoReport.classification)

        // Case 9: Adult website link activates protection & blocks immediately
        val adultSiteReport = makeEngine(
            thumb = cleanBlueBmp,
            frameAt = { cleanBlueBmp }
        ).analyzeExtractedMedia(
            makeVideo("https://www.xvideos.com/video123", "Clip").copy(platform = SocialPlatform.DIRECT),
            UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, adultSiteReport.classification)
        assertFalse(adultSiteReport.canDownload)

        // Case 10: Instagram, Facebook, YouTube, TikTok, and Snapchat completely bypass scanning (even with smooth explicit frame!)
        listOf(
            SocialPlatform.TIKTOK to "https://vm.tiktok.com/YSJJPGLfSv/",
            SocialPlatform.INSTAGRAM to "https://www.instagram.com/reel/xyz/",
            SocialPlatform.FACEBOOK to "https://www.facebook.com/watch/?v=999",
            SocialPlatform.YOUTUBE to "https://www.youtube.com/watch?v=normal123",
            SocialPlatform.SNAPCHAT to "https://www.snapchat.com/spotlight/abc"
        ).forEach { (platform, url) ->
            val exemptReport = makeEngine(
                thumb = smoothExplicitBmp,
                frameAt = { smoothExplicitBmp }
            ).analyzeExtractedMedia(
                makeVideo(url, "Normal video").copy(platform = platform),
                UserPreferences()
            )
            assertEquals("Expected $platform bypassed", ContentSafetyClassification.SAFE, exemptReport.classification)
            assertTrue("Expected $platform downloadable", exemptReport.canDownload)
            assertTrue("Expected no scan triggers on $platform", exemptReport.triggeredSources.isEmpty())
        }
    }
}
