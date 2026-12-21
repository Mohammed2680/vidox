package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.domain.model.ActiveDownloadState
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

/**
 * Reusable section header with consistent hierarchy and optional trailing action button.
 */
@Composable
fun VidoxSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTestTag: String? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier
                    .heightIn(min = VidoxTokens.MinTouchTarget)
                    .let { m -> if (!actionTestTag.isNullOrBlank()) m.testTag(actionTestTag) else m }
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Rounded tonal icon container used across Settings headers, dialogs, and empty states.
 */
@Composable
fun VidoxIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = VidoxTokens.IconBadgeBox,
    iconSize: Dp = VidoxTokens.IconMd,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
    tint: Color = MaterialTheme.colorScheme.primary,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp)
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun VidoxEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTestTag: String? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .let { m -> if (!actionTestTag.isNullOrBlank()) m.testTag(actionTestTag) else m }
                ) {
                    Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun PlatformBadge(
    platform: SocialPlatform,
    modifier: Modifier = Modifier
) {
    if (!platform.isDownloadSupported) return
    val isArabic = LocalAppStrings.current.isArabic
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(VidoxTokens.RadiusPill),
        color = platform.accentColor.copy(alpha = 0.12f),
        border = BorderStroke(VidoxTokens.HairlineBorder, platform.accentColor.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(platform.accentColor)
            )
            Text(
                text = if (isArabic) platform.arabicName else platform.englishName,
                style = MaterialTheme.typography.labelMedium,
                color = platform.accentColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun WatermarkFreeBadge(
    modifier: Modifier = Modifier
) {
    val isArabic = LocalAppStrings.current.isArabic
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(VidoxTokens.RadiusPill),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = VidoxIcons.Verified,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(VidoxTokens.IconXs)
            )
            Text(
                text = if (isArabic) "بدون علامة مائية" else "No Watermark",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun ActiveDownloadCard(
    state: ActiveDownloadState,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val pctText = if (state.progressFraction >= 0f) {
        "${(state.progressFraction * 100).toInt()}%"
    } else {
        if (strings.isArabic) "جاري التحميل..." else "Downloading..."
    }
    val speedLabel = if (state.speedBytesPerSec > 0L) {
        formatSpeed(state.speedBytesPerSec)
    } else {
        if (strings.isArabic) "جاري الاتصال..." else "Connecting..."
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(VidoxTokens.ActiveBorder, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(VidoxTokens.RadiusThumbnail))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!state.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = state.thumbnailUrl,
                            contentDescription = state.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = when (state.mediaType) {
                                MediaType.IMAGE -> VidoxIcons.Image
                                MediaType.AUDIO -> VidoxIcons.Audio
                                MediaType.VIDEO -> VidoxIcons.Video
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(VidoxTokens.IconLg)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlatformBadge(platform = state.platform)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                        ) {
                            Text(
                                text = state.qualityBadge,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        val etaText = formatEta(state.etaSeconds)
                        if (etaText.isNotEmpty()) {
                            Text(
                                text = "• $etaText",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onPause,
                    modifier = Modifier.testTag("pause_download_${state.recordId}")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Pause,
                        contentDescription = strings.pause,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(VidoxTokens.IconLg)
                    )
                }

                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("cancel_download_${state.recordId}")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Close,
                        contentDescription = strings.cancel,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                }
            }

            if (state.progressFraction >= 0f) {
                LinearProgressIndicator(
                    progress = { state.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(VidoxTokens.RadiusPill)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(VidoxTokens.RadiusPill)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatFileSize(state.downloadedBytes)} / ${formatFileSize(state.totalBytes)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = speedLabel,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                    ) {
                        Text(
                            text = pctText,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadRecordCard(
    record: DownloadRecordEntity,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onToggleFavorite: (() -> Unit)? = null,
    onShowDetails: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val isCompleted = record.downloadStatus == DownloadStatus.COMPLETED && !record.fileUri.isNullOrBlank()
    val isPaused = record.downloadStatus == DownloadStatus.PAUSED
    val isQueued = record.downloadStatus == DownloadStatus.QUEUED
    val isFailed = record.downloadStatus == DownloadStatus.FAILED || record.downloadStatus == DownloadStatus.CANCELLED
    val durationLabel = rememberDurationOrNull(record.durationSeconds)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(VidoxTokens.RadiusCard))
            .combinedClickable(
                onClick = {
                    if (selectionMode) {
                        onToggleSelect()
                    } else if (isCompleted) {
                        onPlay()
                    }
                },
                onLongClick = { onToggleSelect() }
            ),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 0.dp else VidoxTokens.CardElevation),
        border = BorderStroke(
            width = if (selected) VidoxTokens.ActiveBorder else VidoxTokens.HairlineBorder,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.testTag("select_record_${record.id}")
                    )
                }

                Box(
                    modifier = Modifier
                        .size(width = 76.dp, height = 84.dp)
                        .clip(RoundedCornerShape(VidoxTokens.RadiusThumbnail))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    record.platform.accentColor.copy(alpha = 0.20f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val thumbModel = record.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: if (record.resolvedMediaType == MediaType.IMAGE) record.fileUri else null
                    if (!thumbModel.isNullOrBlank() && record.resolvedMediaType != MediaType.AUDIO) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = record.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.42f)
                                        )
                                    )
                                )
                        )
                    }

                    if (isCompleted || thumbModel.isNullOrBlank() || record.resolvedMediaType == MediaType.AUDIO) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (!thumbModel.isNullOrBlank() && record.resolvedMediaType != MediaType.AUDIO) {
                                        Color.Black.copy(alpha = 0.48f)
                                    } else {
                                        Color.Transparent
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    record.resolvedMediaType == MediaType.AUDIO -> VidoxIcons.Audio
                                    record.resolvedMediaType == MediaType.IMAGE -> VidoxIcons.Image
                                    isCompleted -> VidoxIcons.Play
                                    else -> VidoxIcons.Video
                                },
                                contentDescription = null,
                                tint = if (record.resolvedMediaType == MediaType.AUDIO) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    Color.White
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 5.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.72f)
                    ) {
                        Text(
                            text = record.qualityBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PlatformBadge(platform = record.platform)
                        if (record.isPrivate) {
                            Surface(
                                shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.Lock,
                                    contentDescription = strings.privateVaultTab,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                        .size(12.dp)
                                )
                            }
                        }
                        if (record.fileSizeBytes > 0L) {
                            Text(
                                text = formatFileSize(record.fileSizeBytes),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!durationLabel.isNullOrBlank()) {
                            Text(
                                text = "• $durationLabel",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        when (record.downloadStatus) {
                            DownloadStatus.COMPLETED -> {
                                Icon(
                                    imageVector = VidoxIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(VidoxTokens.IconXs)
                                )
                                Text(
                                    text = "${record.folderName} • ${if (strings.isArabic) "محفوظ" else "Saved"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DownloadStatus.PAUSED -> {
                                Icon(
                                    imageVector = VidoxIcons.Pause,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(VidoxTokens.IconXs)
                                )
                                val pct = if (record.totalBytes > 0L) {
                                    "${((record.downloadedBytes * 100) / record.totalBytes).coerceIn(0, 99)}%"
                                } else formatFileSize(record.downloadedBytes)
                                Text(
                                    text = if (strings.isArabic) "متوقف مؤقتاً ($pct)" else "Paused ($pct)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            DownloadStatus.QUEUED -> {
                                Icon(
                                    imageVector = VidoxIcons.Pending,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(VidoxTokens.IconXs)
                                )
                                Text(
                                    text = if (strings.isArabic) "في قائمة الانتظار..." else "Queued...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            DownloadStatus.DOWNLOADING -> {
                                Text(
                                    text = if (strings.isArabic) "جاري التحميل..." else "Downloading...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                                Icon(
                                    imageVector = VidoxIcons.Error,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(VidoxTokens.IconXs)
                                )
                                Text(
                                    text = record.errorMessage ?: if (strings.isArabic) "تعذر التحميل" else "Failed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (isPaused && record.totalBytes > 0L) {
                val fraction = (record.downloadedBytes.toFloat() / record.totalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(VidoxTokens.RadiusPill)),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round
                )
            }

            HorizontalDivider(
                thickness = VidoxTokens.HairlineBorder,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (isCompleted) {
                    if (onToggleFavorite != null) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier.testTag("fav_record_${record.id}")
                        ) {
                            Icon(
                                imageVector = if (record.isFavorite) VidoxIcons.FavoriteFilled else VidoxIcons.FavoriteInactive,
                                contentDescription = strings.favorite,
                                tint = if (record.isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                    IconButton(
                        onClick = onPlay,
                        modifier = Modifier.testTag("play_record_${record.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Play,
                            contentDescription = if (strings.isArabic) "تشغيل" else "Play",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(VidoxTokens.IconLg)
                        )
                    }
                    if (!record.isPrivate) {
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.testTag("share_record_${record.id}")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Share,
                                contentDescription = strings.share,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                    if (onShowDetails != null) {
                        IconButton(
                            onClick = onShowDetails,
                            modifier = Modifier.testTag("details_record_${record.id}")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.InfoOutlined,
                                contentDescription = if (strings.isArabic) "تفاصيل الملف" else "File Details",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                } else if (isPaused) {
                    if (onResume != null) {
                        IconButton(
                            onClick = onResume,
                            modifier = Modifier.testTag("resume_record_${record.id}")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Play,
                                contentDescription = strings.resume,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(VidoxTokens.IconLg)
                            )
                        }
                    }
                    if (onCancel != null) {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_paused_${record.id}")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Close,
                                contentDescription = strings.cancel,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                } else if (isQueued && onCancel != null) {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("cancel_queued_${record.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Close,
                            contentDescription = strings.cancel,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(VidoxTokens.IconMd)
                        )
                    }
                } else if (isFailed) {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("retry_record_${record.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Refresh,
                            contentDescription = strings.retry,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(VidoxTokens.IconMd)
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_record_${record.id}")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Delete,
                        contentDescription = strings.delete,
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberDurationOrNull(durationSeconds: Int?): String? {
    return formatDuration(durationSeconds)
}
