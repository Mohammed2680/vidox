package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.DownloadRecordDao
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LinkHistoryDao
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.UrlSanitizer
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.network.DownloadNotificationHelper
import com.example.data.network.DownloadStorageHelper
import com.example.data.network.MediaDownloader
import com.example.data.network.SecureVaultHelper
import com.example.data.network.VideoExtractorService
import com.example.data.network.extractors.YouTubeExtractor
import com.example.data.worker.MediaDownloadWorker
import com.example.domain.model.ActiveDownloadState
import com.example.domain.model.AudioDownloadOption
import com.example.domain.model.BatchExtractionItem
import com.example.domain.model.CarouselMediaItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.protection.ContentProtectionEngine
import com.example.protection.ContentSafetyClassification
import com.example.protection.DetectionSource
import com.example.protection.ProtectionReport
import com.example.protection.ProtectionScanStage
import com.example.protection.TextModerationAnalyzer
import com.example.protection.UrlSafetyInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class DownloadRepository(
    private val context: Context,
    private val dao: DownloadRecordDao,
    private val linkHistoryDao: LinkHistoryDao,
    private val preferencesRepository: PreferencesRepository,
    private val extractorService: VideoExtractorService,
    private val mediaDownloader: MediaDownloader,
    private val contentProtectionEngine: ContentProtectionEngine = ContentProtectionEngine(),
    private val textModerationAnalyzer: TextModerationAnalyzer = TextModerationAnalyzer()
) {
    sealed class ProtectedExtractionResult {
        data class Success(val video: ExtractedVideo, val report: ProtectionReport) : ProtectedExtractionResult()
        data class Blocked(val report: ProtectionReport, val video: ExtractedVideo? = null) : ProtectedExtractionResult()
        data class Error(val message: String, val suggestion: String? = null) : ProtectedExtractionResult()
    }

    class ContentBlockedException(val report: ProtectionReport) :
        SecurityException(report.blockReasonEnglish ?: "Blocked by VIDOX Content Protection")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val runningWorkerIds = ConcurrentHashMap.newKeySet<Long>()
    private val verifiedReports = ConcurrentHashMap<String, ProtectionReport>()
    private val notificationHelper by lazy { DownloadNotificationHelper(context) }

    private val _activeDownloads = MutableStateFlow<Map<Long, ActiveDownloadState>>(emptyMap())
    val activeDownloads: StateFlow<Map<Long, ActiveDownloadState>> = _activeDownloads.asStateFlow()

    val allRecords: Flow<List<DownloadRecordEntity>> = dao.observeAll()
    val linkHistory: Flow<List<LinkHistoryEntity>> = linkHistoryDao.observeAll()
    val preferencesFlow: Flow<UserPreferences> = preferencesRepository.preferencesFlow

    init {
        scope.launch {
            val thirtyDaysAgo = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
            dao.purgeExpiredTrash(thirtyDaysAgo)
            recoverInterruptedDownloads()
        }
    }

    private suspend fun recoverInterruptedDownloads() {
        val pending = dao.getActiveOrQueued()
        for (record in pending) {
            if (record.downloadStatus == DownloadStatus.DOWNLOADING && !runningWorkerIds.contains(record.id)) {
                // Interrupted by app close or device restart: preserve partial file & re-queue seamlessly
                dao.updateProgressState(
                    id = record.id,
                    status = DownloadStatus.QUEUED.name,
                    downloadedBytes = record.downloadedBytes,
                    totalBytes = record.totalBytes,
                    partialFilePath = record.partialFilePath,
                    errorMessage = null
                )
            }
        }
        scheduleQueuedDownloads()
    }

    suspend fun extractVideo(
        rawInput: String,
        resolvedUrlHint: String? = null,
        forceRefresh: Boolean = false,
        onStageUpdate: (ProtectionScanStage) -> Unit = {},
        onProgress: (Float) -> Unit = {}
    ): VideoExtractorService.ExtractionResult {
        val result = extractorService.extractVideo(
            rawInput = rawInput,
            resolvedUrlHint = resolvedUrlHint,
            forceRefresh = forceRefresh,
            onStageUpdate = onStageUpdate,
            onProgress = onProgress
        )
        val detectedPlatform = SocialPlatform.detectFromUrl(resolvedUrlHint ?: rawInput)
        when (result) {
            is VideoExtractorService.ExtractionResult.Success -> {
                linkHistoryDao.insert(
                    LinkHistoryEntity(
                        url = UrlSanitizer.sanitizeForHistory(result.video.sourceUrl),
                        platformName = result.video.platform.name,
                        title = result.video.title,
                        thumbnailUrl = result.video.thumbnailUrl,
                        succeeded = true
                    )
                )
            }
            is VideoExtractorService.ExtractionResult.Error -> {
                linkHistoryDao.insert(
                    LinkHistoryEntity(
                        url = UrlSanitizer.sanitizeForHistory(rawInput),
                        platformName = detectedPlatform.name,
                        succeeded = false,
                        errorMessage = result.message
                    )
                )
            }
        }
        return result
    }

    suspend fun enrichMissingSizes(video: ExtractedVideo): ExtractedVideo {
        return extractorService.enrichMissingSizes(video)
    }

    suspend fun extractAndProtectVideo(
        rawInput: String,
        forceRefresh: Boolean = false,
        onStageUpdate: (ProtectionScanStage) -> Unit = {},
        onProgress: (Float) -> Unit = {}
    ): ProtectedExtractionResult {
        val prefs = preferencesRepository.preferencesFlow.first()
        val firstUrl = extractorService.extractAllUrls(rawInput).firstOrNull() ?: rawInput.trim()
        var resolvedUrlHint: String? = null

        var maxReportedProgress = 0f
        val emitMonotonicProgress: (Float) -> Unit = { raw ->
            val clamped = raw.coerceIn(0f, 1f)
            if (clamped >= maxReportedProgress) {
                maxReportedProgress = clamped
                onProgress(clamped)
            }
        }

        if (firstUrl.isNotBlank()) {
            emitMonotonicProgress(0.06f)
            onStageUpdate(ProtectionScanStage.CHECKING_URL)
            when (val urlCheck = contentProtectionEngine.preCheckUrlBeforeExtraction(firstUrl, prefs)) {
                is UrlSafetyInspector.InspectionResult.BlockedAdultUrl -> {
                    val report = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = 0.99f,
                        blockReasonArabic = if (urlCheck.viaRedirect) {
                            "تم حظر الرابط لأن وجهته النهائية تشير إلى موقع غير لائق (${urlCheck.matchedDomain ?: ""})."
                        } else {
                            "تم حظر هذا الموقع غير اللائق بواسطة نظام حماية VIDOX (${urlCheck.matchedDomain ?: ""})."
                        },
                        blockReasonEnglish = if (urlCheck.viaRedirect) {
                            "Blocked by VIDOX Protection: Shortened/redirect link points to adult domain (${urlCheck.matchedDomain ?: urlCheck.reason})."
                        } else {
                            "Blocked by VIDOX Protection: Known adult domain (${urlCheck.matchedDomain ?: urlCheck.reason})."
                        },
                        triggeredSources = if (urlCheck.viaRedirect) {
                            setOf(DetectionSource.DOMAIN_BLOCKLIST, DetectionSource.REDIRECT_RESOLUTION)
                        } else {
                            setOf(DetectionSource.DOMAIN_BLOCKLIST)
                        },
                        resolvedFinalUrl = urlCheck.blockedUrl
                    )
                    verifiedReports[firstUrl] = report
                    verifiedReports[urlCheck.blockedUrl] = report
                    linkHistoryDao.insert(
                        LinkHistoryEntity(
                            url = UrlSanitizer.sanitizeForHistory(firstUrl),
                            platformName = SocialPlatform.detectFromUrl(firstUrl).name,
                            succeeded = false,
                            errorMessage = report.blockReasonArabic
                        )
                    )
                    onStageUpdate(ProtectionScanStage.BLOCKED)
                    return ProtectedExtractionResult.Blocked(report)
                }
                is UrlSafetyInspector.InspectionResult.VerificationFailedNetwork -> {
                    val report = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = 1.0f,
                        blockReasonArabic = "تعذر التحقق من الوجهة النهائية للرابط المختصر بسبب انقطاع الشبكة. تم إيقاف المعاينة والتحميل لحمايتك.",
                        blockReasonEnglish = "Blocked safely: Unable to resolve shortened URL destination due to network error (${urlCheck.reason}).",
                        triggeredSources = setOf(DetectionSource.NETWORK_FAIL_CLOSED),
                        resolvedFinalUrl = firstUrl,
                        isFailClosedNetworkBlock = true
                    )
                    verifiedReports[firstUrl] = report
                    onStageUpdate(ProtectionScanStage.BLOCKED)
                    return ProtectedExtractionResult.Blocked(report)
                }
                is UrlSafetyInspector.InspectionResult.Clean -> {
                    resolvedUrlHint = urlCheck.finalUrl
                }
            }
        }

        val extractionResult = extractVideo(
            rawInput = rawInput,
            resolvedUrlHint = resolvedUrlHint,
            forceRefresh = forceRefresh,
            onStageUpdate = onStageUpdate,
            onProgress = emitMonotonicProgress
        )

        return when (extractionResult) {
            is VideoExtractorService.ExtractionResult.Error -> {
                ProtectedExtractionResult.Error(extractionResult.message, extractionResult.suggestion)
            }
            is VideoExtractorService.ExtractionResult.Success -> {
                val video = extractionResult.video
                val report = contentProtectionEngine.analyzeExtractedMedia(
                    video = video,
                    preferences = prefs,
                    onStageUpdate = onStageUpdate,
                    onProgress = { protectionFrac ->
                        // Map post-extraction protection scan into 0.80..1.0 so progress never jumps backwards
                        emitMonotonicProgress(0.80f + protectionFrac.coerceIn(0f, 1f) * 0.20f)
                    }
                )
                verifiedReports[video.sourceUrl] = report
                if (firstUrl.isNotBlank()) verifiedReports[firstUrl] = report
                if (!report.canDownload) {
                    ProtectedExtractionResult.Blocked(report, video)
                } else {
                    ProtectedExtractionResult.Success(video, report)
                }
            }
        }
    }

    suspend fun extractBatch(urls: List<String>): List<BatchExtractionItem> = coroutineScope {
        urls.distinct().take(10).map { rawUrl ->
            async {
                val detected = SocialPlatform.detectFromUrl(rawUrl)
                when (val protectedResult = extractAndProtectVideo(rawUrl)) {
                    is ProtectedExtractionResult.Success -> BatchExtractionItem(
                        rawUrl = rawUrl,
                        platform = protectedResult.video.platform,
                        extracted = protectedResult.video,
                        protectionReport = protectedResult.report
                    )
                    is ProtectedExtractionResult.Blocked -> BatchExtractionItem(
                        rawUrl = rawUrl,
                        platform = protectedResult.video?.platform ?: detected,
                        extracted = null,
                        errorMessage = protectedResult.report.blockReasonArabic
                            ?: protectedResult.report.blockReasonEnglish,
                        protectionReport = protectedResult.report
                    )
                    is ProtectedExtractionResult.Error -> BatchExtractionItem(
                        rawUrl = rawUrl,
                        platform = detected,
                        errorMessage = protectedResult.message
                    )
                }
            }
        }.awaitAll()
    }

    fun extractAllUrls(input: String): List<String> = extractorService.extractAllUrls(input)

    suspend fun findDuplicate(sourceUrl: String, qualityBadge: String): DownloadRecordEntity? {
        return dao.findDuplicateCompleted(sourceUrl, qualityBadge)
    }

    private suspend fun assertAllowedForDownload(
        sourceUrl: String,
        downloadUrl: String,
        title: String?,
        author: String? = null,
        description: String? = null,
        captionText: String? = null
    ) {
        val prefs = preferencesRepository.preferencesFlow.first()

        // Completely bypass adult content checks for exempted social media platforms (TikTok, Instagram,
        // Facebook, YouTube, Snapchat, Reddit, Threads, Pinterest, and other non-X non-adult URLs).
        val sourceScope = contentProtectionEngine.classifyProtectionScope(
            rawUrl = sourceUrl,
            syncedDomains = prefs.syncedBlockedDomains,
            customDomains = prefs.customBlockedDomains
        )
        val downloadIsAdult = downloadUrl.isNotBlank() &&
            contentProtectionEngine.classifyProtectionScope(
                rawUrl = downloadUrl,
                syncedDomains = prefs.syncedBlockedDomains,
                customDomains = prefs.customBlockedDomains
            ) == ContentProtectionEngine.ProtectionScope.ADULT_WEBSITE
        val downloadIsX = downloadUrl.isNotBlank() &&
            contentProtectionEngine.classifyProtectionScope(
                rawUrl = downloadUrl,
                syncedDomains = prefs.syncedBlockedDomains,
                customDomains = prefs.customBlockedDomains
            ) == ContentProtectionEngine.ProtectionScope.X_TWITTER

        if (sourceScope != ContentProtectionEngine.ProtectionScope.ADULT_WEBSITE &&
            sourceScope != ContentProtectionEngine.ProtectionScope.X_TWITTER &&
            sourceScope != ContentProtectionEngine.ProtectionScope.SHORTENER_NEEDS_RESOLUTION &&
            !downloadIsAdult &&
            !downloadIsX
        ) {
            return
        }

        val cached = verifiedReports[sourceUrl] ?: verifiedReports[downloadUrl]
        if (cached != null && !cached.canDownload) {
            throw ContentBlockedException(cached)
        }

        for (candidateUrl in listOf(sourceUrl, downloadUrl).filter { it.isNotBlank() }.distinct()) {
            when (val urlCheck = contentProtectionEngine.preCheckUrlBeforeExtraction(candidateUrl, prefs)) {
                is UrlSafetyInspector.InspectionResult.BlockedAdultUrl -> {
                    val blockedReport = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = 0.99f,
                        blockReasonArabic = "تم منع التحميل: الرابط أو وجهته النهائية ضمن المواقع غير اللائقة (${urlCheck.matchedDomain ?: ""}).",
                        blockReasonEnglish = "Download blocked: Adult domain or redirect (${urlCheck.matchedDomain ?: urlCheck.reason}).",
                        triggeredSources = setOf(DetectionSource.DOMAIN_BLOCKLIST),
                        resolvedFinalUrl = urlCheck.blockedUrl
                    )
                    verifiedReports[sourceUrl] = blockedReport
                    throw ContentBlockedException(blockedReport)
                }
                is UrlSafetyInspector.InspectionResult.VerificationFailedNetwork -> {
                    val failReport = ProtectionReport(
                        classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                        confidenceScore = 1.0f,
                        blockReasonArabic = "تم منع التحميل احترازياً لتعذر التحقق من الرابط المختصر.",
                        blockReasonEnglish = "Download blocked safely: Unable to verify shortened URL destination.",
                        triggeredSources = setOf(DetectionSource.NETWORK_FAIL_CLOSED),
                        resolvedFinalUrl = candidateUrl,
                        isFailClosedNetworkBlock = true
                    )
                    verifiedReports[sourceUrl] = failReport
                    throw ContentBlockedException(failReport)
                }
                is UrlSafetyInspector.InspectionResult.Clean -> Unit
            }
        }

        // Only block on unambiguous explicit pornographic metadata (never raw opaque CDN URLs or weak SUSPICIOUS terms)
        val textCheck = textModerationAnalyzer.analyzeTexts(title, author, description, captionText)
        if (textCheck.classification == ContentSafetyClassification.EXPLICIT_BLOCKED) {
            val blockedReport = ProtectionReport(
                classification = textCheck.classification,
                confidenceScore = textCheck.confidence,
                blockReasonArabic = "تم منع التحميل لاكتشاف كلمات أو عبارات إباحية محظورة.",
                blockReasonEnglish = "Download blocked: Explicit keywords detected in media metadata.",
                triggeredSources = setOf(DetectionSource.TEXT_KEYWORD),
                matchedTerms = textCheck.matchedTerms
            )
            verifiedReports[sourceUrl] = blockedReport
            throw ContentBlockedException(blockedReport)
        }
    }

    suspend fun enqueueDownload(
        video: ExtractedVideo,
        format: MediaFormatOption,
        customTitle: String? = null,
        folderName: String? = null
    ): Long {
        val finalTitle = customTitle?.trim()?.takeIf { it.isNotBlank() } ?: video.title
        assertAllowedForDownload(
            sourceUrl = video.sourceUrl,
            downloadUrl = format.downloadUrl,
            title = finalTitle,
            author = video.author,
            description = video.description,
            captionText = video.captionText
        )
        val prefs = preferencesRepository.preferencesFlow.first()
        val finalFolder = folderName?.trim()?.takeIf { it.isNotBlank() }
            ?: prefs.downloadFolderName.ifBlank { DownloadStorageHelper.VIDOX_FOLDER_NAME }

        val record = DownloadRecordEntity(
            sourceUrl = video.sourceUrl,
            downloadUrl = format.downloadUrl,
            platformName = video.platform.name,
            title = finalTitle,
            author = video.author,
            thumbnailUrl = video.thumbnailUrl,
            qualityBadge = format.qualityBadge,
            extension = format.extension,
            mediaType = format.mediaType.name,
            isAudioOnly = format.isAudioOnly,
            extractAudioFromVideo = false,
            requiresAudioMerge = format.requiresAudioMerge,
            audioDownloadUrl = format.audioDownloadUrl,
            audioExtension = format.audioExtension,
            targetResolutionHeight = com.example.domain.model.QualityUtils.resolvedHeightFor(format).takeIf { it > 0 },
            totalBytes = format.estimatedSizeBytes ?: 0L,
            status = DownloadStatus.QUEUED.name,
            folderName = finalFolder,
            durationSeconds = video.durationSeconds
        )
        val recordId = dao.insert(record)
        scheduleQueuedDownloads()
        return recordId
    }

    suspend fun enqueueAudioOnlyDownload(
        video: ExtractedVideo,
        customTitle: String? = null,
        folderName: String? = null,
        selectedAudioOption: AudioDownloadOption? = null
    ): Long? {
        val finalTitle = customTitle?.trim()?.takeIf { it.isNotBlank() } ?: video.title
        val prefs = preferencesRepository.preferencesFlow.first()
        val finalFolder = folderName?.trim()?.takeIf { it.isNotBlank() }
            ?: prefs.downloadFolderName.ifBlank { DownloadStorageHelper.VIDOX_FOLDER_NAME }

        val directAudio = selectedAudioOption?.directFormat
            ?: if (selectedAudioOption?.isExtractedFromVideo == true) {
                null
            } else {
                video.formats.firstOrNull { it.isAudioOnly || it.mediaType == MediaType.AUDIO }
            }

        val targetAudioUrl = directAudio?.downloadUrl
            ?: video.formats.filter { !it.isAudioOnly && it.mediaType == MediaType.VIDEO }.lastOrNull()?.downloadUrl
            ?: return null

        // Audio-only downloads MUST also obey content protection (never allow audio bypass on blocked videos)
        assertAllowedForDownload(
            sourceUrl = video.sourceUrl,
            downloadUrl = targetAudioUrl,
            title = finalTitle,
            author = video.author,
            description = video.description,
            captionText = video.captionText
        )

        val record = if (directAudio != null) {
            DownloadRecordEntity(
                sourceUrl = video.sourceUrl,
                downloadUrl = directAudio.downloadUrl,
                platformName = video.platform.name,
                title = finalTitle,
                author = video.author,
                thumbnailUrl = video.thumbnailUrl,
                qualityBadge = directAudio.qualityBadge,
                extension = directAudio.extension,
                mediaType = MediaType.AUDIO.name,
                isAudioOnly = true,
                extractAudioFromVideo = false,
                totalBytes = directAudio.estimatedSizeBytes ?: 0L,
                status = DownloadStatus.QUEUED.name,
                folderName = finalFolder,
                durationSeconds = video.durationSeconds
            )
        } else {
            val smallestMuxedVideo = video.formats
                .filter { !it.isAudioOnly && it.mediaType == MediaType.VIDEO && !it.requiresAudioMerge }
                .lastOrNull()
                ?: video.formats
                    .filter { !it.isAudioOnly && it.mediaType == MediaType.VIDEO }
                    .lastOrNull()
                ?: return null

            DownloadRecordEntity(
                sourceUrl = video.sourceUrl,
                downloadUrl = smallestMuxedVideo.downloadUrl,
                platformName = video.platform.name,
                title = finalTitle,
                author = video.author,
                thumbnailUrl = video.thumbnailUrl,
                qualityBadge = EXTRACTED_M4A_BADGE,
                extension = "m4a",
                mediaType = MediaType.AUDIO.name,
                isAudioOnly = true,
                extractAudioFromVideo = true,
                status = DownloadStatus.QUEUED.name,
                folderName = finalFolder,
                durationSeconds = video.durationSeconds
            )
        }

        val recordId = dao.insert(record)
        scheduleQueuedDownloads()
        return recordId
    }

    suspend fun enqueueCarouselItems(
        video: ExtractedVideo,
        items: List<CarouselMediaItem>,
        folderName: String? = null
    ): List<Long> {
        val prefs = preferencesRepository.preferencesFlow.first()
        val finalFolder = folderName?.trim()?.takeIf { it.isNotBlank() }
            ?: prefs.downloadFolderName.ifBlank { DownloadStorageHelper.VIDOX_FOLDER_NAME }
        val ids = mutableListOf<Long>()
        items.forEachIndexed { idx, item ->
            assertAllowedForDownload(
                sourceUrl = video.sourceUrl,
                downloadUrl = item.downloadUrl,
                title = video.title,
                author = video.author,
                description = video.description,
                captionText = video.captionText
            )
            val record = DownloadRecordEntity(
                sourceUrl = video.sourceUrl,
                downloadUrl = item.downloadUrl,
                platformName = video.platform.name,
                title = "${video.title.take(80)} (${idx + 1})",
                author = video.author,
                thumbnailUrl = item.thumbnailUrl ?: video.thumbnailUrl,
                qualityBadge = item.qualityBadge,
                extension = item.extension,
                mediaType = item.mediaType.name,
                isAudioOnly = item.mediaType == MediaType.AUDIO,
                extractAudioFromVideo = false,
                totalBytes = item.estimatedSizeBytes ?: 0L,
                status = DownloadStatus.QUEUED.name,
                folderName = finalFolder
            )
            ids.add(dao.insert(record))
        }
        scheduleQueuedDownloads()
        return ids
    }

    suspend fun scheduleQueuedDownloads() = queueMutex.withLock {
        val prefs = preferencesRepository.preferencesFlow.first()
        val maxConcurrent = prefs.maxConcurrentDownloads.coerceIn(1, 5)
        val pending = dao.getActiveOrQueued()
        val currentlyActive = pending.count {
            it.downloadStatus == DownloadStatus.DOWNLOADING && runningWorkerIds.contains(it.id)
        }
        val availableSlots = (maxConcurrent - currentlyActive).coerceAtLeast(0)
        if (availableSlots == 0) return@withLock

        val toStart = pending
            .filter { it.downloadStatus == DownloadStatus.QUEUED && !runningWorkerIds.contains(it.id) }
            .sortedBy { it.createdAt }
            .take(availableSlots)

        for (record in toStart) {
            if (!runningWorkerIds.contains(record.id) && dao.markDownloadingIfQueued(record.id) > 0) {
                enqueueWorkForRecord(record.id, prefs.wifiOnlyDownload)
            }
        }
    }

    private fun enqueueWorkForRecord(recordId: Long, wifiOnly: Boolean) {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val workRequest = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
                .setInputData(Data.Builder().putLong(MediaDownloadWorker.KEY_RECORD_ID, recordId).build())
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                MediaDownloadWorker.uniqueWorkName(recordId),
                ExistingWorkPolicy.REPLACE,
                workRequest
            )
        } catch (_: IllegalStateException) {
            // Fallback when WorkManager isn't initialized in isolated unit test contexts
            scope.launch {
                executeDownloadForWorker(recordId) {}
            }
        }
    }

    suspend fun executeDownloadForWorker(
        recordId: Long,
        onForegroundUpdate: suspend (Int) -> Unit
    ): ListenableWorker.Result {
        val record = dao.getById(recordId) ?: return ListenableWorker.Result.success()
        if (record.downloadStatus == DownloadStatus.PAUSED ||
            record.downloadStatus == DownloadStatus.CANCELLED ||
            record.downloadStatus == DownloadStatus.COMPLETED
        ) {
            return ListenableWorker.Result.success()
        }

        if (!runningWorkerIds.add(recordId)) {
            return ListenableWorker.Result.success()
        }
        if (record.downloadStatus == DownloadStatus.QUEUED) {
            dao.markDownloadingIfQueued(record.id)
        }
        val initialFraction = if (record.totalBytes > 0L && record.downloadedBytes > 0L) {
            (record.downloadedBytes.toFloat() / record.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

        _activeDownloads.update { current ->
            current + (
                record.id to ActiveDownloadState(
                    recordId = record.id,
                    title = record.title,
                    platform = record.platform,
                    thumbnailUrl = record.thumbnailUrl,
                    qualityBadge = record.qualityBadge,
                    mediaType = record.resolvedMediaType,
                    progressFraction = initialFraction,
                    downloadedBytes = record.downloadedBytes,
                    totalBytes = record.totalBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = null
                )
            )
        }

        val prefs = preferencesRepository.preferencesFlow.first()
        var lastDbSyncMs = 0L

        return try {
            assertAllowedForDownload(
                sourceUrl = record.sourceUrl,
                downloadUrl = record.downloadUrl,
                title = record.title,
                author = record.author
            )
            val success = try {
                executeDownloadAttempt(
                    record = record,
                    prefs = prefs,
                    downloadUrl = record.downloadUrl,
                    audioDownloadUrl = record.audioDownloadUrl,
                    audioExtension = record.audioExtension,
                    requiresAudioMerge = record.requiresAudioMerge,
                    existingPartialPath = record.partialFilePath,
                    onLastSyncUpdate = { lastDbSyncMs = it },
                    getLastSyncMs = { lastDbSyncMs },
                    onForegroundUpdate = onForegroundUpdate
                )
            } catch (e: Exception) {
                val is403 = e.message?.contains("(403)") == true
                val isYouTube = record.platform == SocialPlatform.YOUTUBE ||
                    YouTubeExtractor.isYouTubeStreamUrl(record.downloadUrl)
                if (!is403 || !isYouTube || e is CancellationException) {
                    throw e
                }
                val refreshed = refreshYouTubeFormatForRetry(record) ?: throw e
                assertAllowedForDownload(
                    sourceUrl = record.sourceUrl,
                    downloadUrl = refreshed.downloadUrl,
                    title = record.title,
                    author = record.author
                )
                mediaDownloader.deletePartialFile(record.partialFilePath)
                dao.updateStreamUrls(
                    id = record.id,
                    downloadUrl = refreshed.downloadUrl,
                    audioDownloadUrl = refreshed.audioDownloadUrl,
                    audioExtension = refreshed.audioExtension,
                    requiresAudioMerge = refreshed.requiresAudioMerge
                )
                _activeDownloads.update { current ->
                    val existing = current[record.id] ?: return@update current
                    current + (
                        record.id to existing.copy(
                            progressFraction = 0f,
                            downloadedBytes = 0L,
                            speedBytesPerSec = 0L,
                            etaSeconds = null
                        )
                    )
                }
                lastDbSyncMs = 0L
                executeDownloadAttempt(
                    record = record,
                    prefs = prefs,
                    downloadUrl = refreshed.downloadUrl,
                    audioDownloadUrl = refreshed.audioDownloadUrl,
                    audioExtension = refreshed.audioExtension,
                    requiresAudioMerge = refreshed.requiresAudioMerge,
                    existingPartialPath = null,
                    onLastSyncUpdate = { lastDbSyncMs = it },
                    getLastSyncMs = { lastDbSyncMs },
                    onForegroundUpdate = onForegroundUpdate
                )
            }

            dao.updateCompletion(
                id = record.id,
                status = DownloadStatus.COMPLETED.name,
                fileUri = success.contentUri,
                fileSizeBytes = success.fileSizeBytes,
                contentHash = success.contentHash,
                errorMessage = null
            )
            notificationHelper.showResultNotification(record.id, record.title, success = true)
            ListenableWorker.Result.success()
        } catch (paused: MediaDownloader.DownloadPausedException) {
            dao.updateProgressState(
                id = record.id,
                status = DownloadStatus.PAUSED.name,
                downloadedBytes = paused.downloadedBytes,
                totalBytes = paused.totalBytes,
                partialFilePath = paused.partialFilePath,
                errorMessage = null
            )
            ListenableWorker.Result.success()
        } catch (_: CancellationException) {
            val latest = dao.getById(record.id)
            if (latest?.downloadStatus != DownloadStatus.PAUSED) {
                dao.updateStatus(record.id, DownloadStatus.CANCELLED.name, "تم إلغاء التحميل")
            }
            ListenableWorker.Result.success()
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "تعذر إتمام التحميل"
            dao.updateCompletion(
                id = record.id,
                status = DownloadStatus.FAILED.name,
                fileUri = null,
                fileSizeBytes = 0L,
                contentHash = null,
                errorMessage = msg
            )
            notificationHelper.showResultNotification(record.id, record.title, success = false, detailText = msg)
            ListenableWorker.Result.failure()
        } finally {
            runningWorkerIds.remove(record.id)
            _activeDownloads.update { it - record.id }
            scheduleQueuedDownloads()
        }
    }

    private suspend fun executeDownloadAttempt(
        record: DownloadRecordEntity,
        prefs: UserPreferences,
        downloadUrl: String,
        audioDownloadUrl: String?,
        audioExtension: String?,
        requiresAudioMerge: Boolean,
        existingPartialPath: String?,
        getLastSyncMs: () -> Long,
        onLastSyncUpdate: (Long) -> Unit,
        onForegroundUpdate: suspend (Int) -> Unit
    ): MediaDownloader.DownloadSuccess {
        return mediaDownloader.downloadMedia(
            recordId = record.id,
            url = downloadUrl,
            fileNamePrefix = record.title,
            extension = record.extension,
            mediaType = record.resolvedMediaType,
            folderName = record.folderName,
            customTreeUri = prefs.downloadTreeUri,
            extractAudioFromVideo = record.extractAudioFromVideo,
            existingPartialPath = existingPartialPath,
            requiresAudioMerge = requiresAudioMerge,
            audioUrl = audioDownloadUrl,
            audioExtension = audioExtension,
            onProgress = { downloaded, total, speed, eta, partialPath ->
                val fraction = if (total > 0L) {
                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                } else -1f

                _activeDownloads.update { current ->
                    val existing = current[record.id] ?: return@update current
                    current + (
                        record.id to existing.copy(
                            progressFraction = fraction,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            etaSeconds = eta
                        )
                    )
                }

                val now = System.currentTimeMillis()
                if (now - getLastSyncMs() >= 750L) {
                    onLastSyncUpdate(now)
                    dao.updateProgressState(
                        id = record.id,
                        status = DownloadStatus.DOWNLOADING.name,
                        downloadedBytes = downloaded,
                        totalBytes = total.coerceAtLeast(downloaded),
                        partialFilePath = partialPath,
                        errorMessage = null
                    )
                    onForegroundUpdate(if (fraction >= 0f) (fraction * 100).toInt() else -1)
                }
            }
        )
    }

    private suspend fun refreshYouTubeFormatForRetry(
        record: DownloadRecordEntity
    ): MediaFormatOption? {
        val failedClient = YouTubeExtractor.extractClientParamFromStreamUrl(record.downloadUrl)
        val excluded = setOfNotNull(failedClient)
        var refreshResult = extractorService.refreshYouTubeStream(
            sourceUrl = record.sourceUrl,
            excludedClients = excluded
        )
        if (refreshResult !is VideoExtractorService.ExtractionResult.Success && excluded.isNotEmpty()) {
            refreshResult = extractorService.refreshYouTubeStream(
                sourceUrl = record.sourceUrl,
                excludedClients = emptySet()
            )
        }
        val video = (refreshResult as? VideoExtractorService.ExtractionResult.Success)?.video ?: return null
        return selectMatchingRefreshedFormat(record, video.formats)
    }

    fun pauseDownload(recordId: Long) {
        mediaDownloader.pause(recordId)
        try {
            WorkManager.getInstance(context).cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(recordId))
        } catch (_: Exception) {
        }
        scope.launch {
            val existing = dao.getById(recordId)
            val active = _activeDownloads.value[recordId]
            dao.updateProgressState(
                id = recordId,
                status = DownloadStatus.PAUSED.name,
                downloadedBytes = active?.downloadedBytes ?: existing?.downloadedBytes ?: 0L,
                totalBytes = active?.totalBytes ?: existing?.totalBytes ?: 0L,
                partialFilePath = existing?.partialFilePath,
                errorMessage = null
            )
            _activeDownloads.update { it - recordId }
            scheduleQueuedDownloads()
        }
    }

    suspend fun resumeDownload(record: DownloadRecordEntity) {
        dao.updateProgressState(
            id = record.id,
            status = DownloadStatus.QUEUED.name,
            downloadedBytes = record.downloadedBytes,
            totalBytes = record.totalBytes,
            partialFilePath = record.partialFilePath,
            errorMessage = null
        )
        scheduleQueuedDownloads()
    }

    fun cancelDownload(recordId: Long) {
        mediaDownloader.cancel(recordId)
        try {
            WorkManager.getInstance(context).cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(recordId))
        } catch (_: Exception) {
        }
        scope.launch {
            val existing = dao.getById(recordId)
            mediaDownloader.deletePartialFile(existing?.partialFilePath)
            dao.updateStatus(recordId, DownloadStatus.CANCELLED.name, "تم إلغاء التحميل")
            _activeDownloads.update { it - recordId }
            scheduleQueuedDownloads()
        }
    }

    suspend fun retryDownload(record: DownloadRecordEntity) {
        if (record.downloadStatus == DownloadStatus.FAILED || record.downloadStatus == DownloadStatus.CANCELLED) {
            mediaDownloader.deletePartialFile(record.partialFilePath)
            dao.updateProgressState(
                id = record.id,
                status = DownloadStatus.QUEUED.name,
                downloadedBytes = 0L,
                totalBytes = record.totalBytes,
                partialFilePath = null,
                errorMessage = null
            )
        } else {
            dao.updateStatus(record.id, DownloadStatus.QUEUED.name, null)
        }
        scheduleQueuedDownloads()
    }

    suspend fun renameRecord(id: Long, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotBlank()) {
            dao.rename(id, cleaned)
        }
    }

    suspend fun toggleFavorite(record: DownloadRecordEntity) {
        dao.setFavorite(record.id, !record.isFavorite)
    }

    data class VaultBatchResult(
        val succeededCount: Int,
        val failedCount: Int,
        val firstErrorMessage: String? = null
    )

    suspend fun setPrivateVault(ids: List<Long>, isPrivate: Boolean): VaultBatchResult {
        var succeeded = 0
        var failed = 0
        var firstError: String? = null
        for (id in ids) {
            val record = dao.getById(id) ?: continue
            try {
                val customTreeUri = if (!isPrivate) preferencesRepository.preferencesFlow.first().downloadTreeUri else null
                val transfer = if (isPrivate) {
                    SecureVaultHelper.moveToSecureVault(context, record)
                } else {
                    SecureVaultHelper.restoreFromSecureVault(context, record, customTreeUri = customTreeUri)
                }
                dao.updateVaultTransferState(
                    id = record.id,
                    isPrivate = isPrivate,
                    fileUri = transfer.newFileUri,
                    fileSizeBytes = transfer.fileSizeBytes,
                    contentHash = transfer.contentHash
                )
                succeeded++
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                failed++
                if (firstError == null) {
                    firstError = e.localizedMessage ?: "تعذر نقل الملف."
                }
            }
        }
        return VaultBatchResult(
            succeededCount = succeeded,
            failedCount = failed,
            firstErrorMessage = firstError
        )
    }

    suspend fun moveToFolder(ids: List<Long>, folderName: String) {
        val clean = folderName.trim().ifBlank { DownloadStorageHelper.VIDOX_FOLDER_NAME }
        ids.forEach { dao.moveToFolder(it, clean) }
    }

    suspend fun moveToTrash(ids: List<Long>) {
        val now = System.currentTimeMillis()
        ids.forEach { dao.setTrashed(it, true, now) }
    }

    suspend fun restoreFromTrash(ids: List<Long>) {
        ids.forEach { dao.setTrashed(it, false, null) }
    }

    suspend fun deleteForever(records: List<DownloadRecordEntity>, deleteLocalFile: Boolean = true) {
        records.forEach { record ->
            if (record.downloadStatus == DownloadStatus.DOWNLOADING || record.downloadStatus == DownloadStatus.QUEUED) {
                cancelDownload(record.id)
            }
            mediaDownloader.deletePartialFile(record.partialFilePath)
            if (deleteLocalFile) {
                SecureVaultHelper.deletePhysicalMedia(context, record)
            }
        }
        dao.deleteByIds(records.map { it.id })
    }

    suspend fun deleteRecord(record: DownloadRecordEntity, deleteLocalFile: Boolean = true) {
        deleteForever(listOf(record), deleteLocalFile)
    }

    suspend fun updatePlaybackPosition(id: Long, positionMs: Long) {
        dao.updatePlaybackPosition(id, positionMs.coerceAtLeast(0L))
    }

    suspend fun clearHistory() {
        dao.clearCompletedAndFailed()
    }

    suspend fun deleteLinkHistory(id: Long) {
        linkHistoryDao.deleteById(id)
    }

    suspend fun clearLinkHistory() {
        linkHistoryDao.clearAll()
    }

    companion object {
        private const val EXTRACTED_M4A_BADGE = "M4A"

        internal fun selectMatchingRefreshedFormat(
            record: DownloadRecordEntity,
            formats: List<MediaFormatOption>
        ): MediaFormatOption? {
            if (formats.isEmpty()) return null
            val sameKind = formats.filter { it.isAudioOnly == record.isAudioOnly }
            val candidates = sameKind.ifEmpty { formats }

            val heightRegex = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
            val targetHeight = record.targetResolutionHeight
                ?: heightRegex.find(record.qualityBadge)?.groupValues?.getOrNull(1)?.toIntOrNull()

            return candidates.minByOrNull { option ->
                val extPenalty = if (option.extension.equals(record.extension, ignoreCase = true)) 0 else 1000
                val mergePenalty = if (!record.isAudioOnly && option.requiresAudioMerge != record.requiresAudioMerge) {
                    100
                } else {
                    0
                }
                val heightPenalty = if (!record.isAudioOnly && targetHeight != null) {
                    val optH = option.height
                        ?: heightRegex.find(option.qualityBadge)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (optH != null) kotlin.math.abs(optH - targetHeight) else 500
                } else {
                    0
                }
                extPenalty + mergePenalty + heightPenalty
            }
        }
    }
}
