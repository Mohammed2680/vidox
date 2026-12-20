package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DownloadRecordEntity
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.network.extractors.YouTubeExtractor
import com.example.data.repository.DownloadRepository
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeDownload403RobolectricTest {

    private fun okJson(chain: Interceptor.Chain, code: Int, body: String): Response {
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun bytesResponse(
        chain: Interceptor.Chain,
        code: Int,
        bytes: ByteArray = ByteArray(0),
        contentRange: String? = null
    ): Response {
        val builder = Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(
                when (code) {
                    200 -> "OK"
                    206 -> "Partial Content"
                    403 -> "Forbidden"
                    else -> "Status $code"
                }
            )
            .body(bytes.toResponseBody("video/mp4".toMediaType()))
        if (contentRange != null) {
            builder.header("Content-Range", contentRange)
        }
        return builder.build()
    }

    @Test
    fun youTubeStreamHelpers_matchExpectedClientHeadersAndOriginRules() {
        val vrUrl = "https://rr2---sn-4g5ednsd.googlevideo.com/videoplayback?expire=999&c=ANDROID_VR&itag=18"
        val iosUrl = "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=999&c=ios&itag=18"
        val androidUrl = "https://rr3---sn-xyz.googlevideo.com/videoplayback?expire=999&c=ANDROID&itag=18"
        val webUrl = "https://rr4---sn-xyz.googlevideo.com/videoplayback?expire=999&c=WEB&itag=18"
        val tvUrl = "https://rr5---sn-xyz.googlevideo.com/videoplayback?expire=999&c=TVHTML5&itag=18"
        val nonYtUrl = "https://cdn.example.com/video.mp4"

        assertTrue(YouTubeExtractor.isYouTubeStreamUrl(vrUrl))
        assertFalse(YouTubeExtractor.isYouTubeStreamUrl(nonYtUrl))
        assertEquals("ANDROID_VR", YouTubeExtractor.extractClientParamFromStreamUrl(vrUrl))
        assertEquals("IOS", YouTubeExtractor.extractClientParamFromStreamUrl(iosUrl))
        assertNull(YouTubeExtractor.extractClientParamFromStreamUrl(nonYtUrl))

        val vrHeaders = YouTubeExtractor.downloadHeadersForUrl(vrUrl)
        assertEquals(YouTubeExtractor.ANDROID_VR_UA, vrHeaders["User-Agent"])
        assertNull(vrHeaders["Origin"])
        assertNull(vrHeaders["Referer"])

        val iosHeaders = YouTubeExtractor.downloadHeadersForUrl(iosUrl)
        assertEquals(YouTubeExtractor.IOS_UA, iosHeaders["User-Agent"])
        assertNull(iosHeaders["Origin"])
        assertNull(iosHeaders["Referer"])

        val androidHeaders = YouTubeExtractor.downloadHeadersForUrl(androidUrl)
        assertEquals(YouTubeExtractor.ANDROID_UA, androidHeaders["User-Agent"])
        assertNull(androidHeaders["Origin"])
        assertNull(androidHeaders["Referer"])

        val webHeaders = YouTubeExtractor.downloadHeadersForUrl(webUrl)
        assertEquals(YouTubeExtractor.DESKTOP_UA, webHeaders["User-Agent"])
        assertEquals("https://www.youtube.com", webHeaders["Origin"])
        assertEquals("https://www.youtube.com/", webHeaders["Referer"])

        val tvHeaders = YouTubeExtractor.downloadHeadersForUrl(tvUrl)
        assertEquals(YouTubeExtractor.TV_UA, tvHeaders["User-Agent"])
        assertEquals("https://www.youtube.com", tvHeaders["Origin"])
        assertEquals("https://www.youtube.com/", tvHeaders["Referer"])

        val androidAlts = YouTubeExtractor.alternateDownloadHeadersForUrl(androidUrl)
        assertTrue(androidAlts.none { it["User-Agent"] == YouTubeExtractor.ANDROID_UA })
        assertTrue(androidAlts.any { it["User-Agent"] == YouTubeExtractor.IOS_UA })
        assertTrue(androidAlts.any { it["User-Agent"] == YouTubeExtractor.DESKTOP_UA })
    }

    @Test
    fun youTubeExtractor_skipsExcludedClients_andRefreshYouTubeStreamUsesAlternateClient() = runBlocking {
        val seenClientHeaders = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val clientName = req.header("X-YouTube-Client-Name").orEmpty()
                seenClientHeaders.add(clientName)
                if (clientName == "3") { // ANDROID
                    okJson(
                        chain,
                        200,
                        """
                        {
                          "playabilityStatus": { "status": "OK" },
                          "videoDetails": { "title": "Android Fresh Stream", "author": "VIDOX", "lengthSeconds": "32" },
                          "streamingData": {
                            "formats": [
                              {
                                "itag": 18,
                                "url": "https://rr1---sn-test.googlevideo.com/videoplayback?c=ANDROID&itag=18",
                                "mimeType": "video/mp4; codecs=\"avc1.42001E\"",
                                "width": 640,
                                "height": 360,
                                "qualityLabel": "360p"
                              }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                } else {
                    okJson(chain, 200, """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Unexpected client"}}""")
                }
            }
            .build()

        val service = VideoExtractorService(client)
        val refreshed = service.refreshYouTubeStream(
            sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            excludedClients = setOf("ANDROID_VR", "IOS")
        )
        assertTrue(refreshed is VideoExtractorService.ExtractionResult.Success)
        val video = (refreshed as VideoExtractorService.ExtractionResult.Success).video
        assertEquals("Android Fresh Stream", video.title)
        assertTrue(video.formats.first().downloadUrl.contains("c=ANDROID"))
        assertFalse("ANDROID_VR (28) should be skipped", seenClientHeaders.contains("28"))
        assertFalse("IOS (5) should be skipped", seenClientHeaders.contains("5"))
        assertTrue(seenClientHeaders.contains("3"))
    }

    @Test
    fun mediaDownloader_sendsMatchingYouTubeHeaders_andRetriesAlternateProfilesOn403() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val captured = Collections.synchronizedList(mutableListOf<Request>())
        val payload = "FAKE_MP4_BYTES".toByteArray()
        val vrStreamUrl = "https://rr2---sn-4g5ednsd.googlevideo.com/videoplayback?expire=999&c=ANDROID_VR&itag=18"

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                captured.add(req)
                when {
                    // Reject first two ANDROID_VR attempts (with and without Range) with 403
                    req.header("User-Agent") == YouTubeExtractor.ANDROID_VR_UA ->
                        bytesResponse(chain, 403)
                    // Accept alternate ANDROID header with 206 Partial Content from byte 0
                    req.header("User-Agent") == YouTubeExtractor.ANDROID_UA ->
                        bytesResponse(
                            chain = chain,
                            code = 206,
                            bytes = payload,
                            contentRange = "bytes 0-${payload.size - 1}/${payload.size}"
                        )
                    else -> bytesResponse(chain, 403)
                }
            }
            .build()

        val downloader = MediaDownloader(context, client)
        val response = downloader.executeWithDownloadHeaders(
            recordId = 42L,
            url = vrStreamUrl,
            existingBytes = 0L
        )
        response.use { res ->
            assertEquals(206, res.code)
            assertEquals(payload.size, res.body?.bytes()?.size)
        }

        assertEquals(3, captured.size)
        // Attempt 1: ANDROID_VR + identity + Range: bytes=0- + no Origin/Referer
        val first = captured[0]
        assertEquals(YouTubeExtractor.ANDROID_VR_UA, first.header("User-Agent"))
        assertEquals("identity", first.header("Accept-Encoding"))
        assertEquals("bytes=0-", first.header("Range"))
        assertEquals("*/*", first.header("Accept"))
        assertNull(first.header("Origin"))
        assertNull(first.header("Referer"))

        // Attempt 2: same ANDROID_VR profile without Range header
        val second = captured[1]
        assertEquals(YouTubeExtractor.ANDROID_VR_UA, second.header("User-Agent"))
        assertEquals("identity", second.header("Accept-Encoding"))
        assertNull(second.header("Range"))

        // Attempt 3: alternate ANDROID profile succeeds with 206
        val third = captured[2]
        assertEquals(YouTubeExtractor.ANDROID_UA, third.header("User-Agent"))
        assertEquals("identity", third.header("Accept-Encoding"))
        assertNull(third.header("Origin"))
        assertNull(third.header("Referer"))
    }

    @Test
    fun selectMatchingRefreshedFormat_prefersSameKindExtensionMergeAndClosestHeight() {
        val videoRecord = DownloadRecordEntity(
            id = 1L,
            sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            downloadUrl = "https://old.googlevideo.com/v?c=ANDROID_VR",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Sample Video",
            author = "Author",
            qualityBadge = "360p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            requiresAudioMerge = false,
            targetResolutionHeight = 360
        )

        val candidates = listOf(
            MediaFormatOption(
                id = "a1",
                label = "Audio",
                qualityBadge = "128k",
                extension = "m4a",
                mediaType = MediaType.AUDIO,
                isAudioOnly = true,
                downloadUrl = "https://new.googlevideo.com/audio"
            ),
            MediaFormatOption(
                id = "v720_merge",
                label = "720p MP4",
                qualityBadge = "720p",
                extension = "mp4",
                mediaType = MediaType.VIDEO,
                isAudioOnly = false,
                height = 720,
                requiresAudioMerge = true,
                downloadUrl = "https://new.googlevideo.com/720",
                audioDownloadUrl = "https://new.googlevideo.com/a",
                audioExtension = "m4a"
            ),
            MediaFormatOption(
                id = "v360_webm",
                label = "360p WEBM",
                qualityBadge = "360p",
                extension = "webm",
                mediaType = MediaType.VIDEO,
                isAudioOnly = false,
                height = 360,
                requiresAudioMerge = false,
                downloadUrl = "https://new.googlevideo.com/360webm"
            ),
            MediaFormatOption(
                id = "v360_mp4",
                label = "360p MP4",
                qualityBadge = "360p",
                extension = "mp4",
                mediaType = MediaType.VIDEO,
                isAudioOnly = false,
                height = 360,
                requiresAudioMerge = false,
                downloadUrl = "https://new.googlevideo.com/360mp4"
            )
        )

        val chosenVideo = DownloadRepository.selectMatchingRefreshedFormat(videoRecord, candidates)
        assertNotNull(chosenVideo)
        assertEquals("v360_mp4", chosenVideo?.id)

        val audioRecord = videoRecord.copy(
            qualityBadge = "M4A",
            extension = "m4a",
            mediaType = MediaType.AUDIO.name,
            isAudioOnly = true,
            targetResolutionHeight = null
        )
        val chosenAudio = DownloadRepository.selectMatchingRefreshedFormat(audioRecord, candidates)
        assertEquals("a1", chosenAudio?.id)
    }
}
