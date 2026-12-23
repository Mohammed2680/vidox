package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.music.MusicLibraryRepository
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.SpectrumSnapshot
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.VidoxIcons

@Composable
fun MusicMiniPlayerBar(
    state: MusicPlayerUiState,
    repository: MusicLibraryRepository?,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onClose: () -> Unit,
    spectrum: SpectrumSnapshot = SpectrumSnapshot(),
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val isArabic = LocalAppStrings.current.isArabic
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onOpenPlayer)
            .testTag("music_mini_player_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TrackAlbumArt(
                    uri = track.uri,
                    repository = repository,
                    contentDescription = track.title,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = 10.dp,
                    iconSize = 22.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist.ifBlank {
                            if (isArabic) "صوت محلي • ${track.formatLabel}" else "Local Audio • ${track.formatLabel}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.settings.visualizerEnabled) {
                    MiniAudioVisualizer(
                        snapshot = spectrum,
                        isPlaying = state.isPlaying,
                        enabled = true,
                        palette = state.settings.visualizerPalette,
                        performanceMode = state.settings.performanceMode,
                        barCount = 6,
                        width = 24.dp,
                        height = 18.dp,
                        accessibilityLabel = if (isArabic) "مصوّر الطيف المصغر" else "Mini audio visualizer"
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("music_mini_play_pause")
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) VidoxIcons.Pause else VidoxIcons.Play,
                        contentDescription = if (state.isPlaying) {
                            if (isArabic) "إيقاف مؤقت" else "Pause"
                        } else {
                            if (isArabic) "تشغيل" else "Play"
                        },
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.testTag("music_mini_next")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.SkipPrevious, // "|<" (<) visual glyph -> Next
                            contentDescription = if (isArabic) "التالي" else "Next"
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("music_mini_close")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Close,
                        contentDescription = if (isArabic) "إغلاق المشغل" else "Close player"
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            )
        }
    }
}
