package com.example.protection

import android.graphics.Bitmap
import com.example.data.local.UserPreferences
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

class ContentProtectionEngine(
    private val domainDatabase: AdultDomainDatabase = AdultDomainDatabase(),
    private val urlInspector: UrlSafetyInspector = UrlSafetyInspector(domainDatabase),
    private val textAnalyzer: TextModerationAnalyzer = TextModerationAnalyzer(),
    private val ocrRecognizer: OcrTextRecognizer = MlKitOcrTextRecognizer(),
    private val visualAnalyzer: VisualFrameModerationAnalyzer = VisualFrameModerationAnalyzer(ocrRecognizer, textAnalyzer),
    private val thumbnailFetcher: ThumbnailBitmapFetcher = OkHttpThumbnailBitmapFetcher(),
    private val videoFrameExtractor: VideoFrameExtractor = MediaMetadataVideoFrameExtractor(),
    private val audioAnalyzer: AudioTranscriptModerationAnalyzer = AudioTranscriptModerationAnalyzer(
        MediaTrackAudioTranscriptProvider(),
        textAnalyzer
    ),
    private val aiRepository: ContentModerationAiRepository = DeclinedFirebaseFallbackAiRepository(),
    private val scanCache: ScanResultCache = ScanResultCache()
) {

    private sealed class LayerOutcome {
        data class Blocked(val report: ProtectionReport) : LayerOutcome()
        data class AudioResult(val result: AudioTranscriptModerationAnalyzer.AudioModerationResult) : LayerOutcome()
        data class VisualImageResult(
            val result: VisualFrameModerationAnalyzer.VisualScanResult,
            val isThumbnail: Boolean
        ) : LayerOutcome()
        data class VideoTimelineResult(
            val result: VisualFrameModerationAnalyzer.VisualScanResult,
            val thumbnailUnavailableOrMissing: Boolean
        ) : LayerOutcome()
    }

    private data class FetchedImageEntry(
        val url: String,
        val isThumb: Boolean,
        val outcome: ThumbnailBitmapFetcher.FetchOutcome
    )

    enum class ProtectionScope {
        ADULT_WEBSITE,
        X_TWITTER,
        SHORTENER_NEEDS_RESOLUTION,
        EXEMPT_PLATFORM,
        EXEMPT_NON_TARGET
    }

    /**
     * Identifies the URL host first so adult content protection runs ONLY for:
     * 1. X (Twitter) direct links (x.com, twitter.com, fxtwitter.com, vxtwitter.com, twimg.com)
     *    — NEVER pre-blocked by URL/handle regex; always extracted and scanned for actual
     *    pornographic content (frames, images, OCR, audio, full text).
     * 2. Known adult websites matched by AdultDomainDatabase (including spoofed hosts like
     *    x.com.pornhub.com).
     * 3. Generic URL shorteners including t.co (resolved first to check whether destination is X
     *    or a known adult site).
     *
     * All other social media platforms (TikTok, Instagram, Facebook, YouTube, Snapchat,
     * Reddit, Threads, Pinterest, etc.) are completely excluded from adult content scanning.
     */
    fun classifyProtectionScope(
        rawUrl: String,
        syncedDomains: Set<String> = emptySet(),
        customDomains: Set<String> = emptySet()
    ): ProtectionScope {
        val cleanUrl = rawUrl.trim()
        if (cleanUrl.isBlank()) return ProtectionScope.EXEMPT_NON_TARGET

        val host = domainDatabase.extractHost(cleanUrl) ?: return ProtectionScope.EXEMPT_NON_TARGET

        // 1. Direct X / Twitter hosts ALWAYS go to content inspection (never pre-blocked by path/handle regex).
        //    Spoofed domains like x.com.pornhub.com do NOT match X_DIRECT_HOSTS and fall through to step 2.
        if (isXDirectHost(host)) {
            return ProtectionScope.X_TWITTER
        }

        // 2. Always match known adult websites (even if spoofed with other platform labels)
        if (domainDatabase.checkUrl(cleanUrl, syncedDomains, customDomains).matched) {
            return ProtectionScope.ADULT_WEBSITE
        }

        // 3. All other social media platforms are completely excluded from scanning & blocking
        if (EXEMPT_SOCIAL_HOSTS.any { d -> host == d || host.endsWith(".$d") }) {
            return ProtectionScope.EXEMPT_PLATFORM
        }

        // 4. Generic URL shorteners (including t.co) must be resolved first so redirects to X or adult sites are caught
        if (domainDatabase.isUrlShortener(cleanUrl)) {
            return ProtectionScope.SHORTENER_NEEDS_RESOLUTION
        }

        // 5. Non-X, non-adult direct URLs are outside protection scope
        return ProtectionScope.EXEMPT_NON_TARGET
    }

    fun isProtectedScope(
        rawUrl: String,
        syncedDomains: Set<String> = emptySet(),
        customDomains: Set<String> = emptySet()
    ): Boolean {
        return when (classifyProtectionScope(rawUrl, syncedDomains, customDomains)) {
            ProtectionScope.ADULT_WEBSITE,
            ProtectionScope.X_TWITTER,
            ProtectionScope.SHORTENER_NEEDS_RESOLUTION -> true
            ProtectionScope.EXEMPT_PLATFORM,
            ProtectionScope.EXEMPT_NON_TARGET -> false
        }
    }

    suspend fun preCheckUrlBeforeExtraction(
        rawUrl: String,
        preferences: UserPreferences
    ): UrlSafetyInspector.InspectionResult {
        val scope = classifyProtectionScope(
            rawUrl = rawUrl,
            syncedDomains = preferences.syncedBlockedDomains,
            customDomains = preferences.customBlockedDomains
        )
        if (scope == ProtectionScope.EXEMPT_PLATFORM ||
            scope == ProtectionScope.EXEMPT_NON_TARGET ||
            scope == ProtectionScope.X_TWITTER
        ) {
            // Direct X (Twitter) links are intentionally NOT pre-blocked before content inspection.
            // Protection on X applies strictly after extracting and scanning the actual content for pornography.
            return UrlSafetyInspector.InspectionResult.Clean(
                initialUrl = rawUrl.trim(),
                finalUrl = rawUrl.trim(),
                redirectChain = listOf(rawUrl.trim())
            )
        }
        // Known adult websites and URL shorteners (including t.co) are inspected/resolved before extraction
        return urlInspector.inspectAndResolve(
            rawUrl = rawUrl,
            blockAdultWebsites = true,
            syncedDomains = preferences.syncedBlockedDomains,
            customDomains = preferences.customBlockedDomains
        )
    }

    suspend fun analyzeExtractedMedia(
        video: ExtractedVideo,
        preferences: UserPreferences,
        onStageUpdate: (ProtectionScanStage) -> Unit = {},
        onProgress: (Float) -> Unit = {}
    ): ProtectionReport = withContext(Dispatchers.IO) {
        onProgress(0.05f)
        onStageUpdate(ProtectionScanStage.CHECKING_URL)

        // Identify the source BEFORE any scanning:
        // Completely bypass adult content scanning for all non-X, non-adult platforms (TikTok, Instagram,
        // Facebook, YouTube, Snapchat, Reddit, Threads, Pinterest, and other exempted sources).
        val sourceScope = classifyProtectionScope(
            rawUrl = video.sourceUrl,
            syncedDomains = preferences.syncedBlockedDomains,
            customDomains = preferences.customBlockedDomains
        )
        val urlsToVerify = (listOf(video.sourceUrl) + video.formats.take(3).map { it.downloadUrl } +
            video.carouselItems.take(4).map { it.downloadUrl })
            .filter { it.isNotBlank() }
            .distinct()

        val anyFormatIsAdultSite = urlsToVerify.any { url ->
            val h = domainDatabase.extractHost(url)
            (h == null || !isXDirectHost(h)) &&
                domainDatabase.checkUrl(url, preferences.syncedBlockedDomains, preferences.customBlockedDomains).matched
        }
        val anyFormatIsX = urlsToVerify.any {
            classifyProtectionScope(it, preferences.syncedBlockedDomains, preferences.customBlockedDomains) == ProtectionScope.X_TWITTER
        }

        if (sourceScope == ProtectionScope.EXEMPT_PLATFORM && !anyFormatIsAdultSite && !anyFormatIsX) {
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.COMPLETED)
            return@withContext ProtectionReport(
                classification = ContentSafetyClassification.SAFE,
                confidenceScore = 0f,
                resolvedFinalUrl = video.sourceUrl
            )
        }

        if (sourceScope == ProtectionScope.EXEMPT_NON_TARGET && !anyFormatIsAdultSite && !anyFormatIsX) {
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.COMPLETED)
            return@withContext ProtectionReport(
                classification = ContentSafetyClassification.SAFE,
                confidenceScore = 0f,
                resolvedFinalUrl = video.sourceUrl
            )
        }

        // Layer 1: Parallel adult domain + shortened URL redirect resolution on source & direct format URLs
        var resolvedFinalUrl: String? = video.sourceUrl
        val urlBlockReport = inspectUrlsInParallel(urlsToVerify, preferences, video.sourceUrl) { resolved ->
            resolvedFinalUrl = resolved
        }
        if (urlBlockReport != null) {
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.BLOCKED)
            return@withContext urlBlockReport
        }

        // Re-check resolved final destination for generic shorteners:
        // If it resolved to an exempted social media platform (e.g., bit.ly -> tiktok.com), bypass scanning completely!
        if (sourceScope == ProtectionScope.SHORTENER_NEEDS_RESOLUTION && !anyFormatIsAdultSite && !anyFormatIsX) {
            val resolvedScope = resolvedFinalUrl?.let {
                classifyProtectionScope(it, preferences.syncedBlockedDomains, preferences.customBlockedDomains)
            } ?: ProtectionScope.EXEMPT_NON_TARGET
            if (resolvedScope != ProtectionScope.ADULT_WEBSITE && resolvedScope != ProtectionScope.X_TWITTER) {
                onProgress(1f)
                onStageUpdate(ProtectionScanStage.COMPLETED)
                return@withContext ProtectionReport(
                    classification = ContentSafetyClassification.SAFE,
                    confidenceScore = 0f,
                    resolvedFinalUrl = resolvedFinalUrl
                )
            }
        }
        onProgress(0.18f)

        // Layer 2: Instant local bilingual text & obfuscated keyword inspection
        onStageUpdate(ProtectionScanStage.SCANNING_METADATA)
        val triggeredSources = linkedSetOf<DetectionSource>()
        val matchedTerms = linkedSetOf<String>()
        val reasonsEn = mutableListOf<String>()
        val reasonsAr = mutableListOf<String>()
        val ocrSnippets = mutableListOf<String>()
        val audioSnippets = mutableListOf<String>()
        val sampledTimestamps = mutableListOf<Long>()
        var sceneTransitions = 0
        var denseSamples = 0
        var maxConfidence = 0f
        var highestClass = ContentSafetyClassification.SAFE

        // URL domains/redirects are already checked by UrlSafetyInspector; avoid running leetspeak decoding
        // on opaque short-codes/video IDs (e.g., vm.tiktok.com/YSJJPGLfSv/) that can cause false positives.
        // Record metadata analysis WITHOUT short-circuiting so actual video frames & audio are ALWAYS inspected.
        val metaTextRes = textAnalyzer.analyzeTexts(
            video.title,
            video.description,
            video.author,
            video.captionText
        )
        val hasExplicitMetaKeywords = metaTextRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED
        if (hasExplicitMetaKeywords) {
            matchedTerms.addAll(metaTextRes.matchedTerms)
            triggeredSources.add(DetectionSource.TEXT_KEYWORD)
            maxConfidence = max(maxConfidence, metaTextRes.confidence)
            reasonsAr.add("عبارات إباحية صريحة في البيانات النصية")
            reasonsEn.add(metaTextRes.reason)
        } else if (metaTextRes.classification == ContentSafetyClassification.SUSPICIOUS) {
            highestClass = ContentSafetyClassification.SUSPICIOUS
            maxConfidence = max(maxConfidence, metaTextRes.confidence)
            matchedTerms.addAll(metaTextRes.matchedTerms)
            triggeredSources.add(DetectionSource.TEXT_KEYWORD)
            reasonsAr.add("عبارات نصية مشبوهة في العنوان أو الوصف")
            reasonsEn.add("Suspicious keywords detected in metadata")
        }
        onProgress(0.28f)

        // Fetch thumbnail & standalone images in parallel so we can verify content identity before cache reuse
        onStageUpdate(ProtectionScanStage.SCANNING_THUMBNAIL)
        val imageCandidates = buildList {
            video.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it to true) }
            video.formats.filter { it.mediaType == MediaType.IMAGE }.take(3).forEach { add(it.downloadUrl to false) }
            video.carouselItems.filter { it.mediaType == MediaType.IMAGE }.take(4).forEach { add(it.downloadUrl to false) }
        }.distinctBy { it.first }

        var thumbnailUnavailableOrMissing = imageCandidates.isEmpty() && video.formats.any { !it.isAudioOnly }
        val fetchedEntries = if (imageCandidates.isNotEmpty()) {
            coroutineScope {
                imageCandidates.map { (imgUrl, isThumb) ->
                    async {
                        FetchedImageEntry(
                            url = imgUrl,
                            isThumb = isThumb,
                            outcome = thumbnailFetcher.fetchBitmap(imgUrl)
                        )
                    }
                }.awaitAll()
            }
        } else {
            emptyList()
        }

        val collectedBitmaps = mutableListOf<Bitmap>()
        val thumbnailHashes = mutableListOf<String>()
        for (entry in fetchedEntries) {
            when (val fetch = entry.outcome) {
                is ThumbnailBitmapFetcher.FetchOutcome.NetworkError -> {
                    onProgress(1f)
                    onStageUpdate(ProtectionScanStage.BLOCKED)
                    return@withContext failClosedReport(
                        reasonAr = "تعذر تحميل الصورة المصغرة أو الصورة للفحص الأمني بسبب خطأ في الشبكة. لا يمكن تجاوز الحماية.",
                        reasonEn = "Blocked safely: Unable to fetch visual media for safety scanning (${fetch.message}).",
                        resolvedUrl = resolvedFinalUrl
                    )
                }
                is ThumbnailBitmapFetcher.FetchOutcome.Missing -> {
                    if (entry.isThumb) thumbnailUnavailableOrMissing = true
                }
                is ThumbnailBitmapFetcher.FetchOutcome.Loaded -> {
                    collectedBitmaps.add(fetch.bitmap)
                    thumbnailHashes.add(runCatching { ScanResultCache.hashBitmapSample(fetch.bitmap) }.getOrDefault(entry.url))
                }
            }
        }
        onProgress(0.40f)

        // Check verified cache ONLY when URL, metadata, formats, blocklist counts/version, AND thumbnail pixel hashes match identically
        val fullFingerprint = scanCache.computeFingerprint(
            video = video,
            blocklistVersion = preferences.blocklistVersion,
            customDomainCount = preferences.customBlockedDomains.size,
            syncedDomainCount = preferences.syncedBlockedDomains.size,
            thumbnailContentHashes = thumbnailHashes
        )
        val cachedReport = scanCache.getVerified(fullFingerprint)
        if (cachedReport != null && !cachedReport.isFailClosedNetworkBlock) {
            onProgress(1f)
            onStageUpdate(
                if (cachedReport.canDownload) ProtectionScanStage.COMPLETED else ProtectionScanStage.BLOCKED
            )
            return@withContext cachedReport
        }

        // Layers 3, 4, and 5 execute CONCURRENTLY with immediate early cancellation on EXPLICIT_BLOCKED.
        // Full-duration video frame inspection (beginning, middle, end) always runs before marking SAFE.
        val primaryVideoUrl = video.formats
            .firstOrNull { !it.isAudioOnly && it.mediaType == MediaType.VIDEO }
            ?.downloadUrl

        val imageEntriesLoaded = fetchedEntries.mapNotNull { entry ->
            val loaded = entry.outcome as? ThumbnailBitmapFetcher.FetchOutcome.Loaded ?: return@mapNotNull null
            entry.isThumb to loaded.bitmap
        }

        val totalConcurrentTasks = 1 + imageEntriesLoaded.size + (if (primaryVideoUrl != null) 1 else 0)
        onStageUpdate(
            when {
                highestClass == ContentSafetyClassification.SUSPICIOUS -> ProtectionScanStage.DEEP_SCAN_SUSPICIOUS
                primaryVideoUrl != null -> ProtectionScanStage.SCANNING_VIDEO_FRAMES
                else -> ProtectionScanStage.ANALYZING_AUDIO_TEXT
            }
        )

        val concurrentBlockReport = AtomicReference<ProtectionReport?>(null)
        val outcomeChannel = Channel<LayerOutcome>(capacity = Channel.UNLIMITED)

        coroutineScope {
            val workerJobs = mutableListOf<kotlinx.coroutines.Job>()

            // Layer 3: Audio / Speech / Caption moderation
            workerJobs += launch {
                val audioRes = audioAnalyzer.analyzeAudioAndCaptions(video)
                if (audioRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                    val report = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = audioRes.confidence,
                        blockReasonArabic = "تم حظر الفيديو لاكتشاف ألفاظ أو عبارات جنسية منطوقة داخل الصوت أو الترجمة.",
                        blockReasonEnglish = "Blocked by VIDOX Protection: Explicit spoken words detected in audio/speech transcript.",
                        triggeredSources = triggeredSources + DetectionSource.AUDIO_TRANSCRIPT,
                        matchedTerms = (matchedTerms + audioRes.matchedTerms).distinct(),
                        audioTranscriptSnippets = audioRes.transcriptSnippets,
                        resolvedFinalUrl = resolvedFinalUrl
                    )
                    outcomeChannel.trySend(LayerOutcome.Blocked(report))
                } else {
                    outcomeChannel.trySend(LayerOutcome.AudioResult(audioRes))
                }
            }

            // Layer 4: Thumbnail & standalone image visual scan + OCR.
            // For videos, do NOT block on a thumbnail alone — treat it as SUSPICIOUS and let Layer 5 inspect actual video frames.
            // For standalone images (no video format), the image itself IS the media content.
            for ((isThumb, bitmap) in imageEntriesLoaded) {
                workerJobs += launch {
                    val vis = visualAnalyzer.analyzeSingleBitmap(
                        bitmap = bitmap,
                        isThumbnail = isThumb,
                        detectNudity = true,
                        runOcr = true
                    )
                    val isVideoThumbnailOnly = isThumb && primaryVideoUrl != null
                    if (vis.classification == ContentSafetyClassification.EXPLICIT_BLOCKED && !isVideoThumbnailOnly) {
                        val report = ProtectionReport(
                            classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                            confidenceScore = max(maxConfidence, vis.confidence),
                            blockReasonArabic = "تم حظر المحتوى لاكتشاف مشاهد عري أو نصوص غير لائقة في الصورة.",
                            blockReasonEnglish = "Blocked by VIDOX Protection: ${vis.reasons.firstOrNull() ?: "Explicit visual content detected"}.",
                            triggeredSources = triggeredSources + vis.triggeredSources,
                            ocrExtractedSnippets = vis.ocrTexts.distinct(),
                            audioTranscriptSnippets = audioSnippets,
                            resolvedFinalUrl = resolvedFinalUrl
                        )
                        outcomeChannel.trySend(LayerOutcome.Blocked(report))
                    } else {
                        val adjustedVis = if (isVideoThumbnailOnly && vis.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
                            vis.copy(classification = ContentSafetyClassification.SUSPICIOUS)
                        } else {
                            vis
                        }
                        outcomeChannel.trySend(LayerOutcome.VisualImageResult(adjustedVis, isThumb))
                    }
                }
            }

            // Layer 5: Multi-point full-duration Video Frame + Scene Transition + Dense Follow-Up Scan
            if (primaryVideoUrl != null) {
                val thumbMissingSnapshot = thumbnailUnavailableOrMissing
                workerJobs += launch {
                    val timelineRes = visualAnalyzer.analyzeVideoTimeline(
                        extractor = videoFrameExtractor,
                        videoUrl = primaryVideoUrl,
                        scanEntireVideo = true,
                        detectNudity = true,
                        runOcr = true,
                        durationHintSeconds = video.durationSeconds,
                        onProgress = { timelineFrac ->
                            onProgress(0.40f + timelineFrac * 0.55f)
                        }
                    )
                    when {
                        timelineRes.networkFailed -> {
                            outcomeChannel.trySend(
                                LayerOutcome.Blocked(
                                    failClosedReport(
                                        reasonAr = "فشل فحص إطارات الفيديو بسبب انقطاع الشبكة أو تعذر خدمة التحليل. تم الحظر لمنع تجاوز الحماية.",
                                        reasonEn = "Blocked safely: Video frame safety scan failed due to network/service error.",
                                        resolvedUrl = resolvedFinalUrl
                                    )
                                )
                            )
                        }
                        timelineRes.classification == ContentSafetyClassification.EXPLICIT_BLOCKED -> {
                            outcomeChannel.trySend(
                                LayerOutcome.Blocked(
                                    ProtectionReport(
                                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                                        confidenceScore = max(maxConfidence, timelineRes.confidence),
                                        blockReasonArabic = "تم حظر الفيديو بعد فحص مشاهده لاكتشاف محتوى عري أو نص فاضح داخل الفيديو.",
                                        blockReasonEnglish = "Blocked by VIDOX Protection: ${timelineRes.reasons.firstOrNull() ?: "Explicit scene detected inside video timeline"}.",
                                        triggeredSources = triggeredSources + timelineRes.triggeredSources,
                                        matchedTerms = matchedTerms.toList(),
                                        sampledTimestampsMs = timelineRes.sampledTimestampsMs,
                                        sceneTransitionsDetected = timelineRes.sceneTransitionsDetected,
                                        denseReSamplesCount = timelineRes.denseReSamplesCount,
                                        ocrExtractedSnippets = timelineRes.ocrTexts.distinct(),
                                        audioTranscriptSnippets = audioSnippets,
                                        resolvedFinalUrl = resolvedFinalUrl
                                    )
                                )
                            )
                        }
                        else -> {
                            outcomeChannel.trySend(LayerOutcome.VideoTimelineResult(timelineRes, thumbMissingSnapshot))
                        }
                    }
                }
            }

            // Collect results; stop remaining scans immediately if any layer reports BLOCKED
            var received = 0
            while (received < totalConcurrentTasks) {
                val outcome = outcomeChannel.receive()
                received++
                when (outcome) {
                    is LayerOutcome.Blocked -> {
                        concurrentBlockReport.compareAndSet(null, outcome.report)
                        workerJobs.forEach { it.cancel() }
                        break
                    }
                    is LayerOutcome.AudioResult -> {
                        val audioRes = outcome.result
                        audioSnippets.addAll(audioRes.transcriptSnippets)
                        matchedTerms.addAll(audioRes.matchedTerms)
                        if (audioRes.errorMessage != null && audioRes.classification == ContentSafetyClassification.SUSPICIOUS) {
                            highestClass = escalate(highestClass, ContentSafetyClassification.SUSPICIOUS)
                            triggeredSources.add(DetectionSource.AUDIO_TRANSCRIPT)
                            reasonsAr.add("تعذر فحص المسار الصوتي بالكامل")
                            reasonsEn.add("Audio analysis error: ${audioRes.errorMessage}")
                        } else if (audioRes.classification == ContentSafetyClassification.SUSPICIOUS) {
                            highestClass = escalate(highestClass, ContentSafetyClassification.SUSPICIOUS)
                            maxConfidence = max(maxConfidence, audioRes.confidence)
                            triggeredSources.add(DetectionSource.AUDIO_TRANSCRIPT)
                        }
                    }
                    is LayerOutcome.VisualImageResult -> {
                        val vis = outcome.result
                        ocrSnippets.addAll(vis.ocrTexts)
                        triggeredSources.addAll(vis.triggeredSources)
                        maxConfidence = max(maxConfidence, vis.confidence)
                        if (vis.classification == ContentSafetyClassification.SUSPICIOUS) {
                            highestClass = escalate(highestClass, ContentSafetyClassification.SUSPICIOUS)
                            reasonsEn.addAll(vis.reasons)
                            reasonsAr.add("مؤشرات بصرية مشبوهة تتطلب فحصاً أعمق")
                        }
                    }
                    is LayerOutcome.VideoTimelineResult -> {
                        val timelineRes = outcome.result
                        sampledTimestamps.addAll(timelineRes.sampledTimestampsMs)
                        sceneTransitions = timelineRes.sceneTransitionsDetected
                        denseSamples = timelineRes.denseReSamplesCount
                        ocrSnippets.addAll(timelineRes.ocrTexts)
                        triggeredSources.addAll(timelineRes.triggeredSources)
                        maxConfidence = max(maxConfidence, timelineRes.confidence)
                        if (timelineRes.classification == ContentSafetyClassification.SUSPICIOUS) {
                            highestClass = escalate(highestClass, ContentSafetyClassification.SUSPICIOUS)
                            reasonsEn.addAll(timelineRes.reasons)
                            reasonsAr.add("يحتوي الفيديو على مقاطع أو انتقالات مشبوهة لم تؤكد سلامتها")
                        }
                        if (outcome.thumbnailUnavailableOrMissing && timelineRes.frameInspectionUnavailable) {
                            concurrentBlockReport.compareAndSet(
                                null,
                                failClosedReport(
                                    reasonAr = "الصورة المصغرة غير متاحة وتعذر فحص إطارات الفيديو. لا يمكن تأكيد سلامة المحتوى.",
                                    reasonEn = "Blocked safely: Thumbnail missing and video frames could not be verified.",
                                    resolvedUrl = resolvedFinalUrl
                                )
                            )
                            workerJobs.forEach { it.cancel() }
                            break
                        }
                    }
                }
            }
            outcomeChannel.close()
        }

        val blocked = concurrentBlockReport.get()
        if (blocked != null) {
            scanCache.putIfCacheable(fullFingerprint, blocked)
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.BLOCKED)
            return@withContext blocked
        }

        // Layer 6: Hybrid AI repository assessment (honestly reports local-only fallback when Firebase is declined)
        val aiAssessment = aiRepository.inspectMediaMultimodal(
            video = video,
            sampledFrames = collectedBitmaps.take(4),
            ocrSnippets = ocrSnippets,
            transcripts = audioSnippets
        )
        if (aiAssessment.recommendedClassification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
            triggeredSources.add(DetectionSource.AI_MULTIMODAL)
            val aiBlocked = ProtectionReport(
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                confidenceScore = max(maxConfidence, aiAssessment.confidence),
                blockReasonArabic = "تم حظر المحتوى عبر التصنيف الذكي: ${aiAssessment.reason ?: "محتوى غير لائق"}.",
                blockReasonEnglish = "Blocked by VIDOX AI Protection: ${aiAssessment.reason ?: "Explicit content"}.",
                triggeredSources = triggeredSources,
                sampledTimestampsMs = sampledTimestamps.sorted(),
                sceneTransitionsDetected = sceneTransitions,
                denseReSamplesCount = denseSamples,
                ocrExtractedSnippets = ocrSnippets.distinct(),
                audioTranscriptSnippets = audioSnippets,
                resolvedFinalUrl = resolvedFinalUrl,
                cloudAiNoticeArabic = aiAssessment.noticeArabic,
                cloudAiNoticeEnglish = aiAssessment.noticeEnglish
            )
            scanCache.putIfCacheable(fullFingerprint, aiBlocked)
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.BLOCKED)
            return@withContext aiBlocked
        }

        // Combine evidence AFTER actual visual frames and audio have both been inspected.
        // Unambiguous explicit pornographic metadata (e.g., "xxx", "porn", "افلام سكس") still blocks after scanning.
        if (hasExplicitMetaKeywords) {
            val metaBlocked = ProtectionReport(
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                confidenceScore = max(maxConfidence, metaTextRes.confidence),
                blockReasonArabic = "تم حظر المحتوى لاحتواء البيانات النصية على كلمات أو عبارات إباحية محظورة.",
                blockReasonEnglish = "Blocked by VIDOX Protection: ${metaTextRes.reason}",
                triggeredSources = triggeredSources,
                matchedTerms = matchedTerms.toList(),
                sampledTimestampsMs = sampledTimestamps.sorted(),
                sceneTransitionsDetected = sceneTransitions,
                denseReSamplesCount = denseSamples,
                ocrExtractedSnippets = ocrSnippets.distinct(),
                audioTranscriptSnippets = audioSnippets,
                resolvedFinalUrl = resolvedFinalUrl,
                cloudAiNoticeArabic = aiAssessment.noticeArabic,
                cloudAiNoticeEnglish = aiAssessment.noticeEnglish
            )
            scanCache.putIfCacheable(fullFingerprint, metaBlocked)
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.BLOCKED)
            return@withContext metaBlocked
        }

        // Final Classification: SUSPICIOUS content underwent full multi-layer + dense verification.
        // Do NOT block as explicit pornography unless verified explicit visual or sexual audio evidence was confirmed.
        if (highestClass == ContentSafetyClassification.SUSPICIOUS) {
            val clearedReport = ProtectionReport(
                classification = ContentSafetyClassification.SAFE,
                confidenceScore = (maxConfidence * 0.45f).coerceIn(0.05f, 0.45f),
                triggeredSources = triggeredSources,
                matchedTerms = matchedTerms.toList(),
                sampledTimestampsMs = sampledTimestamps.sorted(),
                sceneTransitionsDetected = sceneTransitions,
                denseReSamplesCount = denseSamples,
                ocrExtractedSnippets = ocrSnippets.distinct(),
                audioTranscriptSnippets = audioSnippets,
                resolvedFinalUrl = resolvedFinalUrl,
                cloudAiNoticeArabic = aiAssessment.noticeArabic,
                cloudAiNoticeEnglish = aiAssessment.noticeEnglish
            )
            scanCache.putIfCacheable(fullFingerprint, clearedReport)
            onProgress(1f)
            onStageUpdate(ProtectionScanStage.COMPLETED)
            return@withContext clearedReport
        }

        val safeReport = ProtectionReport(
            classification = ContentSafetyClassification.SAFE,
            confidenceScore = 0.05f,
            triggeredSources = triggeredSources,
            sampledTimestampsMs = sampledTimestamps.sorted(),
            sceneTransitionsDetected = sceneTransitions,
            denseReSamplesCount = denseSamples,
            ocrExtractedSnippets = ocrSnippets.distinct(),
            audioTranscriptSnippets = audioSnippets,
            resolvedFinalUrl = resolvedFinalUrl,
            cloudAiNoticeArabic = aiAssessment.noticeArabic,
            cloudAiNoticeEnglish = aiAssessment.noticeEnglish
        )
        scanCache.putIfCacheable(fullFingerprint, safeReport)
        onProgress(1f)
        onStageUpdate(ProtectionScanStage.COMPLETED)
        return@withContext safeReport
    }

    private suspend fun inspectUrlsInParallel(
        urls: List<String>,
        preferences: UserPreferences,
        primarySourceUrl: String,
        onPrimaryResolved: (String) -> Unit
    ): ProtectionReport? = coroutineScope {
        // Direct X / Twitter URLs are verified via content inspection, NOT URL/handle regex.
        // Only check non-X URLs (external format hosts, adult domains, and shorteners including t.co).
        val urlsToInspect = urls.filter { candidate ->
            val host = domainDatabase.extractHost(candidate)
            host == null || !isXDirectHost(host)
        }
        if (urlsToInspect.isEmpty()) return@coroutineScope null
        val channel = Channel<Pair<String, UrlSafetyInspector.InspectionResult>>(capacity = Channel.UNLIMITED)
        val jobs = urlsToInspect.map { urlCandidate ->
            launch {
                val res = urlInspector.inspectAndResolve(
                    rawUrl = urlCandidate,
                    blockAdultWebsites = true,
                    syncedDomains = preferences.syncedBlockedDomains,
                    customDomains = preferences.customBlockedDomains
                )
                channel.trySend(urlCandidate to res)
            }
        }
        var blockedReport: ProtectionReport? = null
        repeat(urlsToInspect.size) {
            val (candidate, urlRes) = channel.receive()
            when (urlRes) {
                is UrlSafetyInspector.InspectionResult.BlockedAdultUrl -> {
                    blockedReport = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = 0.99f,
                        blockReasonArabic = if (urlRes.viaRedirect) {
                            "تم حظر الرابط لأن وجهته النهائية تشير إلى موقع غير لائق (${urlRes.matchedDomain ?: ""})."
                        } else {
                            "تم حظر هذا الموقع غير اللائق بواسطة نظام حماية VIDOX (${urlRes.matchedDomain ?: ""})."
                        },
                        blockReasonEnglish = if (urlRes.viaRedirect) {
                            "Blocked by VIDOX Protection: Shortened/redirect link points to adult domain (${urlRes.matchedDomain ?: urlRes.reason})."
                        } else {
                            "Blocked by VIDOX Protection: Known adult domain (${urlRes.matchedDomain ?: urlRes.reason})."
                        },
                        triggeredSources = if (urlRes.viaRedirect) {
                            setOf(DetectionSource.DOMAIN_BLOCKLIST, DetectionSource.REDIRECT_RESOLUTION)
                        } else {
                            setOf(DetectionSource.DOMAIN_BLOCKLIST)
                        },
                        resolvedFinalUrl = urlRes.blockedUrl
                    )
                    jobs.forEach { it.cancel() }
                    channel.close()
                    return@coroutineScope blockedReport
                }
                is UrlSafetyInspector.InspectionResult.VerificationFailedNetwork -> {
                    blockedReport = failClosedReport(
                        reasonAr = "تعذر التحقق من الوجهة النهائية للرابط المختصر بسبب انقطاع الشبكة. تم إيقاف المعاينة والتحميل لحمايتك.",
                        reasonEn = "Blocked safely: Unable to resolve shortened URL destination due to network error (${urlRes.reason}).",
                        resolvedUrl = urlRes.initialUrl
                    )
                    jobs.forEach { it.cancel() }
                    channel.close()
                    return@coroutineScope blockedReport
                }
                is UrlSafetyInspector.InspectionResult.Clean -> {
                    if (candidate == primarySourceUrl) {
                        onPrimaryResolved(urlRes.finalUrl)
                    }
                }
            }
        }
        channel.close()
        blockedReport
    }

    private fun escalate(
        current: ContentSafetyClassification,
        candidate: ContentSafetyClassification
    ): ContentSafetyClassification {
        return when {
            current == ContentSafetyClassification.EXPLICIT_BLOCKED || candidate == ContentSafetyClassification.EXPLICIT_BLOCKED ->
                ContentSafetyClassification.EXPLICIT_BLOCKED
            current == ContentSafetyClassification.SUSPICIOUS || candidate == ContentSafetyClassification.SUSPICIOUS ->
                ContentSafetyClassification.SUSPICIOUS
            else -> ContentSafetyClassification.SAFE
        }
    }

    private fun failClosedReport(
        reasonAr: String,
        reasonEn: String,
        resolvedUrl: String?
    ): ProtectionReport {
        return ProtectionReport(
            classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
            confidenceScore = 1.0f,
            blockReasonArabic = reasonAr,
            blockReasonEnglish = reasonEn,
            triggeredSources = setOf(DetectionSource.NETWORK_FAIL_CLOSED),
            resolvedFinalUrl = resolvedUrl,
            isFailClosedNetworkBlock = true
        )
    }

    private fun isXDirectHost(host: String): Boolean {
        return X_DIRECT_HOSTS.any { d -> host == d || host.endsWith(".$d") }
    }

    companion object {
        private val X_DIRECT_HOSTS = setOf(
            "x.com", "twitter.com", "fxtwitter.com", "vxtwitter.com", "twimg.com"
        )

        private val EXEMPT_SOCIAL_HOSTS = setOf(
            // TikTok
            "tiktok.com", "vm.tiktok.com", "vt.tiktok.com", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokv.com", "tikwm.com",
            // Instagram
            "instagram.com", "instagr.am", "cdninstagram.com",
            // Facebook
            "facebook.com", "fb.watch", "fb.com", "fbcdn.net",
            // YouTube
            "youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "ytimg.com",
            // Snapchat
            "snapchat.com", "t.snapchat.com", "sc-cdn.net",
            // Reddit
            "reddit.com", "redd.it", "v.redd.it", "i.redd.it", "redditmedia.com",
            // Threads
            "threads.net", "threads.com",
            // Pinterest
            "pinterest.com", "pin.it", "pinimg.com"
        )
    }
}
