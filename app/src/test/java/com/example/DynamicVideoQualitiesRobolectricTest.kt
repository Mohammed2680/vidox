package com.example

import android.content.Context
import android.media.MediaMuxer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.local.UserPreferences
import com.example.data.network.MediaDownloader
import com.example.data.network.MediaMuxerHelper
import com.example.data.network.VideoExtractorService
import com.example.data.network.extractors.DashManifestParser
import com.example.data.network.extractors.SocialShortLinksExtractor
import com.example.data.network.extractors.YouTubeExtractor
import com.example.data.repository.DownloadRepository
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import com.example.domain.model.SocialPlatform
import com.example.domain.model.buildAudioDownloadOptions
import com.example.ui.ExtractionUiState
import com.example.ui.components.ExtractionResultBottomSheet
import com.example.ui.theme.SafiTheme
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class DynamicVideoQualitiesRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun youTubeExtractor_returnsAllResolutionsFrom4kTo144pWithPairedAudioAndCombinedSizes() {
        val fakePlayerJson = """
            {
              "playabilityStatus": {"status": "OK"},
              "videoDetails": {
                "title": "Ultra HD Scenic Tour",
                "author": "VIDOX Demo",
                "lengthSeconds": "100",
                "thumbnail": {"thumbnails": [{"url": "https://cdn.example.com/thumb.jpg"}]}
              },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://cdn.example.com/yt_360_muxed.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "width": 640, "height": 360, "fps": 30,
                    "bitrate": 500000, "contentLength": "6250000", "qualityLabel": "360p"
                  }
                ],
                "adaptiveFormats": [
                  {
                    "itag": 401,
                    "url": "https://cdn.example.com/yt_2160.mp4",
                    "mimeType": "video/mp4; codecs=\"av01.0.12M.08\"",
                    "width": 3840, "height": 2160, "fps": 60,
                    "bitrate": 16000000, "contentLength": "200000000", "qualityLabel": "2160p60"
                  },
                  {
                    "itag": 400,
                    "url": "https://cdn.example.com/yt_1440.mp4",
                    "mimeType": "video/mp4; codecs=\"av01.0.12M.08\"",
                    "width": 2560, "height": 1440, "fps": 30,
                    "bitrate": 8000000, "contentLength": "100000000", "qualityLabel": "1440p"
                  },
                  {
                    "itag": 137,
                    "url": "https://cdn.example.com/yt_1080.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "width": 1920, "height": 1080, "fps": 30,
                    "bitrate": 4000000, "contentLength": "50000000", "qualityLabel": "1080p"
                  },
                  {
                    "itag": 136,
                    "url": "https://cdn.example.com/yt_720.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.4d401f\"",
                    "width": 1280, "height": 720, "fps": 30,
                    "bitrate": 2000000, "contentLength": "25000000", "qualityLabel": "720p"
                  },
                  {
                    "itag": 135,
                    "url": "https://cdn.example.com/yt_480.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.4d401f\"",
                    "width": 854, "height": 480, "fps": 30,
                    "bitrate": 1000000, "contentLength": "12500000", "qualityLabel": "480p"
                  },
                  {
                    "itag": 134,
                    "url": "https://cdn.example.com/yt_360_adaptive.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.4d401e\"",
                    "width": 640, "height": 360, "fps": 30,
                    "bitrate": 480000, "contentLength": "6000000", "qualityLabel": "360p"
                  },
                  {
                    "itag": 133,
                    "url": "https://cdn.example.com/yt_240.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.4d4015\"",
                    "width": 426, "height": 240, "fps": 30,
                    "bitrate": 240000, "contentLength": "3000000", "qualityLabel": "240p"
                  },
                  {
                    "itag": 160,
                    "url": "https://cdn.example.com/yt_144.mp4",
                    "mimeType": "video/mp4; codecs=\"avc1.4d400c\"",
                    "width": 256, "height": 144, "fps": 30,
                    "bitrate": 120000, "contentLength": "1500000", "qualityLabel": "144p"
                  },
                  {
                    "itag": 248,
                    "url": "https://cdn.example.com/yt_1080.webm",
                    "mimeType": "video/webm; codecs=\"vp9\"",
                    "width": 1920, "height": 1080, "fps": 30,
                    "bitrate": 3200000, "contentLength": "40000000", "qualityLabel": "1080p"
                  },
                  {
                    "itag": 140,
                    "url": "https://cdn.example.com/yt_audio.m4a",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 128000, "contentLength": "1600000"
                  },
                  {
                    "itag": 251,
                    "url": "https://cdn.example.com/yt_audio.webm",
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 160000, "contentLength": "2000000"
                  }
                ]
              }
            }
        """.trimIndent()

        val client = mockClient { req -> jsonResponse(req, fakePlayerJson) }
        val result = runBlocking { YouTubeExtractor(client).extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ") }
        assertTrue(result.isSuccess)
        val video = result.getOrThrow()

        val videoFormats = video.formats.filter { !it.isAudioOnly }
        val badges = videoFormats.map { it.qualityBadge }
        assertTrue("Expected 4K 2160p60, got $badges", badges.any { it.contains("4K") && it.contains("2160p60") })
        assertTrue("Expected 2K 1440p, got $badges", badges.any { it.contains("2K") && it.contains("1440p") })
        assertTrue("Expected 1080p MP4 & WEBM", videoFormats.count { QualityUtils.resolvedHeightFor(it) == 1080 } == 2)
        assertTrue(badges.containsAll(listOf("720p", "480p", "360p", "240p", "144p")))

        // 4K must pair with compatible M4A audio and sum exact video+audio lengths
        val fourK = videoFormats.first { QualityUtils.resolvedHeightFor(it) == 2160 }
        assertTrue(fourK.requiresAudioMerge)
        assertEquals("https://cdn.example.com/yt_audio.m4a", fourK.audioDownloadUrl)
        assertEquals("m4a", fourK.audioExtension)
        assertEquals(201_600_000L, fourK.estimatedSizeBytes)
        assertFalse(fourK.isSizeEstimated)

        // 1080p WebM must pair with WebM Opus audio (not M4A)
        val webm1080 = videoFormats.first { QualityUtils.resolvedHeightFor(it) == 1080 && it.extension == "webm" }
        assertTrue(webm1080.requiresAudioMerge)
        assertEquals("https://cdn.example.com/yt_audio.webm", webm1080.audioDownloadUrl)
        assertEquals("webm", webm1080.audioExtension)
        assertEquals(42_000_000L, webm1080.estimatedSizeBytes)

        // 360p deduplication must prefer the muxed stream (no merge needed)
        val p360 = videoFormats.first { QualityUtils.resolvedHeightFor(it) == 360 }
        assertFalse(p360.requiresAudioMerge)
        assertEquals("yt_muxed_18", p360.id)

        // Audio-only options remain intact
        val audioOpts = buildAudioDownloadOptions(video)
        assertTrue(audioOpts.any { it.extension == "m4a" })
        assertTrue(audioOpts.any { it.extension == "webm" })
    }

    @Test
    fun redditDashManifest_parsesAllResolutionsAndPairsCompatibleAudio() {
        val redditJson = """
            [
              {
                "data": {
                  "children": [
                    {
                      "data": {
                        "title": "Reddit DASH Clip",
                        "author": "op_user",
                        "secure_media": {
                          "reddit_video": {
                            "fallback_url": "https://v.redd.it/abc123/DASH_1080.mp4",
                            "dash_url": "https://v.redd.it/abc123/DASHPlaylist.mpd",
                            "height": 1080,
                            "duration": 20
                          }
                        }
                      }
                    }
                  ]
                }
              }
            ]
        """.trimIndent()

        val mpdXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD mediaPresentationDuration="PT20S">
              <Period>
                <AdaptationSet contentType="video" mimeType="video/mp4">
                  <Representation id="v1080" width="1920" height="1080" bandwidth="4000000" codecs="avc1.640028">
                    <BaseURL>DASH_1080.mp4</BaseURL>
                  </Representation>
                  <Representation id="v720" width="1280" height="720" bandwidth="2000000" codecs="avc1.4d401f">
                    <BaseURL>DASH_720.mp4</BaseURL>
                  </Representation>
                  <Representation id="v480" width="854" height="480" bandwidth="1000000" codecs="avc1.4d401f">
                    <BaseURL>DASH_480.mp4</BaseURL>
                  </Representation>
                  <Representation id="v240" width="426" height="240" bandwidth="320000" codecs="avc1.4d4015">
                    <BaseURL>DASH_240.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet contentType="audio" mimeType="audio/mp4">
                  <Representation id="a128" bandwidth="128000" codecs="mp4a.40.2">
                    <BaseURL>DASH_AUDIO_128.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val client = mockClient { req ->
            if (req.url.toString().endsWith(".mpd")) {
                xmlResponse(req, mpdXml)
            } else {
                jsonResponse(req, redditJson)
            }
        }

        val res = runBlocking { SocialShortLinksExtractor(client).extractReddit("https://www.reddit.com/r/videos/comments/xyz/sample") }
        assertTrue(res.isSuccess)
        val video = res.getOrThrow()
        val vids = video.formats.filter { !it.isAudioOnly }
        assertEquals(listOf("1080p", "720p", "480p", "240p"), vids.map { it.qualityBadge })
        vids.forEach { fmt ->
            assertTrue("Expected ${fmt.qualityBadge} to require audio merge", fmt.requiresAudioMerge)
            assertEquals("https://v.redd.it/abc123/DASH_AUDIO_128.mp4", fmt.audioDownloadUrl)
            assertTrue(fmt.isSizeEstimated)
            assertNotNull(fmt.estimatedSizeBytes)
        }
    }

    @Test
    fun xTwitterExtractor_parsesDynamicDimensionsWithoutInventingLabelsOrHardcoding4() {
        val fxJson = """
            {
              "tweet": {
                "text": "Multi-res clip",
                "author": {"name": "Clipper"},
                "media": {
                  "videos": [
                    {
                      "duration": 10.0,
                      "thumbnail_url": "https://pbs.twimg.com/thumb.jpg",
                      "formats": [
                        {"container": "mp4", "bitrate": 256000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/426x240/low.mp4"},
                        {"container": "mp4", "bitrate": 832000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/640x360/mid.mp4"},
                        {"container": "mp4", "bitrate": 1200000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/854x480/sd.mp4"},
                        {"container": "mp4", "bitrate": 2176000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hd.mp4"},
                        {"container": "mp4", "bitrate": 5000000, "url": "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1920x1080/fhd.mp4"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val client = mockClient { req -> jsonResponse(req, fxJson) }
        val res = runBlocking { SocialShortLinksExtractor(client).extractXTwitter("https://x.com/clipper/status/123456789") }
        assertTrue(res.isSuccess)
        val vids = res.getOrThrow().formats.filter { !it.isAudioOnly }
        assertEquals(listOf("1080p", "720p", "480p", "360p", "240p"), vids.map { it.qualityBadge })
        assertEquals("1920×1080", vids.first().resolutionLabel)
        assertTrue(vids.first().isSizeEstimated)
        assertEquals((5_000_000L * 10L) / 8L, vids.first().estimatedSizeBytes)
    }

    @Test
    fun dynamicDetection_neverInventsUnavailableResolutionsOrFakeSizes() {
        val limitedFormats = listOf(
            MediaFormatOption("f_720", "720p", "720p", "mp4", downloadUrl = "https://cdn.example.com/720.mp4", height = 720, estimatedSizeBytes = null),
            MediaFormatOption("f_360", "360p", "360p", "mp4", downloadUrl = "https://cdn.example.com/360.mp4", height = 360, estimatedSizeBytes = null)
        )
        val sorted = QualityUtils.sortAndDeduplicateVideoFormats(limitedFormats)
        assertEquals(listOf("720p", "360p"), sorted.map { it.qualityBadge })
        assertTrue(sorted.all { it.estimatedSizeBytes == null })
        assertEquals("f_720", QualityUtils.pickBestVideoFormat(sorted)?.id)
    }

    @Test
    fun muxerFormatSelection_andExactQualityEnqueue_preserveTargetResolutionAndFailWithoutDowngrade() = runBlocking {
        assertEquals(
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            MediaMuxerHelper.selectMuxerOutputFormat("mp4", "video/avc", "audio/mp4a-latm")
        )
        assertEquals(
            MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM,
            MediaMuxerHelper.selectMuxerOutputFormat("webm", "video/x-vnd.on2.vp9", "audio/opus")
        )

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
            mediaDownloader = MediaDownloader(
                context = context,
                client = mockClient { req ->
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("missing".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            )
        )

        val video = ExtractedVideo(
            sourceUrl = "https://www.tiktok.com/@tester/video/7400000000000000400",
            platform = SocialPlatform.TIKTOK,
            title = "Exact 4K Test",
            author = "Tester",
            formats = listOf(
                MediaFormatOption(
                    id = "yt_4k",
                    label = "4K (2160p)",
                    qualityBadge = "4K (2160p)",
                    extension = "mp4",
                    downloadUrl = "https://cdn.example.com/exact_2160.mp4",
                    width = 3840,
                    height = 2160,
                    requiresAudioMerge = true,
                    audioDownloadUrl = "https://cdn.example.com/exact_audio.m4a",
                    audioExtension = "m4a",
                    estimatedSizeBytes = 100_000_000L
                ),
                MediaFormatOption(
                    id = "yt_360",
                    label = "360p",
                    qualityBadge = "360p",
                    extension = "mp4",
                    downloadUrl = "https://cdn.example.com/fallback_360.mp4",
                    height = 360
                )
            )
        )

        val recordId = repo.enqueueDownload(video, video.formats.first())
        val saved = db.downloadRecordDao().getById(recordId)
        assertNotNull(saved)
        assertEquals("https://cdn.example.com/exact_2160.mp4", saved!!.downloadUrl)
        assertEquals(2160, saved.targetResolutionHeight)
        assertTrue(saved.requiresAudioMerge)
        assertEquals("https://cdn.example.com/exact_audio.m4a", saved.audioDownloadUrl)
        assertEquals("m4a", saved.audioExtension)

        // When exact 4K URL returns 404, download MUST fail instead of silently downloading 360p
        repo.executeDownloadForWorker(recordId) {}
        var afterFail = db.downloadRecordDao().getById(recordId)
        val deadline = System.currentTimeMillis() + 3_000L
        while (afterFail?.status in listOf("QUEUED", "DOWNLOADING") && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(25L)
            afterFail = db.downloadRecordDao().getById(recordId)
        }
        assertEquals("FAILED", afterFail?.status)
        assertNull(afterFail?.fileUri)
        assertNotNull(afterFail?.errorMessage)
        db.close()
    }

    @Test
    fun extractionPopup_displaysScrollableQualitiesWithBestQualityLabelAndAccurateSizePrefixes() {
        val formats = listOf(
            MediaFormatOption("f_2160", "4K (2160p)", "4K (2160p)", "mp4", downloadUrl = "https://cdn.example.com/2160.mp4", width = 3840, height = 2160, resolutionLabel = "3840×2160", estimatedSizeBytes = 200_000_000L, isSizeEstimated = false, requiresAudioMerge = true, audioDownloadUrl = "https://cdn.example.com/a.m4a", audioExtension = "m4a"),
            MediaFormatOption("f_1440", "2K (1440p)", "2K (1440p)", "mp4", downloadUrl = "https://cdn.example.com/1440.mp4", width = 2560, height = 1440, resolutionLabel = "2560×1440", estimatedSizeBytes = 90_000_000L, isSizeEstimated = true, requiresAudioMerge = true, audioDownloadUrl = "https://cdn.example.com/a.m4a", audioExtension = "m4a"),
            MediaFormatOption("f_1080", "1080p", "1080p", "mp4", downloadUrl = "https://cdn.example.com/1080.mp4", width = 1920, height = 1080, resolutionLabel = "1920×1080", estimatedSizeBytes = 40_000_000L, isSizeEstimated = false),
            MediaFormatOption("f_720", "720p", "720p", "mp4", downloadUrl = "https://cdn.example.com/720.mp4", width = 1280, height = 720, resolutionLabel = "1280×720", estimatedSizeBytes = null),
            MediaFormatOption("f_480", "480p", "480p", "mp4", downloadUrl = "https://cdn.example.com/480.mp4", width = 854, height = 480, resolutionLabel = "854×480", estimatedSizeBytes = 12_000_000L),
            MediaFormatOption("f_360", "360p", "360p", "mp4", downloadUrl = "https://cdn.example.com/360.mp4", width = 640, height = 360, resolutionLabel = "640×360", estimatedSizeBytes = 7_000_000L),
            MediaFormatOption("f_240", "240p", "240p", "mp4", downloadUrl = "https://cdn.example.com/240.mp4", width = 426, height = 240, resolutionLabel = "426×240", estimatedSizeBytes = 3_500_000L)
        )
        val video = ExtractedVideo(
            sourceUrl = "https://www.youtube.com/watch?v=multi",
            platform = SocialPlatform.YOUTUBE,
            title = "All Resolutions Demo",
            author = "VIDOX",
            durationSeconds = 90,
            formats = formats
        )

        var selectedId by mutableStateOf("f_2160")

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ExtractionResultBottomSheet(
                    extractionState = ExtractionUiState.Ready(
                        video = video,
                        selectedFormatId = selectedId,
                        recommendedFormatId = "f_2160",
                        selectedAudioFormatId = "paired_audio_0_m4a",
                        customFileName = video.title,
                        customFolder = "VIDOX"
                    ),
                    preferences = UserPreferences(language = AppLanguage.ENGLISH),
                    onDismiss = {},
                    onRetry = {},
                    onSelectFormat = { selectedId = it },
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

        composeTestRule.onNodeWithTag("popup_quality_count").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("7").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_format_option_f_2160").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("best_quality_badge_f_2160", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Best Quality", useUnmergedTree = true).assertIsDisplayed()

        // Estimated size displays '~' prefix; missing size displays 'Unknown'
        composeTestRule.onNodeWithTag("popup_format_option_f_1440").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("~85.8 MB", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_format_option_f_720").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Unknown", useUnmergedTree = true).assertIsDisplayed()

        // Scrolling reaches lowest available resolution (240p) and updates selection
        composeTestRule.onNodeWithTag("popup_format_option_f_240").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("f_240", selectedId)

        // Audio-only download option remains visible and functional
        composeTestRule.onNodeWithTag("popup_download_audio_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun dashParser_rejectsInvalidXmlGracefully() {
        val parsed = DashManifestParser.parse("not valid xml at all")
        assertTrue(parsed.videoFormats.isEmpty())
        assertTrue(parsed.audioFormats.isEmpty())
    }

    private fun mockClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(req: okhttp3.Request, body: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun xmlResponse(req: okhttp3.Request, body: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/dash+xml".toMediaType()))
            .build()
    }
}
