package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.music.MusicLibraryRepository
import com.example.player.music.EQ_BAND_FREQUENCIES_HZ
import com.example.player.music.EqualizerPreset
import com.example.player.music.ExternalAudioIntentResolver
import com.example.player.music.MusicAudioSettings
import com.example.player.music.MusicDspAudioProcessor
import com.example.player.music.MusicLibraryGroup
import com.example.player.music.MusicLibrarySort
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.MusicPlaylist
import com.example.player.music.MusicRepeatMode
import com.example.player.music.MusicTrack
import com.example.player.music.Radix2Fft
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerPalette
import com.example.player.music.VisualizerStyle
import com.example.ui.music.AudioSpectrumVisualizer
import com.example.ui.music.MusicControlTab
import com.example.ui.music.MusicEqualizerSheet
import com.example.ui.music.MusicPlayerScreen
import com.example.ui.music.MusicScreenTab
import com.example.ui.theme.SafiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdvancedMusicPlayerRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sineWave(freqHz: Double, sampleRate: Int = 44100, length: Int = 1024, amplitude: Float = 0.8f): FloatArray {
        return FloatArray(length) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).toFloat()
        }
    }

    private fun rms(samples: FloatArray, start: Int = 0, step: Int = 1): Float {
        var sum = 0.0
        var count = 0
        var i = start
        while (i < samples.size) {
            sum += samples[i] * samples[i]
            count++
            i += step
        }
        return if (count == 0) 0f else sqrt(sum / count).toFloat()
    }

    @Test
    fun radix2Fft_detectsBassMidAndTrebleFrequenciesAccurately() {
        val sr = 44100
        val fft = Radix2Fft(1024)
        val binWidth = sr.toDouble() / 1024.0 // ~43.07 Hz

        val bass = sineWave(freqHz = 129.0, sampleRate = sr)
        val mid = sineWave(freqHz = 1034.0, sampleRate = sr)
        val treble = sineWave(freqHz = 8010.0, sampleRate = sr)

        assertEquals(129.0, fft.dominantFrequencyHz(bass, sr), binWidth)
        assertEquals(1034.0, fft.dominantFrequencyHz(mid, sr), binWidth)
        assertEquals(8010.0, fft.dominantFrequencyHz(treble, sr), binWidth)

        val bassBands = fft.computeLogBands(bass, sr, barCount = 24)
        val trebleBands = fft.computeLogBands(treble, sr, barCount = 24)

        val bassPeakIdx = bassBands.indices.maxByOrNull { bassBands[it] } ?: -1
        val treblePeakIdx = trebleBands.indices.maxByOrNull { trebleBands[it] } ?: -1

        assertTrue("Expected bass peak in lower third, got $bassPeakIdx", bassPeakIdx < 8)
        assertTrue("Expected treble peak in upper third, got $treblePeakIdx", treblePeakIdx >= 16)
    }

    @Test
    fun dspProcessor_tenBandEqAndBalanceAndSoftLimiterWorkWithoutClipping() {
        val sr = 44100
        val mono1k = sineWave(freqHz = 1000.0, sampleRate = sr, length = 4096, amplitude = 0.25f)
        val stereo1k = FloatArray(mono1k.size * 2) { i -> mono1k[i / 2] }

        // Flat baseline
        val flatProc = MusicDspAudioProcessor(MusicAudioSettings(limiterEnabled = false))
        val flatOut = flatProc.processBlockForTest(stereo1k, sr, channels = 2)

        // +12dB boost at 1kHz band (index 5)
        val boostedBands = MutableList(EQ_BAND_FREQUENCIES_HZ.size) { 0f }.apply { this[5] = 12f }
        val boostProc = MusicDspAudioProcessor(
            MusicAudioSettings(
                eqEnabled = true,
                preset = EqualizerPreset.CUSTOM,
                bandGainsDb = boostedBands,
                limiterEnabled = true
            )
        )
        val boostedOut = boostProc.processBlockForTest(stereo1k, sr, channels = 2)
        assertTrue(
            "Boosting 1kHz band must increase RMS energy",
            rms(boostedOut, start = 512) > rms(flatOut, start = 512) * 1.8f
        )

        // Left-only balance (balance = -1f) attenuates right channel (odd indices)
        val leftProc = MusicDspAudioProcessor(MusicAudioSettings(balance = -1f, limiterEnabled = true))
        val leftOut = leftProc.processBlockForTest(stereo1k, sr, channels = 2)
        assertTrue("Left channel stays loud", rms(leftOut, start = 0, step = 2) > 0.1f)
        assertTrue("Right channel muted when panned fully left", rms(leftOut, start = 1, step = 2) < 0.001f)

        // Extreme overdrive (+12dB on all 10 bands + max bass + max treble + full-scale sine wave)
        val loudMono = sineWave(freqHz = 100.0, sampleRate = sr, length = 4096, amplitude = 0.98f)
        val loudStereo = FloatArray(loudMono.size * 2) { i -> loudMono[i / 2] }
        val extremeProc = MusicDspAudioProcessor(
            MusicAudioSettings(
                eqEnabled = true,
                bandGainsDb = List(EQ_BAND_FREQUENCIES_HZ.size) { 12f },
                bassBoost = 1f,
                treble = 1f,
                limiterEnabled = true
            )
        )
        val limitedOut = extremeProc.processBlockForTest(loudStereo, sr, channels = 2)
        assertTrue("Soft limiter must prevent NaN/Inf and stay strictly inside [-1, 1]",
            limitedOut.all { !it.isNaN() && !it.isInfinite() && abs(it) <= 1.0f }
        )
    }

    @Test
    fun manifestAndResolver_supportAllAudioFormatsWithoutBroadStoragePermissions() {
        val context = ApplicationProvider.getApplicationContext<SafiApplication>()
        val pm = context.packageManager

        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            "READ_MEDIA_AUDIO must be declared for automatic MediaStore music library discovery",
            requested.contains(Manifest.permission.READ_MEDIA_AUDIO)
        )
        assertFalse(requested.contains("android.permission.READ_MEDIA_VIDEO"))
        assertFalse(requested.contains("android.permission.READ_MEDIA_IMAGES"))
        assertFalse(requested.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))

        val mimeChecks = listOf(
            "audio/mpeg",
            "audio/wav",
            "audio/flac",
            "audio/aac",
            "audio/mp4",
            "audio/ogg",
            "audio/opus",
            "audio/x-ms-wma",
            "application/ogg",
            "application/x-flac"
        )
        for (mime in mimeChecks) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply { type = mime }
            val sendResolved = pm.queryIntentActivities(sendIntent, PackageManager.MATCH_DEFAULT_ONLY)
            assertTrue(
                "MainActivity must handle ACTION_SEND for $mime",
                sendResolved.any { it.activityInfo.packageName == context.packageName }
            )

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse("content://example.provider/audio/track"), mime)
            }
            val viewResolved = pm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
            assertTrue(
                "MainActivity must handle ACTION_VIEW for $mime",
                viewResolved.any { it.activityInfo.packageName == context.packageName }
            )
        }

        // Security: reject private internal file:// URIs
        val privateFile = File(context.filesDir, "secret.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val privateIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(privateFile), "audio/mpeg")
        }
        assertNull(ExternalAudioIntentResolver.resolve(context, privateIntent))

        // Ignore non-audio intents
        val videoIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://example.provider/video/clip.mp4"), "video/mp4")
        }
        assertNull(ExternalAudioIntentResolver.resolve(context, videoIntent))

        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://example.com")
        }
        assertNull(ExternalAudioIntentResolver.resolve(context, textIntent))

        assertTrue(ExternalAudioIntentResolver.isAudioMimeOrExtension(null, "song.opus"))
        assertTrue(ExternalAudioIntentResolver.isAudioMimeOrExtension(null, "song.wma"))
        assertFalse(ExternalAudioIntentResolver.isAudioMimeOrExtension("video/mp4", "movie.mp4"))
    }

    @Test
    fun repositoryJson_roundTripsAudioSettingsAndPlaylistsFaithfully() {
        val original = MusicAudioSettings(
            eqEnabled = true,
            preset = EqualizerPreset.ROCK,
            bandGainsDb = listOf(4f, 3f, 2f, -1f, -2f, 0.5f, 2.5f, 4f, 4.5f, 3.5f),
            bassBoost = 0.42f,
            treble = 0.18f,
            balance = -0.25f,
            volume = 0.85f,
            speed = 1.25f,
            pitch = 0.90f,
            limiterEnabled = true,
            visualizerEnabled = true,
            visualizerStyle = VisualizerStyle.CIRCULAR_SPECTRUM,
            visualizerPalette = VisualizerPalette.AURORA,
            visualizerBarCount = 48,
            visualizerSensitivity = 1.6f,
            visualizerSmoothing = 0.72f
        )

        val decoded = MusicLibraryRepository.decodeSettings(MusicLibraryRepository.encodeSettings(original))
        assertEquals(original.preset, decoded.preset)
        assertEquals(original.bandGainsDb.size, decoded.bandGainsDb.size)
        assertEquals(original.bandGainsDb[0], decoded.bandGainsDb[0], 0.01f)
        assertEquals(original.bassBoost, decoded.bassBoost, 0.01f)
        assertEquals(original.treble, decoded.treble, 0.01f)
        assertEquals(original.balance, decoded.balance, 0.01f)
        assertEquals(original.speed, decoded.speed, 0.01f)
        assertEquals(original.pitch, decoded.pitch, 0.01f)
        assertEquals(original.visualizerStyle, decoded.visualizerStyle)
        assertEquals(original.visualizerPalette, decoded.visualizerPalette)
        assertEquals(original.visualizerBarCount, decoded.visualizerBarCount)

        val playlists = listOf(
            MusicPlaylist(id = "pl1", name = "Workout", trackIds = listOf("t1", "t2"), createdAtMs = 100L),
            MusicPlaylist(id = "pl2", name = "Chill", trackIds = listOf("t3"), createdAtMs = 200L)
        )
        val decodedPl = MusicLibraryRepository.decodePlaylists(MusicLibraryRepository.encodePlaylists(playlists))
        assertEquals(2, decodedPl.size)
        assertEquals("Workout", decodedPl[0].name)
        assertEquals(listOf("t1", "t2"), decodedPl[0].trackIds)
    }

    @Test
    fun repeatMode_cyclesOffAllOne() {
        assertEquals(MusicRepeatMode.ALL, MusicRepeatMode.OFF.next())
        assertEquals(MusicRepeatMode.ONE, MusicRepeatMode.ALL.next())
        assertEquals(MusicRepeatMode.OFF, MusicRepeatMode.ONE.next())
    }

    @Test
    fun musicPlayerScreen_rendersNowPlayingAndEqualizerSheetAndAllVisualizerStyles() {
        val sampleTrack = MusicTrack(
            id = "t1",
            uri = "content://example/audio/demo.flac",
            title = "Midnight Echo",
            artist = "VIDOX Studio",
            album = "Hi-Res Session",
            durationMs = 215_000L,
            mimeType = "audio/flac",
            formatLabel = "FLAC"
        )
        val sampleSnapshot = SpectrumSnapshot(
            bands = FloatArray(32) { i -> ((i % 8) + 1) / 10f },
            peaks = FloatArray(32) { i -> (((i % 8) + 2) / 10f).coerceAtMost(1f) },
            waveform = FloatArray(64) { i -> sin(i * 0.3).toFloat() * 0.6f },
            bassEnergy = 0.65f,
            midEnergy = 0.48f,
            trebleEnergy = 0.32f,
            timestampMs = 1L
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(sampleTrack),
            queue = listOf(sampleTrack),
            currentIndex = 0,
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = 215_000L
        )

        var lastSettings: MusicAudioSettings? = null
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                MusicPlayerScreen(
                    state = state,
                    spectrum = sampleSnapshot,
                    repository = null,
                    initialTab = MusicScreenTab.NOW_PLAYING,
                    onBack = {},
                    onVisibilityChanged = {},
                    onAddFolderClick = {},
                    onPickFilesClick = {},
                    onRemoveFolder = {},
                    onRefreshLibrary = {},
                    onPlayTrack = { _, _ -> },
                    onPlayQueueIndex = {},
                    onAddToQueue = {},
                    onRemoveQueueIndex = {},
                    onMoveQueueItem = { _, _ -> },
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeekTo = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSettingsChange = { lastSettings = it },
                    onPresetSelected = {},
                    onBandGainChange = { _, _ -> },
                    onResetAudioControls = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onAddTrackToPlaylist = { _, _ -> },
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("music_now_playing_title").assertIsDisplayed()
        composeRule.onNodeWithTag("music_play_pause_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("music_visualizer_container").performScrollTo().performClick()
        assertNotNull(lastSettings)
        assertEquals(VisualizerStyle.CIRCULAR_SPECTRUM, lastSettings?.visualizerStyle)

        // Open Equalizer sheet and verify 10-band EQ preset + Speed/Pitch + Visualizer tabs
        composeRule.onNodeWithTag("music_quick_eq_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("eq_preset_ROCK").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_band_slider_0").assertExists()
        assertEquals(10, EQ_BAND_FREQUENCIES_HZ.size)

        composeRule.onNodeWithTag("music_sheet_tab_SPEED_PITCH").performClick()
        composeRule.onNodeWithTag("music_speed_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("music_pitch_slider").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("music_sheet_tab_VISUALIZER").performClick()
        VisualizerStyle.entries.forEach { style ->
            composeRule.onNodeWithTag("visualizer_style_chip_${style.name}").assertExists()
        }
    }

    @Test
    fun allEightVisualizerStyles_renderWithoutError() {
        val snapshot = SpectrumSnapshot(
            bands = FloatArray(32) { 0.45f },
            peaks = FloatArray(32) { 0.65f },
            waveform = FloatArray(64) { i -> sin(i * 0.25).toFloat() * 0.5f },
            bassEnergy = 0.5f,
            midEnergy = 0.4f,
            trebleEnergy = 0.3f,
            timestampMs = 10L
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                Column {
                    VisualizerStyle.entries.forEach { style ->
                        Box(modifier = Modifier.size(width = 200.dp, height = 60.dp)) {
                            AudioSpectrumVisualizer(
                                snapshot = snapshot,
                                style = style,
                                palette = VisualizerPalette.VIDOX_NEON,
                                enabled = true,
                                isPlaying = true
                            )
                        }
                    }
                }
            }
        }
        VisualizerStyle.entries.forEach { style ->
            composeRule.onNodeWithTag("audio_spectrum_visualizer_${style.name}").assertExists()
        }
    }

    @Test
    fun mediaStoreHelpers_cleanMetadataExtractFoldersAndResolveApi34Permission() {
        assertEquals("", MusicLibraryRepository.cleanMetadataTag(null))
        assertEquals("", MusicLibraryRepository.cleanMetadataTag(""))
        assertEquals("", MusicLibraryRepository.cleanMetadataTag("<unknown>"))
        assertEquals("", MusicLibraryRepository.cleanMetadataTag("UNKNOWN"))
        assertEquals("Fairuz", MusicLibraryRepository.cleanMetadataTag("  Fairuz  "))

        assertEquals("Rock", MusicLibraryRepository.extractFolderName("Music/Rock/song.mp3"))
        assertEquals("Download", MusicLibraryRepository.extractFolderName("Download/"))
        assertEquals("Audiobooks", MusicLibraryRepository.extractFolderName("primary:Music/Audiobooks/ch1.m4a"))
        assertEquals("", MusicLibraryRepository.extractFolderName(""))

        // Robolectric config is sdk = 34 (API 33+)
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, MusicLibraryRepository.requiredAudioReadPermission())

        // Verify VIDOX Spectrum default palette starts green -> teal/cyan -> violet/purple
        val neon = VisualizerPalette.VIDOX_NEON
        assertEquals(0xFF00E676, neon.startColorHex)
        assertEquals(0xFF00E5FF, neon.midColorHex)
        assertEquals(0xFF7C4DFF, neon.endColorHex)
    }

    @Test
    fun nowPlaying_showsHeroVisualizerUnknownArtistFallbackAndTotalDurationWithoutFormatBadge() {
        val sampleTrack = MusicTrack(
            id = "t_unknown",
            uri = "content://media/external/audio/media/42",
            title = "Instrumental Track",
            artist = "",
            album = "",
            durationMs = 195_000L,
            sizeBytes = 4_200_000L,
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            folderName = "Music"
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(sampleTrack),
            queue = listOf(sampleTrack),
            currentIndex = 0,
            isPlaying = false,
            positionMs = 30_000L,
            durationMs = 195_000L
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                MusicPlayerScreen(
                    state = state,
                    spectrum = SpectrumSnapshot(),
                    repository = null,
                    initialTab = MusicScreenTab.NOW_PLAYING,
                    onBack = {},
                    onVisibilityChanged = {},
                    onAddFolderClick = {},
                    onPickFilesClick = {},
                    onRemoveFolder = {},
                    onRefreshLibrary = {},
                    onPlayTrack = { _, _ -> },
                    onPlayQueueIndex = {},
                    onAddToQueue = {},
                    onRemoveQueueIndex = {},
                    onMoveQueueItem = { _, _ -> },
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeekTo = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSettingsChange = {},
                    onPresetSelected = {},
                    onBandGainChange = { _, _ -> },
                    onResetAudioControls = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onAddTrackToPlaylist = { _, _ -> },
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("music_visualizer_container").assertIsDisplayed()
        composeRule.onNodeWithTag("music_now_playing_artist").assertTextContains("فنان غير معروف")
        composeRule.onNodeWithTag("music_total_duration").performScrollTo().assertIsDisplayed()
        // Old album art overlay format badge ("MP3") must NOT appear on Now Playing
        composeRule.onNodeWithText("MP3").assertDoesNotExist()
    }

    @Test
    fun libraryTab_displaysPermissionCardOrganizationGroupsAndSortControls() {
        var permissionRequested = false
        var selectedGroup: MusicLibraryGroup? = null
        var selectedSort: MusicLibrarySort? = null

        val track = MusicTrack(
            id = "t_lib_1",
            uri = "content://media/external/audio/media/99",
            title = "Night Drive",
            artist = "",
            album = "Sessions",
            durationMs = 200_000L,
            sizeBytes = 5_242_880L,
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            folderName = "Downloads"
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(track),
            hasAudioPermission = false,
            libraryGroup = MusicLibraryGroup.SONGS,
            librarySort = MusicLibrarySort.DATE_DESC
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                MusicPlayerScreen(
                    state = state,
                    spectrum = SpectrumSnapshot(),
                    repository = null,
                    initialTab = MusicScreenTab.LIBRARY,
                    onBack = {},
                    onVisibilityChanged = {},
                    onRequestAudioPermission = { permissionRequested = true },
                    onLibraryGroupChange = { selectedGroup = it },
                    onLibrarySortChange = { selectedSort = it },
                    onAddFolderClick = {},
                    onPickFilesClick = {},
                    onRemoveFolder = {},
                    onRefreshLibrary = {},
                    onPlayTrack = { _, _ -> },
                    onPlayQueueIndex = {},
                    onAddToQueue = {},
                    onRemoveQueueIndex = {},
                    onMoveQueueItem = { _, _ -> },
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeekTo = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSettingsChange = {},
                    onPresetSelected = {},
                    onBandGainChange = { _, _ -> },
                    onResetAudioControls = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onAddTrackToPlaylist = { _, _ -> },
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("music_permission_card").assertIsDisplayed()
        composeRule.onNodeWithTag("music_grant_permission_button").performClick()
        assertTrue(permissionRequested)

        MusicLibraryGroup.entries.forEach { group ->
            composeRule.onNodeWithTag("music_group_${group.name}").assertExists()
        }
        composeRule.onNodeWithTag("music_group_ARTISTS").performClick()
        assertEquals(MusicLibraryGroup.ARTISTS, selectedGroup)

        composeRule.onNodeWithTag("music_library_sort_button").performClick()
        composeRule.onNodeWithTag("music_sort_DURATION_DESC").performClick()
        assertEquals(MusicLibrarySort.DURATION_DESC, selectedSort)
    }
}
