package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.ui.DownloadTabFilter
import com.example.ui.MainUiState
import com.example.ui.components.ActiveDownloadCard
import com.example.ui.components.DownloadRecordCard
import com.example.ui.components.VidoxEmptyStateCard
import com.example.ui.components.shareDownloadedMedia
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(
    uiState: MainUiState,
    onTabChange: (DownloadTabFilter) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelected: () -> Unit,
    onPauseDownload: (Long) -> Unit,
    onResumeDownload: (DownloadRecordEntity) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onRetryRecord: (DownloadRecordEntity) -> Unit,
    onDeleteRecord: (DownloadRecordEntity) -> Unit,
    onPlayRecord: (DownloadRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit = {}
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    RegisterTransientDismissHandler {
        showBatchDeleteConfirm = false
    }

    val queuedOrPaused = remember(uiState.records, uiState.activeDownloads) {
        uiState.records.filter {
            !uiState.activeDownloads.containsKey(it.id) &&
                (it.downloadStatus == DownloadStatus.QUEUED || it.downloadStatus == DownloadStatus.PAUSED)
        }
    }
    val completedList = remember(uiState.records) {
        uiState.records.filter { it.downloadStatus == DownloadStatus.COMPLETED && !it.isTrashed }
    }
    val failedList = remember(uiState.records) {
        uiState.records.filter {
            it.downloadStatus == DownloadStatus.FAILED || it.downloadStatus == DownloadStatus.CANCELLED
        }
    }

    val activeTotal = uiState.activeDownloads.size + queuedOrPaused.size
    val selectionMode = uiState.selectedDownloadIds.isNotEmpty()

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .testTag("downloads_lazy_column"),
            contentPadding = PaddingValues(
                horizontal = VidoxTokens.ScreenHorizontal,
                vertical = VidoxTokens.ScreenVertical
            ),
            verticalArrangement = Arrangement.spacedBy(VidoxTokens.CardGap)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.navDownloads,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (strings.isArabic) {
                                "$activeTotal نشط • ${completedList.size} مكتمل"
                            } else {
                                "$activeTotal active • ${completedList.size} completed"
                            },
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (selectionMode) {
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 14.dp, end = 2.dp)
                            ) {
                                Text(
                                    text = "${uiState.selectedDownloadIds.size}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { showBatchDeleteConfirm = true },
                                    modifier = Modifier.testTag("downloads_batch_delete_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.DeleteSweep,
                                        contentDescription = strings.delete,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(VidoxTokens.IconMd)
                                    )
                                }
                                IconButton(onClick = onClearSelection) {
                                    Icon(
                                        imageVector = VidoxIcons.Close,
                                        contentDescription = strings.cancel,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                }
                            }
                        }
                    } else if (completedList.isNotEmpty() || failedList.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            IconButton(
                                onClick = {
                                    val first = (completedList + failedList).firstOrNull()
                                    if (first != null) onToggleSelection(first.id)
                                },
                                modifier = Modifier.testTag("downloads_multiselect_toggle")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.MultiSelect,
                                    contentDescription = if (strings.isArabic) "تحديد متعدد" else "Multi-select",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(VidoxTokens.IconMd)
                                )
                            }
                        }
                    }
                }
            }

            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val chipColors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    val chipBorder = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = false,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    )
                    FilterChip(
                        selected = uiState.downloadTabFilter == DownloadTabFilter.ACTIVE,
                        onClick = { onTabChange(DownloadTabFilter.ACTIVE) },
                        label = {
                            Text(
                                text = "${strings.activeTab} ($activeTotal)",
                                fontWeight = if (uiState.downloadTabFilter == DownloadTabFilter.ACTIVE) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                        colors = chipColors,
                        border = chipBorder,
                        modifier = Modifier.testTag("downloads_tab_active")
                    )
                    FilterChip(
                        selected = uiState.downloadTabFilter == DownloadTabFilter.COMPLETED,
                        onClick = { onTabChange(DownloadTabFilter.COMPLETED) },
                        label = {
                            Text(
                                text = "${strings.completedTab} (${completedList.size})",
                                fontWeight = if (uiState.downloadTabFilter == DownloadTabFilter.COMPLETED) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                        colors = chipColors,
                        border = chipBorder,
                        modifier = Modifier.testTag("downloads_tab_completed")
                    )
                    FilterChip(
                        selected = uiState.downloadTabFilter == DownloadTabFilter.FAILED,
                        onClick = { onTabChange(DownloadTabFilter.FAILED) },
                        label = {
                            Text(
                                text = "${strings.failedTab} (${failedList.size})",
                                fontWeight = if (uiState.downloadTabFilter == DownloadTabFilter.FAILED) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                        colors = chipColors,
                        border = chipBorder,
                        modifier = Modifier.testTag("downloads_tab_failed")
                    )
                }
            }

            when (uiState.downloadTabFilter) {
                DownloadTabFilter.ACTIVE -> {
                    if (uiState.activeDownloads.isEmpty() && queuedOrPaused.isEmpty()) {
                        item {
                            VidoxEmptyStateCard(
                                icon = VidoxIcons.NavDownloadsActive,
                                title = if (strings.isArabic) "لا توجد تحميلات نشطة" else "No active downloads",
                                subtitle = if (strings.isArabic) {
                                    "ستظهر التحميلات الجارية هنا."
                                } else {
                                    "Active downloads will appear here."
                                },
                                actionLabel = if (strings.isArabic) "إضافة رابط" else "Add Link",
                                onAction = onGoHome,
                                actionTestTag = "downloads_empty_go_home_button",
                                modifier = Modifier.testTag("downloads_empty_active_card")
                            )
                        }
                    } else {
                        items(uiState.activeDownloads.values.toList(), key = { "dm_act_${it.recordId}" }) { active ->
                            ActiveDownloadCard(
                                state = active,
                                onPause = { onPauseDownload(active.recordId) },
                                onCancel = { onCancelDownload(active.recordId) }
                            )
                        }
                        items(queuedOrPaused, key = { "dm_qp_${it.id}" }) { record ->
                            DownloadRecordCard(
                                record = record,
                                onPlay = { onPlayRecord(record) },
                                onShare = { shareDownloadedMedia(context, record) },
                                onRetry = { onRetryRecord(record) },
                                onDelete = { onDeleteRecord(record) },
                                onResume = { onResumeDownload(record) },
                                onCancel = { onCancelDownload(record.id) }
                            )
                        }
                    }
                }

                DownloadTabFilter.COMPLETED -> {
                    if (completedList.isEmpty()) {
                        item {
                            VidoxEmptyStateCard(
                                icon = VidoxIcons.DownloadDone,
                                title = if (strings.isArabic) "لا توجد تحميلات مكتملة" else "No completed downloads",
                                subtitle = if (strings.isArabic) {
                                    "ستظهر الملفات المكتملة هنا."
                                } else {
                                    "Completed files will appear here."
                                },
                                actionLabel = if (strings.isArabic) "الرئيسية" else "Go to Home",
                                onAction = onGoHome,
                                modifier = Modifier.testTag("downloads_empty_completed_card")
                            )
                        }
                    } else {
                        items(completedList, key = { "dm_done_${it.id}" }) { record ->
                            DownloadRecordCard(
                                record = record,
                                selectionMode = selectionMode,
                                selected = uiState.selectedDownloadIds.contains(record.id),
                                onToggleSelect = { onToggleSelection(record.id) },
                                onPlay = { onPlayRecord(record) },
                                onShare = { shareDownloadedMedia(context, record) },
                                onRetry = { onRetryRecord(record) },
                                onDelete = { onDeleteRecord(record) }
                            )
                        }
                    }
                }

                DownloadTabFilter.FAILED -> {
                    if (failedList.isEmpty()) {
                        item {
                            VidoxEmptyStateCard(
                                icon = VidoxIcons.CheckCircle,
                                title = if (strings.isArabic) "لا توجد تحميلات فاشلة" else "No failed downloads",
                                subtitle = "",
                                modifier = Modifier.testTag("downloads_empty_failed_card")
                            )
                        }
                    } else {
                        items(failedList, key = { "dm_fail_${it.id}" }) { record ->
                            DownloadRecordCard(
                                record = record,
                                selectionMode = selectionMode,
                                selected = uiState.selectedDownloadIds.contains(record.id),
                                onToggleSelect = { onToggleSelection(record.id) },
                                onPlay = { onPlayRecord(record) },
                                onShare = { shareDownloadedMedia(context, record) },
                                onRetry = { onRetryRecord(record) },
                                onDelete = { onDeleteRecord(record) }
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(10.dp)) }
        }
    }

    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = VidoxIcons.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(if (strings.isArabic) "حذف العناصر المحددة؟" else "Delete selected items?") },
            text = {
                Text(
                    if (strings.isArabic) {
                        "سيتم حذف ${uiState.selectedDownloadIds.size} عناصر من السجل."
                    } else {
                        "${uiState.selectedDownloadIds.size} items will be permanently removed."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatchDeleteConfirm = false
                        onDeleteSelected()
                    }
                ) {
                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text(strings.cancel) }
            }
        )
    }
}
