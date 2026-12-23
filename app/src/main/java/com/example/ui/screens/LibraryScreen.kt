package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.ui.LibraryCategory
import com.example.ui.LibrarySortOrder
import com.example.ui.MainUiState
import com.example.ui.components.DownloadRecordCard
import com.example.ui.components.MediaDetailsDialog
import com.example.ui.components.RenameAndFolderDialog
import com.example.ui.components.VidoxEmptyStateCard
import com.example.ui.components.VidoxIconBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.shareDownloadedMedia
import com.example.ui.components.shareMultipleMedia
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

@Composable
fun LibraryScreen(
    uiState: MainUiState,
    onCategoryChange: (LibraryCategory) -> Unit,
    onSortChange: (LibrarySortOrder) -> Unit,
    onToggleGridView: () -> Unit,
    onToggleDuplicatesFilter: () -> Unit,
    onToggleLargeFilesFilter: () -> Unit,
    onSearchChange: (String) -> Unit,
    onPlatformFilterChange: (SocialPlatform?) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onToggleFavorite: (DownloadRecordEntity) -> Unit,
    onRenameAndMove: (Long, String, String) -> Unit,
    onMoveSelectedFolder: (String) -> Unit,
    onMoveSelectedPrivate: (Boolean) -> Unit,
    onMoveSelectedToTrash: () -> Unit,
    onRestoreSelected: () -> Unit,
    onDeleteSelectedForever: () -> Unit,
    onEmptyTrash: () -> Unit,
    onRequestVaultUnlock: () -> Unit,
    onLockVault: () -> Unit,
    onOpenStorageManager: () -> Unit,
    onPlayRecord: (DownloadRecordEntity) -> Unit,
    onRetryRecord: (DownloadRecordEntity) -> Unit,
    onDeleteRecord: (DownloadRecordEntity) -> Unit,
    onMoveRecordPrivate: (DownloadRecordEntity, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit = {},
    onOpenWhatsAppStatuses: (() -> Unit)? = null,
    onOpenMusicPlayer: (() -> Unit)? = null,
    onPlayRecordWithPlaylist: ((DownloadRecordEntity, List<DownloadRecordEntity>) -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var detailsTarget by remember { mutableStateOf<DownloadRecordEntity?>(null) }
    var renameTarget by remember { mutableStateOf<DownloadRecordEntity?>(null) }
    var showMoveSelectedFolderDialog by remember { mutableStateOf(false) }
    var showDeleteForeverConfirm by remember { mutableStateOf(false) }

    RegisterTransientDismissHandler {
        sortMenuExpanded = false
        detailsTarget = null
        renameTarget = null
        showMoveSelectedFolderDialog = false
        showDeleteForeverConfirm = false
    }

    val vaultLocked = uiState.libraryCategory == LibraryCategory.PRIVATE_VAULT && !uiState.isVaultUnlocked

    val duplicateHashes = remember(uiState.records) {
        uiState.records
            .filter { !it.isTrashed && it.downloadStatus == DownloadStatus.COMPLETED && !it.contentHash.isNullOrBlank() }
            .groupBy { it.contentHash }
            .filterValues { it.size > 1 }
            .keys
    }

    val filteredRecords = remember(
        uiState.records,
        uiState.libraryCategory,
        uiState.isVaultUnlocked,
        uiState.librarySortOrder,
        uiState.librarySearchQuery,
        uiState.selectedPlatformFilter,
        uiState.libraryOnlyDuplicates,
        uiState.libraryOnlyLargeFiles,
        duplicateHashes
    ) {
        val base = uiState.records.filter { r ->
            when (uiState.libraryCategory) {
                LibraryCategory.TRASH -> r.isTrashed && (!r.isPrivate || uiState.isVaultUnlocked)
                LibraryCategory.PRIVATE_VAULT -> !r.isTrashed && r.isPrivate && r.downloadStatus == DownloadStatus.COMPLETED
                LibraryCategory.FAVORITES -> !r.isTrashed && !r.isPrivate && r.isFavorite && r.downloadStatus == DownloadStatus.COMPLETED
                LibraryCategory.VIDEOS -> !r.isTrashed && !r.isPrivate && r.resolvedMediaType == MediaType.VIDEO && r.downloadStatus == DownloadStatus.COMPLETED
                LibraryCategory.IMAGES -> !r.isTrashed && !r.isPrivate && r.resolvedMediaType == MediaType.IMAGE && r.downloadStatus == DownloadStatus.COMPLETED
                LibraryCategory.AUDIO -> !r.isTrashed && !r.isPrivate && r.resolvedMediaType == MediaType.AUDIO && r.downloadStatus == DownloadStatus.COMPLETED
                LibraryCategory.ALL -> !r.isTrashed && !r.isPrivate && r.downloadStatus == DownloadStatus.COMPLETED
            }
        }.filter { r ->
            val matchesPlatform = uiState.selectedPlatformFilter == null || r.platform == uiState.selectedPlatformFilter
            val q = uiState.librarySearchQuery.trim()
            val matchesQuery = q.isEmpty() || r.title.contains(q, true) || r.author.contains(q, true) ||
                r.folderName.contains(q, true) || r.platform.arabicName.contains(q, true)
            val matchesDup = !uiState.libraryOnlyDuplicates || (!r.contentHash.isNullOrBlank() && duplicateHashes.contains(r.contentHash))
            val matchesLarge = !uiState.libraryOnlyLargeFiles || r.fileSizeBytes >= 10L * 1024L * 1024L
            matchesPlatform && matchesQuery && matchesDup && matchesLarge
        }

        when (uiState.librarySortOrder) {
            LibrarySortOrder.DATE_DESC -> base.sortedByDescending { it.createdAt }
            LibrarySortOrder.SIZE_DESC -> base.sortedByDescending { it.fileSizeBytes }
            LibrarySortOrder.NAME_ASC -> base.sortedBy { it.title.lowercase() }
        }
    }

    val totalSavedBytes = remember(uiState.records) {
        uiState.records.filter { it.downloadStatus == DownloadStatus.COMPLETED && !it.isTrashed }.sumOf { it.fileSizeBytes }
    }
    val selectionMode = uiState.selectedLibraryIds.isNotEmpty()

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = VidoxTokens.ScreenHorizontal,
                vertical = VidoxTokens.ScreenVertical
            ),
            verticalArrangement = Arrangement.spacedBy(VidoxTokens.CardGap)
        ) {
            // Header + Saved Size Pill + Tonal Action Controls
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = strings.navLibrary,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = formatFileSize(totalSavedBytes),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                VidoxTokens.HairlineBorder,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        ) {
                            IconButton(
                                onClick = onOpenStorageManager,
                                modifier = Modifier.testTag("open_storage_manager_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.Storage,
                                    contentDescription = strings.storageManagerTitle,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(VidoxTokens.IconMd)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                VidoxTokens.HairlineBorder,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        ) {
                            IconButton(
                                onClick = onToggleGridView,
                                modifier = Modifier.testTag("toggle_library_grid_button")
                            ) {
                                Icon(
                                    imageVector = if (uiState.libraryGridView) VidoxIcons.ViewList else VidoxIcons.ViewGrid,
                                    contentDescription = if (strings.isArabic) {
                                        if (uiState.libraryGridView) "عرض كقائمة" else "عرض كشبكة"
                                    } else {
                                        if (uiState.libraryGridView) "Switch to List View" else "Switch to Grid View"
                                    },
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(VidoxTokens.IconMd)
                                )
                            }
                        }
                        Box {
                            Surface(
                                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    VidoxTokens.HairlineBorder,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                )
                            ) {
                                IconButton(
                                    onClick = { sortMenuExpanded = true },
                                    modifier = Modifier.testTag("library_sort_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Sort,
                                        contentDescription = if (strings.isArabic) "ترتيب الملفات" else "Sort Files",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(VidoxTokens.IconMd)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                val sortOptions = listOf(
                                    LibrarySortOrder.DATE_DESC to (if (strings.isArabic) "الأحدث" else "Newest"),
                                    LibrarySortOrder.SIZE_DESC to (if (strings.isArabic) "الأكبر حجماً" else "Largest"),
                                    LibrarySortOrder.NAME_ASC to (if (strings.isArabic) "الاسم (أ-ي)" else "Name (A-Z)")
                                )
                                sortOptions.forEach { (order, label) ->
                                    val isSelected = uiState.librarySortOrder == order
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = VidoxIcons.CheckCircle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(VidoxTokens.IconSm)
                                                )
                                            }
                                        } else null,
                                        onClick = { onSortChange(order); sortMenuExpanded = false },
                                        modifier = Modifier.testTag("sort_option_${order.name}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (onOpenMusicPlayer != null) {
                item {
                    Surface(
                        onClick = onOpenMusicPlayer,
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.38f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_music_player_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VidoxIconBadge(
                                icon = VidoxIcons.LibraryMusic,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                tint = MaterialTheme.colorScheme.tertiary,
                                size = 40.dp,
                                iconSize = 22.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (strings.isArabic) "مشغل موسيقى" else "Music Player",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (strings.isArabic) {
                                        "معادل 10 نطاقات • مُحلّل طيف FFT • قوائم تشغيل محلية"
                                    } else {
                                        "10-band EQ • Real-time FFT visualizer • Local playlists"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = VidoxIcons.ChevronEnd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                }
            }

            if (onOpenWhatsAppStatuses != null) {
                item {
                    Surface(
                        onClick = onOpenWhatsAppStatuses,
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_whatsapp_statuses_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VidoxIconBadge(
                                icon = VidoxIcons.StatusSaver,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                tint = MaterialTheme.colorScheme.primary,
                                size = 40.dp,
                                iconSize = 22.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.whatsappStatusesTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (strings.isArabic) {
                                        "تصفح وحفظ حالات واتساب وواتساب للأعمال"
                                    } else {
                                        "Browse & save WhatsApp and Business statuses"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = VidoxIcons.ChevronEnd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                }
            }

            // Selection Contextual Pill Bar
            if (selectionMode) {
                item {
                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(
                            VidoxTokens.ActiveBorder,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "${uiState.selectedLibraryIds.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (uiState.libraryCategory == LibraryCategory.TRASH) {
                                    IconButton(onClick = onRestoreSelected) {
                                        Icon(
                                            imageVector = VidoxIcons.Restore,
                                            contentDescription = strings.restore,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }
                                    IconButton(onClick = { showDeleteForeverConfirm = true }) {
                                        Icon(
                                            imageVector = VidoxIcons.DeleteForever,
                                            contentDescription = strings.deleteForever,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }
                                } else {
                                    if (uiState.libraryCategory != LibraryCategory.PRIVATE_VAULT) {
                                        IconButton(onClick = {
                                            val selectedRecs = uiState.records.filter { it.id in uiState.selectedLibraryIds }
                                            shareMultipleMedia(context, selectedRecs)
                                        }) {
                                            Icon(
                                                imageVector = VidoxIcons.Share,
                                                contentDescription = strings.share,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(VidoxTokens.IconMd)
                                            )
                                        }
                                        IconButton(onClick = { showMoveSelectedFolderDialog = true }) {
                                            Icon(
                                                imageVector = VidoxIcons.MoveFolder,
                                                contentDescription = if (strings.isArabic) "نقل لمجلد" else "Move Folder",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(VidoxTokens.IconMd)
                                            )
                                        }
                                    }
                                    val movingToPrivate = uiState.libraryCategory != LibraryCategory.PRIVATE_VAULT
                                    IconButton(
                                        onClick = { onMoveSelectedPrivate(movingToPrivate) },
                                        modifier = Modifier.testTag("vault_toggle_selection_button")
                                    ) {
                                        Icon(
                                            imageVector = if (movingToPrivate) VidoxIcons.Lock else VidoxIcons.LockOpen,
                                            contentDescription = if (movingToPrivate) strings.moveToPrivate else strings.moveToPublic,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }
                                    IconButton(onClick = onMoveSelectedToTrash) {
                                        Icon(
                                            imageVector = VidoxIcons.Delete,
                                            contentDescription = strings.delete,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }
                                }
                                IconButton(onClick = onClearSelection) {
                                    Icon(
                                        imageVector = VidoxIcons.Close,
                                        contentDescription = strings.cancel,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(VidoxTokens.IconMd)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Category Tabs (All / Videos / Images / Audio / Favorites / Private Vault / Trash)
            item {
                val categories = listOf(
                    LibraryCategory.ALL to strings.allTab,
                    LibraryCategory.VIDEOS to strings.videosTab,
                    LibraryCategory.IMAGES to strings.imagesTab,
                    LibraryCategory.AUDIO to strings.audioTab,
                    LibraryCategory.FAVORITES to strings.favoritesTab,
                    LibraryCategory.PRIVATE_VAULT to strings.privateVaultTab,
                    LibraryCategory.TRASH to strings.trashTab
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { (cat, label) ->
                        val isVault = cat == LibraryCategory.PRIVATE_VAULT
                        val isSelected = uiState.libraryCategory == cat
                        FilterChip(
                            selected = isSelected,
                            onClick = { onCategoryChange(cat) },
                            label = {
                                Text(
                                    text = label,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            },
                            shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                            leadingIcon = if (isVault) {
                                {
                                    Icon(
                                        imageVector = VidoxIcons.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = if (isVault) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                selectedLabelColor = if (isVault) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                selectedLeadingIconColor = if (isVault) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                selectedBorderColor = if (isVault) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                }
                            ),
                            modifier = Modifier.testTag("lib_cat_${cat.name}")
                        )
                    }
                }
            }

            if (vaultLocked) {
                item {
                    VaultLockedCard(
                        hasPinConfigured = !uiState.preferences.vaultPinHash.isNullOrBlank(),
                        onUnlock = onRequestVaultUnlock
                    )
                }
            } else {
                // Search Bar
                item {
                    OutlinedTextField(
                        value = uiState.librarySearchQuery,
                        onValueChange = onSearchChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_search_field"),
                        placeholder = {
                            Text(
                                text = strings.searchHint,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        leadingIcon = {
                            Icon(
                                imageVector = VidoxIcons.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        },
                        trailingIcon = {
                            if (uiState.librarySearchQuery.isNotBlank()) {
                                IconButton(
                                    onClick = { onSearchChange("") },
                                    modifier = Modifier.testTag("clear_library_search_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Close,
                                        contentDescription = if (strings.isArabic) "مسح البحث" else "Clear search",
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                }

                // Smart Filters
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (uiState.libraryCategory == LibraryCategory.PRIVATE_VAULT) {
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = onLockVault,
                                    shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                    label = { Text(if (strings.isArabic) "قفل المجلد" else "Lock Vault") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = VidoxIcons.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                        labelColor = MaterialTheme.colorScheme.secondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = false,
                                        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                                    )
                                )
                            }
                        }
                        item {
                            FilterChip(
                                selected = uiState.libraryOnlyDuplicates,
                                onClick = onToggleDuplicatesFilter,
                                shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                label = { Text(if (strings.isArabic) "المكررة (${duplicateHashes.size})" else "Duplicates (${duplicateHashes.size})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = uiState.libraryOnlyDuplicates,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                )
                            )
                        }
                        item {
                            FilterChip(
                                selected = uiState.libraryOnlyLargeFiles,
                                onClick = onToggleLargeFilesFilter,
                                shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                label = { Text(if (strings.isArabic) "الأكبر حجماً" else "Large Files") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = uiState.libraryOnlyLargeFiles,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                )
                            )
                        }
                        val platforms = listOf<SocialPlatform?>(null) + SocialPlatform.supportedForDownload
                        items(platforms) { platform ->
                            val isSelected = uiState.selectedPlatformFilter == platform
                            FilterChip(
                                selected = isSelected,
                                onClick = { onPlatformFilterChange(platform) },
                                shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                label = {
                                    Text(
                                        when {
                                            platform == null -> strings.allTab
                                            strings.isArabic -> platform.arabicName
                                            else -> platform.englishName
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                )
                            )
                        }
                    }
                }

                if (uiState.libraryCategory == LibraryCategory.TRASH && filteredRecords.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = onEmptyTrash,
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            border = BorderStroke(
                                VidoxTokens.HairlineBorder,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = VidoxTokens.MinTouchTarget)
                                .testTag("empty_trash_button"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.DeleteForever,
                                contentDescription = null,
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (strings.isArabic) "إفراغ سلة المحذوفات نهائياً" else "Empty Trash Permanently",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (filteredRecords.isEmpty()) {
                    val hasFilter = uiState.librarySearchQuery.isNotBlank() ||
                        uiState.selectedPlatformFilter != null ||
                        uiState.libraryOnlyDuplicates ||
                        uiState.libraryOnlyLargeFiles
                    item {
                        EmptyLibraryCard(
                            category = uiState.libraryCategory,
                            hasFilter = hasFilter,
                            onClearFilters = {
                                onSearchChange("")
                                onPlatformFilterChange(null)
                                if (uiState.libraryOnlyDuplicates) onToggleDuplicatesFilter()
                                if (uiState.libraryOnlyLargeFiles) onToggleLargeFilesFilter()
                            },
                            onGoHome = onGoHome
                        )
                    }
                } else if (uiState.libraryGridView) {
                    val rows = filteredRecords.chunked(2)
                    items(rows, key = { row -> "grid_${row.first().id}" }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { rec ->
                                GridMediaTile(
                                    record = rec,
                                    selected = uiState.selectedLibraryIds.contains(rec.id),
                                    onClick = {
                                        if (selectionMode) {
                                            onToggleSelect(rec.id)
                                        } else if (onPlayRecordWithPlaylist != null) {
                                            onPlayRecordWithPlaylist(rec, filteredRecords)
                                        } else {
                                            onPlayRecord(rec)
                                        }
                                    },
                                    onLongClick = { onToggleSelect(rec.id) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("grid_media_tile_${rec.id}")
                                )
                            }
                            if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                } else {
                    items(filteredRecords, key = { "lib_${it.id}" }) { record ->
                        DownloadRecordCard(
                            record = record,
                            selectionMode = selectionMode,
                            selected = uiState.selectedLibraryIds.contains(record.id),
                            onToggleSelect = { onToggleSelect(record.id) },
                            onToggleFavorite = { onToggleFavorite(record) },
                            onShowDetails = { detailsTarget = record },
                            onPlay = {
                                if (onPlayRecordWithPlaylist != null) {
                                    onPlayRecordWithPlaylist(record, filteredRecords)
                                } else {
                                    onPlayRecord(record)
                                }
                            },
                            onShare = { shareDownloadedMedia(context, record) },
                            onRetry = { onRetryRecord(record) },
                            onDelete = { onDeleteRecord(record) }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    detailsTarget?.let { target ->
        MediaDetailsDialog(
            record = target,
            onRenameClick = {
                renameTarget = target
                detailsTarget = null
            },
            onDismiss = { detailsTarget = null },
            onTogglePrivateVault = if (target.downloadStatus == DownloadStatus.COMPLETED && !target.isTrashed) {
                {
                    onMoveRecordPrivate(target, !target.isPrivate)
                    detailsTarget = null
                }
            } else null
        )
    }

    renameTarget?.let { target ->
        RenameAndFolderDialog(
            initialTitle = target.title,
            initialFolder = target.folderName,
            onConfirm = { newTitle, newFolder ->
                onRenameAndMove(target.id, newTitle, newFolder)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    if (showMoveSelectedFolderDialog) {
        RenameAndFolderDialog(
            initialTitle = "",
            initialFolder = "VIDOX",
            onConfirm = { _, newFolder ->
                onMoveSelectedFolder(newFolder)
                showMoveSelectedFolderDialog = false
            },
            onDismiss = { showMoveSelectedFolderDialog = false }
        )
    }

    if (showDeleteForeverConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteForeverConfirm = false },
            shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                VidoxIconBadge(
                    icon = VidoxIcons.DeleteForever,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = strings.deleteForever,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (strings.isArabic) "هل أنت متأكد من حذف الملفات نهائياً من الجهاز؟" else "Permanently delete selected files from device?",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = { showDeleteForeverConfirm = false; onDeleteSelectedForever() },
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) {
                    Text(strings.deleteForever, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteForeverConfirm = false },
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun VaultLockedCard(hasPinConfigured: Boolean, onUnlock: () -> Unit) {
    val strings = LocalAppStrings.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_locked_card"),
        shape = RoundedCornerShape(VidoxTokens.RadiusHero),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(
            VidoxTokens.HairlineBorder,
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.42f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = VidoxIcons.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                text = if (strings.isArabic) "المجلد الخاص محمي" else "Private Vault is Locked",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (hasPinConfigured) {
                    if (strings.isArabic) "استخدم البصمة أو رمز PIN لفتح ملفاتك الخاصة." else "Use Biometrics or your PIN to unlock private media."
                } else {
                    if (strings.isArabic) "قم بتعيين رمز PIN أولاً لحماية المجلد الخاص." else "Set a PIN first to protect your Private Vault."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onUnlock,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 280.dp)
                    .height(50.dp)
                    .testTag("unlock_vault_button")
            ) {
                Icon(
                    imageVector = VidoxIcons.LockOpen,
                    contentDescription = null,
                    modifier = Modifier.size(VidoxTokens.IconSm)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hasPinConfigured) {
                        if (strings.isArabic) "فتح المجلد الخاص" else "Unlock Vault"
                    } else {
                        if (strings.isArabic) "تعيين رمز الحماية" else "Set Vault PIN"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridMediaTile(
    record: DownloadRecordEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val durationLabel = formatDuration(record.durationSeconds)
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(
            width = if (selected) 2.dp else VidoxTokens.HairlineBorder,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            }
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                record.platform.accentColor.copy(alpha = 0.2f),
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
                                        Color.Black.copy(alpha = 0.08f),
                                        Color.Black.copy(alpha = 0.52f)
                                    )
                                )
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (record.resolvedMediaType) {
                                MediaType.AUDIO -> VidoxIcons.Audio
                                MediaType.IMAGE -> VidoxIcons.Image
                                MediaType.VIDEO -> VidoxIcons.Video
                            },
                            contentDescription = record.title,
                            tint = if (record.resolvedMediaType == MediaType.AUDIO) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                if (record.isPrivate) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier
                                .padding(5.dp)
                                .size(13.dp)
                        )
                    }
                }

                if (record.isFavorite) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.FavoriteFilled,
                            contentDescription = strings.favorite,
                            tint = Color(0xFFFF5C77),
                            modifier = Modifier
                                .padding(5.dp)
                                .size(13.dp)
                        )
                    }
                }

                if (selected) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Icon(
                            imageVector = VidoxIcons.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .padding(3.dp)
                                .size(16.dp)
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = record.qualityBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }

                if (!durationLabel.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = durationLabel,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = record.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeText = formatFileSize(record.fileSizeBytes)
                val platformName = if (strings.isArabic) record.platform.arabicName else record.platform.englishName
                Text(
                    text = if (sizeText != "—") "$platformName • $sizeText" else platformName,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryCard(
    category: LibraryCategory,
    hasFilter: Boolean,
    onClearFilters: () -> Unit,
    onGoHome: () -> Unit
) {
    val strings = LocalAppStrings.current
    if (hasFilter) {
        VidoxEmptyStateCard(
            icon = VidoxIcons.SearchOff,
            title = if (strings.isArabic) "لا توجد نتائج" else "No results",
            subtitle = "",
            actionLabel = if (strings.isArabic) "مسح الفلاتر" else "Clear Filters",
            onAction = onClearFilters,
            actionTestTag = "library_clear_filters_button",
            modifier = Modifier.testTag("library_empty_search_card")
        )
    } else {
        val (icon, title, subtitle) = when (category) {
            LibraryCategory.VIDEOS -> Triple(
                VidoxIcons.Video,
                if (strings.isArabic) "لا توجد فيديوهات" else "No videos",
                ""
            )
            LibraryCategory.IMAGES -> Triple(
                VidoxIcons.Image,
                if (strings.isArabic) "لا توجد صور" else "No images",
                ""
            )
            LibraryCategory.AUDIO -> Triple(
                VidoxIcons.Audio,
                if (strings.isArabic) "لا توجد ملفات صوتية" else "No audio files",
                ""
            )
            LibraryCategory.FAVORITES -> Triple(
                VidoxIcons.FavoriteOutline,
                if (strings.isArabic) "لا توجد عناصر مفضلة" else "No favorites",
                ""
            )
            LibraryCategory.PRIVATE_VAULT -> Triple(
                VidoxIcons.Lock,
                if (strings.isArabic) "المجلد الخاص فارغ" else "Secure Folder is empty",
                if (strings.isArabic) "الملفات المنقولة هنا محمية بالرمز أو البصمة." else "Files moved here are protected by PIN or biometrics."
            )
            LibraryCategory.TRASH -> Triple(
                VidoxIcons.Delete,
                if (strings.isArabic) "سلة المحذوفات فارغة" else "Trash is empty",
                ""
            )
            LibraryCategory.ALL -> Triple(
                VidoxIcons.NavLibraryActive,
                if (strings.isArabic) "المكتبة فارغة" else "Library is empty",
                if (strings.isArabic) "ستظهر الوسائط المحفوظة هنا." else "Saved media will appear here."
            )
        }
        val showGoHome = category == LibraryCategory.ALL || category == LibraryCategory.VIDEOS ||
            category == LibraryCategory.IMAGES || category == LibraryCategory.AUDIO
        VidoxEmptyStateCard(
            icon = icon,
            title = title,
            subtitle = subtitle,
            actionLabel = if (showGoHome) (if (strings.isArabic) "تحميل" else "Download") else null,
            onAction = if (showGoHome) onGoHome else null,
            modifier = Modifier.testTag("library_empty_card")
        )
    }
}
