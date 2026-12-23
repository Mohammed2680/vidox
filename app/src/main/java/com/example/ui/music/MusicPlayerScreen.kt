package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.music.MusicLibraryRepository
import com.example.player.music.EqualizerPreset
import com.example.player.music.MusicAudioSettings
import com.example.player.music.MusicLibraryGroup
import com.example.player.music.MusicLibrarySort
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.MusicRepeatMode
import com.example.player.music.MusicTrack
import com.example.player.music.SleepTimerMode
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerSelectionMode
import com.example.player.music.VisualizerStyle
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

enum class MusicScreenTab {
    NOW_PLAYING,
    LIBRARY,
    PLAYLISTS,
    QUEUE
}

@Composable
fun MusicPlayerScreen(
    state: MusicPlayerUiState,
    spectrum: SpectrumSnapshot,
    repository: MusicLibraryRepository?,
    initialTab: MusicScreenTab = MusicScreenTab.NOW_PLAYING,
    onBack: () -> Unit,
    onVisibilityChanged: (Boolean) -> Unit,
    onRequestAudioPermission: () -> Unit = {},
    onLibraryGroupChange: (MusicLibraryGroup) -> Unit = {},
    onLibrarySortChange: (MusicLibrarySort) -> Unit = {},
    onAddFolderClick: () -> Unit,
    onPickFilesClick: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRefreshLibrary: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSettingsChange: (MusicAudioSettings) -> Unit,
    onPresetSelected: (EqualizerPreset) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onResetAudioControls: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddTrackToPlaylist: (String, String) -> Unit,
    onDismissError: () -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit = {},
    onSetSleepTimerCustom: (Int, Int) -> Boolean = { _, _ -> false },
    onSetSleepTimerEndOfTrack: () -> Unit = {},
    onSetSleepTimerEndOfPlaylist: () -> Unit = {},
    onCancelSleepTimer: () -> Unit = {},
    onClearSleepTimerNotice: () -> Unit = {},
    onVisualizerModeChange: (VisualizerSelectionMode) -> Unit = { mode ->
        onSettingsChange(state.settings.copy(visualizerSelectionMode = mode))
    },
    onSelectManualVisualizerStyle: (VisualizerStyle) -> Unit = { style ->
        onSettingsChange(
            state.settings.copy(
                visualizerStyle = style,
                visualizerSelectionMode = VisualizerSelectionMode.MANUAL
            )
        )
    },
    onToggleFavorite: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isArabic = LocalAppStrings.current.isArabic
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var showControlsSheet by remember { mutableStateOf(false) }
    var controlsSheetTab by remember { mutableStateOf(MusicControlTab.EQUALIZER) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var playlistPickerTarget by remember { mutableStateOf<MusicTrack?>(null) }

    RegisterTransientDismissHandler {
        showControlsSheet = false
        showSleepTimerSheet = false
        playlistPickerTarget = null
    }

    DisposableEffect(Unit) {
        onVisibilityChanged(true)
        onDispose { onVisibilityChanged(false) }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("music_player_back_button")) {
                    Icon(
                        imageVector = VidoxIcons.Back,
                        contentDescription = if (isArabic) "رجوع" else "Back"
                    )
                }
                Text(
                    text = if (isArabic) "مشغل موسيقى" else "Music Player",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("music_player_title")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showSleepTimerSheet = true },
                        modifier = Modifier.testTag("music_open_sleep_timer_topbar")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Bedtime,
                            contentDescription = if (isArabic) "مؤقت إيقاف الموسيقى" else "Sleep Timer",
                            tint = if (state.sleepTimer.isActive) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            controlsSheetTab = MusicControlTab.EQUALIZER
                            showControlsSheet = true
                        },
                        modifier = Modifier.testTag("music_open_eq_topbar")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Equalizer,
                            contentDescription = if (isArabic) "المعادل الصوتي" else "Equalizer",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Segmented Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val tabs = listOf(
                    MusicScreenTab.NOW_PLAYING to (if (isArabic) "المشغل" else "Playing"),
                    MusicScreenTab.LIBRARY to (if (isArabic) "المكتبة" else "Library"),
                    MusicScreenTab.PLAYLISTS to (if (isArabic) "القوائم" else "Playlists"),
                    MusicScreenTab.QUEUE to (if (isArabic) "الانتظار" else "Queue")
                )
                tabs.forEach { (tab, label) ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("music_tab_${tab.name}")
                    )
                }
            }

            // Active Sleep Timer compact countdown pill (tappable to modify/cancel)
            if (state.sleepTimer.isActive) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 4.dp)
                        .clickable { showSleepTimerSheet = true }
                        .testTag("sleep_timer_active_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when (state.sleepTimer.mode) {
                                SleepTimerMode.DURATION -> state.sleepTimer.formatRemaining()
                                SleepTimerMode.END_OF_TRACK -> if (isArabic) "إيقاف بعد الأغنية الحالية" else "Stop after song"
                                SleepTimerMode.END_OF_PLAYLIST -> if (isArabic) "إيقاف بعد قائمة التشغيل" else "Stop after playlist"
                                SleepTimerMode.OFF -> ""
                            },
                            fontFamily = if (state.sleepTimer.mode == SleepTimerMode.DURATION) JetBrainsMonoFontFamily else null,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Transient Sleep Timer status notice (activated / cancelled / finished)
            val sleepNotice = if (isArabic) state.sleepTimer.statusNoticeAr else state.sleepTimer.statusNoticeEn
            if (!sleepNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("sleep_timer_status_notice")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = sleepNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClearSleepTimerNotice) {
                            Icon(
                                imageVector = VidoxIcons.Close,
                                contentDescription = if (isArabic) "إغلاق التنبيه" else "Dismiss",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            // Inline error notice (unsupported codec / missing file)
            val errMsg = if (isArabic) state.errorMessageAr else state.errorMessageEn
            if (!errMsg.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("music_player_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(VidoxIcons.Close, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    MusicScreenTab.NOW_PLAYING -> NowPlayingContent(
                        state = state,
                        spectrum = spectrum,
                        onOpenLibrary = { activeTab = MusicScreenTab.LIBRARY },
                        onOpenQueue = { activeTab = MusicScreenTab.QUEUE },
                        onOpenSheet = { tab ->
                            controlsSheetTab = tab
                            showControlsSheet = true
                        },
                        onCycleVisualizerStyle = {
                            val styles = VisualizerStyle.entries
                            val nextIdx = (styles.indexOf(state.effectiveVisualizerStyle) + 1) % styles.size
                            onSelectManualVisualizerStyle(styles[nextIdx])
                        },
                        onAddToPlaylist = { state.currentTrack?.let { playlistPickerTarget = it } },
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onSeekTo = onSeekTo,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onToggleFavorite = onToggleFavorite
                    )
                    MusicScreenTab.LIBRARY -> MusicLibraryTabContent(
                        state = state,
                        repository = repository,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onRequestAudioPermission = onRequestAudioPermission,
                        onGroupChange = onLibraryGroupChange,
                        onSortChange = onLibrarySortChange,
                        onAddFolderClick = onAddFolderClick,
                        onPickFilesClick = onPickFilesClick,
                        onRemoveFolder = onRemoveFolder,
                        onRefresh = onRefreshLibrary,
                        onPlayTrack = { track, list ->
                            onPlayTrack(track, list)
                            activeTab = MusicScreenTab.NOW_PLAYING
                        },
                        onAddToQueue = onAddToQueue,
                        onRequestAddToPlaylist = { playlistPickerTarget = it },
                        onToggleFavorite = onToggleFavorite
                    )
                    MusicScreenTab.PLAYLISTS -> MusicPlaylistsTabContent(
                        state = state,
                        onCreatePlaylist = onCreatePlaylist,
                        onRenamePlaylist = onRenamePlaylist,
                        onDeletePlaylist = onDeletePlaylist,
                        onPlayPlaylist = { tracks ->
                            tracks.firstOrNull()?.let { first ->
                                onPlayTrack(first, tracks)
                                activeTab = MusicScreenTab.NOW_PLAYING
                            }
                        }
                    )
                    MusicScreenTab.QUEUE -> MusicQueueTabContent(
                        state = state,
                        repository = repository,
                        onPlayIndex = {
                            onPlayQueueIndex(it)
                            activeTab = MusicScreenTab.NOW_PLAYING
                        },
                        onMoveItem = onMoveQueueItem,
                        onRemoveIndex = onRemoveQueueIndex
                    )
                }
            }
        }
    }

    if (showControlsSheet) {
        MusicEqualizerSheet(
            settings = state.settings,
            initialTab = controlsSheetTab,
            spectrum = spectrum,
            isPlaying = state.isPlaying,
            activeVisualizerStyle = state.effectiveVisualizerStyle,
            playbackPositionMs = state.positionMs,
            playbackDurationMs = state.durationMs.coerceAtLeast(state.currentTrack?.durationMs ?: 0L),
            onVisualizerModeChange = onVisualizerModeChange,
            onSelectManualStyle = onSelectManualVisualizerStyle,
            onSettingsChange = onSettingsChange,
            onPresetSelected = onPresetSelected,
            onBandGainChange = onBandGainChange,
            onResetAll = onResetAudioControls,
            onDismiss = { showControlsSheet = false }
        )
    }

    if (showSleepTimerSheet) {
        MusicSleepTimerSheet(
            sleepTimer = state.sleepTimer,
            hasCurrentTrack = state.currentTrack != null,
            hasQueue = state.queue.isNotEmpty(),
            onSelectPresetMinutes = onSetSleepTimerMinutes,
            onSetCustomDuration = onSetSleepTimerCustom,
            onSelectEndOfTrack = onSetSleepTimerEndOfTrack,
            onSelectEndOfPlaylist = onSetSleepTimerEndOfPlaylist,
            onCancelTimer = onCancelSleepTimer,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    playlistPickerTarget?.let { track ->
        AlertDialog(
            onDismissRequest = { playlistPickerTarget = null },
            title = { Text(if (isArabic) "إضافة إلى قائمة تشغيل" else "Add to Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.playlists.isEmpty()) {
                        Text(
                            text = if (isArabic) "أنشئ قائمة تشغيل من تبويب القوائم أولاً." else "Create a playlist from the Playlists tab first.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        state.playlists.forEach { pl ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAddTrackToPlaylist(pl.id, track.id)
                                        playlistPickerTarget = null
                                    }
                            ) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPickerTarget = null }) {
                    Text(if (isArabic) "إغلاق" else "Close")
                }
            }
        )
    }
}

@Composable
private fun NowPlayingContent(
    state: MusicPlayerUiState,
    spectrum: SpectrumSnapshot,
    onOpenLibrary: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSheet: (MusicControlTab) -> Unit,
    onCycleVisualizerStyle: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    val track = state.currentTrack
    val isFavorite = track != null && state.isFavorite(track.id)
    val totalMs = state.durationMs.coerceAtLeast(track?.durationMs ?: 0L)
    val safePos = state.positionMs.coerceIn(0L, totalMs.coerceAtLeast(1L))
    val remainingMs = (totalMs - safePos).coerceAtLeast(0L)

    val paletteStart = Color(state.settings.visualizerPalette.startColorHex)
    val paletteEnd = Color(state.settings.visualizerPalette.endColorHex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Large Real-Time FFT Audio Spectrum Visualizer — COMPLETE replacement for the album art square.
        // No album artwork is shown beside, behind, above, or below this hero element.
        val isRadialRing = state.effectiveVisualizerStyle == VisualizerStyle.RADIAL_TIMER_RING
        val heroBgColor = if (isRadialRing) Color(0xFF070712) else MaterialTheme.colorScheme.surfaceContainerLowest
        val heroGradientColors = if (isRadialRing) {
            listOf(
                Color(0xFF0D0D20),
                Color(0xFF070712),
                Color(0xFF04040A)
            )
        } else {
            listOf(
                MaterialTheme.colorScheme.surfaceContainerLowest,
                MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
                Color.Black.copy(alpha = 0.30f)
            )
        }
        val badgeBgColor = if (isRadialRing) {
            Color(0xA614142B)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        }
        val badgeTextColor = if (isRadialRing) {
            Color(0xFFE6EAFF)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

        Surface(
            shape = RoundedCornerShape(26.dp),
            color = heroBgColor,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        paletteStart.copy(alpha = 0.25f + spectrum.bassEnergy * 0.35f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
                        paletteEnd.copy(alpha = 0.25f + spectrum.trebleEnergy * 0.35f)
                    )
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(236.dp)
                .clickable(onClick = onCycleVisualizerStyle)
                .testTag("music_visualizer_container")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(colors = heroGradientColors))
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                AudioSpectrumVisualizer(
                    snapshot = spectrum,
                    style = state.effectiveVisualizerStyle,
                    palette = state.settings.visualizerPalette,
                    enabled = state.settings.visualizerEnabled,
                    isPlaying = state.isPlaying,
                    config = state.settings.renderConfig(),
                    playbackPositionMs = safePos,
                    playbackDurationMs = totalMs,
                    accessibilityLabel = if (isArabic) "مُحلّل الطيف الصوتي" else "Audio spectrum visualizer"
                )
                val activeStyle = state.effectiveVisualizerStyle
                val isRandomMode = state.settings.visualizerEnabled &&
                    state.settings.visualizerSelectionMode == VisualizerSelectionMode.RANDOM_AUTO
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBgColor,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("music_visualizer_style_badge")
                ) {
                    Text(
                        text = buildString {
                            append(if (isArabic) activeStyle.labelAr else activeStyle.labelEn)
                            if (isRandomMode) {
                                append(if (isArabic) " • عشوائي" else " • Auto")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // Track Title / Artist ("فنان غير معروف" when missing) + Favorite ♡ toggle (balanced so title stays centered)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.size(48.dp))
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = track?.title ?: (if (isArabic) "اختر مقطعاً صوتياً للتشغيل" else "Select an audio track to play"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("music_now_playing_title")
                )
                Text(
                    text = when {
                        track == null -> if (isArabic) "افتح المكتبة لعرض موسيقى الجهاز" else "Open Library to browse device music"
                        track.artist.isNotBlank() && track.album.isNotBlank() -> "${track.artist} • ${track.album}"
                        track.artist.isNotBlank() -> track.artist
                        track.album.isNotBlank() -> "${if (isArabic) "فنان غير معروف" else "Unknown artist"} • ${track.album}"
                        else -> if (isArabic) "فنان غير معروف" else "Unknown artist"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("music_now_playing_artist")
                )
            }
            IconButton(
                onClick = { track?.let { onToggleFavorite(it.id) } },
                enabled = track != null,
                modifier = Modifier.testTag("music_now_playing_favorite_button")
            ) {
                Icon(
                    imageVector = if (isFavorite) VidoxIcons.FavoriteFilled else VidoxIcons.FavoriteOutline,
                    contentDescription = if (isFavorite) {
                        if (isArabic) "إزالة من المفضلة" else "Remove from favorites"
                    } else {
                        if (isArabic) "إضافة إلى المفضلة" else "Add to favorites"
                    },
                    tint = if (isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Seekbar + Elapsed / Total Duration / Remaining
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = if (totalMs > 0L) safePos.toFloat() else 0f,
                onValueChange = { if (totalMs > 0L) onSeekTo(it.toLong()) },
                valueRange = 0f..(totalMs.coerceAtLeast(1L).toFloat()),
                enabled = track != null && totalMs > 0L,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.testTag("music_seek_slider")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatMusicTime(safePos),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (totalMs > 0L) {
                    Text(
                        text = formatMusicTime(totalMs),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        modifier = Modifier.testTag("music_total_duration")
                    )
                }
                Text(
                    text = if (totalMs > 0L) "-${formatMusicTime(remainingMs)}" else "00:00",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Primary Transport Controls
        // Locked to LTR with explicit non-mirrored glyphs so physical order matches:
        // Left "|<" (<) = Next (onSkipNext), Center = Play/Pause, Right ">|" (>) = Previous (onSkipPrevious).
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("music_transport_row"),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCycleRepeat,
                    modifier = Modifier.testTag("music_repeat_button")
                ) {
                    val icon = if (state.repeatMode == MusicRepeatMode.ONE) VidoxIcons.RepeatOne else VidoxIcons.Repeat
                    val tint = if (state.repeatMode != MusicRepeatMode.OFF) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = when (state.repeatMode) {
                            MusicRepeatMode.OFF -> if (isArabic) "بدون تكرار" else "Repeat off"
                            MusicRepeatMode.ALL -> if (isArabic) "تكرار الكل" else "Repeat all"
                            MusicRepeatMode.ONE -> if (isArabic) "تكرار المقطع" else "Repeat one"
                        },
                        tint = tint
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    enabled = state.queue.isNotEmpty(),
                    modifier = Modifier.size(52.dp).testTag("music_next_button")
                ) {
                    Icon(
                        imageVector = VidoxIcons.SkipPrevious, // "|<" (<) visual glyph -> Next
                        contentDescription = if (isArabic) "التالي" else "Next",
                        modifier = Modifier.size(34.dp)
                    )
                }
                FilledIconButton(
                    onClick = { if (track == null) onOpenLibrary() else onTogglePlayPause() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .testTag("music_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) VidoxIcons.Pause else VidoxIcons.Play,
                        contentDescription = if (state.isPlaying) {
                            if (isArabic) "إيقاف مؤقت" else "Pause"
                        } else {
                            if (isArabic) "تشغيل" else "Play"
                        },
                        modifier = Modifier.size(36.dp)
                    )
                }
                IconButton(
                    onClick = onSkipPrevious,
                    enabled = state.queue.isNotEmpty(),
                    modifier = Modifier.size(52.dp).testTag("music_previous_button")
                ) {
                    Icon(
                        imageVector = VidoxIcons.SkipNext, // ">|" (>) visual glyph -> Previous
                        contentDescription = if (isArabic) "السابق" else "Previous",
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier.testTag("music_shuffle_button")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Shuffle,
                        contentDescription = if (isArabic) "تشغيل عشوائي" else "Shuffle",
                        tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Quick Action Row (EQ, Speed/Pitch, Visualizer, Playlist, Queue)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = { onOpenSheet(MusicControlTab.EQUALIZER) },
                    modifier = Modifier.testTag("music_quick_eq_button")
                ) {
                    Icon(VidoxIcons.Equalizer, contentDescription = if (isArabic) "المعادل" else "Equalizer")
                }
                IconButton(
                    onClick = { onOpenSheet(MusicControlTab.SPEED_PITCH) },
                    modifier = Modifier.testTag("music_quick_speed_button")
                ) {
                    Icon(VidoxIcons.Speed, contentDescription = if (isArabic) "السرعة والطبقة" else "Speed & Pitch")
                }
                IconButton(
                    onClick = { onOpenSheet(MusicControlTab.VISUALIZER) },
                    modifier = Modifier.testTag("music_quick_visualizer_button")
                ) {
                    Icon(VidoxIcons.GraphicEq, contentDescription = if (isArabic) "المُحلّل" else "Visualizer")
                }
                IconButton(
                    onClick = onAddToPlaylist,
                    enabled = track != null,
                    modifier = Modifier.testTag("music_quick_playlist_button")
                ) {
                    Icon(VidoxIcons.PlaylistAdd, contentDescription = if (isArabic) "إضافة لقائمة" else "Add to Playlist")
                }
                IconButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.testTag("music_quick_queue_button")
                ) {
                    Icon(VidoxIcons.QueueMusic, contentDescription = if (isArabic) "قائمة الانتظار" else "Queue")
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
