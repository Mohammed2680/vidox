package com.example

import com.example.data.network.VideoExtractorService
import com.example.data.network.extractors.MetaPlatformsExtractor
import com.example.data.network.extractors.SocialShortLinksExtractor
import com.example.data.network.extractors.YouTubeExtractor
import com.example.protection.ProtectionScanStage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LinkAnalysisOptimizationRobolectricTest {

    private fun jsonResponse(chain: Interceptor.Chain, code: Int, body: String): Response {
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun htmlResponse(chain: Interceptor.Chain, code: Int, body: String): Response {
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("text/html".toMediaType()))
            .build()
    }

    private fun redirectResponse(chain: Interceptor.Chain, code: Int, location: String): Response {
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Found")
            .header("Location", location)
            .body("".toResponseBody("text/plain".toMediaType()))
            .build()
    }

    private fun headResponse(chain: Interceptor.Chain, code: Int, contentLength: Long? = null): Response {
        val builder = Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body("".toResponseBody(null))
        if (contentLength != null) {
            builder.header("Content-Length", contentLength.toString())
        }
        return builder.build()
    }

    private fun sampleTikTokJson(title: String = "Fast Clip", hdSize: Long = 0L): String = """
        {
          "code": 0,
          "msg": "success",
          "data": {
            "title": "$title",
            "duration": 15,
            "hdplay": "https://cdn.example.com/tiktok_hd.mp4",
            "hd_size": $hdSize,
            "play": "https://cdn.example.com/tiktok_sd.mp4",
            "size": 0,
            "author": { "nickname": "Creator" }
          }
        }
    """.trimIndent()

    @Test
    fun canonicalUrlsSkipRedirectResolution_andShortenersRequireIt() {
        val service = VideoExtractorService(OkHttpClient())

        assertFalse(service.needsRedirectResolution("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(service.needsRedirectResolution("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(service.needsRedirectResolution("https://www.instagram.com/reel/C12345/"))
        assertFalse(service.needsRedirectResolution("https://www.tiktok.com/@user/video/1234567890"))
        assertFalse(service.needsRedirectResolution("https://x.com/user/status/1234567890"))
        assertFalse(service.needsRedirectResolution("https://www.reddit.com/r/videos/comments/abc/title/"))
        assertFalse(service.needsRedirectResolution("https://cdn.example.com/video.mp4"))

        assertTrue(service.needsRedirectResolution("https://vm.tiktok.com/YSJJPGLfSv/"))
        assertTrue(service.needsRedirectResolution("https://vt.tiktok.com/ZS12345/"))
        assertTrue(service.needsRedirectResolution("https://www.tiktok.com/t/ZP812345/"))
        assertTrue(service.needsRedirectResolution("https://fb.watch/abc123/"))
        assertTrue(service.needsRedirectResolution("https://www.facebook.com/share/r/12345/"))
        assertTrue(service.needsRedirectResolution("https://bit.ly/3xyzabc"))
        assertTrue(service.needsRedirectResolution("https://t.co/abc123"))
    }

    @Test
    fun extractVideo_skipsRedirectsOnCanonicalUrl_andReturnsWithoutBlockingOnSizeProbe() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                requests.add("${req.method} ${req.url}")
                when {
                    req.url.host == "www.tikwm.com" -> jsonResponse(chain, 200, sampleTikTokJson(hdSize = 0L))
                    req.url.host == "cdn.example.com" && req.method == "HEAD" ->
                        headResponse(chain, 200, contentLength = 4_200_000L)
                    else -> htmlResponse(chain, 404, "unexpected ${req.url}")
                }
            }
            .build()

        val service = VideoExtractorService(client)
        val result = service.extractVideo("https://www.tiktok.com/@creator/video/7400000000000000001")
        assertTrue(result is VideoExtractorService.ExtractionResult.Success)
        val video = (result as VideoExtractorService.ExtractionResult.Success).video

        // Only tikwm API call should have happened: NO redirect HEAD/GET on tiktok.com, NO CDN size probe yet
        assertEquals(1, requests.size)
        assertTrue(requests.first().startsWith("GET https://www.tikwm.com/api/"))
        assertTrue(video.formats.all { it.estimatedSizeBytes == null })

        // Asynchronous enrichment fills sizes afterwards via probeClient
        val enriched = service.enrichMissingSizes(video)
        assertTrue(enriched.formats.all { it.estimatedSizeBytes == 4_200_000L })
        assertTrue(requests.any { it.startsWith("HEAD https://cdn.example.com/") })
    }

    @Test
    fun resolvedUrlHint_skipsDuplicateRedirectResolution_andManualRedirectUsesHeadOnly() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                requests.add("${req.method} ${req.url}")
                when {
                    req.url.host == "vm.tiktok.com" ->
                        redirectResponse(chain, 302, "https://www.tiktok.com/@creator/video/7400000000000000002")
                    req.url.host == "www.tikwm.com" -> jsonResponse(chain, 200, sampleTikTokJson())
                    else -> htmlResponse(chain, 404, "unexpected")
                }
            }
            .build()

        val service = VideoExtractorService(client)

        // When hint is provided, vm.tiktok.com is NOT hit at all
        val withHint = service.extractVideo(
            rawInput = "https://vm.tiktok.com/SHORT1/",
            resolvedUrlHint = "https://www.tiktok.com/@creator/video/7400000000000000002"
        )
        assertTrue(withHint is VideoExtractorService.ExtractionResult.Success)
        assertTrue(requests.none { it.contains("vm.tiktok.com") })

        requests.clear()
        val stages = Collections.synchronizedList(mutableListOf<ProtectionScanStage>())
        val progress = Collections.synchronizedList(mutableListOf<Float>())

        // Without hint, vm.tiktok.com is resolved via single HEAD hop (never GETs destination HTML)
        val withoutHint = service.extractVideo(
            rawInput = "https://vm.tiktok.com/SHORT2/",
            onStageUpdate = { stages.add(it) },
            onProgress = { progress.add(it) }
        )
        assertTrue(withoutHint is VideoExtractorService.ExtractionResult.Success)
        assertEquals(1, requests.count { it.startsWith("HEAD https://vm.tiktok.com/SHORT2/") })
        assertTrue(requests.none { it.contains("GET https://www.tiktok.com/") })
        assertTrue(stages.contains(ProtectionScanStage.RESOLVING_SHORT_LINK))
        assertTrue(stages.contains(ProtectionScanStage.EXTRACTING_MEDIA))
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun extractionCache_hitsAcrossTrackingParams_doesNotCacheErrors_andRespectsForceRefresh() = runBlocking {
        val apiCalls = AtomicInteger(0)
        val shouldFail = AtomicBoolean(true)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == "www.tikwm.com") {
                    apiCalls.incrementAndGet()
                    if (shouldFail.get()) {
                        jsonResponse(chain, 500, """{"code":1,"msg":"temporary"}""")
                    } else {
                        jsonResponse(chain, 200, sampleTikTokJson(title = "Call ${apiCalls.get()}"))
                    }
                } else {
                    htmlResponse(chain, 404, "unexpected")
                }
            }
            .build()

        val service = VideoExtractorService(client)
        val baseUrl = "https://www.tiktok.com/@creator/video/7400000000000000003"

        // Error is NOT cached
        val err = service.extractVideo(baseUrl)
        assertTrue(err is VideoExtractorService.ExtractionResult.Error)
        assertEquals(1, apiCalls.get())

        shouldFail.set(false)
        val firstSuccess = service.extractVideo(baseUrl)
        assertTrue(firstSuccess is VideoExtractorService.ExtractionResult.Success)
        assertEquals(2, apiCalls.get())

        // Same link with tracking query params hits cache (0 extra network calls)
        val cachedHit = service.extractVideo("$baseUrl/?utm_source=share&fbclid=abc123&is_from_webapp=1")
        assertTrue(cachedHit is VideoExtractorService.ExtractionResult.Success)
        assertEquals(2, apiCalls.get())

        // forceRefresh bypasses cache
        val refreshed = service.extractVideo(baseUrl, forceRefresh = true)
        assertTrue(refreshed is VideoExtractorService.ExtractionResult.Success)
        assertEquals(3, apiCalls.get())
    }

    @Test
    fun concurrentIdenticalExtractions_shareSingleInFlightRequest() = runBlocking {
        val apiCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.host == "www.tikwm.com") {
                    apiCalls.incrementAndGet()
                    Thread.sleep(150L)
                    jsonResponse(chain, 200, sampleTikTokJson(title = "Shared"))
                } else {
                    htmlResponse(chain, 404, "unexpected")
                }
            }
            .build()

        val service = VideoExtractorService(client)
        val url = "https://www.tiktok.com/@creator/video/7400000000000000004"

        val results = (1..3).map {
            async { service.extractVideo(url) }
        }.awaitAll()

        assertTrue(results.all { it is VideoExtractorService.ExtractionResult.Success })
        assertEquals(1, apiCalls.get())
    }

    @Test
    fun youtubeExtractor_runsPrimaryClientsInParallel_andSkipsAndroidFallbackOnStrongResult() = runBlocking {
        val bothStarted = CountDownLatch(2)
        val androidFallbackCalled = AtomicBoolean(false)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                val body = buf.readUtf8()
                if (body.contains("\"clientName\":\"ANDROID\"")) {
                    androidFallbackCalled.set(true)
                    return@addInterceptor jsonResponse(chain, 500, "{}")
                }
                if (body.contains("\"clientName\":\"ANDROID_VR\"") || body.contains("\"clientName\":\"IOS\"")) {
                    bothStarted.countDown()
                    // Wait briefly so both clients prove they started concurrently
                    bothStarted.await(500, TimeUnit.MILLISECONDS)
                }
                val strongJson = """
                    {
                      "playabilityStatus": { "status": "OK" },
                      "videoDetails": { "title": "YT Fast", "author": "Channel", "lengthSeconds": "30" },
                      "streamingData": {
                        "formats": [
                          { "itag": 22, "url": "https://cdn.yt.test/720.mp4", "mimeType": "video/mp4; codecs=\"avc1.64001F\"", "width": 1280, "height": 720, "qualityLabel": "720p" }
                        ],
                        "adaptiveFormats": [
                          { "itag": 137, "url": "https://cdn.yt.test/1080.mp4", "mimeType": "video/mp4; codecs=\"avc1.640028\"", "width": 1920, "height": 1080, "qualityLabel": "1080p" },
                          { "itag": 140, "url": "https://cdn.yt.test/audio.m4a", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000 }
                        ]
                      }
                    }
                """.trimIndent()
                jsonResponse(chain, 200, strongJson)
            }
            .build()

        val extractor = YouTubeExtractor(client)
        val result = extractor.extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ")

        assertTrue(result.isSuccess)
        assertEquals(0L, bothStarted.count)
        assertFalse(androidFallbackCalled.get())
        assertTrue(result.getOrThrow().formats.any { it.height == 1080 })
    }

    @Test
    fun xExtractor_fallsBackImmediatelyToVxTwitter_whenFxTwitterFails() = runBlocking {
        val calledHosts = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val host = chain.request().url.host
                calledHosts.add(host)
                when (host) {
                    "api.fxtwitter.com" -> jsonResponse(chain, 502, "{}")
                    "api.vxtwitter.com" -> jsonResponse(
                        chain,
                        200,
                        """
                        {
                          "text": "Clip from X",
                          "user_name": "Tester",
                          "media_extended": [
                            { "type": "video", "url": "https://video.twimg.com/720x1280/clip.mp4", "duration_millis": 10000 }
                          ]
                        }
                        """.trimIndent()
                    )
                    else -> htmlResponse(chain, 404, "")
                }
            }
            .build()

        val startMs = System.currentTimeMillis()
        val result = SocialShortLinksExtractor(client).extractXTwitter("https://x.com/tester/status/123456789")
        val elapsedMs = System.currentTimeMillis() - startMs

        assertTrue(result.isSuccess)
        assertTrue(calledHosts.contains("api.fxtwitter.com"))
        assertTrue(calledHosts.contains("api.vxtwitter.com"))
        // Immediate fallback on failure should NOT wait for the 700ms stagger timeout
        assertTrue("Expected fast fallback (< 650ms), took ${elapsedMs}ms", elapsedMs < 650L)
    }

    @Test
    fun redditExtractor_probesAudioBitratesInParallel_andPicksHighestAvailable() = runBlocking {
        val allProbesStarted = CountDownLatch(3)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.endsWith(".json") -> jsonResponse(
                        chain,
                        200,
                        """
                        [
                          {
                            "data": {
                              "children": [
                                {
                                  "data": {
                                    "title": "Reddit Fast",
                                    "author": "op",
                                    "secure_media": {
                                      "reddit_video": {
                                        "duration": 10,
                                        "fallback_url": "https://v.redd.it/xyz/DASH_720.mp4",
                                        "width": 1280,
                                        "height": 720,
                                        "is_gif": false
                                      }
                                    }
                                  }
                                }
                              ]
                            }
                          }
                        ]
                        """.trimIndent()
                    )
                    req.method == "HEAD" && url.contains("DASH_") -> {
                        allProbesStarted.countDown()
                        allProbesStarted.await(500, TimeUnit.MILLISECONDS)
                        if (url.endsWith("DASH_AUDIO_128.mp4")) {
                            headResponse(chain, 404)
                        } else {
                            headResponse(chain, 200, 150_000L)
                        }
                    }
                    else -> throw IOException("Unexpected $url")
                }
            }
            .build()

        val result = SocialShortLinksExtractor(client)
            .extractReddit("https://www.reddit.com/r/test/comments/abc123/reddit_fast/")

        assertTrue(result.isSuccess)
        assertEquals(0L, allProbesStarted.count)
        val videoFmt = result.getOrThrow().formats.first()
        assertEquals("https://v.redd.it/xyz/DASH_AUDIO_64.mp4", videoFmt.audioDownloadUrl)
    }

    @Test
    fun instagramExtractor_prioritizesMatchingPostPathBeforeReel() {
        val requestedUrls = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls.add(url)
                if (url.contains("/p/POST123/embed/captioned/")) {
                    htmlResponse(
                        chain,
                        200,
                        """
                        <html><body>
                        <div class="UsernameText">creator</div>
                        <script>{"video_versions":[{"width":1080,"height":1920,"url":"https:\/\/cdn.ig.test\/vid.mp4"}]}</script>
                        </body></html>
                        """.trimIndent()
                    )
                } else {
                    htmlResponse(chain, 404, "Not Found")
                }
            }
            .build()

        val result = MetaPlatformsExtractor(client)
            .extractInstagram("https://www.instagram.com/p/POST123/")

        assertTrue(result.isSuccess)
        assertEquals(1, requestedUrls.size)
        assertEquals("https://www.instagram.com/p/POST123/embed/captioned/", requestedUrls.first())
    }

    @Test
    fun youtubeExtractor_sendsModernInnerTubeHeadersAndOmitsOriginOnNativeClients() = runBlocking {
        val capturedHeaders = Collections.synchronizedList(mutableListOf<Map<String, String?>>())
        val capturedBodies = Collections.synchronizedList(mutableListOf<String>())

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBodies.add(buf.readUtf8())
                capturedHeaders.add(
                    mapOf(
                        "clientName" to req.header("X-YouTube-Client-Name"),
                        "clientVersion" to req.header("X-YouTube-Client-Version"),
                        "accept" to req.header("Accept"),
                        "origin" to req.header("Origin")
                    )
                )
                jsonResponse(
                    chain,
                    200,
                    """
                    {
                      "playabilityStatus": { "status": "OK" },
                      "videoDetails": { "title": "Header Check", "author": "VIDOX", "lengthSeconds": "20" },
                      "streamingData": {
                        "formats": [
                          { "itag": 22, "url": "https://cdn.yt.test/720.mp4", "mimeType": "video/mp4; codecs=\"avc1.64001F\"", "width": 1280, "height": 720, "qualityLabel": "720p" }
                        ],
                        "adaptiveFormats": [
                          { "itag": 137, "url": "https://cdn.yt.test/1080.mp4", "mimeType": "video/mp4; codecs=\"avc1.640028\"", "width": 1920, "height": 1080, "qualityLabel": "1080p" },
                          { "itag": 140, "url": "https://cdn.yt.test/audio.m4a", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000 }
                        ]
                      }
                    }
                    """.trimIndent()
                )
            }
            .build()

        val result = YouTubeExtractor(client).extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(result.isSuccess)
        assertTrue(capturedHeaders.isNotEmpty())
        capturedHeaders.forEach { headers ->
            assertNull("Native YouTube clients must not send Origin header", headers["origin"])
            assertEquals("application/json", headers["accept"])
            assertTrue(headers["clientName"] in setOf("28", "5"))
            assertTrue(headers["clientVersion"] in setOf("1.71.26", "21.26.4"))
        }
        assertTrue(capturedBodies.any { it.contains("\"timeZone\":\"UTC\"") && it.contains("\"userAgent\":") })
    }

    @Test
    fun youtubeExtractor_fallsBackToAndroidClient_whenPrimaryClientsReturn400() = runBlocking {
        val seenClients = Collections.synchronizedList(mutableListOf<String>())
        val badReqJson = """{"error":{"code":400,"message":"Request contains an invalid argument.","status":"INVALID_ARGUMENT"}}"""

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val clientId = req.header("X-YouTube-Client-Name").orEmpty()
                val clientVer = req.header("X-YouTube-Client-Version").orEmpty()
                seenClients.add("$clientId:$clientVer")
                if (clientId == "3" && clientVer == "21.26.364") {
                    assertNull(req.header("Origin"))
                    jsonResponse(
                        chain,
                        200,
                        """
                        {
                          "playabilityStatus": { "status": "OK" },
                          "videoDetails": { "title": "Android Fallback", "author": "VIDOX", "lengthSeconds": "25" },
                          "streamingData": {
                            "formats": [
                              { "itag": 18, "url": "https://cdn.yt.test/360.mp4", "mimeType": "video/mp4; codecs=\"avc1.42001E\"", "width": 640, "height": 360, "qualityLabel": "360p" }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                } else {
                    jsonResponse(chain, 400, badReqJson)
                }
            }
            .build()

        val result = YouTubeExtractor(client).extract("https://youtu.be/dQw4w9WgXcQ?si=abc")
        assertTrue(result.isSuccess)
        assertEquals("Android Fallback", result.getOrThrow().title)
        assertTrue(seenClients.contains("28:1.71.26"))
        assertTrue(seenClients.contains("5:21.26.4"))
        assertTrue(seenClients.contains("3:21.26.364"))
    }

    @Test
    fun youtubeExtractor_fallsBackToWatchPagePlayerResponse_whenAllInnerTubeClientsReturn400() = runBlocking {
        val badReqJson = """{"error":{"code":400,"message":"Invalid argument","status":"INVALID_ARGUMENT"}}"""
        val watchHtml = """
            <html><head></head><body>
            <script nonce="abc">var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"Watch {Fallback} Video","author":"Creator","lengthSeconds":"40"},"streamingData":{"formats":[{"itag":22,"url":"https://cdn.yt.test/watch720.mp4","mimeType":"video/mp4; codecs=\"avc1.64001F\"","width":1280,"height":720,"qualityLabel":"720p"}]}}; var other = {};</script>
            </body></html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.contains("/youtubei/v1/player")) {
                    jsonResponse(chain, 400, badReqJson)
                } else if (req.url.encodedPath == "/watch") {
                    htmlResponse(chain, 200, watchHtml)
                } else {
                    htmlResponse(chain, 404, "")
                }
            }
            .build()

        val result = YouTubeExtractor(client).extract("https://www.youtube.com/shorts/dQw4w9WgXcQ")
        assertTrue(result.isSuccess)
        assertEquals("Watch {Fallback} Video", result.getOrThrow().title)
        assertEquals("https://cdn.yt.test/watch720.mp4", result.getOrThrow().formats.first().downloadUrl)
    }

    @Test
    fun youtubeExtractor_retriesWithScrapedVisitorData_andReportsDetailed400WhenAllFail() = runBlocking {
        val visitorRetrySeen = AtomicBoolean(false)
        val badReqJson = """{"error":{"code":400,"message":"Request contains an invalid argument.","status":"INVALID_ARGUMENT"}}"""
        val watchHtmlNoStreams = """
            <html><body><script>ytcfg.set({"VISITOR_DATA":"CgtestVisitor99"});</script></body></html>
        """.trimIndent()

        val clientRetrySuccess = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.contains("/youtubei/v1/player")) {
                    val visitorHeader = req.header("X-Goog-Visitor-Id")
                    if (visitorHeader == "CgtestVisitor99") {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        assertTrue(buf.readUtf8().contains("\"visitorData\":\"CgtestVisitor99\""))
                        visitorRetrySeen.set(true)
                        jsonResponse(
                            chain,
                            200,
                            """
                            {
                              "playabilityStatus": { "status": "OK" },
                              "videoDetails": { "title": "Visitor Retry OK", "author": "VIDOX", "lengthSeconds": "15" },
                              "streamingData": {
                                "formats": [
                                  { "itag": 18, "url": "https://cdn.yt.test/retry360.mp4", "mimeType": "video/mp4; codecs=\"avc1.42001E\"", "width": 640, "height": 360, "qualityLabel": "360p" }
                                ]
                              }
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(chain, 400, badReqJson)
                    }
                } else {
                    htmlResponse(chain, 200, watchHtmlNoStreams)
                }
            }
            .build()

        val retryResult = YouTubeExtractor(clientRetrySuccess).extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(retryResult.isSuccess)
        assertTrue(visitorRetrySeen.get())
        assertEquals("Visitor Retry OK", retryResult.getOrThrow().title)

        // When everything returns HTTP 400, error message remains informative in Arabic
        val clientAlways400 = OkHttpClient.Builder()
            .addInterceptor { chain -> jsonResponse(chain, 400, badReqJson) }
            .build()

        val failure = YouTubeExtractor(clientAlways400).extract("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(failure.isFailure)
        assertEquals(
            "يوتيوب أرجع خطأ (400): Request contains an invalid argument.",
            failure.exceptionOrNull()?.message
        )
    }

    @Test
    fun tiktokExtractor_fallsBackToDirectWebPage_whenTikWmReturns403() {
        val universalHtml = """
            <html><body>
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "itemInfo": {
                    "itemStruct": {
                      "desc": "Direct TikTok VPN Fallback",
                      "author": { "nickname": "Creator TT", "uniqueId": "creatortt" },
                      "video": {
                        "duration": 18,
                        "width": 1080,
                        "height": 1920,
                        "originCover": "https://cdn.tt.test/cover.jpg",
                        "bitrateInfo": [
                          {
                            "Bitrate": 2500000,
                            "PlayAddr": {
                              "Width": 1080,
                              "Height": 1920,
                              "DataSize": "5000000",
                              "UrlList": ["https://cdn.tt.test/video_1080.mp4"]
                            }
                          }
                        ]
                      },
                      "music": { "playUrl": "https://cdn.tt.test/audio.mp3" }
                    }
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.host) {
                    "www.tikwm.com" -> jsonResponse(chain, 403, """{"error":"forbidden"}""")
                    "www.tiktok.com" -> htmlResponse(chain, 200, universalHtml)
                    else -> htmlResponse(chain, 404, "")
                }
            }
            .build()

        val result = SocialShortLinksExtractor(client)
            .extractTikTok("https://www.tiktok.com/@creatortt/video/7400000000000000099")
        assertTrue(result.isSuccess)
        val video = result.getOrThrow()
        assertEquals("Direct TikTok VPN Fallback", video.title)
        assertEquals("Creator TT", video.author)
        assertTrue(video.formats.any { !it.isAudioOnly && it.downloadUrl == "https://cdn.tt.test/video_1080.mp4" })
        assertTrue(video.formats.any { it.isAudioOnly && it.extension == "mp3" })
    }

    @Test
    fun tiktokExtractor_fallsBackToEmbedV2_andHandlesCloudflareHtml200Challenge() {
        val embedHtml = """
            <html><body>
            <script id="__FRONTITY_CONNECT_STATE__" type="application/json">
            {
              "source": {
                "data": {
                  "/embed/v2/7400000000000000100": {
                    "videoData": {
                      "itemInfos": {
                        "text": "Embed Fallback Clip",
                        "video": {
                          "urls": ["https://cdn.tt.test/embed.mp4"],
                          "covers": ["https://cdn.tt.test/embed_cover.jpg"],
                          "videoMeta": { "width": 720, "height": 1280, "duration": 12 }
                        }
                      },
                      "authorInfos": { "nickName": "Embed Author" },
                      "musicInfos": { "playUrl": ["https://cdn.tt.test/embed.mp3"] }
                    }
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when {
                    req.url.host == "www.tikwm.com" ->
                        htmlResponse(chain, 200, "<html><title>Just a moment...</title></html>")
                    req.url.host == "www.tiktok.com" && req.url.encodedPath.startsWith("/embed/v2/") ->
                        htmlResponse(chain, 200, embedHtml)
                    req.url.host == "www.tiktok.com" ->
                        htmlResponse(chain, 403, "Forbidden")
                    else -> htmlResponse(chain, 404, "")
                }
            }
            .build()

        val result = SocialShortLinksExtractor(client)
            .extractTikTok("https://www.tiktok.com/@user/video/7400000000000000100")
        assertTrue(result.isSuccess)
        val video = result.getOrThrow()
        assertEquals("Embed Fallback Clip", video.title)
        assertEquals("Embed Author", video.author)
        assertTrue(video.formats.any { it.downloadUrl == "https://cdn.tt.test/embed.mp4" })
        assertTrue(video.formats.any { it.isAudioOnly && it.downloadUrl == "https://cdn.tt.test/embed.mp3" })
    }

    @Test
    fun redditExtractor_retriesOldReddit_whenWwwRedditReturns403() = runBlocking {
        val seenHosts = Collections.synchronizedList(mutableListOf<String>())
        val redditJson = """
            [
              {
                "data": {
                  "children": [
                    {
                      "data": {
                        "title": "Old Reddit Fallback",
                        "author": "vpnuser",
                        "secure_media": {
                          "reddit_video": {
                            "duration": 9,
                            "fallback_url": "https://v.redd.it/old1/DASH_480.mp4",
                            "width": 854,
                            "height": 480,
                            "is_gif": true
                          }
                        }
                      }
                    }
                  ]
                }
              }
            ]
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenHosts.add(req.url.host)
                when (req.url.host) {
                    "www.reddit.com" -> jsonResponse(chain, 403, """{"message":"Blocked"}""")
                    "old.reddit.com" -> jsonResponse(chain, 200, redditJson)
                    else -> htmlResponse(chain, 404, "")
                }
            }
            .build()

        val result = SocialShortLinksExtractor(client)
            .extractReddit("https://www.reddit.com/r/test/comments/old1/title/")
        assertTrue(result.isSuccess)
        assertEquals("Old Reddit Fallback", result.getOrThrow().title)
        assertTrue(seenHosts.contains("www.reddit.com"))
        assertTrue(seenHosts.contains("old.reddit.com"))
    }

    @Test
    fun extractVideo_showsVpnSuggestionOn403And429_insteadOfGenericInternetError() = runBlocking {
        val client403 = OkHttpClient.Builder()
            .addInterceptor { chain -> htmlResponse(chain, 403, "Forbidden") }
            .build()
        val service403 = VideoExtractorService(client403)
        val err403 = service403.extractVideo("https://www.tiktok.com/@creator/video/7400000000000000200")
        assertTrue(err403 is VideoExtractorService.ExtractionResult.Error)
        val suggestion403 = (err403 as VideoExtractorService.ExtractionResult.Error).suggestion.orEmpty()
        assertTrue("Expected VPN guidance in 403 suggestion: $suggestion403", suggestion403.contains("VPN"))
        assertTrue("Expected 403 code in suggestion: $suggestion403", suggestion403.contains("403"))
        assertFalse(suggestion403.contains("تحقق من اتصال الإنترنت"))

        val client429 = OkHttpClient.Builder()
            .addInterceptor { chain -> htmlResponse(chain, 429, "Too Many Requests") }
            .build()
        val service429 = VideoExtractorService(client429)
        val err429 = service429.extractVideo("https://www.instagram.com/reel/C9999999/")
        assertTrue(err429 is VideoExtractorService.ExtractionResult.Error)
        val suggestion429 = (err429 as VideoExtractorService.ExtractionResult.Error).suggestion.orEmpty()
        assertTrue("Expected VPN guidance in 429 suggestion: $suggestion429", suggestion429.contains("VPN"))
        assertTrue("Expected 429 code in suggestion: $suggestion429", suggestion429.contains("429"))
    }
}
