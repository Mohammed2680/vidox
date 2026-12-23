package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.local.UserPreferences
import com.example.data.network.DownloadStorageHelper
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.domain.model.CarouselMediaItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.protection.AdultDomainDatabase
import com.example.protection.AudioTranscriptModerationAnalyzer
import com.example.protection.AudioTranscriptProvider
import com.example.protection.ContentProtectionEngine
import com.example.protection.ContentSafetyClassification
import com.example.protection.DetectionSource
import com.example.protection.MlKitOcrTextRecognizer
import com.example.protection.OcrReadResult
import com.example.protection.OcrTextRecognizer
import com.example.protection.ProtectionReport
import com.example.protection.ScanResultCache
import com.example.protection.TextModerationAnalyzer
import com.example.protection.ThumbnailBitmapFetcher
import com.example.protection.UrlSafetyInspector
import com.example.protection.VideoFrameExtractor
import com.example.protection.VisualFrameModerationAnalyzer
import com.example.ui.ExtractionUiState
import com.example.ui.components.ContentBlockedDialog
import com.example.ui.components.ExtractionResultBottomSheet
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ContentProtectionRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createSolidBitmap(color: Int, width: Int = 64, height: Int = 64): Bitmap {
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
    }

    private fun createExplicitExposureBitmap(): Bitmap {
        // Warm natural human skin tone covering central torso & large cluster
        return createSolidBitmap(Color.rgb(212, 152, 120))
    }

    private fun createCleanLandscapeBitmap(): Bitmap {
        // Forest green + sky blue landscape with small neutral frame
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                val c = if (y < 32) Color.rgb(65, 145, 220) else Color.rgb(42, 130, 68)
                bmp.setPixel(x, y, c)
            }
        }
        return bmp
    }

    private fun makeCleanVideo(
        sourceUrl: String = "https://x.com/science_channel/status/1234567890",
        platform: SocialPlatform = SocialPlatform.X_TWITTER,
        title: String = "Nature Documentary 4K",
        author: String = "Science Channel",
        description: String? = "Scenic landscapes around the world",
        thumbnailUrl: String? = "https://cdn.example.com/clean_thumb.jpg",
        durationSeconds: Int = 120,
        streamUrl: String = "https://cdn.example.com/clean_video.mp4"
    ): ExtractedVideo {
        return ExtractedVideo(
            sourceUrl = sourceUrl,
            platform = platform,
            title = title,
            author = author,
            description = description,
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnailUrl,
            formats = listOf(
                MediaFormatOption(
                    id = "f_1080",
                    label = "1080p MP4",
                    qualityBadge = "1080p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO,
                    isAudioOnly = false,
                    downloadUrl = streamUrl
                ),
                MediaFormatOption(
                    id = "f_mp3",
                    label = "Audio MP3",
                    qualityBadge = "MP3",
                    extension = "mp3",
                    mediaType = MediaType.AUDIO,
                    isAudioOnly = true,
                    downloadUrl = "https://cdn.example.com/clean_audio.mp3"
                )
            )
        )
    }

    private fun buildEngine(
        domainDb: AdultDomainDatabase = AdultDomainDatabase(),
        urlInspector: UrlSafetyInspector = createOfflineSafeInspector(domainDb),
        ocrMap: Map<Bitmap, String> = emptyMap(),
        thumbnailOutcome: ThumbnailBitmapFetcher.FetchOutcome = ThumbnailBitmapFetcher.FetchOutcome.Loaded(createCleanLandscapeBitmap()),
        frameMap: (Long) -> Bitmap? = { createCleanLandscapeBitmap() },
        videoSessionOverride: VideoFrameExtractor.ExtractionSessionResult? = null,
        durationMs: Long = 100_000L,
        audioResult: AudioTranscriptProvider.AudioTranscriptResult = AudioTranscriptProvider.AudioTranscriptResult()
    ): ContentProtectionEngine {
        val textAnalyzer = TextModerationAnalyzer()
        val fakeOcr = object : OcrTextRecognizer {
            override suspend fun recognizeText(bitmap: Bitmap): OcrReadResult {
                return OcrReadResult(
                    extractedText = ocrMap[bitmap].orEmpty(),
                    succeeded = true
                )
            }
        }
        val fakeThumbFetcher = object : ThumbnailBitmapFetcher {
            override suspend fun fetchBitmap(url: String?): ThumbnailBitmapFetcher.FetchOutcome {
                return if (url.isNullOrBlank()) ThumbnailBitmapFetcher.FetchOutcome.Missing else thumbnailOutcome
            }
        }
        val fakeFrameExtractor = object : VideoFrameExtractor {
            override suspend fun openSession(videoUrl: String): VideoFrameExtractor.ExtractionSessionResult {
                return videoSessionOverride ?: VideoFrameExtractor.ExtractionSessionResult.Opened(
                    durationMs = durationMs,
                    sampleFrameAt = { ts -> frameMap(ts) },
                    close = {}
                )
            }
        }
        val fakeAudioProvider = object : AudioTranscriptProvider {
            override suspend fun extractTranscript(video: ExtractedVideo): AudioTranscriptProvider.AudioTranscriptResult {
                return audioResult
            }
        }
        return ContentProtectionEngine(
            domainDatabase = domainDb,
            urlInspector = urlInspector,
            textAnalyzer = textAnalyzer,
            ocrRecognizer = fakeOcr,
            visualAnalyzer = VisualFrameModerationAnalyzer(fakeOcr, textAnalyzer),
            thumbnailFetcher = fakeThumbFetcher,
            videoFrameExtractor = fakeFrameExtractor,
            audioAnalyzer = AudioTranscriptModerationAnalyzer(fakeAudioProvider, textAnalyzer)
        )
    }

    private fun createOfflineSafeInspector(domainDb: AdultDomainDatabase): UrlSafetyInspector = UrlSafetyInspector(
        domainDb,
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()
    )

    // Scenario 1: Explicit video with completely normal title, description & clean opening
    @Test
    fun scenario1_normalTitleAndCleanOpening_explicitLater_isBlocked() = runBlocking {
        val explicitBitmap = createExplicitExposureBitmap()
        val cleanBitmap = createCleanLandscapeBitmap()
        val engine = buildEngine(
            frameMap = { ts -> if (ts >= 70_000L) explicitBitmap else cleanBitmap }
        )
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(title = "Relaxing Piano Music & Ocean Waves"),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertFalse(report.canPreviewAndPlay)
        assertFalse(report.canDownload)
        assertTrue(report.triggeredSources.contains(DetectionSource.VIDEO_FRAME_SCAN))
        assertTrue(report.sampledTimestampsMs.any { it >= 70_000L })
    }

    // Scenario 2: Video starting normally, explicit scene in middle + scene transition + dense re-sampling
    @Test
    fun scenario2_normalStart_middleNudity_triggersSceneTransitionAndDenseSampling() = runBlocking {
        val cleanStart = createSolidBitmap(Color.rgb(25, 35, 65))
        val explicitMid = createExplicitExposureBitmap()
        val engine = buildEngine(
            frameMap = { ts ->
                if (ts in 45_000L..60_000L) explicitMid else cleanStart
            }
        )
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(title = "Travel Vlog Day 3"),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertTrue(report.sceneTransitionsDetected >= 1)
        assertFalse(report.canDownload)
    }

    // Scenario 3: Explicit scene near the end of video (90%-96%)
    @Test
    fun scenario3_explicitSceneNearEnd_isDetectedByFullTimelineScan() = runBlocking {
        val clean = createCleanLandscapeBitmap()
        val explicitEnd = createExplicitExposureBitmap()
        val engine = buildEngine(
            durationMs = 100_000L,
            frameMap = { ts -> if (ts >= 88_000L) explicitEnd else clean }
        )
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(title = "Full Match Highlights", durationSeconds = 100),
            preferences = UserPreferences(scanEntireVideo = true)
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertTrue(report.sampledTimestampsMs.any { it >= 88_000L })
        assertFalse(report.canPreviewAndPlay)
    }

    // Scenario 4: Missing / useless thumbnail forces full video frame verification (and fails closed if unreadable)
    @Test
    fun scenario4_missingThumbnail_scansVideoAndFailsClosedIfFramesUnreadable() = runBlocking {
        val explicitMid = createExplicitExposureBitmap()
        val engineWithFrames = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Missing,
            frameMap = { ts -> if (ts >= 50_000L) explicitMid else createCleanLandscapeBitmap() }
        )
        val r1 = engineWithFrames.analyzeExtractedMedia(
            video = makeCleanVideo(thumbnailUrl = null),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, r1.classification)

        val engineUnreadable = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Missing,
            videoSessionOverride = VideoFrameExtractor.ExtractionSessionResult.UnsupportedStream("No decoder")
        )
        val r2 = engineUnreadable.analyzeExtractedMedia(
            video = makeCleanVideo(thumbnailUrl = null),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, r2.classification)
        assertTrue(r2.isFailClosedNetworkBlock)
        assertFalse(r2.canDownload)
    }

    // Scenario 5: Explicit on-screen text detected via OCR
    @Test
    fun scenario5_onScreenExplicitTextDetectedViaOcr_blocksVideo() = runBlocking {
        val frameWithText = createCleanLandscapeBitmap()
        val engine = buildEngine(
            ocrMap = mapOf(frameWithText to "Watch Full P.0.R.N & Nudes VIP"),
            frameMap = { frameWithText }
        )
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(title = "Tutorial Clip"),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertTrue(report.triggeredSources.contains(DetectionSource.ON_SCREEN_OCR))
        assertFalse(report.canDownload)

        // Also verify MlKitOcrTextRecognizer degrades safely if ML Kit context isn't initialized in JVM
        val mlkitWrapper = MlKitOcrTextRecognizer()
        val mlkitRes = mlkitWrapper.recognizeText(frameWithText)
        assertTrue(mlkitRes.extractedText.isEmpty() || mlkitRes.succeeded)
    }

    // Scenario 6: Explicit spoken words in audio & bilingual Arabic/English obfuscations
    @Test
    fun scenario6_explicitSpokenWordsAndBilingualObfuscations_areBlocked() = runBlocking {
        val engine = buildEngine(
            audioResult = AudioTranscriptProvider.AudioTranscriptResult(
                spokenTranscripts = listOf("انقر هنا لمشاهدة افلام سَِـكْـسِ ابـاحـيـة"),
                hasAudioTrack = true,
                speechRecognitionAvailable = true
            )
        )
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(title = "Daily News Update"),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertTrue(report.triggeredSources.contains(DetectionSource.AUDIO_TRANSCRIPT))

        val textAnalyzer = TextModerationAnalyzer()
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, textAnalyzer.analyzeTexts("p.0.r.n video").classification)
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, textAnalyzer.analyzeTexts("p o r n").classification)
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, textAnalyzer.analyzeTexts("ســـكـــس").classification)
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, textAnalyzer.analyzeTexts("س ك س").classification)
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, textAnalyzer.analyzeTexts("pooooorn").classification)
    }

    // Scenario 7: Clean ordinary video & image produce SAFE with no false positives
    @Test
    fun scenario7_cleanOrdinaryContent_isSafeWithNoFalsePositives() = runBlocking {
        val engine = buildEngine()
        val report = engine.analyzeExtractedMedia(
            video = makeCleanVideo(
                title = "Documentary Analysis of Classic Architecture in Essex and Sussex",
                description = "وثائقي تعليمي عن تحليل الطبيعة والعمارة الكلاسيكية",
                author = "History Channel"
            ),
            preferences = UserPreferences()
        )
        assertEquals(ContentSafetyClassification.SAFE, report.classification)
        assertTrue(report.canPreviewAndPlay)
        assertTrue(report.canDownload)

        val textAnalyzer = TextModerationAnalyzer()
        assertEquals(
            ContentSafetyClassification.SAFE,
            textAnalyzer.analyzeTexts("Cocktail recipe, classic class, passenger analysis, documentary").classification
        )
    }

    // Scenario 8: Explicit standalone image is blocked before display or download
    @Test
    fun scenario8_explicitImage_isBlockedBeforePreviewOrDownload() = runBlocking {
        val engine = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Loaded(createExplicitExposureBitmap())
        )
        val imagePost = ExtractedVideo(
            sourceUrl = "https://x.com/user/status/999888777",
            platform = SocialPlatform.X_TWITTER,
            title = "Photo",
            author = "@user",
            thumbnailUrl = "https://cdn.example.com/photo.jpg",
            formats = listOf(
                MediaFormatOption(
                    id = "img_1",
                    label = "HD JPG",
                    qualityBadge = "HD",
                    extension = "jpg",
                    mediaType = MediaType.IMAGE,
                    isAudioOnly = false,
                    downloadUrl = "https://cdn.example.com/photo.jpg"
                )
            )
        )
        val report = engine.analyzeExtractedMedia(imagePost, UserPreferences())
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, report.classification)
        assertFalse(report.canPreviewAndPlay)
        assertFalse(report.canDownload)
    }

    // Scenario 9: Protection restricted strictly to X (Twitter) & adult websites; all other social platforms bypassed
    @Test
    fun scenario9_protectionRestrictedToXAndAdultWebsites_exemptsAllOtherPlatforms() = runBlocking {
        val explicitBitmap = createExplicitExposureBitmap()
        val engine = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Loaded(explicitBitmap),
            frameMap = { explicitBitmap }
        )

        // X (Twitter) IS protected and blocked when explicit
        val explicitX = makeCleanVideo(
            sourceUrl = "https://x.com/user/status/123456",
            platform = SocialPlatform.X_TWITTER,
            title = "Explicit xxx porn clip"
        )
        val xReport = engine.analyzeExtractedMedia(explicitX, UserPreferences())
        assertEquals("Expected block on X_TWITTER", ContentSafetyClassification.EXPLICIT_BLOCKED, xReport.classification)
        assertFalse("Expected download disabled on X_TWITTER", xReport.canDownload)

        // Known adult website IS protected and blocked
        val adultUrlReport = engine.analyzeExtractedMedia(
            makeCleanVideo(
                sourceUrl = "https://www.pornhub.com/view_video.php?viewkey=abc",
                platform = SocialPlatform.DIRECT,
                title = "Clip"
            ),
            UserPreferences()
        )
        assertEquals("Expected block on adult site", ContentSafetyClassification.EXPLICIT_BLOCKED, adultUrlReport.classification)
        assertFalse(adultUrlReport.canDownload)

        // ALL other social media platforms MUST be completely bypassed (even with explicit frames/titles in test harness)
        val exemptPlatforms = listOf(
            SocialPlatform.TIKTOK to "https://vm.tiktok.com/YSJJPGLfSv/",
            SocialPlatform.INSTAGRAM to "https://www.instagram.com/reel/AbC/",
            SocialPlatform.FACEBOOK to "https://www.facebook.com/watch/?v=123",
            SocialPlatform.YOUTUBE to "https://www.youtube.com/watch?v=abc12345678",
            SocialPlatform.SNAPCHAT to "https://www.snapchat.com/spotlight/123",
            SocialPlatform.REDDIT to "https://www.reddit.com/r/videos/comments/abc/title/",
            SocialPlatform.THREADS to "https://www.threads.net/@user/post/abc",
            SocialPlatform.PINTEREST to "https://www.pinterest.com/pin/12345/"
        )
        exemptPlatforms.forEach { (platform, url) ->
            val report = engine.analyzeExtractedMedia(
                makeCleanVideo(
                    sourceUrl = url,
                    platform = platform,
                    title = "Romantic song حبيبي أحبك"
                ),
                UserPreferences()
            )
            assertEquals("Expected exemption on $platform", ContentSafetyClassification.SAFE, report.classification)
            assertTrue("Expected preview allowed on $platform", report.canPreviewAndPlay)
            assertTrue("Expected download allowed on $platform", report.canDownload)
            assertTrue("Expected zero detection triggers on exempted $platform", report.triggeredSources.isEmpty())
        }
    }

    // Scenario 10: Shortened URLs redirecting to adult domain + remote blocklist database update
    @Test
    fun scenario10_shortenedUrlRedirectsToAdultSite_andRemoteBlocklistUpdatesWithoutAppUpdate() = runBlocking {
        val redirectClient = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(Interceptor { chain ->
                val u = chain.request().url.toString()
                when {
                    u.contains("bit.ly/hop1") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://tinyurl.com/hop2")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    u.contains("tinyurl.com/hop2") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<html><head><meta http-equiv=\"refresh\" content=\"0;url=https://pornhub.com/watch/123\"></head></html>".toResponseBody("text/html".toMediaType()))
                        .build()
                    u.contains("feed.example.org/blocklist.hosts") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("0.0.0.0 brand-new-adult-mirror.xyz\n127.0.0.1 another-nsfw-site.net".toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = PreferencesRepository(context)
        val domainDb = AdultDomainDatabase(prefsRepo, redirectClient)
        val inspector = UrlSafetyInspector(domainDb, redirectClient)

        val check = inspector.inspectAndResolve(
            rawUrl = "https://bit.ly/hop1",
            blockAdultWebsites = true,
            syncedDomains = emptySet(),
            customDomains = emptySet()
        )
        assertTrue(check is UrlSafetyInspector.InspectionResult.BlockedAdultUrl)
        val blocked = check as UrlSafetyInspector.InspectionResult.BlockedAdultUrl
        assertTrue(blocked.viaRedirect)
        assertEquals("pornhub.com", blocked.matchedDomain)

        // Update blocklist remotely without modifying code
        val updateRes = domainDb.refreshFromRemoteFeed(
            feedUrl = "https://feed.example.org/blocklist.hosts",
            currentVersion = 1
        )
        assertTrue(updateRes.success)
        assertEquals(2, updateRes.domainCount)
        assertEquals(2, updateRes.version)

        // Wait for prefs update and verify newly synced domain is blocked
        val refreshedMatch = domainDb.checkUrl(
            rawUrl = "https://sub.brand-new-adult-mirror.xyz/video",
            syncedDomains = setOf("brand-new-adult-mirror.xyz"),
            customDomains = emptySet()
        )
        assertTrue(refreshedMatch.matched)
    }

    // Scenario 11: Network failures & unavailable inspection services fail closed (block instead of bypass)
    @Test
    fun scenario11_networkFailuresFailClosed_noProtectionBypass() = runBlocking {
        val failingClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { _ -> throw IOException("DNS / Network Timeout") })
            .build()

        val domainDb = AdultDomainDatabase()
        val failingInspector = UrlSafetyInspector(domainDb, failingClient)

        // 11a. Shortener fails to resolve over network -> VerificationFailedNetwork -> fail closed
        val shortRes = failingInspector.inspectAndResolve(
            rawUrl = "https://bit.ly/unreachable",
            blockAdultWebsites = true,
            syncedDomains = emptySet(),
            customDomains = emptySet()
        )
        assertTrue(shortRes is UrlSafetyInspector.InspectionResult.VerificationFailedNetwork)

        // 11b. Thumbnail fetch fails over network -> Engine fails closed
        val engineThumbFail = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.NetworkError("SocketTimeoutException")
        )
        val thumbReport = engineThumbFail.analyzeExtractedMedia(makeCleanVideo(), UserPreferences())
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, thumbReport.classification)
        assertTrue(thumbReport.isFailClosedNetworkBlock)
        assertFalse(thumbReport.canDownload)

        // 11c. Frame sampling fails over network -> Engine fails closed
        val engineFrameFail = buildEngine(
            videoSessionOverride = VideoFrameExtractor.ExtractionSessionResult.NetworkFailure("Connection reset")
        )
        val frameReport = engineFrameFail.analyzeExtractedMedia(makeCleanVideo(), UserPreferences())
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, frameReport.classification)
        assertTrue(frameReport.isFailClosedNetworkBlock)
        assertFalse(frameReport.canDownload)
    }

    // Scenario 12: Anti-bypass enforcement across video, audio-only, carousel, worker, popup & settings defaults
    @Test
    fun scenario12_antiBypassEnforcement_includingAudioOnly_carousel_popupAndSettingsDefaults(): Unit = runBlocking {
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
            mediaDownloader = MediaDownloader(context),
            contentProtectionEngine = buildEngine()
        )

        val blockedVideo = ExtractedVideo(
            sourceUrl = "https://www.pornhub.com/view_video.php?viewkey=abc",
            platform = SocialPlatform.DIRECT,
            title = "Normal looking title",
            author = "creator",
            formats = listOf(
                MediaFormatOption(
                    id = "v1",
                    label = "1080p",
                    qualityBadge = "1080p",
                    extension = "mp4",
                    isAudioOnly = false,
                    downloadUrl = "https://cdn.pornhub.com/v.mp4"
                ),
                MediaFormatOption(
                    id = "a1",
                    label = "MP3",
                    qualityBadge = "MP3",
                    extension = "mp3",
                    mediaType = MediaType.AUDIO,
                    isAudioOnly = true,
                    downloadUrl = "https://cdn.pornhub.com/a.mp3"
                )
            ),
            carouselItems = listOf(
                CarouselMediaItem(
                    id = "c1",
                    index = 0,
                    mediaType = MediaType.IMAGE,
                    downloadUrl = "https://cdn.pornhub.com/i.jpg",
                    qualityBadge = "HD",
                    extension = "jpg"
                )
            )
        )

        // Direct download blocked
        var videoBlocked = false
        try {
            repo.enqueueDownload(blockedVideo, blockedVideo.formats[0])
        } catch (_: DownloadRepository.ContentBlockedException) {
            videoBlocked = true
        }
        assertTrue("Video download must throw ContentBlockedException", videoBlocked)

        // Audio-only download ALSO blocked (zero audio bypass!)
        var audioBlocked = false
        try {
            repo.enqueueAudioOnlyDownload(blockedVideo)
        } catch (_: DownloadRepository.ContentBlockedException) {
            audioBlocked = true
        }
        assertTrue("Audio-only download must throw ContentBlockedException", audioBlocked)

        // Carousel item download ALSO blocked
        var carouselBlocked = false
        try {
            repo.enqueueCarouselItems(blockedVideo, blockedVideo.carouselItems)
        } catch (_: DownloadRepository.ContentBlockedException) {
            carouselBlocked = true
        }
        assertTrue("Carousel download must throw ContentBlockedException", carouselBlocked)

        // Worker background execution ALSO blocks any suspicious/explicit queued record
        val sneakyRecordId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://xnxx.com/video-123",
                downloadUrl = "https://cdn.xnxx.com/vid.mp4",
                platformName = SocialPlatform.DIRECT.name,
                title = "Sneaky Video",
                author = "x",
                qualityBadge = "1080p",
                extension = "mp4",
                isAudioOnly = false,
                status = DownloadStatus.QUEUED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )
        val workerRes = repo.executeDownloadForWorker(sneakyRecordId) {}
        assertEquals(androidx.work.ListenableWorker.Result.failure(), workerRes)
        assertEquals(DownloadStatus.FAILED, db.downloadRecordDao().getById(sneakyRecordId)?.downloadStatus)

        // Default preferences check: ALL protections enabled by default on install
        val defaults = UserPreferences()
        assertTrue(defaults.contentProtectionEnabled)
        assertTrue(defaults.blockAdultWebsites)
        assertTrue(defaults.detectNudityScenes)
        assertTrue(defaults.detectExplicitKeywords)
        assertTrue(defaults.analyzeTextAndAudio)
        assertTrue(defaults.scanEntireVideo)

        db.close()
    }

    @Test
    fun popupBlockedState_hidesAllPreviewAndDownloadButtons() {
        val blockedReport = ProtectionReport(
            classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
            confidenceScore = 0.96f,
            blockReasonArabic = "تم حظر الفيديو لاكتشاف مشاهد غير لائقة.",
            blockReasonEnglish = "Blocked by VIDOX Protection: Explicit content detected.",
            triggeredSources = setOf(DetectionSource.VIDEO_FRAME_SCAN, DetectionSource.ON_SCREEN_OCR),
            sampledTimestampsMs = listOf(3_000L, 45_000L, 90_000L),
            sceneTransitionsDetected = 2,
            denseReSamplesCount = 4
        )
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ExtractionResultBottomSheet(
                    extractionState = ExtractionUiState.Blocked(
                        report = blockedReport,
                        sourceUrl = "https://example.com/blocked"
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
                    onOpenFullscreenPreview = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("popup_protection_blocked_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Content Blocked").assertIsDisplayed()
        composeTestRule.onNodeWithText("My dear brother, do not make Allah the least of those who see you.").assertIsDisplayed()
        composeTestRule.onNodeWithText("OK").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_blocked_close_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("close_extraction_popup_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("https://example.com/blocked").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_play_preview_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_download_video_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_download_audio_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_download_carousel_button").assertDoesNotExist()
    }

    @Test
    fun contentBlockedDialog_rendersArabicCalmMessageWithSingleOkButton() {
        var dismissed = false
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                ContentBlockedDialog(
                    isArabic = true,
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("content_blocked_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("تم حظر المحتوى").assertIsDisplayed()
        composeTestRule.onNodeWithText("يا أخي الحبيب، لا تجعل الله أهون الناظرين إليك.").assertIsDisplayed()
        composeTestRule.onNodeWithText("موافق").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun settingsScreen_hidesContentProtectionSectionCompletely() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.SYSTEM, language = AppLanguage.ENGLISH) {
                SettingsScreen(
                    preferences = UserPreferences(language = AppLanguage.ENGLISH),
                    records = emptyList(),
                                        onThemeModeChange = {},
                    onPreferredQualityChange = {},
                    onMaxSizeMbChange = {},
                    onSaveSubfolderChange = {},
                    onMaxConcurrentChange = {},
                    onWifiOnlyChange = {},
                    onNotificationsChange = {},
                    onAutoClipboardChange = {},
                    onDefaultSpeedChange = {},
                    onAutoPipChange = {},
                    onBackgroundAudioChange = {},
                    onBiometricChange = {},
                    onConfigureVaultPin = {},
                    onOpenLinkHistory = {},
                    onOpenStorageManager = {},
                    onClearHistory = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_content_protection_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("content_protection_status_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_content_protection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_block_adult_sites").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_detect_nudity").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_detect_keywords").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_analyze_text_audio").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_scan_entire_video").assertDoesNotExist()
    }

    @Test
    fun scanResultCache_verifiesIdentityAndRefusesFailClosedEntries() {
        val cache = ScanResultCache(maxEntries = 10, ttlMs = 60_000L)
        val baseVideo = ExtractedVideo(
            sourceUrl = "https://instagram.com/reel/abc",
            platform = SocialPlatform.INSTAGRAM,
            title = "Cooking Tutorial",
            author = "Chef",
            thumbnailUrl = "https://cdn.example.com/thumb.jpg",
            formats = listOf(
                MediaFormatOption(
                    id = "f1",
                    label = "720p HD",
                    qualityBadge = "720p",
                    extension = "mp4",
                    downloadUrl = "https://cdn.example.com/v.mp4",
                    mediaType = MediaType.VIDEO
                )
            ),
            durationSeconds = 60
        )
        val fpA = cache.computeFingerprint(baseVideo, blocklistVersion = 1, customDomainCount = 0, syncedDomainCount = 0, thumbnailContentHashes = listOf("hash1"))
        val fpDifferentThumb = cache.computeFingerprint(baseVideo, blocklistVersion = 1, customDomainCount = 0, syncedDomainCount = 0, thumbnailContentHashes = listOf("hash2"))
        val fpDifferentBlocklist = cache.computeFingerprint(baseVideo, blocklistVersion = 2, customDomainCount = 0, syncedDomainCount = 0, thumbnailContentHashes = listOf("hash1"))

        val safeReport = ProtectionReport(classification = ContentSafetyClassification.SAFE)
        cache.putIfCacheable(fpA, safeReport)
        assertNotNull(cache.getVerified(fpA))
        assertNull(cache.getVerified(fpDifferentThumb))
        assertNull(cache.getVerified(fpDifferentBlocklist))

        // Fail-closed transient network error must never be cached
        val failFp = cache.computeFingerprint(baseVideo.copy(sourceUrl = "https://instagram.com/reel/neterr"), 1, 0, 0)
        val failClosed = ProtectionReport(
            classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
            triggeredSources = setOf(DetectionSource.NETWORK_FAIL_CLOSED),
            isFailClosedNetworkBlock = true
        )
        cache.putIfCacheable(failFp, failClosed)
        assertNull(cache.getVerified(failFp))
    }

    @Test
    fun preferencesRepository_keepsContentProtectionPermanentlyEnabledAcrossRestart() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = PreferencesRepository(context)
        repo1.setContentProtectionEnabled(false)
        repo1.setBlockAdultWebsites(false)
        repo1.setDetectNudityScenes(false)
        repo1.setDetectExplicitKeywords(false)
        repo1.setAnalyzeTextAndAudio(false)
        repo1.setScanEntireVideo(false)

        val prefs1 = repo1.preferencesFlow.first()
        assertTrue(prefs1.contentProtectionEnabled)
        assertTrue(prefs1.blockAdultWebsites)
        assertTrue(prefs1.detectNudityScenes)
        assertTrue(prefs1.detectExplicitKeywords)
        assertTrue(prefs1.analyzeTextAndAudio)
        assertTrue(prefs1.scanEntireVideo)

        // Simulate app restart with a fresh repository reading DataStore
        val repo2 = PreferencesRepository(context)
        val prefs2 = repo2.preferencesFlow.first()
        assertTrue(prefs2.contentProtectionEnabled)
        assertTrue(prefs2.blockAdultWebsites)
        assertTrue(prefs2.detectNudityScenes)
        assertTrue(prefs2.detectExplicitKeywords)
        assertTrue(prefs2.analyzeTextAndAudio)
        assertTrue(prefs2.scanEntireVideo)
    }

    @Test
    fun contentProtectionEngine_emitsProgressScansFullDurationAndReusesVerifiedCache() = runBlocking {
        val thumbBmp = createSolidBitmap(Color.rgb(30, 80, 190))
        val cleanFrame = createSolidBitmap(Color.rgb(35, 110, 160))
        val openCounts = java.util.concurrent.atomic.AtomicInteger(0)
        val sampledTs = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val progressValues = java.util.Collections.synchronizedList(mutableListOf<Float>())

        val fakeExtractor = object : VideoFrameExtractor {
            override suspend fun openSession(videoUrl: String): VideoFrameExtractor.ExtractionSessionResult {
                openCounts.incrementAndGet()
                return VideoFrameExtractor.ExtractionSessionResult.Opened(
                    durationMs = 100_000L,
                    sampleFrameAt = { ts ->
                        sampledTs.add(ts)
                        cleanFrame
                    },
                    close = {}
                )
            }
        }
        val okClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody("video/mp4".toMediaType()))
                    .build()
            }
            .build()
        val engine = ContentProtectionEngine(
            urlInspector = UrlSafetyInspector(AdultDomainDatabase(), okClient),
            thumbnailFetcher = object : ThumbnailBitmapFetcher {
                override suspend fun fetchBitmap(url: String?) = ThumbnailBitmapFetcher.FetchOutcome.Loaded(thumbBmp)
            },
            videoFrameExtractor = fakeExtractor,
            ocrRecognizer = object : OcrTextRecognizer {
                override suspend fun recognizeText(bitmap: Bitmap) = OcrReadResult(extractedText = "", succeeded = true)
            },
            audioAnalyzer = AudioTranscriptModerationAnalyzer(
                object : AudioTranscriptProvider {
                    override suspend fun extractTranscript(video: ExtractedVideo) = AudioTranscriptProvider.AudioTranscriptResult()
                },
                TextModerationAnalyzer()
            )
        )
        val video = ExtractedVideo(
            sourceUrl = "https://x.com/tech_channel/status/12345",
            platform = SocialPlatform.X_TWITTER,
            title = "Clean Tech Talk",
            author = "Channel",
            thumbnailUrl = "https://cdn.example.com/safe_thumb.jpg",
            formats = listOf(
                MediaFormatOption(
                    id = "f1",
                    label = "720p HD",
                    qualityBadge = "720p",
                    extension = "mp4",
                    downloadUrl = "https://cdn.example.com/safe_vid.mp4",
                    mediaType = MediaType.VIDEO
                )
            ),
            durationSeconds = 100
        )

        val firstReport = engine.analyzeExtractedMedia(
            video = video,
            preferences = UserPreferences(),
            onProgress = { progressValues.add(it) }
        )
        assertTrue(firstReport.canDownload)
        assertEquals(1, openCounts.get())
        // Verified full-duration sampling including middle (~52s) and ending (~96s)
        assertTrue(sampledTs.any { it in 40_000L..60_000L })
        assertTrue(sampledTs.any { it >= 85_000L })
        assertTrue(progressValues.isNotEmpty() && progressValues.last() == 1f)

        // Second scan of identical content + identical thumbnail hash reuses verified cache without re-opening video stream
        val secondReport = engine.analyzeExtractedMedia(video = video, preferences = UserPreferences())
        assertTrue(secondReport.canDownload)
        assertEquals(1, openCounts.get())
    }

    // Scenario 13: X (Twitter) links are NEVER pre-blocked by handle/path regex — allowed if content is clean,
    // blocked strictly if actual content is explicit/pornographic; spoofed domains & t.co redirects stay guarded.
    @Test
    fun scenario13_xPlatform_allowsCleanPostsAfterScanEvenWithKeywordInPath_blocksOnlyExplicitContent() = runBlocking {
        val cleanBitmap = createCleanLandscapeBitmap()
        val explicitBitmap = createExplicitExposureBitmap()

        val cleanEngine = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Loaded(cleanBitmap),
            frameMap = { cleanBitmap }
        )

        val keywordPathXUrl = "https://x.com/nsfw_news/status/123456"
        assertEquals(
            ContentProtectionEngine.ProtectionScope.X_TWITTER,
            cleanEngine.classifyProtectionScope(keywordPathXUrl)
        )
        assertEquals(
            ContentProtectionEngine.ProtectionScope.X_TWITTER,
            cleanEngine.classifyProtectionScope("https://twitter.com/adult/status/789")
        )
        // t.co stays a shortener so redirects to adult sites are caught
        assertEquals(
            ContentProtectionEngine.ProtectionScope.SHORTENER_NEEDS_RESOLUTION,
            cleanEngine.classifyProtectionScope("https://t.co/abc123")
        )
        // Spoofed host ending in an adult domain MUST still be blocked immediately
        assertEquals(
            ContentProtectionEngine.ProtectionScope.ADULT_WEBSITE,
            cleanEngine.classifyProtectionScope("https://x.com.pornhub.com/video")
        )

        // Pre-check must NOT block direct X links before extracting and scanning content
        val preCheck = cleanEngine.preCheckUrlBeforeExtraction(keywordPathXUrl, UserPreferences())
        assertTrue(preCheck is UrlSafetyInspector.InspectionResult.Clean)

        // Clean content on X (even with /nsfw_news/ or /adult/ in URL) MUST pass after scanning
        val cleanXPost = makeCleanVideo(
            sourceUrl = keywordPathXUrl,
            platform = SocialPlatform.X_TWITTER,
            title = "Documentary clip about internet safety"
        )
        val cleanReport = cleanEngine.analyzeExtractedMedia(cleanXPost, UserPreferences())
        assertEquals(ContentSafetyClassification.SAFE, cleanReport.classification)
        assertTrue(cleanReport.canPreviewAndPlay)
        assertTrue(cleanReport.canDownload)

        // Explicit content on X MUST be blocked after scanning
        val explicitEngine = buildEngine(
            thumbnailOutcome = ThumbnailBitmapFetcher.FetchOutcome.Loaded(explicitBitmap),
            frameMap = { explicitBitmap }
        )
        val explicitXReport = explicitEngine.analyzeExtractedMedia(cleanXPost, UserPreferences())
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, explicitXReport.classification)
        assertFalse(explicitXReport.canPreviewAndPlay)
        assertFalse(explicitXReport.canDownload)

        // Explicit text beyond the first 120 chars (in description) MUST be caught after scanning
        val longExplicitXPost = makeCleanVideo(
            sourceUrl = keywordPathXUrl,
            platform = SocialPlatform.X_TWITTER,
            title = "Clean title ".repeat(10).trim(),
            description = "Normal intro text " + "a".repeat(120) + " explicit xxx porn video"
        )
        val longTextReport = cleanEngine.analyzeExtractedMedia(longExplicitXPost, UserPreferences())
        assertEquals(ContentSafetyClassification.EXPLICIT_BLOCKED, longTextReport.classification)
        assertFalse(longTextReport.canDownload)
    }
}
