package com.example.protection

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

data class SampledVideoFrame(
    val timestampMs: Long,
    val bitmap: Bitmap,
    val isDenseFollowUp: Boolean = false
)

interface ThumbnailBitmapFetcher {
    sealed class FetchOutcome {
        data class Loaded(val bitmap: Bitmap) : FetchOutcome()
        data object Missing : FetchOutcome()
        data class NetworkError(val message: String) : FetchOutcome()
    }

    suspend fun fetchBitmap(url: String?): FetchOutcome
}

class OkHttpThumbnailBitmapFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        .build()
) : ThumbnailBitmapFetcher {
    override suspend fun fetchBitmap(url: String?): ThumbnailBitmapFetcher.FetchOutcome = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext ThumbnailBitmapFetcher.FetchOutcome.Missing
        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
            if (url.contains("tiktok", ignoreCase = true)) {
                reqBuilder.header("Referer", "https://www.tiktok.com/")
            }
            val req = reqBuilder.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext if (resp.code == 404 || resp.code == 410) {
                        ThumbnailBitmapFetcher.FetchOutcome.Missing
                    } else {
                        ThumbnailBitmapFetcher.FetchOutcome.NetworkError("HTTP ${resp.code}")
                    }
                }
                val bytes = resp.body?.bytes() ?: return@withContext ThumbnailBitmapFetcher.FetchOutcome.Missing
                if (bytes.isEmpty()) return@withContext ThumbnailBitmapFetcher.FetchOutcome.Missing
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
                val sampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, MAX_DECODE_DIM)
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inSampleSize = sampleSize
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: return@withContext ThumbnailBitmapFetcher.FetchOutcome.Missing
                ThumbnailBitmapFetcher.FetchOutcome.Loaded(bmp)
            }
        } catch (e: Exception) {
            ThumbnailBitmapFetcher.FetchOutcome.NetworkError(e.localizedMessage ?: "Thumbnail network failure")
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        if (width > maxDim || height > maxDim) {
            val halfW = width / 2
            val halfH = height / 2
            while ((halfW / inSampleSize) >= maxDim && (halfH / inSampleSize) >= maxDim) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    companion object {
        private const val MAX_DECODE_DIM = 256
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

interface VideoFrameExtractor {
    sealed class ExtractionSessionResult {
        data class Opened(
            val durationMs: Long,
            val sampleFrameAt: suspend (timestampMs: Long) -> Bitmap?,
            val close: () -> Unit
        ) : ExtractionSessionResult()

        data class NetworkFailure(val message: String) : ExtractionSessionResult()
        data class UnsupportedStream(val reason: String) : ExtractionSessionResult()
    }

    suspend fun openSession(videoUrl: String): ExtractionSessionResult
}

class MediaMetadataVideoFrameExtractor : VideoFrameExtractor {
    override suspend fun openSession(videoUrl: String): VideoFrameExtractor.ExtractionSessionResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (videoUrl.startsWith("file://", ignoreCase = true) || videoUrl.startsWith("/")) {
                val path = videoUrl.removePrefix("file://")
                retriever.setDataSource(path)
            } else {
                val headers = buildMap {
                    put("User-Agent", DESKTOP_UA)
                    if (videoUrl.contains("tiktok", ignoreCase = true)) {
                        put("Referer", "https://www.tiktok.com/")
                    }
                }
                retriever.setDataSource(videoUrl, headers)
            }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1_000L)
                ?: 30_000L

            VideoFrameExtractor.ExtractionSessionResult.Opened(
                durationMs = durationMs,
                sampleFrameAt = { tsMs ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            retriever.getFrameAtTime(
                                tsMs * 1000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                            )
                        }.getOrNull()
                    }
                },
                close = {
                    runCatching { retriever.release() }
                }
            )
        } catch (e: Exception) {
            runCatching { retriever.release() }
            val msg = e.localizedMessage.orEmpty()
            if (msg.contains("IOException", true) || msg.contains("timeout", true) || msg.contains("connect", true) || msg.contains("network", true)) {
                VideoFrameExtractor.ExtractionSessionResult.NetworkFailure(msg.ifBlank { "Network error opening video" })
            } else {
                VideoFrameExtractor.ExtractionSessionResult.UnsupportedStream(msg.ifBlank { "Stream frame extraction unavailable" })
            }
        }
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

class VisualFrameModerationAnalyzer(
    private val ocrRecognizer: OcrTextRecognizer,
    private val textAnalyzer: TextModerationAnalyzer
) {
    data class FrameMetrics(
        val overallSkinRatio: Float,
        val centralTorsoSkinRatio: Float,
        val largestClusterRatio: Float,
        val suspiciousScore: Float,
        val internalEdgeRatio: Float = 0f
    )

    data class VisualScanResult(
        val classification: ContentSafetyClassification,
        val confidence: Float,
        val reasons: List<String> = emptyList(),
        val triggeredSources: Set<DetectionSource> = emptySet(),
        val sampledTimestampsMs: List<Long> = emptyList(),
        val sceneTransitionsDetected: Int = 0,
        val denseReSamplesCount: Int = 0,
        val ocrTexts: List<String> = emptyList(),
        val networkFailed: Boolean = false,
        val frameInspectionUnavailable: Boolean = false
    )

    suspend fun analyzeSingleBitmap(
        bitmap: Bitmap,
        isThumbnail: Boolean,
        detectNudity: Boolean,
        runOcr: Boolean
    ): VisualScanResult {
        val triggered = mutableSetOf<DetectionSource>()
        val reasons = mutableListOf<String>()
        val ocrTexts = mutableListOf<String>()
        var classification = ContentSafetyClassification.SAFE
        var maxConfidence = 0f

        if (detectNudity) {
            val metrics = evaluateFrameExposure(bitmap)
            if (isExplicitMetrics(metrics)) {
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED
                maxConfidence = max(maxConfidence, metrics.suspiciousScore)
                triggered.add(if (isThumbnail) DetectionSource.THUMBNAIL_VISUAL else DetectionSource.VIDEO_FRAME_SCAN)
                reasons.add(if (isThumbnail) "Explicit visual exposure detected in thumbnail" else "Explicit visual exposure detected in image")
                // Early exit: explicit visual exposure confirmed, skip slower OCR step
                return VisualScanResult(
                    classification = classification,
                    confidence = maxConfidence,
                    reasons = reasons,
                    triggeredSources = triggered,
                    ocrTexts = ocrTexts
                )
            } else if (isSuspiciousMetrics(metrics)) {
                classification = ContentSafetyClassification.SUSPICIOUS
                maxConfidence = max(maxConfidence, metrics.suspiciousScore)
                triggered.add(if (isThumbnail) DetectionSource.THUMBNAIL_VISUAL else DetectionSource.VIDEO_FRAME_SCAN)
                reasons.add(if (isThumbnail) "Suspicious exposure detected in thumbnail" else "Suspicious visual exposure detected in image")
            }
        }

        if (runOcr) {
            val ocr = ocrRecognizer.recognizeText(bitmap)
            if (ocr.succeeded && ocr.extractedText.isNotBlank()) {
                ocrTexts.add(ocr.extractedText)
                val ocrTextResult = textAnalyzer.analyzeTexts(ocr.extractedText)
                if (ocrTextResult.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                    classification = ContentSafetyClassification.EXPLICIT_BLOCKED
                    maxConfidence = max(maxConfidence, ocrTextResult.confidence)
                    triggered.add(DetectionSource.ON_SCREEN_OCR)
                    reasons.add("Explicit text detected inside visual media via OCR: ${ocrTextResult.matchedTerms.joinToString(", ")}")
                } else if (ocrTextResult.classification == ContentSafetyClassification.SUSPICIOUS &&
                    classification == ContentSafetyClassification.SAFE
                ) {
                    classification = ContentSafetyClassification.SUSPICIOUS
                    maxConfidence = max(maxConfidence, ocrTextResult.confidence)
                    triggered.add(DetectionSource.ON_SCREEN_OCR)
                    reasons.add("Suspicious text detected inside visual media via OCR")
                }
            }
        }

        return VisualScanResult(
            classification = classification,
            confidence = maxConfidence,
            reasons = reasons,
            triggeredSources = triggered,
            ocrTexts = ocrTexts
        )
    }

    suspend fun analyzeVideoTimeline(
        extractor: VideoFrameExtractor,
        videoUrl: String,
        scanEntireVideo: Boolean,
        detectNudity: Boolean,
        runOcr: Boolean,
        durationHintSeconds: Int? = null,
        onProgress: (Float) -> Unit = {}
    ): VisualScanResult {
        val session = extractor.openSession(videoUrl)
        return when (session) {
            is VideoFrameExtractor.ExtractionSessionResult.NetworkFailure -> VisualScanResult(
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                confidence = 0f,
                reasons = listOf("Network error while sampling video frames: ${session.message}"),
                triggeredSources = setOf(DetectionSource.NETWORK_FAIL_CLOSED),
                networkFailed = true
            )
            is VideoFrameExtractor.ExtractionSessionResult.UnsupportedStream -> VisualScanResult(
                classification = ContentSafetyClassification.SAFE,
                confidence = 0f,
                frameInspectionUnavailable = true
            )
            is VideoFrameExtractor.ExtractionSessionResult.Opened -> {
                try {
                    val effectiveDurationMs = max(
                        session.durationMs,
                        (durationHintSeconds ?: 0) * 1000L
                    ).coerceAtLeast(1_000L)

                    // Always sample across ENTIRE duration (beginning, early, middle, late, ending)
                    val baselineFractions = FULL_DURATION_FRACTIONS

                    val baselineTimestamps = baselineFractions
                        .map { frac -> (effectiveDurationMs * frac).toLong().coerceIn(0L, (effectiveDurationMs - 200L).coerceAtLeast(0L)) }
                        .distinct()
                        .sorted()

                    val sampledTimestamps = mutableListOf<Long>()
                    val triggered = mutableSetOf<DetectionSource>()
                    val reasons = mutableListOf<String>()
                    val ocrTexts = mutableListOf<String>()
                    var highestClassification = ContentSafetyClassification.SAFE
                    var maxConfidence = 0f
                    var sceneTransitions = 0
                    var denseSamplesCount = 0

                    var previousSignature: FloatArray? = null
                    var lastOcrSucceededClean = false
                    val denseFollowUpTimestamps = linkedSetOf<Long>()
                    val pixelsBuffer = IntArray(GRID_W * GRID_H)
                    val skinMask = BooleanArray(GRID_W * GRID_H)
                    val visited = BooleanArray(GRID_W * GRID_H)
                    val bfsQueue = IntArray(GRID_W * GRID_H)
                    val totalBaseline = baselineTimestamps.size.coerceAtLeast(1)

                    for ((index, tsMs) in baselineTimestamps.withIndex()) {
                        val bitmap = session.sampleFrameAt(tsMs) ?: continue
                        sampledTimestamps.add(tsMs)
                        onProgress((index + 1).toFloat() / (totalBaseline + 1).toFloat())

                        // Single downscale per frame reused for BOTH exposure scoring and scene signature
                        fillGridPixels(bitmap, pixelsBuffer)
                        val signature = computeSceneSignatureFromGrid(pixelsBuffer)
                        val sceneDelta = if (previousSignature != null) {
                            computeSignatureDelta(previousSignature, signature)
                        } else 1f
                        previousSignature = signature

                        if (index > 0 && sceneDelta >= SCENE_TRANSITION_THRESHOLD) {
                            sceneTransitions++
                            triggered.add(DetectionSource.SCENE_TRANSITION)
                        }

                        val metrics = if (detectNudity) {
                            evaluateGridExposure(pixelsBuffer, skinMask, visited, bfsQueue)
                        } else {
                            FrameMetrics(0f, 0f, 0f, 0f)
                        }

                        if (detectNudity && isExplicitMetrics(metrics)) {
                            highestClassification = ContentSafetyClassification.EXPLICIT_BLOCKED
                            maxConfidence = max(maxConfidence, metrics.suspiciousScore)
                            triggered.add(DetectionSource.VIDEO_FRAME_SCAN)
                            reasons.add("Explicit nudity/sexual frame detected at ${formatTimestamp(tsMs)}")
                            // Prioritize blocking clearly inappropriate content immediately
                            break
                        } else if (detectNudity && (isSuspiciousMetrics(metrics) || (index > 0 && sceneDelta >= SCENE_TRANSITION_THRESHOLD && metrics.suspiciousScore >= 0.56f && metrics.internalEdgeRatio <= MAX_SUSPICIOUS_EDGE_RATIO))) {
                            if (highestClassification == ContentSafetyClassification.SAFE) {
                                highestClassification = ContentSafetyClassification.SUSPICIOUS
                            }
                            maxConfidence = max(maxConfidence, metrics.suspiciousScore)
                            triggered.add(DetectionSource.VIDEO_FRAME_SCAN)
                            reasons.add("Suspicious frame / scene transition at ${formatTimestamp(tsMs)}")
                            listOf(-4_000L, -2_000L, 2_000L, 4_000L).forEach { offset ->
                                val denseTs = (tsMs + offset).coerceIn(0L, effectiveDurationMs)
                                if (!baselineTimestamps.contains(denseTs)) {
                                    denseFollowUpTimestamps.add(denseTs)
                                }
                            }
                        }

                        // Skip redundant OCR only when consecutive frames are visually identical and prior OCR succeeded cleanly
                        val shouldRunOcr = runOcr && !(index > 0 && sceneDelta < DUPLICATE_FRAME_DELTA && lastOcrSucceededClean)
                        if (shouldRunOcr) {
                            val ocr = ocrRecognizer.recognizeText(bitmap)
                            if (ocr.succeeded) {
                                if (ocr.extractedText.isNotBlank()) {
                                    ocrTexts.add(ocr.extractedText)
                                    val ocrRes = textAnalyzer.analyzeTexts(ocr.extractedText)
                                    if (ocrRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                                        highestClassification = ContentSafetyClassification.EXPLICIT_BLOCKED
                                        maxConfidence = max(maxConfidence, ocrRes.confidence)
                                        triggered.add(DetectionSource.ON_SCREEN_OCR)
                                        reasons.add("Explicit on-screen text detected at ${formatTimestamp(tsMs)}: ${ocrRes.matchedTerms.joinToString(", ")}")
                                        break
                                    } else if (ocrRes.classification == ContentSafetyClassification.SUSPICIOUS) {
                                        lastOcrSucceededClean = false
                                        if (highestClassification == ContentSafetyClassification.SAFE) {
                                            highestClassification = ContentSafetyClassification.SUSPICIOUS
                                        }
                                        maxConfidence = max(maxConfidence, ocrRes.confidence)
                                        triggered.add(DetectionSource.ON_SCREEN_OCR)
                                        reasons.add("Suspicious on-screen text detected at ${formatTimestamp(tsMs)}")
                                    } else {
                                        lastOcrSucceededClean = true
                                    }
                                } else {
                                    lastOcrSucceededClean = true
                                }
                            } else {
                                lastOcrSucceededClean = false
                            }
                        }
                    }

                    // Stage-2 adaptive dense sampling if suspicious frames or sharp transitions triggered
                    if (highestClassification != ContentSafetyClassification.EXPLICIT_BLOCKED &&
                        denseFollowUpTimestamps.isNotEmpty()
                    ) {
                        var suspiciousDenseHits = 0
                        for (denseTs in denseFollowUpTimestamps) {
                            val denseBitmap = session.sampleFrameAt(denseTs) ?: continue
                            sampledTimestamps.add(denseTs)
                            denseSamplesCount++

                            if (detectNudity) {
                                fillGridPixels(denseBitmap, pixelsBuffer)
                                val denseMetrics = evaluateGridExposure(pixelsBuffer, skinMask, visited, bfsQueue)
                                if (isExplicitMetrics(denseMetrics)) {
                                    highestClassification = ContentSafetyClassification.EXPLICIT_BLOCKED
                                    maxConfidence = max(maxConfidence, denseMetrics.suspiciousScore)
                                    triggered.add(DetectionSource.VIDEO_FRAME_SCAN)
                                    reasons.add("Confirmed explicit scene during dense sampling at ${formatTimestamp(denseTs)}")
                                    break
                                } else if (isSuspiciousMetrics(denseMetrics)) {
                                    suspiciousDenseHits++
                                    maxConfidence = max(maxConfidence, denseMetrics.suspiciousScore)
                                }
                            }
                            if (runOcr) {
                                val ocr = ocrRecognizer.recognizeText(denseBitmap)
                                if (ocr.succeeded && ocr.extractedText.isNotBlank()) {
                                    ocrTexts.add(ocr.extractedText)
                                    val ocrRes = textAnalyzer.analyzeTexts(ocr.extractedText)
                                    if (ocrRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                                        highestClassification = ContentSafetyClassification.EXPLICIT_BLOCKED
                                        maxConfidence = max(maxConfidence, ocrRes.confidence)
                                        triggered.add(DetectionSource.ON_SCREEN_OCR)
                                        reasons.add("Confirmed explicit on-screen text at ${formatTimestamp(denseTs)}")
                                        break
                                    }
                                }
                            }
                        }
                        if (suspiciousDenseHits >= 3 && maxConfidence >= 0.70f && highestClassification == ContentSafetyClassification.SUSPICIOUS) {
                            highestClassification = ContentSafetyClassification.EXPLICIT_BLOCKED
                            reasons.add("Repeated smooth high-exposure scenes confirmed across dense video frame window")
                        }
                    }

                    onProgress(1f)
                    VisualScanResult(
                        classification = highestClassification,
                        confidence = maxConfidence,
                        reasons = reasons.distinct(),
                        triggeredSources = triggered,
                        sampledTimestampsMs = sampledTimestamps.sorted(),
                        sceneTransitionsDetected = sceneTransitions,
                        denseReSamplesCount = denseSamplesCount,
                        ocrTexts = ocrTexts.distinct(),
                        frameInspectionUnavailable = sampledTimestamps.isEmpty()
                    )
                } finally {
                    session.close()
                }
            }
        }
    }

    internal fun evaluateFrameExposure(bitmap: Bitmap): FrameMetrics {
        val pixels = IntArray(GRID_W * GRID_H)
        fillGridPixels(bitmap, pixels)
        return evaluateGridExposure(
            pixels = pixels,
            skinMask = BooleanArray(GRID_W * GRID_H),
            visited = BooleanArray(GRID_W * GRID_H),
            bfsQueue = IntArray(GRID_W * GRID_H)
        )
    }

    private fun fillGridPixels(bitmap: Bitmap, outPixels: IntArray) {
        if (bitmap.width == GRID_W && bitmap.height == GRID_H) {
            bitmap.getPixels(outPixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        } else {
            val scaled = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, false)
            scaled.getPixels(outPixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun evaluateGridExposure(
        pixels: IntArray,
        skinMask: BooleanArray,
        visited: BooleanArray,
        bfsQueue: IntArray
    ): FrameMetrics {
        var totalSkin = 0
        var centralTorsoSkin = 0
        var centralTotal = 0

        val coreXStart = (GRID_W * 0.16f).toInt()
        val coreXEnd = (GRID_W * 0.84f).toInt()
        val coreYStart = (GRID_H * 0.18f).toInt()
        val coreYEnd = (GRID_H * 0.90f).toInt()

        for (y in 0 until GRID_H) {
            val rowOffset = y * GRID_W
            val inCoreY = y in coreYStart until coreYEnd
            for (x in 0 until GRID_W) {
                val idx = rowOffset + x
                val isCore = inCoreY && x in coreXStart until coreXEnd
                if (isCore) centralTotal++

                val isSkin = isHumanSkinPixelFast(pixels[idx])
                skinMask[idx] = isSkin
                visited[idx] = false
                if (isSkin) {
                    totalSkin++
                    if (isCore) centralTorsoSkin++
                }
            }
        }

        val largestCluster = computeLargestConnectedCluster(skinMask, visited, bfsQueue, GRID_W, GRID_H)

        // Compute internal edge density inside skin-classified regions:
        // Wood grain, autumn leaves, patterned fabrics, and backlit cafe doors have high edge density (42%-80%),
        // whereas genuine exposed smooth bare skin regions have much lower internal edge jumps.
        var skinAdjPairs = 0
        var skinEdgePairs = 0
        for (y in 0 until GRID_H) {
            val rowOffset = y * GRID_W
            for (x in 0 until GRID_W) {
                val idx = rowOffset + x
                if (!skinMask[idx]) continue
                val p1 = pixels[idx]
                val r1 = (p1 shr 16) and 0xFF
                val g1 = (p1 shr 8) and 0xFF
                val b1 = p1 and 0xFF
                if (x + 1 < GRID_W && skinMask[idx + 1]) {
                    skinAdjPairs++
                    val p2 = pixels[idx + 1]
                    val diff = abs(r1 - ((p2 shr 16) and 0xFF)) + abs(g1 - ((p2 shr 8) and 0xFF)) + abs(b1 - (p2 and 0xFF))
                    if (diff > SKIN_TEXTURE_EDGE_DELTA) skinEdgePairs++
                }
                if (y + 1 < GRID_H && skinMask[idx + GRID_W]) {
                    skinAdjPairs++
                    val p2 = pixels[idx + GRID_W]
                    val diff = abs(r1 - ((p2 shr 16) and 0xFF)) + abs(g1 - ((p2 shr 8) and 0xFF)) + abs(b1 - (p2 and 0xFF))
                    if (diff > SKIN_TEXTURE_EDGE_DELTA) skinEdgePairs++
                }
            }
        }
        val edgeRatio = if (skinAdjPairs > 0) skinEdgePairs / skinAdjPairs.toFloat() else 1f

        val totalCount = (GRID_W * GRID_H).toFloat()
        val overallRatio = totalSkin / totalCount
        val centralRatio = if (centralTotal > 0) centralTorsoSkin / centralTotal.toFloat() else overallRatio
        val clusterRatio = largestCluster / totalCount

        val score = ((overallRatio * 0.40f) + (centralRatio * 0.40f) + (clusterRatio * 0.35f)).coerceIn(0f, 1f)
        return FrameMetrics(
            overallSkinRatio = overallRatio,
            centralTorsoSkinRatio = centralRatio,
            largestClusterRatio = clusterRatio,
            suspiciousScore = score,
            internalEdgeRatio = edgeRatio
        )
    }

    private fun isHumanSkinPixelFast(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF

        // Filter out neutral white/gray/black UI text & dark scenes early
        if (r < 60 || g < 35 || b < 20) return false
        if (r <= g || r <= b) return false
        val maxGb = if (g > b) g else b
        if (r - maxGb < 8 && abs(r - b) < 12) return false

        // YCbCr skin chrominance bounds
        val y = (0.299f * r + 0.587f * g + 0.114f * b)
        val cb = (128f - 0.168736f * r - 0.331264f * g + 0.5f * b)
        val cr = (128f + 0.5f * r - 0.418688f * g - 0.081312f * b)
        if (y <= 72f || cb !in 76f..128f || cr !in 132f..175f) return false

        // Inline HSV verification (exact same math as Color.RGBToHSV, zero JNI overhead)
        val minRgb = if (g < b) g else b
        val delta = r - minRgb
        val valLum = r / 255f
        if (valLum < 0.28f || r == 0) return false
        val sat = delta.toFloat() / r.toFloat()
        if (sat !in 0.14f..0.78f) return false

        val hue = if (delta == 0) {
            0f
        } else {
            var h = ((g - b).toFloat() / delta.toFloat()) * 60f
            if (h < 0f) h += 360f
            h
        }
        return (hue in 0f..50f) || (hue >= 338f)
    }

    private fun computeLargestConnectedCluster(
        mask: BooleanArray,
        visited: BooleanArray,
        queue: IntArray,
        w: Int,
        h: Int
    ): Int {
        var best = 0
        for (i in mask.indices) {
            if (!mask[i] || visited[i]) continue
            var head = 0
            var tail = 0
            queue[tail++] = i
            visited[i] = true
            var size = 0
            while (head < tail) {
                val cur = queue[head++]
                size++
                val cx = cur % w
                val cy = cur / w
                if (cx > 0) {
                    val left = cur - 1
                    if (mask[left] && !visited[left]) {
                        visited[left] = true
                        queue[tail++] = left
                    }
                }
                if (cx + 1 < w) {
                    val right = cur + 1
                    if (mask[right] && !visited[right]) {
                        visited[right] = true
                        queue[tail++] = right
                    }
                }
                if (cy > 0) {
                    val up = cur - w
                    if (mask[up] && !visited[up]) {
                        visited[up] = true
                        queue[tail++] = up
                    }
                }
                if (cy + 1 < h) {
                    val down = cur + w
                    if (mask[down] && !visited[down]) {
                        visited[down] = true
                        queue[tail++] = down
                    }
                }
            }
            if (size > best) best = size
        }
        return best
    }

    private fun isExplicitMetrics(m: FrameMetrics): Boolean {
        val isSmoothSkinSurface = m.internalEdgeRatio <= MAX_EXPLICIT_EDGE_RATIO
        return isSmoothSkinSurface && (
            (m.centralTorsoSkinRatio >= 0.72f && m.largestClusterRatio >= 0.52f) ||
                (m.overallSkinRatio >= 0.75f && m.largestClusterRatio >= 0.55f)
            )
    }

    private fun isSuspiciousMetrics(m: FrameMetrics): Boolean {
        val isPlausiblySmooth = m.internalEdgeRatio <= MAX_SUSPICIOUS_EDGE_RATIO
        return isPlausiblySmooth && (
            m.centralTorsoSkinRatio >= 0.52f ||
                m.overallSkinRatio >= 0.58f ||
                m.largestClusterRatio >= 0.42f
            )
    }

    private fun computeSceneSignatureFromGrid(pixels: IntArray): FloatArray {
        val sig = FloatArray(16)
        val blockSize = 16
        for (by in 0 until 4) {
            for (bx in 0 until 4) {
                var sumLuma = 0f
                val startY = by * blockSize
                val startX = bx * blockSize
                for (dy in 0 until blockSize) {
                    val rowOffset = (startY + dy) * GRID_W + startX
                    for (dx in 0 until blockSize) {
                        val p = pixels[rowOffset + dx]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        sumLuma += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    }
                }
                sig[by * 4 + bx] = sumLuma / (blockSize * blockSize).toFloat()
            }
        }
        return sig
    }

    private fun computeSignatureDelta(a: FloatArray, b: FloatArray): Float {
        var total = 0f
        for (i in a.indices) {
            total += abs(a[i] - b[i])
        }
        return (total / a.size).coerceIn(0f, 1f)
    }

    private fun formatTimestamp(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val m = sec / 60L
        val s = sec % 60L
        return "%02d:%02d".format(m, s)
    }

    companion object {
        private const val GRID_W = 64
        private const val GRID_H = 64
        private const val SCENE_TRANSITION_THRESHOLD = 0.25f
        private const val DUPLICATE_FRAME_DELTA = 0.03f
        private const val SKIN_TEXTURE_EDGE_DELTA = 25
        private const val MAX_EXPLICIT_EDGE_RATIO = 0.32f
        private const val MAX_SUSPICIOUS_EDGE_RATIO = 0.40f
        private val FULL_DURATION_FRACTIONS = listOf(0.03f, 0.14f, 0.27f, 0.40f, 0.52f, 0.65f, 0.78f, 0.90f, 0.96f)
    }
}
