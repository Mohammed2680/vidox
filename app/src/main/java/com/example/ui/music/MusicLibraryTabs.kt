package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.music.MusicLibraryRepository
import com.example.player.music.MusicPlaylist
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.MusicTrack
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

@Composable
internal fun MusicLibraryTabContent(
    state: MusicPlayerUiState,
    repository: MusicLibraryRepository?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onAddFolderClick: () -> Unit,
    onPickFilesClick: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRefresh: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onRequestAddToPlaylist: (MusicTrack) -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    val filtered = remember(state.libraryTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) state.libraryTracks
        else state.libraryTracks.filter {
            it.title.contains(q, true) ||
                it.artist.contains(q, true) ||
                it.album.contains(q, true) ||
                it.formatLabel.contains(q, true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // SAF Zero-Permission Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddFolderClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("music_add_folder_button")
                ) {
                    Icon(VidoxIcons.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (isArabic) "إضافة مجلد" else "Add Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onPickFilesClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("music_pick_files_button")
                ) {
                    Icon(VidoxIcons.Audio, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (isArabic) "اختيار ملفات" else "Pick Audio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Search + Refresh
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text(if (isArabic) "ابحث في الموسيقى..." else "Search tracks...") },
                    leadingIcon = { Icon(VidoxIcons.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("music_library_search_input")
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("music_library_refresh_button")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Refresh,
                        contentDescription = if (isArabic) "تحديث المكتبة" else "Refresh library"
                    )
                }
            }
        }

        if (state.folderUris.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.folderUris.toList()) { uriStr ->
                        val label = uriStr.substringAfterLast("%3A").substringAfterLast('/').ifBlank {
                            if (isArabic) "مجلد موسيقى" else "Music Folder"
                        }
                        FilterChip(
                            selected = true,
                            onClick = { onRemoveFolder(uriStr) },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(VidoxIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = { Icon(VidoxIcons.Close, contentDescription = if (isArabic) "إزالة المجلد" else "Remove folder", modifier = Modifier.size(14.dp)) }
                        )
                    }
                }
            }
        }

        if (state.isScanningLibrary) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (isArabic) "مكتبة الموسيقى فارغة" else "No audio tracks yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isArabic) {
                                "أضف مجلد الموسيقى أو اختر ملفات MP3 / FLAC / WAV / OGG / OPUS / M4A / AAC / WMA مباشرة دون نسخها ودون صلاحيات تخزين واسعة."
                            } else {
                                "Add a music folder or pick MP3, FLAC, WAV, OGG, OPUS, M4A, AAC, or WMA files directly via Android SAF — zero copying and no broad storage permissions."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { track ->
                val isCurrent = state.currentTrack?.id == track.id
                MusicTrackRowCard(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && state.isPlaying,
                    repository = repository,
                    onClick = { onPlayTrack(track, filtered) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onRequestAddToPlaylist(track) }
                )
            }
        }
    }
}

@Composable
internal fun MusicTrackRowCard(
    track: MusicTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    repository: MusicLibraryRepository?,
    onClick: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("music_track_item_${track.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TrackAlbumArt(
                uri = track.uri,
                repository = repository,
                contentDescription = track.title,
                modifier = Modifier.size(48.dp),
                cornerRadius = 10.dp,
                iconSize = 24.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = track.formatLabel,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            if (track.artist.isNotBlank()) append(track.artist)
                            if (track.album.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(track.album)
                            }
                            if (isEmpty()) append(if (isArabic) "ملف محلي" else "Local audio")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (track.durationMs > 0L) {
                Text(
                    text = formatMusicTime(track.durationMs),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isPlaying) {
                Icon(
                    imageVector = VidoxIcons.GraphicEq,
                    contentDescription = if (isArabic) "يعمل الآن" else "Playing",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = VidoxIcons.MoreVert,
                        contentDescription = if (isArabic) "خيارات" else "Options"
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isArabic) "إضافة إلى قائمة الانتظار" else "Add to Up Next") },
                        leadingIcon = { Icon(VidoxIcons.QueueMusic, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToQueue()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isArabic) "إضافة إلى قائمة تشغيل" else "Add to Playlist") },
                        leadingIcon = { Icon(VidoxIcons.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist()
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun MusicPlaylistsTabContent(
    state: MusicPlayerUiState,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayPlaylist: (List<MusicTrack>) -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<MusicPlaylist?>(null) }
    val tracksById = remember(state.libraryTracks, state.queue) {
        (state.libraryTracks + state.queue).associateBy { it.id }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(
                onClick = { showCreateDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("music_create_playlist_button")
            ) {
                Icon(VidoxIcons.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(if (isArabic) "إنشاء قائمة تشغيل جديدة" else "New Playlist")
            }
        }

        if (state.playlists.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isArabic) {
                            "لا توجد قوائم تشغيل بعد. أنشئ قائمة وابدأ بإضافة أغانيك المفضلة."
                        } else {
                            "No playlists yet. Create one and add your favorite tracks."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(state.playlists, key = { it.id }) { pl ->
                val resolvedTracks = pl.trackIds.mapNotNull { tracksById[it] }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = resolvedTracks.isNotEmpty()) { onPlayPlaylist(resolvedTracks) }
                        .testTag("music_playlist_card_${pl.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = VidoxIcons.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isArabic) "${pl.trackIds.size} مقطع" else "${pl.trackIds.size} tracks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { if (resolvedTracks.isNotEmpty()) onPlayPlaylist(resolvedTracks) }) {
                            Icon(VidoxIcons.Play, contentDescription = if (isArabic) "تشغيل" else "Play")
                        }
                        IconButton(onClick = { renameTarget = pl }) {
                            Icon(VidoxIcons.Edit, contentDescription = if (isArabic) "إعادة تسمية" else "Rename")
                        }
                        IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                            Icon(VidoxIcons.Delete, contentDescription = if (isArabic) "حذف" else "Delete")
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = if (isArabic) "قائمة تشغيل جديدة" else "New Playlist",
            initialName = "",
            onConfirm = {
                onCreatePlaylist(it)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    renameTarget?.let { target ->
        PlaylistNameDialog(
            title = if (isArabic) "إعادة تسمية القائمة" else "Rename Playlist",
            initialName = target.name,
            onConfirm = {
                onRenamePlaylist(target.id, it)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }
}

@Composable
internal fun MusicQueueTabContent(
    state: MusicPlayerUiState,
    repository: MusicLibraryRepository?,
    onPlayIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveIndex: (Int) -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.queue.isEmpty()) {
            item {
                Text(
                    text = if (isArabic) "قائمة الانتظار فارغة." else "Up Next queue is empty.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            itemsIndexed(state.queue, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                val isCurrent = idx == state.currentIndex
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayIndex(idx) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TrackAlbumArt(
                            uri = track.uri,
                            repository = repository,
                            contentDescription = track.title,
                            modifier = Modifier.size(40.dp),
                            cornerRadius = 8.dp,
                            iconSize = 20.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist.ifBlank { track.formatLabel },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (idx > 0) {
                            IconButton(onClick = { onMoveItem(idx, idx - 1) }) {
                                Text("↑", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        if (idx < state.queue.lastIndex) {
                            IconButton(onClick = { onMoveItem(idx, idx + 1) }) {
                                Text("↓", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        IconButton(onClick = { onRemoveIndex(idx) }) {
                            Icon(VidoxIcons.Close, contentDescription = if (isArabic) "إزالة" else "Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(if (isArabic) "اسم القائمة" else "Playlist name") },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(min = 240.dp)
                    .testTag("playlist_name_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.trim().isNotEmpty()) onConfirm(name.trim()) },
                modifier = Modifier.testTag("playlist_name_confirm_button")
            ) {
                Text(if (isArabic) "حفظ" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isArabic) "إلغاء" else "Cancel")
            }
        }
    )
}

internal fun formatMusicTime(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format("%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format("%02d:%02d", mins, secs)
    }
}
