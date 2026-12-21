package com.example.ui.components

import android.net.Uri
import androidx.annotation.OptIn as AndroidXOptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.local.UserPreferences
import com.example.data.network.DownloadStorageHelper
import com.example.domain.model.AudioDownloadOption
import com.example.domain.model.BatchExtractionItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import com.example.domain.model.buildAudioDownloadOptions
import com.example.player.StreamPlaybackHelper
import com.example.ui.ExtractionUiState
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens
import kotlinx.coroutines.delay

import com.example.protection.ContentSafetyClassification
import com.example.protection.DetectionSource
import com.example.protection.ProtectionReport
import com.example.protection.ProtectionScanStage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractionResultBottomSheet(
    extractionState: ExtractionUiState,
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSelectFormat: (String) -> Unit,
    onSelectAudioFormat: (String) -> Unit,
    onCustomFileNameChange: (String) -> Unit,
    onToggleCarouselItem: (String) -> Unit,
    onDownloadCarouselClick: () -> Unit,
    onDownloadVideoClick: () -> Unit,
    onDownloadAudioOnlyClick: () -> Unit,
    onDownloadAllBatch: () -> Unit,
    onDownloadSingleBatch: (ExtractedVideo) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onOpenFullscreenPreview: () -> Unit,
    scanStage: ProtectionScanStage = ProtectionScanStage.IDLE,
    scanProgress: Float = 0f,
    isDownloadActionInProgress: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val strings = LocalAppStrings.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = VidoxTokens.RadiusDialog, topEnd = VidoxTokens.RadiusDialog),
        modifier = Modifier.testTag("extraction_result_popup")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val isBlockedDisplay = extractionState is ExtractionUiState.Blocked ||
                (extractionState is ExtractionUiState.Ready &&
                    (!extractionState.protectionReport.canDownload || !extractionState.protectionReport.canPreviewAndPlay))

            if (!isBlockedDisplay) {
                // Popup Header Row with Platform / Title & Prominent Close Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (extractionState) {
                        is ExtractionUiState.Ready -> {
                            PlatformBadge(
                                platform = extractionState.video.platform,
                                modifier = Modifier.testTag("popup_platform_badge")
                            )
                        }
                        is ExtractionUiState.BatchReady -> {
                            Text(
                                text = if (strings.isArabic) "نتائج الروابط" else "Batch Results",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is ExtractionUiState.Loading -> {
                            Text(
                                text = if (strings.isArabic) "جاري التحليل..." else "Loading...",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is ExtractionUiState.Error, ExtractionUiState.Idle -> {
                            Text(
                                text = if (strings.isArabic) "تحميل" else "Download",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is ExtractionUiState.Blocked -> Unit
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_extraction_popup_button")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Close,
                            contentDescription = if (strings.isArabic) "إغلاق النافذة" else "Close Popup"
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = extractionState,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "extraction_popup_content"
            ) { state ->
                when (state) {
                    is ExtractionUiState.Loading -> PopupLoadingContent(
                        scanStage = scanStage,
                        scanProgress = scanProgress
                    )
                    is ExtractionUiState.Blocked -> PopupBlockedContent(onDismiss = onDismiss)
                    is ExtractionUiState.Error -> PopupErrorContent(
                        title = state.title,
                        message = state.message,
                        suggestion = state.suggestion,
                        onRetry = onRetry,
                        onDismiss = onDismiss
                    )
                    is ExtractionUiState.Ready -> {
                        if (!state.protectionReport.canDownload || !state.protectionReport.canPreviewAndPlay) {
                            PopupBlockedContent(onDismiss = onDismiss)
                        } else {
                            PopupReadyContent(
                                state = state,
                                preferences = preferences,
                                onSelectFormat = onSelectFormat,
                                onSelectAudioFormat = onSelectAudioFormat,
                                onCustomFileNameChange = onCustomFileNameChange,
                                onToggleCarouselItem = onToggleCarouselItem,
                                onDownloadCarouselClick = onDownloadCarouselClick,
                                onDownloadVideoClick = onDownloadVideoClick,
                                onDownloadAudioOnlyClick = onDownloadAudioOnlyClick,
                                onToggleWifiOnly = onToggleWifiOnly,
                                onOpenFullscreenPreview = onOpenFullscreenPreview,
                                isDownloadActionInProgress = isDownloadActionInProgress
                            )
                        }
                    }
                    is ExtractionUiState.BatchReady -> PopupBatchContent(
                        items = state.items,
                        isDownloadActionInProgress = isDownloadActionInProgress,
                        onDownloadAll = onDownloadAllBatch,
                        onDownloadSingle = onDownloadSingleBatch
                    )
                    ExtractionUiState.Idle -> Unit
                }
            }
        }
    }
}

@Composable
private fun PopupLoadingContent(
    scanStage: ProtectionScanStage = ProtectionScanStage.IDLE,
    scanProgress: Float = 0f
) {
    val strings = LocalAppStrings.current
    val stageTitle = when (scanStage) {
        ProtectionScanStage.CHECKING_URL ->
            if (strings.isArabic) "جاري فحص الرابط والمنصة..." else "Inspecting link & platform..."
        ProtectionScanStage.RESOLVING_SHORT_LINK ->
            if (strings.isArabic) "جاري فك الرابط المختصر بسرعة..." else "Resolving short link..."
        ProtectionScanStage.EXTRACTING_MEDIA ->
            if (strings.isArabic) "جاري استخراج الجودات المتاحة..." else "Extracting available qualities..."
        ProtectionScanStage.SCANNING_METADATA ->
            if (strings.isArabic) "جاري تحليل بيانات المحتوى..." else "Analyzing media metadata..."
        ProtectionScanStage.ANALYZING_AUDIO_TEXT ->
            if (strings.isArabic) "جاري فحص الصوت والنصوص..." else "Checking audio & captions..."
        ProtectionScanStage.SCANNING_THUMBNAIL ->
            if (strings.isArabic) "جاري فحص الصور المصغرة..." else "Scanning thumbnails & images..."
        ProtectionScanStage.SCANNING_VIDEO_FRAMES ->
            if (strings.isArabic) "جاري فحص كامل مدة الفيديو..." else "Scanning full video duration..."
        ProtectionScanStage.DEEP_SCAN_SUSPICIOUS ->
            if (strings.isArabic) "جاري تنفيذ فحص مكثف للمشاهد..." else "Running deep scene scan..."
        else ->
            if (strings.isArabic) "جاري فحص الرابط وجلب الجودات..." else "Analyzing link & fetching qualities..."
    }
    val clampedProgress = scanProgress.coerceIn(0f, 1f)
    val percentText = "${(clampedProgress * 100).toInt()}%"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("popup_loading_state"),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(38.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.5.dp
            )
            Text(
                text = stageTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (clampedProgress > 0f) {
                LinearProgressIndicator(
                    progress = { clampedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .testTag("protection_scan_progress_bar"),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
                Text(
                    text = percentText,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("protection_scan_progress_text")
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .testTag("protection_scan_progress_bar"),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            }
        }
    }
}

@Composable
private fun PopupBlockedContent(onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    ContentBlockedCard(
        isArabic = strings.isArabic,
        onOk = onDismiss
    )
}

@Composable
private fun PopupErrorContent(
    title: String? = null,
    message: String,
    suggestion: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isUnsupported = title == com.example.domain.model.YouTubeUrlPolicy.UNSUPPORTED_TITLE_EN ||
        title == com.example.domain.model.YouTubeUrlPolicy.UNSUPPORTED_TITLE_AR ||
        com.example.domain.model.YouTubeUrlPolicy.isUnsupportedYouTubeMessage(message)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("popup_error_state"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = VidoxIcons.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = when {
                        !title.isNullOrBlank() -> title
                        isUnsupported -> com.example.domain.model.YouTubeUrlPolicy.title(strings.isArabic)
                        strings.isArabic -> "تعذر استخراج الوسائط"
                        else -> "Extraction Failed"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("popup_error_title")
                )
            }
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
            if (!suggestion.isNullOrBlank()) {
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isUnsupported) {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("popup_retry_button")
                    ) {
                        Icon(VidoxIcons.Refresh, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconSm))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.retry)
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .then(if (isUnsupported) Modifier.fillMaxWidth() else Modifier)
                        .height(48.dp)
                ) {
                    Text(if (strings.isArabic) "إغلاق" else "Close")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopupReadyContent(
    state: ExtractionUiState.Ready,
    preferences: UserPreferences,
    onSelectFormat: (String) -> Unit,
    onSelectAudioFormat: (String) -> Unit,
    onCustomFileNameChange: (String) -> Unit,
    onToggleCarouselItem: (String) -> Unit,
    onDownloadCarouselClick: () -> Unit,
    onDownloadVideoClick: () -> Unit,
    onDownloadAudioOnlyClick: () -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onOpenFullscreenPreview: () -> Unit,
    isDownloadActionInProgress: Boolean = false
) {
    val strings = LocalAppStrings.current
    val video = state.video
    val primaryFormats = remember(video.formats) {
        QualityUtils.sortAndDeduplicateVideoFormats(video.formats.filter { !it.isAudioOnly })
    }
    val bestQualityFormatId = remember(primaryFormats) {
        QualityUtils.pickBestVideoFormat(primaryFormats)?.id
    }
    val selectedOption = remember(primaryFormats, state.selectedFormatId, video.formats) {
        primaryFormats.firstOrNull { it.id == state.selectedFormatId }
            ?: primaryFormats.firstOrNull()
            ?: video.formats.firstOrNull()
    }
    val audioOptions = remember(video) { buildAudioDownloadOptions(video) }
    val selectedAudioOption = remember(audioOptions, state.selectedAudioFormatId) {
        audioOptions.firstOrNull { it.id == state.selectedAudioFormatId } ?: audioOptions.firstOrNull()
    }

    var isInlinePlaying by remember(video.sourceUrl) { mutableStateOf(false) }

    val estimatedNeeded = selectedOption?.estimatedSizeBytes ?: 0L
    val lowStorage = state.availableStorageBytes > 0L && estimatedNeeded > state.availableStorageBytes
    val durationText = formatDuration(video.durationSeconds)
    val selectedSizeText = selectedOption?.estimatedSizeBytes
        ?.takeIf { it > 0L }
        ?.let { sz ->
            val prefix = if (selectedOption.isSizeEstimated) "~" else ""
            "$prefix${formatFileSize(sz)}"
        }
        ?: if (strings.isArabic) "غير معروف" else "Unknown"

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Interactive Video Preview (Thumbnail + Direct Inline Play inside Popup)
        PopupInlineVideoPreview(
            thumbnailUrl = video.thumbnailUrl,
            streamUrl = selectedOption?.downloadUrl ?: video.formats.firstOrNull()?.downloadUrl,
            title = video.title,
            mediaType = selectedOption?.mediaType ?: MediaType.VIDEO,
            durationText = durationText,
            qualityLabel = selectedOption?.qualityBadge ?: "MP4",
            isInlinePlaying = isInlinePlaying,
            onStartInlinePlay = { isInlinePlaying = true },
            onStopInlinePlay = { isInlinePlaying = false },
            onOpenFullscreen = {
                isInlinePlaying = false
                onOpenFullscreenPreview()
            }
        )

        // 2, 3, 4. Video Title, Author, Platform, Duration & File Info
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("popup_video_title")
            )
            Text(
                text = video.author,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InfoStatPill(
                    icon = VidoxIcons.Pending,
                    label = durationText ?: if (strings.isArabic) "غير محدد" else "N/A",
                    testTag = "popup_duration_pill"
                )
                InfoStatPill(
                    icon = VidoxIcons.Quality,
                    label = "${selectedOption?.extension?.uppercase() ?: "MP4"} • ${selectedOption?.qualityBadge ?: "HD"}",
                    testTag = "popup_format_info_pill"
                )
                InfoStatPill(
                    icon = VidoxIcons.Storage,
                    label = selectedSizeText,
                    testTag = "popup_file_size_pill"
                )
                if (preferences.contentProtectionEnabled) {
                    InfoStatPill(
                        icon = VidoxIcons.Verified,
                        label = if (strings.isArabic) "مفحوص ومآمن" else "Safety Verified",
                        testTag = "popup_safety_verified_pill"
                    )
                }
            }
        }

        if (lowStorage) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(VidoxIcons.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(
                        text = if (strings.isArabic) {
                            "تحذير: مساحة التخزين المتاحة قد لا تكفي لهذا الملف."
                        } else {
                            "Warning: Available device storage may be insufficient."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // Multi-item post carousel selector (if post has multiple photos/videos)
        if (video.isMultiItemPost) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (strings.isArabic) {
                        "منشور متعدد الوسائط (${video.carouselItems.size} عناصر)"
                    } else {
                        "Multi-item Post (${video.carouselItems.size} items)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(video.carouselItems, key = { it.id }) { item ->
                        val isSelected = state.selectedCarouselIds.contains(item.id)
                        Card(
                            modifier = Modifier
                                .size(width = 92.dp, height = 104.dp)
                                .clickable { onToggleCarouselItem(item.id) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = item.thumbnailUrl ?: video.thumbnailUrl,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleCarouselItem(item.id) },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onDownloadCarouselClick,
                    enabled = state.selectedCarouselIds.isNotEmpty() && !isDownloadActionInProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("popup_download_carousel_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("${strings.downloadSelectedItems} (${state.selectedCarouselIds.size})")
                }
            }
        }

        // 5, 6, 7. All Available Video Qualities with Accurate/Estimated Sizes & Selection
        if (primaryFormats.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (strings.isArabic) "الجودة" else "Quality",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${primaryFormats.size}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("popup_quality_count")
                    )
                }

                val listModifier = if (primaryFormats.size > 4) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 316.dp)
                        .verticalScroll(rememberScrollState())
                        .testTag("popup_quality_list_container")
                } else {
                    Modifier
                        .fillMaxWidth()
                        .testTag("popup_quality_list_container")
                }

                Column(
                    modifier = listModifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    primaryFormats.forEach { format ->
                        PopupQualityRow(
                            option = format,
                            selected = format.id == (selectedOption?.id ?: state.selectedFormatId),
                            isBestQuality = format.id == bestQualityFormatId,
                            onSelect = { onSelectFormat(format.id) }
                        )
                    }
                }
            }
        }

        // 8. Dedicated Download Video Button
        if (primaryFormats.isNotEmpty()) {
            val sizeSuffix = selectedOption?.estimatedSizeBytes?.takeIf { it > 0L }
                ?.let { sz ->
                    val prefix = if (selectedOption.isSizeEstimated) "~" else ""
                    " • $prefix${formatFileSize(sz)}"
                }.orEmpty()
            val actionLabel = if (selectedOption?.mediaType == MediaType.IMAGE) {
                if (strings.isArabic) "تحميل الصورة" else "Download Image"
            } else {
                strings.downloadVideo
            }
            Button(
                onClick = {
                    isInlinePlaying = false
                    onDownloadVideoClick()
                },
                enabled = !isDownloadActionInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("popup_download_video_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(VidoxIcons.Download, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconMd))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$actionLabel (${selectedOption?.qualityBadge ?: "MP4"}$sizeSuffix)",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        // 9 & 10. Available Audio Formats (MP3 / M4A) + Separate Audio Only Download Button
        if (selectedOption?.mediaType != MediaType.IMAGE && audioOptions.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (strings.isArabic) "الصوت" else "Audio",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    audioOptions.forEach { audioOpt ->
                        val isChosen = audioOpt.id == selectedAudioOption?.id
                        val sizeTag = audioOpt.estimatedSizeBytes?.takeIf { it > 0L }
                            ?.let { " • ${formatFileSize(it)}" }
                            ?: if (audioOpt.isExtractedFromVideo) {
                                if (strings.isArabic) " • استخراج مباشر" else " • Extract"
                            } else {
                                ""
                            }
                        FilterChip(
                            selected = isChosen,
                            onClick = { onSelectAudioFormat(audioOpt.id) },
                            label = {
                                Text(
                                    text = "${audioOpt.formatLabel}$sizeTag",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = VidoxIcons.Audio,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
                                selectedLabelColor = MaterialTheme.colorScheme.tertiary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.tertiary
                            ),
                            modifier = Modifier.testTag("popup_audio_format_${audioOpt.id}")
                        )
                    }
                }

                val audioBtnSuffix = selectedAudioOption?.let { opt ->
                    val sz = opt.estimatedSizeBytes?.takeIf { it > 0L }?.let { " • ${formatFileSize(it)}" }.orEmpty()
                    " (${opt.formatLabel}$sz)"
                }.orEmpty()

                OutlinedButton(
                    onClick = {
                        isInlinePlaying = false
                        onDownloadAudioOnlyClick()
                    },
                    enabled = !isDownloadActionInProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("popup_download_audio_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.3.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary)
                ) {
                    Icon(VidoxIcons.Audio, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconMd))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("${strings.downloadAudioOnly}$audioBtnSuffix", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // 11. Download Settings & Options (Original Filename, Auto VIDOX Storage Path, Wi-Fi Only)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.testTag("popup_download_options_section")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = VidoxIcons.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(VidoxTokens.IconSm)
                    )
                    Text(
                        text = if (strings.isArabic) "خيارات الحفظ" else "Save Options",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                OutlinedTextField(
                    value = state.customFileName,
                    onValueChange = onCustomFileNameChange,
                    label = {
                        Text(strings.renameBeforeDownload)
                    },
                    leadingIcon = {
                        Icon(VidoxIcons.Edit, contentDescription = null, modifier = Modifier.size(17.dp))
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("popup_rename_field")
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.testTag("popup_storage_path_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = preferences.downloadFolderDisplayPath,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FilterChip(
                        selected = preferences.wifiOnlyDownload,
                        onClick = { onToggleWifiOnly(!preferences.wifiOnlyDownload) },
                        label = {
                            Text(if (strings.isArabic) "Wi-Fi فقط" else "Wi-Fi Only")
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = VidoxIcons.Wifi,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("popup_wifi_only_chip")
                    )
                }
            }
        }
    }
}

@AndroidXOptIn(UnstableApi::class)
@Composable
private fun PopupInlineVideoPreview(
    thumbnailUrl: String?,
    streamUrl: String?,
    title: String,
    mediaType: MediaType,
    durationText: String?,
    qualityLabel: String,
    isInlinePlaying: Boolean,
    onStartInlinePlay: () -> Unit,
    onStopInlinePlay: () -> Unit,
    onOpenFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .testTag("popup_preview_container"),
            contentAlignment = Alignment.Center
        ) {
            if (!isInlinePlaying || mediaType == MediaType.IMAGE || streamUrl.isNullOrBlank()) {
                if (!thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x22000000), Color(0x88000000))
                            )
                        )
                )

                if (mediaType != MediaType.IMAGE && !streamUrl.isNullOrBlank()) {
                    Surface(
                        onClick = onStartInlinePlay,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .size(58.dp)
                            .testTag("popup_play_preview_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = VidoxIcons.Play,
                                contentDescription = strings.preview,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                } else {
                    Icon(
                        imageVector = VidoxIcons.Image,
                        contentDescription = title,
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(40.dp)
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = qualityLabel,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (!durationText.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.72f)
                    ) {
                        Text(
                            text = durationText,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            } else {
                InlineExoPlayerView(
                    streamUrl = streamUrl,
                    title = title,
                    onCloseInline = onStopInlinePlay,
                    onExpandFullscreen = onOpenFullscreen
                )
            }
        }
    }
}

@AndroidXOptIn(UnstableApi::class)
@Composable
private fun InlineExoPlayerView(
    streamUrl: String,
    title: String,
    onCloseInline: () -> Unit,
    onExpandFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var errorHttpCode by remember { mutableStateOf<Int?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }

    val exoPlayer = remember(streamUrl) {
        try {
            val uri = Uri.parse(streamUrl)
            StreamPlaybackHelper.buildExoPlayerForUri(context, uri).apply {
                val item = MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                    .build()
                setMediaItem(item)
                prepare()
                playWhenReady = true
            }
        } catch (_: Exception) {
            hasError = true
            isBuffering = false
            null
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) {
                        durMs = exoPlayer.duration.coerceAtLeast(0L)
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlayerError(error: PlaybackException) {
                    errorHttpCode = StreamPlaybackHelper.extractHttpResponseCode(error)
                    hasError = true
                    isBuffering = false
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (exoPlayer != null) {
            val rawDur = exoPlayer.duration
            val effectiveDur = if (rawDur > 0L && rawDur != C.TIME_UNSET) rawDur else durMs
            if (effectiveDur > 0L) durMs = effectiveDur
            posMs = computeSafePlaybackTiming(exoPlayer.currentPosition, effectiveDur).positionMs
            delay(300L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("popup_inline_player")
    ) {
        if (exoPlayer != null && !hasError) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = isPlaying
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    view.keepScreenOn = isPlaying
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && !hasError) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (hasError) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(VidoxIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(
                    text = when {
                        errorHttpCode == 403 && strings.isArabic ->
                            "رفض خادم الفيديو تشغيل المعاينة مباشرة (403)"
                        errorHttpCode == 403 ->
                            "Preview stream rejected by server (403)"
                        errorHttpCode != null && strings.isArabic ->
                            "تعذر تشغيل المعاينة المباشرة ($errorHttpCode)"
                        errorHttpCode != null ->
                            "Unable to play preview stream ($errorHttpCode)"
                        strings.isArabic -> "تعذر تشغيل المعاينة المباشرة"
                        else -> "Unable to play preview stream"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        // Inline control overlay bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.68f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        exoPlayer?.let { p -> if (p.isPlaying) p.pause() else p.play() }
                    },
                    modifier = Modifier.testTag("popup_inline_play_pause")
                ) {
                    Icon(
                        imageVector = if (isPlaying) VidoxIcons.Pause else VidoxIcons.Play,
                        contentDescription = if (isPlaying) strings.pause else if (strings.isArabic) "تشغيل" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                }

                IconButton(
                    onClick = {
                        isMuted = !isMuted
                        exoPlayer?.volume = if (isMuted) 0f else 1f
                    },
                    modifier = Modifier.testTag("popup_inline_mute")
                ) {
                    Icon(
                        imageVector = if (isMuted) VidoxIcons.VolumeOff else VidoxIcons.VolumeUp,
                        contentDescription = if (strings.isArabic) "كتم الصوت" else "Mute",
                        tint = Color.White,
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                }

                Text(
                    text = formatPlaybackTimePair(posMs, durMs),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onExpandFullscreen,
                    modifier = Modifier.testTag("popup_expand_fullscreen")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Fullscreen,
                        contentDescription = if (strings.isArabic) "ملء الشاشة" else "Fullscreen",
                        tint = Color.White,
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                }

                IconButton(
                    onClick = onCloseInline,
                    modifier = Modifier.testTag("popup_stop_inline_preview")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Close,
                        contentDescription = if (strings.isArabic) "إيقاف المعاينة" else "Stop preview",
                        tint = Color.White,
                        modifier = Modifier.size(VidoxTokens.IconSm)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoStatPill(
    icon: ImageVector,
    label: String,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PopupQualityRow(
    option: MediaFormatOption,
    selected: Boolean,
    isBestQuality: Boolean,
    onSelect: () -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(VidoxTokens.RadiusControl))
            .clickable(onClick = onSelect)
            .testTag("popup_format_option_${option.id}"),
        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
        color = bgColor,
        border = BorderStroke(if (selected) VidoxTokens.ActiveBorder else VidoxTokens.HairlineBorder, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selected) VidoxIcons.CheckCircle else VidoxIcons.RadioUnchecked,
                contentDescription = if (selected) {
                    if (isArabic) "محدد" else "Selected"
                } else {
                    if (isArabic) "غير محدد" else "Not selected"
                },
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VidoxTokens.IconMd)
            )
            Icon(
                imageVector = if (option.mediaType == MediaType.IMAGE) VidoxIcons.Image else VidoxIcons.Quality,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(VidoxTokens.IconMd)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = option.qualityBadge,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (isBestQuality) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            modifier = Modifier.testTag("best_quality_badge_${option.id}")
                        ) {
                            Text(
                                text = if (isArabic) "أفضل جودة" else "Best Quality",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val resText = option.resolutionLabel?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                val mergeText = if (option.requiresAudioMerge) {
                    if (isArabic) " • فيديو + صوت" else " • Video + Audio"
                } else ""
                Text(
                    text = "${option.extension.uppercase()}$resText$mergeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface) {
                val sizeLabel = option.estimatedSizeBytes?.takeIf { it > 0L }
                    ?.let { sz ->
                        val prefix = if (option.isSizeEstimated) "~" else ""
                        "$prefix${formatFileSize(sz)}"
                    } ?: if (isArabic) "غير معروف" else "Unknown"
                Text(
                    text = sizeLabel,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun PopupBatchContent(
    items: List<BatchExtractionItem>,
    isDownloadActionInProgress: Boolean = false,
    onDownloadAll: () -> Unit,
    onDownloadSingle: (ExtractedVideo) -> Unit
) {
    val strings = LocalAppStrings.current
    val successCount = items.count { it.extracted != null }

    Column(
        modifier = Modifier.testTag("popup_batch_results"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$successCount / ${items.size}",
                style = MaterialTheme.typography.titleSmall
            )
            if (successCount > 0) {
                Button(
                    onClick = onDownloadAll,
                    enabled = !isDownloadActionInProgress,
                    modifier = Modifier.testTag("popup_batch_download_all_button")
                ) {
                    Icon(VidoxIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (strings.isArabic) "تحميل الكل" else "Download All")
                }
            }
        }

        items.forEachIndexed { idx, item ->
            val isBlocked = item.isBlockedByProtection
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isBlocked) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    if (isBlocked) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isBlocked) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Shield,
                                contentDescription = if (strings.isArabic) "تم حظر المحتوى" else "Content Blocked",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    } else {
                        PlatformBadge(platform = item.platform)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isBlocked) {
                                if (strings.isArabic) "تم حظر المحتوى" else "Content Blocked"
                            } else {
                                item.extracted?.title ?: item.rawUrl
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val fmtInfo = item.extracted?.formats?.firstOrNull()?.let { f ->
                            val sz = f.estimatedSizeBytes?.takeIf { it > 0L }?.let { " • ${formatFileSize(it)}" }.orEmpty()
                            "${f.qualityBadge}$sz"
                        }
                        if (isBlocked) {
                            Text(
                                text = if (strings.isArabic) {
                                    "يا أخي الحبيب، لا تجعل الله أهون الناظرين إليك."
                                } else {
                                    "My dear brother, do not make Allah the least of those who see you."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        } else if (item.errorMessage != null) {
                            Text(
                                text = item.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1
                            )
                        } else if (!fmtInfo.isNullOrBlank()) {
                            Text(
                                text = fmtInfo,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (!isBlocked && item.extracted != null) {
                        OutlinedButton(
                            onClick = { onDownloadSingle(item.extracted) },
                            enabled = !isDownloadActionInProgress,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("popup_batch_download_item_$idx")
                        ) {
                            Icon(
                                VidoxIcons.Download,
                                contentDescription = if (strings.isArabic) "تحميل العنصر" else "Download item",
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                        }
                    } else if (isBlocked) {
                        Icon(
                            imageVector = VidoxIcons.Blocked,
                            contentDescription = if (strings.isArabic) "محظور" else "Blocked",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("popup_batch_blocked_item_$idx")
                        )
                    } else {
                        Icon(VidoxIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
