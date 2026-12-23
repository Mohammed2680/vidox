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
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

import com.example.player.music.MusicLibraryGroup
import com.example.player.music.MusicLibrarySort
import com.example.ui.components.formatFileSize

@Composable
internal fun MusicLibraryTabContent(
    state: MusicPlayerUiState,
    repository: MusicLibraryRepository?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onGroupChange: (MusicLibraryGroup) -> Unit,
    onSortChange: (MusicLibrarySort) -> Unit,
    onAddFolderClick: () -> Unit,
    onPickFilesClick: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRefresh: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onRequestAddToPlaylist: (MusicTrack) -> Unit,
    onToggleFavorite: (String) -> Unit = {}
) {
    val isArabic = LocalAppStrings.current.isArabic
    val unknownArtist = if (isArabic) "فنان غير معروف" else "Unknown artist"
    val unknownAlbum = if (isArabic) "ألبوم غير معروف" else "Unknown album"
    val rootFolderLabel = if (isArabic) "ملفات الجهاز" else "Device Audio"

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var selectedGroupKey by remember(state.libraryGroup) { mutableStateOf<String?>(null) }

    RegisterTransientDismissHandler {
        sortMenuExpanded = false
    }

    val filteredSorted = remember(state.libraryTracks, searchQuery, state.librarySort) {
        val q = searchQuery.trim()
        val matched = if (q.isEmpty()) state.libraryTracks
        else state.libraryTracks.filter {
            it.title.contains(q, true) ||
                it.artist.contains(q, true) ||
                it.album.contains(q, true) ||
                it.folderName.contains(q, true) ||
                it.formatLabel.contains(q, true)
        }
        when (state.librarySort) {
            MusicLibrarySort.DATE_DESC -> matched.sortedByDescending { it.dateAddedMs }
            MusicLibrarySort.TITLE_ASC -> matched.sortedBy { it.title.lowercase() }
            MusicLibrarySort.ARTIST_ASC -> matched.sortedBy { it.artist.ifBlank { "\uFFFF" }.lowercase() }
            MusicLibrarySort.DURATION_DESC -> matched.sortedByDescending { it.durationMs }
            MusicLibrarySort.SIZE_DESC -> matched.sortedByDescending { it.sizeBytes }
        }
    }

    val groupedBuckets = remember(filteredSorted, state.libraryGroup, unknownArtist, unknownAlbum, rootFolderLabel) {
        when (state.libraryGroup) {
            MusicLibraryGroup.SONGS -> emptyList()
            MusicLibraryGroup.ARTISTS -> filteredSorted
                .groupBy { it.artist.ifBlank { unknownArtist } }
                .entries.sortedBy { it.key.lowercase() }
                .map { it.key to it.value }
            MusicLibraryGroup.ALBUMS -> filteredSorted
                .groupBy { it.album.ifBlank { unknownAlbum } }
                .entries.sortedBy { it.key.lowercase() }
                .map { it.key to it.value }
            MusicLibraryGroup.FOLDERS -> filteredSorted
                .groupBy { it.folderName.ifBlank { rootFolderLabel } }
                .entries.sortedBy { it.key.lowercase() }
                .map { it.key to it.value }
        }
    }

    val activeBucketTracks = remember(groupedBuckets, selectedGroupKey) {
        if (selectedGroupKey == null) null
        else groupedBuckets.firstOrNull { it.first == selectedGroupKey }?.second
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Automatic MediaStore Audio Permission Card (only shown until granted)
        if (!state.hasAudioPermission) {
            item {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("music_permission_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isArabic) "اكتشاف موسيقى الجهاز تلقائياً" else "Auto-discover Device Music",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isArabic) {
                                        "اسمح بالوصول إلى الملفات الصوتية فقط لعرض أغانيك تلقائياً حسب الفنان والألبوم والمجلد."
                                    } else {
                                        "Allow audio-only access to automatically list your songs by artist, album, and folder."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = onRequestAudioPermission,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_grant_permission_button")
                        ) {
                            Text(if (isArabic) "السماح بعرض الموسيقى تلقائياً" else "Allow Audio Access")
                        }
                    }
                }
            }
        }

        // Search + Sort + Manual Refresh Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                Box {
                    IconButton(
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.testTag("music_library_sort_button")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Sort,
                            contentDescription = if (isArabic) "ترتيب" else "Sort"
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        val options = listOf(
                            MusicLibrarySort.DATE_DESC to (if (isArabic) "الأحدث" else "Newest"),
                            MusicLibrarySort.TITLE_ASC to (if (isArabic) "الاسم" else "Title"),
                            MusicLibrarySort.ARTIST_ASC to (if (isArabic) "الفنان" else "Artist"),
                            MusicLibrarySort.DURATION_DESC to (if (isArabic) "المدة" else "Duration"),
                            MusicLibrarySort.SIZE_DESC to (if (isArabic) "الحجم" else "Size")
                        )
                        options.forEach { (sort, label) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        fontWeight = if (state.librarySort == sort) FontWeight.Bold else FontWeight.Normal,
                                        color = if (state.librarySort == sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    onSortChange(sort)
                                    sortMenuExpanded = false
                                },
                                modifier = Modifier.testTag("music_sort_${sort.name}")
                            )
                        }
                    }
                }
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

        // Organization Chips: Songs / Artists / Albums / Folders
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val groups = listOf(
                    MusicLibraryGroup.SONGS to (if (isArabic) "الأغاني" else "Songs"),
                    MusicLibraryGroup.ARTISTS to (if (isArabic) "الفنانين" else "Artists"),
                    MusicLibraryGroup.ALBUMS to (if (isArabic) "الألبومات" else "Albums"),
                    MusicLibraryGroup.FOLDERS to (if (isArabic) "المجلدات" else "Folders")
                )
                items(groups) { (group, label) ->
                    FilterChip(
                        selected = state.libraryGroup == group,
                        onClick = {
                            selectedGroupKey = null
                            onGroupChange(group)
                        },
                        label = { Text(label) },
                        modifier = Modifier.testTag("music_group_${group.name}")
                    )
                }
            }
        }

        // Secondary optional SAF folder / file controls (kept unobtrusive)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isArabic) "${filteredSorted.size} مقطع" else "${filteredSorted.size} tracks",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        onClick = onAddFolderClick,
                        modifier = Modifier.testTag("music_add_folder_button")
                    ) {
                        Icon(VidoxIcons.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(if (isArabic) "مجلد إضافي" else "Add Folder", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(
                        onClick = onPickFilesClick,
                        modifier = Modifier.testTag("music_pick_files_button")
                    ) {
                        Icon(VidoxIcons.Audio, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(if (isArabic) "فتح ملف" else "Open File", style = MaterialTheme.typography.labelSmall)
                    }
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

        if (filteredSorted.isEmpty()) {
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
                            text = if (isArabic) "لم يتم العثور على ملفات صوتية" else "No audio tracks found",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (state.hasAudioPermission) {
                                if (isArabic) "أضف ملفات موسيقى إلى جهازك ثم اضغط زر التحديث، أو اختر مجلداً إضافياً."
                                else "Add audio files to your device and tap Refresh, or add an extra folder."
                            } else {
                                if (isArabic) "امنح صلاحية الصوتيات بالأعلى لعرض جميع ملفات الموسيقى تلقائياً."
                                else "Grant audio permission above to list all device music automatically."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (state.libraryGroup != MusicLibraryGroup.SONGS && activeBucketTracks == null) {
            items(groupedBuckets, key = { it.first }) { (groupName, tracks) ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedGroupKey = groupName }
                        .testTag("music_group_card_${groupName.hashCode()}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val groupIcon = when (state.libraryGroup) {
                            MusicLibraryGroup.ARTISTS -> VidoxIcons.Headphones
                            MusicLibraryGroup.ALBUMS -> VidoxIcons.Album
                            MusicLibraryGroup.FOLDERS -> VidoxIcons.Folder
                            MusicLibraryGroup.SONGS -> VidoxIcons.MusicNote
                        }
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(groupIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = groupName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isArabic) "${tracks.size} مقطع" else "${tracks.size} tracks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { tracks.firstOrNull()?.let { onPlayTrack(it, tracks) } }) {
                            Icon(VidoxIcons.Play, contentDescription = if (isArabic) "تشغيل الكل" else "Play all")
                        }
                    }
                }
            }
        } else {
            val shownTracks = activeBucketTracks ?: filteredSorted
            if (activeBucketTracks != null && selectedGroupKey != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = { selectedGroupKey = null }) {
                            Icon(VidoxIcons.Back, contentDescription = if (isArabic) "رجوع للمجموعات" else "Back to groups")
                        }
                        Text(
                            text = selectedGroupKey.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { shownTracks.firstOrNull()?.let { onPlayTrack(it, shownTracks) } }) {
                            Text(if (isArabic) "تشغيل الكل" else "Play all")
                        }
                    }
                }
            }
            items(shownTracks, key = { it.id }) { track ->
                val isCurrent = state.currentTrack?.id == track.id
                MusicTrackRowCard(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && state.isPlaying,
                    isFavorite = state.isFavorite(track.id),
                    repository = repository,
                    onClick = { onPlayTrack(track, shownTracks) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onRequestAddToPlaylist(track) },
                    onToggleFavorite = { onToggleFavorite(track.id) }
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
    isFavorite: Boolean = false,
    repository: MusicLibraryRepository?,
    onClick: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit = {}
) {
    val isArabic = LocalAppStrings.current.isArabic
    var menuExpanded by remember { mutableStateOf(false) }

    RegisterTransientDismissHandler {
        menuExpanded = false
    }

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
                            append(track.artist.ifBlank { if (isArabic) "فنان غير معروف" else "Unknown artist" })
                            if (track.album.isNotBlank()) {
                                append(" • ")
                                append(track.album)
                            }
                            if (track.sizeBytes > 0L) {
                                append(" • ")
                                append(formatFileSize(track.sizeBytes))
                            }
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
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.testTag("music_favorite_toggle_${track.id}")
            ) {
                Icon(
                    imageVector = if (isFavorite) VidoxIcons.FavoriteFilled else VidoxIcons.FavoriteOutline,
                    contentDescription = if (isFavorite) {
                        if (isArabic) "إزالة من المفضلة" else "Remove from favorites"
                    } else {
                        if (isArabic) "إضافة إلى المفضلة" else "Add to favorites"
                    },
                    tint = if (isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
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

    RegisterTransientDismissHandler {
        showCreateDialog = false
        renameTarget = null
    }
    val tracksById = remember(state.libraryTracks, state.queue) {
        (state.libraryTracks + state.queue).associateBy { it.id }
    }

    val favoriteTracks = remember(state.favoriteTrackIds, tracksById) {
        state.favoriteTrackIds.mapNotNull { tracksById[it] }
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

        // Built-in Favorites playlist card
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = favoriteTracks.isNotEmpty()) { onPlayPlaylist(favoriteTracks) }
                    .testTag("music_favorites_playlist_card")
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
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = VidoxIcons.FavoriteFilled,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "المفضلة" else "Favorites",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (favoriteTracks.isEmpty()) {
                                if (isArabic) "اضغط ♡ على أي أغنية لإضافتها هنا" else "Tap ♡ on any song to save it here"
                            } else {
                                if (isArabic) "${favoriteTracks.size} مقطع" else "${favoriteTracks.size} tracks"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (favoriteTracks.isNotEmpty()) {
                        IconButton(onClick = { onPlayPlaylist(favoriteTracks) }) {
                            Icon(
                                imageVector = VidoxIcons.Play,
                                contentDescription = if (isArabic) "تشغيل المفضلة" else "Play favorites",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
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
