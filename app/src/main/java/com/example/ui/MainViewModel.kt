package com.example.ui

import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PreferredQuality
import com.example.data.local.UserPreferences
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.domain.model.ActiveDownloadState
import com.example.domain.model.EXTRACTED_M4A_OPTION_ID
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.domain.model.buildAudioDownloadOptions
import com.example.protection.AdultDomainDatabase
import com.example.protection.ProtectionReport
import com.example.protection.ProtectionScanStage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(
    private val repository: DownloadRepository,
    private val preferencesRepository: PreferencesRepository,
    private val adultDomainDatabase: AdultDomainDatabase = AdultDomainDatabase(preferencesRepository),
    private val extractionRunner: suspend (
        String,
        Boolean,
        (ProtectionScanStage) -> Unit,
        (Float) -> Unit
    ) -> DownloadRepository.ProtectedExtractionResult = { raw, refresh, onStage, onProgress ->
        repository.extractAndProtectVideo(raw, refresh, onStage, onProgress)
    }
) : ViewModel() {

    private data class UiControlState(
        val urlInput: String = "",
        val detectedClipboardLink: DetectedClipboardLink? = null,
        val isExtractionPopupVisible: Boolean = false,
        val extractionState: ExtractionUiState = ExtractionUiState.Idle,
        val duplicatePrompt: DuplicateDownloadPrompt? = null,
        val downloadTabFilter: DownloadTabFilter = DownloadTabFilter.ACTIVE,
        val selectedDownloadIds: Set<Long> = emptySet(),
        val libraryCategory: LibraryCategory = LibraryCategory.ALL,
        val librarySortOrder: LibrarySortOrder = LibrarySortOrder.DATE_DESC,
        val libraryGridView: Boolean = false,
        val libraryOnlyDuplicates: Boolean = false,
        val libraryOnlyLargeFiles: Boolean = false,
        val librarySearchQuery: String = "",
        val selectedPlatformFilter: SocialPlatform? = null,
        val selectedFolderFilter: String? = null,
        val selectedLibraryIds: Set<Long> = emptySet(),
        val isVaultUnlocked: Boolean = false,
        val previewTarget: PreviewMediaTarget? = null,
        val previewPlaylist: List<PreviewMediaTarget> = emptyList(),
        val previewIndex: Int = -1,
        val isDownloadActionInProgress: Boolean = false,
        val snackbarMessage: String? = null,
        val isUnsupportedPlatformNoticeVisible: Boolean = false,
        val protectionScanStage: ProtectionScanStage = ProtectionScanStage.IDLE,
        val protectionScanProgress: Float = 0f,
        val isRefreshingBlocklist: Boolean = false,
        val blocklistSyncMessage: String? = null
    )

    private val controls = MutableStateFlow(UiControlState())
    private val cachedVaultPinHash = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val downloadActionLock = java.util.concurrent.atomic.AtomicBoolean(false)
    private val notifiedClipboardKeys = LinkedHashSet<String>()
    private var lastSubmittedDownloadKey: String? = null
    private var lastSubmittedDownloadAtMs: Long = 0L
    private var activeAnalysisJob: Job? = null
    private var activeSizeEnrichJob: Job? = null

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            repository.preferencesFlow.collect { prefs ->
                cachedVaultPinHash.set(prefs.vaultPinHash)
            }
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        controls,
        repository.activeDownloads,
        repository.allRecords,
        repository.linkHistory,
        repository.preferencesFlow
    ) { ctrl, active, records, history, prefs ->
        val detected = if (ctrl.urlInput.contains("http", ignoreCase = true) || ctrl.urlInput.contains(".")) {
            SocialPlatform.detectFromUrl(ctrl.urlInput).takeIf { it.isDownloadSupported }
        } else {
            null
        }
        MainUiState(
            urlInput = ctrl.urlInput,
            detectedPlatform = detected,
            detectedClipboardLink = ctrl.detectedClipboardLink,
            isExtractionPopupVisible = ctrl.isExtractionPopupVisible,
            extractionState = ctrl.extractionState,
            duplicatePrompt = ctrl.duplicatePrompt,
            activeDownloads = active,
            records = records,
            linkHistory = history,
            downloadTabFilter = ctrl.downloadTabFilter,
            selectedDownloadIds = ctrl.selectedDownloadIds,
            libraryCategory = ctrl.libraryCategory,
            librarySortOrder = ctrl.librarySortOrder,
            libraryGridView = ctrl.libraryGridView,
            libraryOnlyDuplicates = ctrl.libraryOnlyDuplicates,
            libraryOnlyLargeFiles = ctrl.libraryOnlyLargeFiles,
            librarySearchQuery = ctrl.librarySearchQuery,
            selectedPlatformFilter = ctrl.selectedPlatformFilter,
            selectedFolderFilter = ctrl.selectedFolderFilter,
            selectedLibraryIds = ctrl.selectedLibraryIds,
            isVaultUnlocked = ctrl.isVaultUnlocked,
            availableStorageBytes = queryAvailableStorageBytes(),
            preferences = prefs,
            previewTarget = ctrl.previewTarget,
            previewPlaylist = ctrl.previewPlaylist,
            previewIndex = ctrl.previewIndex,
            isDownloadActionInProgress = ctrl.isDownloadActionInProgress,
            snackbarMessage = ctrl.snackbarMessage,
            isUnsupportedPlatformNoticeVisible = ctrl.isUnsupportedPlatformNoticeVisible,
            protectionScanStage = ctrl.protectionScanStage,
            protectionScanProgress = ctrl.protectionScanProgress,
            isRefreshingBlocklist = ctrl.isRefreshingBlocklist,
            blocklistSyncMessage = ctrl.blocklistSyncMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    fun onUrlInputChange(newUrl: String) {
        if (ClipboardUrlValidator.extractYouTubeUrl(newUrl) != null) {
            controls.update { it.copy(urlInput = newUrl) }
            showUnsupportedPlatformNotice()
            return
        }
        if (newUrl.isBlank()) {
            cancelActiveAnalysis()
        }
        controls.update {
            val isBlank = newUrl.isBlank()
            it.copy(
                urlInput = newUrl,
                isUnsupportedPlatformNoticeVisible = false,
                isExtractionPopupVisible = if (isBlank) false else it.isExtractionPopupVisible,
                extractionState = if (isBlank) ExtractionUiState.Idle else it.extractionState
            )
        }
    }

    fun clearUrlInput() {
        cancelActiveAnalysis()
        controls.update {
            it.copy(
                urlInput = "",
                isUnsupportedPlatformNoticeVisible = false,
                isExtractionPopupVisible = false,
                extractionState = ExtractionUiState.Idle
            )
        }
    }

    private fun cancelActiveAnalysis() {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = null
        activeSizeEnrichJob?.cancel()
        activeSizeEnrichJob = null
    }

    fun onClipboardTextChecked(clipboardText: String?, forcePaste: Boolean = false) {
        val prefs = uiState.value.preferences
        val raw = clipboardText?.trim().orEmpty()
        if (raw.isBlank()) {
            if (forcePaste) showMsg(if (prefs.language.isArabic) "الحافظة فارغة حالياً" else "Clipboard is empty")
            return
        }

        val youtubeUrl = ClipboardUrlValidator.extractYouTubeUrl(raw)
        if (youtubeUrl != null) {
            val key = ClipboardUrlValidator.canonicalKey(youtubeUrl)
            if (forcePaste) {
                rememberNotifiedClipboardKey(key)
                showUnsupportedPlatformNotice(urlInput = youtubeUrl)
            } else if (key !in notifiedClipboardKeys) {
                rememberNotifiedClipboardKey(key)
                showUnsupportedPlatformNotice()
            }
            return
        }

        if (forcePaste) {
            val url = ClipboardUrlValidator.extractFirstValidUrl(raw, allowSchemeLessSupported = true)
            if (url == null) {
                showMsg(if (prefs.language.isArabic) "لا يوجد رابط صالح في الحافظة" else "No valid URL in clipboard")
                return
            }
            rememberNotifiedClipboardKey(ClipboardUrlValidator.canonicalKey(url))
            controls.update { it.copy(detectedClipboardLink = null, urlInput = url) }
            analyzeCurrentUrl()
            return
        }

        val validated = ClipboardUrlValidator.validateSupportedMediaUrl(raw) ?: return
        val currentInputKey = ClipboardUrlValidator.extractFirstValidUrl(controls.value.urlInput)
            ?.let(ClipboardUrlValidator::canonicalKey)
        if (validated.canonicalKey in notifiedClipboardKeys || validated.canonicalKey == currentInputKey) {
            return
        }

        rememberNotifiedClipboardKey(validated.canonicalKey)
        val label = ClipboardUrlValidator.notificationMessage(prefs.language.isArabic)
        controls.update {
            it.copy(
                detectedClipboardLink = DetectedClipboardLink(url = validated.url, platform = validated.platform),
                snackbarMessage = label
            )
        }
    }

    private fun rememberNotifiedClipboardKey(canonicalKey: String) {
        if (notifiedClipboardKeys.contains(canonicalKey)) return
        if (notifiedClipboardKeys.size >= MAX_REMEMBERED_CLIPBOARD_KEYS) {
            val iterator = notifiedClipboardKeys.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        notifiedClipboardKeys.add(canonicalKey)
    }

    fun acceptDetectedClipboardLink() {
        val detected = controls.value.detectedClipboardLink ?: return
        if (detected.platform == SocialPlatform.YOUTUBE || !detected.platform.isDownloadSupported) {
            showUnsupportedPlatformNotice(urlInput = detected.url)
            return
        }
        controls.update {
            it.copy(detectedClipboardLink = null, urlInput = detected.url)
        }
        analyzeCurrentUrl()
    }

    fun dismissDetectedClipboardLink() {
        controls.update { it.copy(detectedClipboardLink = null) }
    }

    fun dismissUnsupportedPlatformNotice() {
        controls.update { it.copy(isUnsupportedPlatformNoticeVisible = false) }
    }

    private fun showUnsupportedPlatformNotice(urlInput: String? = null) {
        cancelActiveAnalysis()
        controls.update {
            it.copy(
                urlInput = urlInput ?: it.urlInput,
                detectedClipboardLink = null,
                isExtractionPopupVisible = false,
                extractionState = ExtractionUiState.Idle,
                isUnsupportedPlatformNoticeVisible = true,
                snackbarMessage = null,
                protectionScanStage = ProtectionScanStage.IDLE,
                protectionScanProgress = 0f
            )
        }
    }

    fun onShareIntentUrl(sharedText: String) {
        val trimmed = sharedText.trim()
        if (trimmed.isBlank()) return
        if (ClipboardUrlValidator.extractYouTubeUrl(trimmed) != null) {
            controls.update { it.copy(urlInput = trimmed) }
            showUnsupportedPlatformNotice()
            return
        }
        ClipboardUrlValidator.extractFirstValidUrl(trimmed)?.let {
            rememberNotifiedClipboardKey(ClipboardUrlValidator.canonicalKey(it))
        }
        controls.update {
            it.copy(
                detectedClipboardLink = null,
                urlInput = trimmed,
                snackbarMessage = if (uiState.value.preferences.language.isArabic) {
                    "تم استلام الرابط، جاري الاستخراج..."
                } else {
                    "Link received, extracting..."
                }
            )
        }
        analyzeCurrentUrl()
    }

    fun retryCurrentUrlAnalysis() {
        analyzeCurrentUrl(forceRefresh = true)
    }

    fun analyzeCurrentUrl() {
        analyzeCurrentUrl(forceRefresh = false)
    }

    private fun analyzeCurrentUrl(forceRefresh: Boolean) {
        val raw = controls.value.urlInput.trim()
        val prefs = uiState.value.preferences
        if (raw.isBlank()) {
            cancelActiveAnalysis()
            controls.update {
                it.copy(
                    isExtractionPopupVisible = true,
                    extractionState = ExtractionUiState.Error(
                        if (prefs.language.isArabic) "يرجى إدخال أو لصق الرابط أولاً." else "Please paste a URL first."
                    )
                )
            }
            return
        }

        if (ClipboardUrlValidator.extractYouTubeUrl(raw) != null) {
            showUnsupportedPlatformNotice()
            return
        }

        // Cancel any previous in-flight analysis or background size probe so stale results never overwrite fresh ones
        cancelActiveAnalysis()

        activeAnalysisJob = viewModelScope.launch {
            controls.update {
                it.copy(
                    isExtractionPopupVisible = true,
                    extractionState = ExtractionUiState.Loading,
                    protectionScanStage = ProtectionScanStage.CHECKING_URL,
                    protectionScanProgress = 0.05f
                )
            }
            when (
                val result = extractionRunner(
                    raw,
                    forceRefresh,
                    { stage ->
                        controls.update { it.copy(protectionScanStage = stage) }
                    },
                    { progress ->
                        controls.update {
                            val clamped = progress.coerceIn(0f, 1f)
                            it.copy(protectionScanProgress = maxOf(it.protectionScanProgress, clamped))
                        }
                    }
                )
            ) {
                is DownloadRepository.ProtectedExtractionResult.Success -> {
                    val v = result.video
                    val recommended = pickDefaultFormatId(v.formats, prefs.preferredQuality, prefs.preferredMaxSizeMb)
                    val defaultAudioId = buildAudioDownloadOptions(v).firstOrNull()?.id ?: EXTRACTED_M4A_OPTION_ID
                    controls.update {
                        it.copy(
                            protectionScanStage = ProtectionScanStage.COMPLETED,
                            protectionScanProgress = 1f,
                            extractionState = ExtractionUiState.Ready(
                                video = v,
                                selectedFormatId = recommended,
                                recommendedFormatId = recommended,
                                selectedAudioFormatId = defaultAudioId,
                                customFileName = v.title,
                                customFolder = prefs.saveSubfolder,
                                selectedCarouselIds = v.carouselItems.map { item -> item.id }.toSet(),
                                availableStorageBytes = queryAvailableStorageBytes(),
                                protectionReport = result.report
                            )
                        )
                    }
                    // Show extraction results immediately, then probe missing file sizes asynchronously
                    val hasMissingSize = v.formats.any { fmt ->
                        (fmt.estimatedSizeBytes == null || fmt.estimatedSizeBytes <= 0L) ||
                            (fmt.requiresAudioMerge && !fmt.audioDownloadUrl.isNullOrBlank() && (fmt.audioSizeBytes ?: 0L) <= 0L)
                    }
                    if (hasMissingSize) {
                        activeSizeEnrichJob = viewModelScope.launch {
                            val enriched = repository.enrichMissingSizes(v)
                            if (enriched != v) {
                                controls.update { curr ->
                                    val ready = curr.extractionState as? ExtractionUiState.Ready
                                    if (ready != null && ready.video.sourceUrl == v.sourceUrl) {
                                        curr.copy(extractionState = ready.copy(video = enriched))
                                    } else {
                                        curr
                                    }
                                }
                            }
                        }
                    }
                }
                is DownloadRepository.ProtectedExtractionResult.Blocked -> {
                    controls.update {
                        it.copy(
                            protectionScanStage = ProtectionScanStage.BLOCKED,
                            protectionScanProgress = 1f,
                            previewTarget = null,
                            duplicatePrompt = null,
                            snackbarMessage = null,
                            extractionState = ExtractionUiState.Blocked(
                                report = result.report,
                                sourceUrl = raw
                            )
                        )
                    }
                }
                is DownloadRepository.ProtectedExtractionResult.Error -> {
                    controls.update {
                        it.copy(
                            protectionScanStage = ProtectionScanStage.IDLE,
                            protectionScanProgress = 0f,
                            extractionState = ExtractionUiState.Error(result.message, result.suggestion)
                        )
                    }
                }
            }
        }
    }

    fun openExtractionPopup() {
        controls.update { ctrl ->
            if (ctrl.extractionState is ExtractionUiState.Idle) ctrl
            else ctrl.copy(isExtractionPopupVisible = true)
        }
    }

    fun dismissExtractionPopup() {
        controls.update { it.copy(isExtractionPopupVisible = false) }
    }

    fun reExtractUrl(url: String) {
        controls.update { it.copy(urlInput = url) }
        analyzeCurrentUrl()
    }

    fun selectFormat(formatId: String) {
        controls.update { ctrl ->
            val ready = ctrl.extractionState as? ExtractionUiState.Ready ?: return@update ctrl
            ctrl.copy(extractionState = ready.copy(selectedFormatId = formatId))
        }
    }

    fun selectAudioFormat(audioFormatId: String) {
        controls.update { ctrl ->
            val ready = ctrl.extractionState as? ExtractionUiState.Ready ?: return@update ctrl
            ctrl.copy(extractionState = ready.copy(selectedAudioFormatId = audioFormatId))
        }
    }

    fun onCustomFileNameChange(name: String) {
        controls.update { ctrl ->
            val ready = ctrl.extractionState as? ExtractionUiState.Ready ?: return@update ctrl
            ctrl.copy(extractionState = ready.copy(customFileName = name))
        }
    }

    fun onCustomFolderChange(folder: String) {
        controls.update { ctrl ->
            val ready = ctrl.extractionState as? ExtractionUiState.Ready ?: return@update ctrl
            ctrl.copy(extractionState = ready.copy(customFolder = folder))
        }
    }

    fun toggleCarouselItem(itemId: String) {
        controls.update { ctrl ->
            val ready = ctrl.extractionState as? ExtractionUiState.Ready ?: return@update ctrl
            val updated = if (ready.selectedCarouselIds.contains(itemId)) {
                ready.selectedCarouselIds - itemId
            } else {
                ready.selectedCarouselIds + itemId
            }
            ctrl.copy(extractionState = ready.copy(selectedCarouselIds = updated))
        }
    }

    fun startSelectedDownload() {
        val ready = controls.value.extractionState as? ExtractionUiState.Ready ?: return
        if (!ready.protectionReport.canDownload) {
            handleBlockedReport(ready.protectionReport, ready.video.sourceUrl)
            return
        }
        val format = ready.video.formats.firstOrNull { it.id == ready.selectedFormatId }
        if (format == null) {
            showMsg(
                if (uiState.value.preferences.language.isArabic) {
                    "الدقة المختارة غير متاحة لهذا الفيديو."
                } else {
                    "The selected quality is unavailable for this video."
                }
            )
            return
        }
        val dedupKey = "video|${ready.video.sourceUrl}|${format.id}|${format.qualityBadge}"
        if (!tryAcquireDownloadAction(dedupKey)) return

        // Close extraction sheet immediately after the user taps Download
        controls.update {
            it.copy(
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }

        viewModelScope.launch {
            try {
                val existing = repository.findDuplicate(ready.video.sourceUrl, format.qualityBadge)
                if (existing != null) {
                    controls.update {
                        it.copy(
                            duplicatePrompt = DuplicateDownloadPrompt(
                                video = ready.video,
                                format = format,
                                isAudioOnlyAction = false,
                                customTitle = ready.customFileName,
                                folderName = ready.customFolder,
                                existingRecord = existing
                            )
                        )
                    }
                } else {
                    repository.enqueueDownload(ready.video, format, ready.customFileName, ready.customFolder)
                    showMsg(if (uiState.value.preferences.language.isArabic) "تمت إضافة التحميل إلى القائمة" else "Download added to queue")
                }
            } catch (blocked: DownloadRepository.ContentBlockedException) {
                handleBlockedReport(blocked.report, ready.video.sourceUrl)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    fun startAudioOnlyDownload() {
        val ready = controls.value.extractionState as? ExtractionUiState.Ready ?: return
        if (!ready.protectionReport.canDownload) {
            handleBlockedReport(ready.protectionReport, ready.video.sourceUrl)
            return
        }
        val dedupKey = "audio|${ready.video.sourceUrl}|${ready.selectedAudioFormatId}"
        if (!tryAcquireDownloadAction(dedupKey)) return

        controls.update {
            it.copy(
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }

        viewModelScope.launch {
            try {
                val audioOptions = buildAudioDownloadOptions(ready.video)
                val selectedAudioOption = audioOptions.firstOrNull { it.id == ready.selectedAudioFormatId }
                    ?: audioOptions.firstOrNull()
                val badge = selectedAudioOption?.formatLabel ?: "M4A"
                val existing = repository.findDuplicate(ready.video.sourceUrl, badge)
                if (existing != null) {
                    controls.update {
                        it.copy(
                            duplicatePrompt = DuplicateDownloadPrompt(
                                video = ready.video,
                                format = selectedAudioOption?.directFormat,
                                isAudioOnlyAction = true,
                                customTitle = ready.customFileName,
                                folderName = ready.customFolder,
                                existingRecord = existing,
                                selectedAudioOption = selectedAudioOption
                            )
                        )
                    }
                } else {
                    val id = repository.enqueueAudioOnlyDownload(
                        video = ready.video,
                        customTitle = ready.customFileName,
                        folderName = ready.customFolder,
                        selectedAudioOption = selectedAudioOption
                    )
                    showMsg(
                        if (id != null) {
                            if (uiState.value.preferences.language.isArabic) "بدأ تحميل الصوت فقط" else "Audio download started"
                        } else {
                            if (uiState.value.preferences.language.isArabic) "لا يتوفر مسار صوتي لهذا الرابط" else "No audio track available"
                        }
                    )
                }
            } catch (blocked: DownloadRepository.ContentBlockedException) {
                handleBlockedReport(blocked.report, ready.video.sourceUrl)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    fun startCarouselDownload() {
        val ready = controls.value.extractionState as? ExtractionUiState.Ready ?: return
        if (!ready.protectionReport.canDownload) {
            handleBlockedReport(ready.protectionReport, ready.video.sourceUrl)
            return
        }
        val selected = ready.video.carouselItems.filter { ready.selectedCarouselIds.contains(it.id) }
        if (selected.isEmpty()) return
        val dedupKey = "carousel|${ready.video.sourceUrl}|${selected.joinToString(",") { it.id }}"
        if (!tryAcquireDownloadAction(dedupKey)) return

        controls.update {
            it.copy(
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }

        viewModelScope.launch {
            try {
                repository.enqueueCarouselItems(ready.video, selected, ready.customFolder)
                showMsg(
                    if (uiState.value.preferences.language.isArabic) {
                        "تمت جدولة تحميل ${selected.size} عناصر"
                    } else {
                        "Queued ${selected.size} items"
                    }
                )
            } catch (blocked: DownloadRepository.ContentBlockedException) {
                handleBlockedReport(blocked.report, ready.video.sourceUrl)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    fun downloadAllBatchItems() {
        val batch = controls.value.extractionState as? ExtractionUiState.BatchReady ?: return
        val dedupKey = "batch_all|${batch.items.joinToString(",") { it.rawUrl }}"
        if (!tryAcquireDownloadAction(dedupKey)) return
        val prefs = uiState.value.preferences
        controls.update {
            it.copy(
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }
        viewModelScope.launch {
            try {
                var count = 0
                var blockedCount = 0
                batch.items.forEach { item ->
                    if (item.isBlockedByProtection) {
                        blockedCount++
                        return@forEach
                    }
                    val video = item.extracted ?: return@forEach
                    val fmtId = pickDefaultFormatId(video.formats, prefs.preferredQuality, prefs.preferredMaxSizeMb)
                    val fmt = video.formats.firstOrNull { it.id == fmtId } ?: video.formats.firstOrNull()
                    if (fmt != null) {
                        try {
                            repository.enqueueDownload(video, fmt, video.title, prefs.saveSubfolder)
                            count++
                        } catch (_: DownloadRepository.ContentBlockedException) {
                            blockedCount++
                        }
                    }
                }
                val msg = if (prefs.language.isArabic) {
                    if (blockedCount > 0) "تمت جدولة $count وحظر $blockedCount عناصر غير لائقة" else "تمت جدولة $count تحميلات"
                } else {
                    if (blockedCount > 0) "Queued $count, blocked $blockedCount inappropriate items" else "Queued $count downloads"
                }
                showMsg(msg)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    fun downloadSingleBatchItem(video: ExtractedVideo) {
        val batch = controls.value.extractionState as? ExtractionUiState.BatchReady
        val matchingItem = batch?.items?.firstOrNull { it.extracted?.sourceUrl == video.sourceUrl }
        if (matchingItem?.isBlockedByProtection == true) {
            matchingItem.protectionReport?.let { handleBlockedReport(it, video.sourceUrl) }
            return
        }
        val prefs = uiState.value.preferences
        val fmtId = pickDefaultFormatId(video.formats, prefs.preferredQuality, prefs.preferredMaxSizeMb)
        val fmt = video.formats.firstOrNull { it.id == fmtId } ?: video.formats.firstOrNull() ?: return
        val dedupKey = "batch_single|${video.sourceUrl}|${fmt.id}"
        if (!tryAcquireDownloadAction(dedupKey)) return
        controls.update {
            it.copy(
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }
        viewModelScope.launch {
            try {
                repository.enqueueDownload(video, fmt, video.title, prefs.saveSubfolder)
                showMsg(if (prefs.language.isArabic) "تمت إضافة التحميل" else "Added to downloads")
            } catch (blocked: DownloadRepository.ContentBlockedException) {
                handleBlockedReport(blocked.report, video.sourceUrl)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    fun confirmDuplicateDownloadAnyway() {
        val prompt = controls.value.duplicatePrompt ?: return
        val dedupKey = "dup_confirm|${prompt.video.sourceUrl}|${prompt.format?.id ?: "audio"}"
        if (!tryAcquireDownloadAction(dedupKey)) return
        controls.update {
            it.copy(
                duplicatePrompt = null,
                isExtractionPopupVisible = false,
                isDownloadActionInProgress = true
            )
        }
        viewModelScope.launch {
            try {
                if (prompt.isAudioOnlyAction) {
                    repository.enqueueAudioOnlyDownload(
                        video = prompt.video,
                        customTitle = prompt.customTitle,
                        folderName = prompt.folderName,
                        selectedAudioOption = prompt.selectedAudioOption
                    )
                } else if (prompt.format != null) {
                    repository.enqueueDownload(prompt.video, prompt.format, prompt.customTitle, prompt.folderName)
                }
            } catch (blocked: DownloadRepository.ContentBlockedException) {
                handleBlockedReport(blocked.report, prompt.video.sourceUrl)
            } finally {
                releaseDownloadAction()
            }
        }
    }

    private fun tryAcquireDownloadAction(dedupKey: String): Boolean {
        if (!downloadActionLock.compareAndSet(false, true)) return false
        val now = System.currentTimeMillis()
        if (dedupKey == lastSubmittedDownloadKey && (now - lastSubmittedDownloadAtMs) < DOWNLOAD_DEDUP_WINDOW_MS) {
            downloadActionLock.set(false)
            return false
        }
        lastSubmittedDownloadKey = dedupKey
        lastSubmittedDownloadAtMs = now
        return true
    }

    private fun releaseDownloadAction() {
        downloadActionLock.set(false)
        controls.update { it.copy(isDownloadActionInProgress = false) }
    }

    fun openDuplicateExistingRecord() {
        val prompt = controls.value.duplicatePrompt ?: return
        controls.update { it.copy(duplicatePrompt = null, previewTarget = PreviewMediaTarget.LocalRecord(prompt.existingRecord)) }
    }

    fun dismissDuplicatePrompt() {
        controls.update { it.copy(duplicatePrompt = null) }
    }

    fun previewExtractedVideo() {
        val ready = controls.value.extractionState as? ExtractionUiState.Ready ?: return
        if (!ready.protectionReport.canPreviewAndPlay) {
            handleBlockedReport(ready.protectionReport, ready.video.sourceUrl)
            return
        }
        val format = ready.video.formats.firstOrNull { it.id == ready.selectedFormatId }
            ?: ready.video.formats.firstOrNull()
            ?: return
        controls.update {
            it.copy(
                previewTarget = PreviewMediaTarget.ExtractedStream(
                    title = ready.customFileName.ifBlank { ready.video.title },
                    platform = ready.video.platform,
                    streamUrl = format.downloadUrl,
                    mediaType = format.mediaType,
                    thumbnailUrl = ready.video.thumbnailUrl
                )
            )
        }
    }

    private fun handleBlockedReport(report: ProtectionReport, sourceUrl: String) {
        controls.update {
            it.copy(
                previewTarget = null,
                duplicatePrompt = null,
                isExtractionPopupVisible = true,
                protectionScanStage = ProtectionScanStage.BLOCKED,
                protectionScanProgress = 1f,
                extractionState = ExtractionUiState.Blocked(report, sourceUrl),
                snackbarMessage = null
            )
        }
    }

    fun pauseDownload(recordId: Long) = repository.pauseDownload(recordId)
    fun resumeDownload(record: DownloadRecordEntity) {
        viewModelScope.launch { repository.resumeDownload(record) }
    }
    fun cancelDownload(recordId: Long) = repository.cancelDownload(recordId)
    fun retryDownload(record: DownloadRecordEntity) {
        viewModelScope.launch { repository.retryDownload(record) }
    }

    fun onDownloadTabChange(tab: DownloadTabFilter) {
        controls.update { it.copy(downloadTabFilter = tab, selectedDownloadIds = emptySet()) }
    }

    fun toggleDownloadSelection(id: Long) {
        controls.update { ctrl ->
            val next = if (ctrl.selectedDownloadIds.contains(id)) ctrl.selectedDownloadIds - id else ctrl.selectedDownloadIds + id
            ctrl.copy(selectedDownloadIds = next)
        }
    }

    fun clearDownloadSelection() {
        controls.update { it.copy(selectedDownloadIds = emptySet()) }
    }

    fun deleteSelectedDownloads() {
        val ids = controls.value.selectedDownloadIds.toList()
        if (ids.isEmpty()) return
        val targets = uiState.value.records.filter { it.id in ids }
        viewModelScope.launch {
            repository.deleteForever(targets, deleteLocalFile = true)
            controls.update { it.copy(selectedDownloadIds = emptySet()) }
        }
    }

    fun onLibraryCategoryChange(category: LibraryCategory) {
        controls.update {
            it.copy(
                libraryCategory = category,
                selectedLibraryIds = emptySet(),
                libraryOnlyLargeFiles = false,
                libraryOnlyDuplicates = false
            )
        }
    }

    fun onLibrarySortChange(sort: LibrarySortOrder) = controls.update { it.copy(librarySortOrder = sort) }
    fun toggleLibraryGridView() = controls.update { it.copy(libraryGridView = !it.libraryGridView) }
    fun toggleLibraryDuplicatesFilter() = controls.update { it.copy(libraryOnlyDuplicates = !it.libraryOnlyDuplicates) }
    fun toggleLibraryLargeFilesFilter() = controls.update { it.copy(libraryOnlyLargeFiles = !it.libraryOnlyLargeFiles) }
    fun onLibrarySearchChange(query: String) = controls.update { it.copy(librarySearchQuery = query) }
    fun onPlatformFilterChange(platform: SocialPlatform?) = controls.update { it.copy(selectedPlatformFilter = platform) }
    fun onFolderFilterChange(folder: String?) = controls.update { it.copy(selectedFolderFilter = folder) }

    fun toggleLibrarySelection(id: Long) {
        controls.update { ctrl ->
            val next = if (ctrl.selectedLibraryIds.contains(id)) ctrl.selectedLibraryIds - id else ctrl.selectedLibraryIds + id
            ctrl.copy(selectedLibraryIds = next)
        }
    }

    fun clearLibrarySelection() = controls.update { it.copy(selectedLibraryIds = emptySet()) }

    fun unlockVault() = controls.update { it.copy(isVaultUnlocked = true) }
    fun lockVault() = controls.update { it.copy(isVaultUnlocked = false) }
    fun isVaultUnlockedNow(): Boolean = controls.value.isVaultUnlocked
    fun hasVaultPinLoaded(): Boolean = !(uiState.value.preferences.vaultPinHash ?: cachedVaultPinHash.get()).isNullOrBlank()

    fun verifyVaultPin(pin: String): Boolean {
        val storedHash = uiState.value.preferences.vaultPinHash ?: cachedVaultPinHash.get()
        val ok = preferencesRepository.verifyPin(pin, storedHash)
        if (ok) controls.update { it.copy(isVaultUnlocked = true) }
        return ok
    }

    fun setVaultPin(pin: String?) {
        viewModelScope.launch {
            preferencesRepository.setVaultPin(pin)
            if (!pin.isNullOrBlank()) controls.update { it.copy(isVaultUnlocked = true) }
        }
    }

    fun toggleFavorite(record: DownloadRecordEntity) {
        viewModelScope.launch { repository.toggleFavorite(record) }
    }

    fun renameAndMoveRecord(id: Long, newTitle: String, newFolder: String) {
        viewModelScope.launch {
            repository.renameRecord(id, newTitle)
            repository.moveToFolder(listOf(id), newFolder)
        }
    }

    fun moveSelectedToFolder(folderName: String) {
        val ids = controls.value.selectedLibraryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.moveToFolder(ids, folderName)
            controls.update { it.copy(selectedLibraryIds = emptySet()) }
        }
    }

    fun moveSelectedPrivate(isPrivate: Boolean) {
        val ids = controls.value.selectedLibraryIds.toList()
        if (ids.isEmpty()) return
        val isArabic = uiState.value.preferences.language.isArabic
        if (!isPrivate && !controls.value.isVaultUnlocked) {
            showMsg(if (isArabic) "يرجى فتح المجلد الخاص أولاً" else "Please unlock Private Vault first")
            return
        }
        viewModelScope.launch {
            val result = repository.setPrivateVault(ids, isPrivate)
            controls.update { it.copy(selectedLibraryIds = emptySet()) }
            val msg = when {
                result.failedCount > 0 && result.succeededCount == 0 -> {
                    result.firstErrorMessage ?: if (isArabic) "تعذر نقل الملفات" else "Transfer failed"
                }
                result.failedCount > 0 -> {
                    if (isArabic) {
                        "نجح ${result.succeededCount} وفشل ${result.failedCount}: ${result.firstErrorMessage.orEmpty()}"
                    } else {
                        "Moved ${result.succeededCount}, failed ${result.failedCount}: ${result.firstErrorMessage.orEmpty()}"
                    }
                }
                isPrivate -> {
                    if (isArabic) {
                        "تم نقل ${result.succeededCount} ملفات إلى التخزين الخاص وإزالتها من المعرض"
                    } else {
                        "Secured ${result.succeededCount} file(s) in private storage & removed from Gallery"
                    }
                }
                else -> {
                    if (isArabic) {
                        "تمت استعادة ${result.succeededCount} ملفات إلى المعرض العام"
                    } else {
                        "Restored ${result.succeededCount} file(s) to public Gallery"
                    }
                }
            }
            showMsg(msg)
        }
    }

    fun moveRecordPrivate(record: DownloadRecordEntity, isPrivate: Boolean) {
        val isArabic = uiState.value.preferences.language.isArabic
        if (!isPrivate && !controls.value.isVaultUnlocked) {
            showMsg(if (isArabic) "يرجى فتح المجلد الخاص أولاً" else "Please unlock Private Vault first")
            return
        }
        viewModelScope.launch {
            val result = repository.setPrivateVault(listOf(record.id), isPrivate)
            if (result.failedCount > 0) {
                showMsg(result.firstErrorMessage ?: if (isArabic) "تعذر نقل الملف" else "Transfer failed")
            } else {
                showMsg(
                    if (isPrivate) {
                        if (isArabic) "تم نقل الملف إلى المجلد الخاص وإزالته من المعرض" else "Moved to Secure Folder & removed from Gallery"
                    } else {
                        if (isArabic) "تمت استعادة الملف إلى المعرض العام" else "Restored to public Gallery"
                    }
                )
            }
        }
    }

    fun moveSelectedToTrash() {
        val ids = controls.value.selectedLibraryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.moveToTrash(ids)
            controls.update { it.copy(selectedLibraryIds = emptySet()) }
        }
    }

    fun restoreSelectedFromTrash() {
        val ids = controls.value.selectedLibraryIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.restoreFromTrash(ids)
            controls.update { it.copy(selectedLibraryIds = emptySet()) }
        }
    }

    fun deleteSelectedForever() {
        val ids = controls.value.selectedLibraryIds
        val targets = uiState.value.records.filter { it.id in ids }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            repository.deleteForever(targets, deleteLocalFile = true)
            controls.update { it.copy(selectedLibraryIds = emptySet()) }
        }
    }

    fun emptyTrash() {
        val unlocked = controls.value.isVaultUnlocked
        val trashed = uiState.value.records.filter { it.isTrashed && (!it.isPrivate || unlocked) }
        if (trashed.isEmpty()) return
        viewModelScope.launch {
            repository.deleteForever(trashed, deleteLocalFile = true)
        }
    }

    fun deleteRecord(record: DownloadRecordEntity) {
        viewModelScope.launch {
            if (!record.isTrashed && record.downloadStatus == com.example.data.local.DownloadStatus.COMPLETED) {
                repository.moveToTrash(listOf(record.id))
                showMsg(if (uiState.value.preferences.language.isArabic) "تم النقل إلى سلة المحذوفات" else "Moved to Trash")
            } else {
                repository.deleteRecord(record, deleteLocalFile = true)
                showMsg(if (uiState.value.preferences.language.isArabic) "تم الحذف نهائياً" else "Deleted permanently")
            }
        }
    }

    fun openPreview(record: DownloadRecordEntity) {
        if (record.isPrivate && !controls.value.isVaultUnlocked) {
            val isArabic = uiState.value.preferences.language.isArabic
            showMsg(if (isArabic) "المجلد الخاص مقفل. تحقق بالرمز أو البصمة أولاً." else "Secure Folder is locked. Authenticate first.")
            return
        }
        val eligiblePlaylist = uiState.value.records.filter {
            !it.isTrashed &&
                it.downloadStatus == com.example.data.local.DownloadStatus.COMPLETED &&
                it.isPrivate == record.isPrivate &&
                (!it.isPrivate || controls.value.isVaultUnlocked) &&
                it.resolvedMediaType == record.resolvedMediaType
        }.sortedByDescending { it.createdAt }
        openPreviewWithPlaylist(record, eligiblePlaylist.ifEmpty { listOf(record) })
    }

    fun openPreviewWithPlaylist(record: DownloadRecordEntity, playlist: List<DownloadRecordEntity>) {
        if (record.isPrivate && !controls.value.isVaultUnlocked) {
            val isArabic = uiState.value.preferences.language.isArabic
            showMsg(if (isArabic) "المجلد الخاص مقفل. تحقق بالرمز أو البصمة أولاً." else "Secure Folder is locked. Authenticate first.")
            return
        }
        val playable = playlist.filter {
            !it.isTrashed &&
                it.downloadStatus == com.example.data.local.DownloadStatus.COMPLETED &&
                (!it.isPrivate || controls.value.isVaultUnlocked)
        }.ifEmpty { listOf(record) }
        val targets = playable.map { PreviewMediaTarget.LocalRecord(it) }
        val idx = playable.indexOfFirst { it.id == record.id }.takeIf { it >= 0 } ?: 0
        controls.update {
            it.copy(
                previewTarget = targets[idx],
                previewPlaylist = targets,
                previewIndex = idx
            )
        }
    }

    fun openCustomPreviewWithPlaylist(target: PreviewMediaTarget, playlist: List<PreviewMediaTarget>) {
        val safeList = playlist.ifEmpty { listOf(target) }
        val idx = safeList.indexOfFirst { it == target }.takeIf { it >= 0 } ?: 0
        controls.update {
            it.copy(
                previewTarget = safeList[idx],
                previewPlaylist = safeList,
                previewIndex = idx
            )
        }
    }

    fun openExternalVideo(
        uriString: String,
        title: String,
        mimeType: String? = null,
        hasPersistablePermission: Boolean = false
    ) {
        val target = PreviewMediaTarget.ExternalMedia(
            uriString = uriString,
            title = title,
            mimeType = mimeType,
            mediaType = MediaType.VIDEO,
            hasPersistablePermission = hasPersistablePermission
        )
        controls.update {
            it.copy(
                previewTarget = target,
                previewPlaylist = listOf(target),
                previewIndex = 0,
                isExtractionPopupVisible = false,
                isUnsupportedPlatformNoticeVisible = false
            )
        }
    }

    fun playPreviousMedia() {
        controls.update { ctrl ->
            if (ctrl.previewIndex <= 0 || ctrl.previewPlaylist.isEmpty()) return@update ctrl
            val prevIdx = ctrl.previewIndex - 1
            ctrl.copy(
                previewIndex = prevIdx,
                previewTarget = ctrl.previewPlaylist[prevIdx]
            )
        }
    }

    fun playNextMedia() {
        controls.update { ctrl ->
            if (ctrl.previewIndex < 0 || ctrl.previewIndex >= ctrl.previewPlaylist.lastIndex) return@update ctrl
            val nextIdx = ctrl.previewIndex + 1
            ctrl.copy(
                previewIndex = nextIdx,
                previewTarget = ctrl.previewPlaylist[nextIdx]
            )
        }
    }

    fun closePreview() = controls.update {
        it.copy(
            previewTarget = null,
            previewPlaylist = emptyList(),
            previewIndex = -1
        )
    }

    /**
     * Dismisses all app-level transient overlays when navigating to a different destination,
     * preserving active downloads, library records, and optional PiP/newly-requested extraction UI.
     */
    fun dismissTransientOverlaysForNavigation(
        preservePreview: Boolean = false,
        preserveExtractionPopup: Boolean = false
    ) {
        controls.update { ctrl ->
            ctrl.copy(
                isUnsupportedPlatformNoticeVisible = false,
                duplicatePrompt = null,
                isExtractionPopupVisible = if (preserveExtractionPopup) {
                    ctrl.isExtractionPopupVisible
                } else {
                    false
                },
                previewTarget = if (preservePreview) ctrl.previewTarget else null,
                previewPlaylist = if (preservePreview) ctrl.previewPlaylist else emptyList(),
                previewIndex = if (preservePreview) ctrl.previewIndex else -1
            )
        }
    }

    fun showSnackbarMessage(msg: String) = showMsg(msg)

    fun savePlaybackPosition(recordId: Long, positionMs: Long) {
        viewModelScope.launch { repository.updatePlaybackPosition(recordId, positionMs) }
    }

    fun clearLibraryHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            showMsg(if (uiState.value.preferences.language.isArabic) "تم مسح السجل" else "History cleared")
        }
    }

    fun deleteLinkHistory(id: Long) {
        viewModelScope.launch { repository.deleteLinkHistory(id) }
    }

    fun clearLinkHistory() {
        viewModelScope.launch { repository.clearLinkHistory() }
    }

    fun consumeSnackbar() = controls.update { it.copy(snackbarMessage = null) }

    // Settings updates
    fun setLanguage(language: AppLanguage) = viewModelScope.launch { preferencesRepository.setLanguage(language) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    fun setPreferredQuality(quality: PreferredQuality) = viewModelScope.launch { preferencesRepository.setPreferredQuality(quality) }
    fun setPreferredMaxSizeMb(maxMb: Int) = viewModelScope.launch { preferencesRepository.setPreferredMaxSizeMb(maxMb) }
    fun setSaveSubfolder(folder: String) = viewModelScope.launch { preferencesRepository.setSaveSubfolder(folder) }
    fun setDownloadTreeFolder(treeUri: String, folderName: String, displayPath: String) = viewModelScope.launch {
        preferencesRepository.setDownloadTreeFolder(treeUri, folderName, displayPath)
        val isArabic = uiState.value.preferences.language.isArabic
        showMsg(if (isArabic) "تم تحديد مجلد التحميل: $folderName" else "Download folder updated: $folderName")
    }
    fun resetDownloadFolder() = viewModelScope.launch {
        preferencesRepository.resetDownloadFolderToDefault()
        val isArabic = uiState.value.preferences.language.isArabic
        showMsg(if (isArabic) "تمت استعادة مجلد التحميل الافتراضي" else "Reset to default download folder")
    }
    fun setMaxConcurrentDownloads(count: Int) = viewModelScope.launch { preferencesRepository.setMaxConcurrentDownloads(count) }
    fun setWifiOnlyDownload(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setWifiOnlyDownload(enabled) }
    fun setNotificationsEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
    fun setAutoClipboardDetection(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setAutoClipboardDetection(enabled) }
    fun setDefaultPlaybackSpeed(speed: Float) = viewModelScope.launch { preferencesRepository.setDefaultPlaybackSpeed(speed) }
    fun setAutoEnterPip(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setAutoEnterPip(enabled) }
    fun setBackgroundAudioPlay(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setBackgroundAudioPlay(enabled) }
    fun setBiometricEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setBiometricEnabled(enabled) }

    // Inappropriate Content Protection Settings
    fun setContentProtectionEnabled(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setContentProtectionEnabled(enabled) }
    fun setBlockAdultWebsites(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setBlockAdultWebsites(enabled) }
    fun setDetectNudityScenes(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setDetectNudityScenes(enabled) }
    fun setDetectExplicitKeywords(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setDetectExplicitKeywords(enabled) }
    fun setAnalyzeTextAndAudio(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setAnalyzeTextAndAudio(enabled) }
    fun setScanEntireVideo(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setScanEntireVideo(enabled) }
    fun setBlocklistFeedUrl(url: String) = viewModelScope.launch { preferencesRepository.setBlocklistFeedUrl(url) }
    fun addCustomBlockedDomain(domain: String) {
        viewModelScope.launch {
            preferencesRepository.addCustomBlockedDomain(domain)
            val isArabic = uiState.value.preferences.language.isArabic
            showMsg(if (isArabic) "تمت إضافة النطاق إلى قائمة الحظر" else "Domain added to blocklist")
        }
    }

    fun refreshAdultBlocklist() {
        val prefs = uiState.value.preferences
        val isArabic = prefs.language.isArabic
        viewModelScope.launch {
            controls.update { it.copy(isRefreshingBlocklist = true, blocklistSyncMessage = null) }
            val result = adultDomainDatabase.refreshFromRemoteFeed(
                feedUrl = prefs.blocklistFeedUrl,
                currentVersion = prefs.blocklistVersion
            )
            val syncMsg = if (result.success) {
                if (isArabic) {
                    "تم تحديث قاعدة المواقع (الإصدار ${result.version} • ${result.domainCount} نطاق)"
                } else {
                    "Blocklist updated (v${result.version} • ${result.domainCount} domains)"
                }
            } else {
                if (isArabic) {
                    "تعذر تحديث القائمة: ${result.errorMessage ?: "خطأ في الشبكة"}"
                } else {
                    "Update failed: ${result.errorMessage ?: "Network error"}"
                }
            }
            controls.update {
                it.copy(
                    isRefreshingBlocklist = false,
                    blocklistSyncMessage = syncMsg,
                    snackbarMessage = syncMsg
                )
            }
        }
    }

    private fun showMsg(msg: String) {
        controls.update { it.copy(snackbarMessage = msg) }
    }

    private fun pickDefaultFormatId(
        formats: List<MediaFormatOption>,
        preferredQuality: PreferredQuality,
        maxSizeMb: Int
    ): String {
        val videoFormats = formats.filter { !it.isAudioOnly }
        val pool = if (preferredQuality == PreferredQuality.AUDIO_MP3) {
            formats.filter { it.isAudioOnly }.ifEmpty { videoFormats }
        } else {
            videoFormats.ifEmpty { formats }
        }
        val sizeFiltered = if (maxSizeMb > 0) {
            val limitBytes = maxSizeMb * 1024L * 1024L
            pool.filter { (it.estimatedSizeBytes ?: 0L) in 1L..limitBytes }.ifEmpty { pool }
        } else {
            pool
        }

        return when (preferredQuality) {
            PreferredQuality.HD_1080 -> sizeFiltered.firstOrNull {
                com.example.domain.model.QualityUtils.resolvedHeightFor(it) == 1080
            }?.id ?: sizeFiltered.first().id
            PreferredQuality.SD_720 -> sizeFiltered.firstOrNull {
                com.example.domain.model.QualityUtils.resolvedHeightFor(it) == 720 || it.qualityBadge.contains("720")
            }?.id ?: sizeFiltered.first().id
            PreferredQuality.SD_480 -> sizeFiltered.firstOrNull {
                com.example.domain.model.QualityUtils.resolvedHeightFor(it) == 480 || it.qualityBadge.contains("480")
            }?.id ?: sizeFiltered.first().id
            PreferredQuality.SD_360 -> sizeFiltered.firstOrNull {
                com.example.domain.model.QualityUtils.resolvedHeightFor(it) == 360 || it.qualityBadge.contains("360")
            }?.id ?: sizeFiltered.first().id
            PreferredQuality.AUTO_BEST, PreferredQuality.AUDIO_MP3 -> sizeFiltered.first().id
        }
    }

    private fun queryAvailableStorageBytes(): Long {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.availableBytes
        } catch (_: Exception) {
            0L
        }
    }

    class Factory(
        private val repository: DownloadRepository,
        private val preferencesRepository: PreferencesRepository,
        private val adultDomainDatabase: AdultDomainDatabase = AdultDomainDatabase(preferencesRepository)
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, preferencesRepository, adultDomainDatabase) as T
        }
    }

    companion object {
        private const val DOWNLOAD_DEDUP_WINDOW_MS = 1_500L
        private const val MAX_REMEMBERED_CLIPBOARD_KEYS = 50
    }
}
