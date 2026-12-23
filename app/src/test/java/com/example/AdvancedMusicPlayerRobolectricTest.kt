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
import com.example.player.music.MusicAudioEngine
import com.example.player.music.MusicAudioSettings
import com.example.player.music.MusicDspAudioProcessor
import com.example.player.music.MusicLibraryGroup
import com.example.player.music.MusicLibrarySort
import com.example.player.music.MusicPlaybackController
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.MusicPlaylist
import com.example.player.music.MusicRepeatMode
import com.example.player.music.MusicSleepTimerManager
import com.example.player.music.MusicTrack
import com.example.player.music.Radix2Fft
import com.example.player.music.SLEEP_TIMER_PRESET_MINUTES
import com.example.player.music.SleepTimerMode
import com.example.player.music.SleepTimerState
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerCategory
import com.example.player.music.VisualizerPalette
import com.example.player.music.VisualizerSelectionMode
import com.example.player.music.VisualizerStyle
import com.example.player.music.pickNextRandomVisualizerStyle
import com.example.ui.music.AudioSpectrumVisualizer
import com.example.ui.music.MiniAudioVisualizer
import com.example.ui.music.MusicControlTab
import com.example.ui.music.MusicEqualizerSheet
import com.example.ui.music.MusicMiniPlayerBar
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
        assertEquals(VisualizerStyle.GRADIENT_SPECTRUM, lastSettings?.visualizerStyle)

        // Open Equalizer sheet and verify 10-band EQ preset + Speed/Pitch + Visualizer tabs
        composeRule.onNodeWithTag("music_quick_eq_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("eq_preset_ROCK").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_band_slider_0").assertExists()
        assertEquals(10, EQ_BAND_FREQUENCIES_HZ.size)

        composeRule.onNodeWithTag("music_sheet_tab_SPEED_PITCH").performClick()
        composeRule.onNodeWithTag("music_speed_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("music_pitch_slider").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("music_sheet_tab_VISUALIZER").performClick()
        composeRule.onNodeWithTag("visualizer_cat_ALL").assertExists()
        VisualizerCategory.entries.forEach { cat ->
            composeRule.onNodeWithTag("visualizer_cat_${cat.name}").assertExists()
        }
        composeRule.onNodeWithTag("visualizer_confirm_apply_button").assertExists()
        composeRule.onNodeWithTag("visualizer_style_chip_CLASSIC_EQUALIZER").assertExists()
    }

    @Test
    fun allSixtyOneVisualizerStyles_renderWithoutError() {
        val snapshot = SpectrumSnapshot(
            bands = FloatArray(32) { 0.45f },
            peaks = FloatArray(32) { 0.65f },
            waveform = FloatArray(64) { i -> sin(i * 0.25).toFloat() * 0.5f },
            bassEnergy = 0.5f,
            midEnergy = 0.4f,
            trebleEnergy = 0.3f,
            timestampMs = 10L
        )
        val fullConfig = MusicAudioSettings(
            dynamicColorEnabled = true,
            bassReaction = 1.4f,
            glowIntensity = 0.9f,
            reflectionEnabled = true,
            reflectionIntensity = 0.5f,
            backgroundEffectsEnabled = true,
            performanceMode = false
        ).renderConfig()
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                Column {
                    VisualizerStyle.entries.forEach { style ->
                        Box(modifier = Modifier.size(width = 160.dp, height = 40.dp)) {
                            AudioSpectrumVisualizer(
                                snapshot = snapshot,
                                style = style,
                                palette = VisualizerPalette.VIDOX_NEON,
                                enabled = true,
                                isPlaying = true,
                                config = fullConfig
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
    fun miniAudioVisualizer_rendersWhenEnabledAndStopsWhenDisabled() {
        val snapshot = SpectrumSnapshot(
            bands = FloatArray(32) { 0.55f },
            peaks = FloatArray(32) { 0.7f },
            bassEnergy = 0.6f,
            timestampMs = 5L
        )
        val showMini = androidx.compose.runtime.mutableStateOf(true)
        val playing = androidx.compose.runtime.mutableStateOf(true)
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                MiniAudioVisualizer(
                    snapshot = snapshot,
                    isPlaying = playing.value,
                    enabled = showMini.value,
                    palette = VisualizerPalette.VIDOX_NEON
                )
            }
        }
        composeRule.onNodeWithTag("mini_audio_visualizer").assertIsDisplayed()

        // Pause keeps calm idle bars visible
        composeRule.runOnIdle { playing.value = false }
        composeRule.onNodeWithTag("mini_audio_visualizer").assertIsDisplayed()

        // Disable removes mini visualizer cleanly
        composeRule.runOnIdle { showMini.value = false }
        composeRule.onNodeWithTag("mini_audio_visualizer").assertDoesNotExist()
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

    @Test
    fun sleepTimerManager_preventsEarlyStopHandlesExpiryCancelEndOfTrackAndEndOfPlaylist() {
        val context = ApplicationProvider.getApplicationContext<SafiApplication>()
        var nowMs = 1_000_000L
        var pauseCalls = 0
        val manager = MusicSleepTimerManager(
            context = context,
            elapsedRealtimeMs = { nowMs },
            isTestMode = true
        )
        manager.attachServiceCallbacks(
            onPauseNow = { pauseCalls++ },
            onScheduleExactDelay = {},
            onCancelScheduledDelay = {}
        )

        // Presets and custom duration validation
        assertEquals(listOf(15, 30, 45, 60, 90, 120), SLEEP_TIMER_PRESET_MINUTES)
        assertFalse(manager.setDuration(0, 0))
        assertTrue(manager.setDuration(1, 15))
        assertEquals(75 * 60_000L, manager.state.value.totalDurationMs)
        assertEquals("01:15:00", manager.state.value.formatRemaining())

        // Early wake-up must NOT pause playback
        nowMs += 30 * 60_000L
        val triggeredEarly = manager.onTimerTrigger()
        assertFalse("Timer must never pause before target elapsed time", triggeredEarly)
        assertEquals(0, pauseCalls)
        assertEquals(SleepTimerMode.DURATION, manager.state.value.mode)
        assertEquals(45 * 60_000L, manager.state.value.remainingMs)

        // Replacing timer cancels old target
        val oldTarget = manager.state.value.targetElapsedMs
        manager.setDurationMinutes(15)
        assertFalse("Stale alarm intent must be ignored", manager.onTimerTrigger(targetElapsedFromIntent = oldTarget))
        assertEquals(0, pauseCalls)

        // Exact expiry pauses immediately
        nowMs += 15 * 60_000L
        val triggeredExact = manager.onTimerTrigger()
        assertTrue(triggeredExact)
        assertEquals(1, pauseCalls)
        assertEquals(SleepTimerMode.OFF, manager.state.value.mode)
        assertNotNull(manager.state.value.statusNoticeAr)

        // Cancel does NOT pause playback
        manager.setDurationMinutes(30)
        manager.cancelTimer()
        assertEquals(1, pauseCalls)
        assertEquals(SleepTimerMode.OFF, manager.state.value.mode)

        // End of track stops on first auto transition
        manager.setEndOfTrack("track_1")
        assertTrue(manager.shouldPauseOnAutoTransition(0, 1, 3, isRepeatTransition = false))
        assertEquals(2, pauseCalls)

        // End of playlist waits until wrapping/reaching final item
        manager.setEndOfPlaylist()
        assertFalse(manager.shouldPauseOnAutoTransition(0, 1, 3, isRepeatTransition = false))
        assertFalse(manager.shouldPauseOnAutoTransition(1, 2, 3, isRepeatTransition = false))
        assertTrue(manager.shouldPauseOnAutoTransition(2, 0, 3, isRepeatTransition = false))
        assertEquals(3, pauseCalls)

        // Natural STATE_ENDED also triggers End of Playlist
        manager.setEndOfPlaylist()
        assertTrue(manager.onPlaybackEnded())
        assertEquals(4, pauseCalls)
    }

    @Test
    fun repositoryJson_persistsAllSixtyOneVisualizerStylesAndProEffects() {
        assertEquals(62, VisualizerStyle.entries.size)
        VisualizerCategory.entries.forEach { category ->
            assertTrue(
                "Category $category must contain styles",
                VisualizerStyle.entries.any { it.category == category }
            )
        }
        VisualizerStyle.entries.forEach { style ->
            val encoded = MusicLibraryRepository.encodeSettings(
                MusicAudioSettings(visualizerStyle = style)
            )
            val decoded = MusicLibraryRepository.decodeSettings(encoded)
            assertEquals("Failed round-trip for $style", style, decoded.visualizerStyle)
        }

        // Pro visual effects persistence round-trip
        val pro = MusicAudioSettings(
            dynamicColorEnabled = true,
            bassReaction = 1.65f,
            glowIntensity = 1.15f,
            visualizerSensitivity = 1.85f,
            reflectionEnabled = false,
            reflectionIntensity = 0.62f,
            backgroundEffectsEnabled = true,
            performanceMode = true
        )
        val decodedPro = MusicLibraryRepository.decodeSettings(MusicLibraryRepository.encodeSettings(pro))
        assertTrue(decodedPro.dynamicColorEnabled)
        assertEquals(1.65f, decodedPro.bassReaction, 0.01f)
        assertEquals(1.15f, decodedPro.glowIntensity, 0.01f)
        assertEquals(1.85f, decodedPro.visualizerSensitivity, 0.01f)
        assertFalse(decodedPro.reflectionEnabled)
        assertEquals(0.62f, decodedPro.reflectionIntensity, 0.01f)
        assertTrue(decodedPro.backgroundEffectsEnabled)
        assertTrue(decodedPro.performanceMode)

        // Performance mode cleanly suppresses expensive layers in renderConfig()
        val perfConfig = decodedPro.renderConfig()
        assertEquals(0f, perfConfig.glowIntensity, 0.001f)
        assertFalse(perfConfig.reflectionEnabled)
        assertEquals(0f, perfConfig.reflectionIntensity, 0.001f)
        assertFalse(perfConfig.backgroundEffectsEnabled)
        assertTrue(perfConfig.performanceMode)

        // Default and missing-key JSON fall back to CLASSIC_EQUALIZER (معادل كلاسيكي)
        assertEquals(VisualizerStyle.CLASSIC_EQUALIZER, MusicAudioSettings().visualizerStyle)
        assertEquals(VisualizerStyle.CLASSIC_EQUALIZER, MusicLibraryRepository.decodeSettings("{}").visualizerStyle)

        // Legacy JSON defaults remain safe
        val legacy = MusicLibraryRepository.decodeSettings("""{"visualizerStyle":"NEON_SPECTRUM"}""")
        assertFalse(legacy.dynamicColorEnabled)
        assertFalse(legacy.backgroundEffectsEnabled)
        assertFalse(legacy.performanceMode)
        assertTrue(legacy.reflectionEnabled)
    }

    @Test
    fun playerTitleAndSleepTimerSheet_renderUpdatedArabicTitleAndControls() {
        var presetPicked: Int? = null
        var endOfTrackPicked = false
        var endOfPlaylistPicked = false
        val track = MusicTrack(
            id = "t_sleep",
            uri = "content://media/external/audio/media/55",
            title = "Quiet Rain",
            artist = "VIDOX",
            durationMs = 180_000L
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(track),
            queue = listOf(track),
            currentIndex = 0,
            sleepTimer = SleepTimerState(
                mode = SleepTimerMode.DURATION,
                totalDurationMs = 30 * 60_000L,
                remainingMs = 25 * 60_000L
            )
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
                    onDismissError = {},
                    onSetSleepTimerMinutes = { presetPicked = it },
                    onSetSleepTimerEndOfTrack = { endOfTrackPicked = true },
                    onSetSleepTimerEndOfPlaylist = { endOfPlaylistPicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("music_player_title").assertTextContains("مشغل موسيقى")
        composeRule.onNodeWithText("مشغل الموسيقى المتقدم").assertDoesNotExist()
        composeRule.onNodeWithTag("sleep_timer_active_chip").assertIsDisplayed().assertTextContains("25:00")

        composeRule.onNodeWithTag("music_open_sleep_timer_topbar").performClick()
        SLEEP_TIMER_PRESET_MINUTES.forEach { min ->
            composeRule.onNodeWithTag("sleep_timer_preset_$min").assertExists()
        }
        composeRule.onNodeWithTag("sleep_timer_preset_45").performClick()
        assertEquals(45, presetPicked)

        composeRule.onNodeWithTag("sleep_timer_end_of_track_button").performScrollTo().performClick()
        assertTrue(endOfTrackPicked)

        composeRule.onNodeWithTag("sleep_timer_end_of_playlist_button").performScrollTo().performClick()
        assertTrue(endOfPlaylistPicked)
    }

    @Test
    fun visualizerRandomMode_defaultsOffAvoidsRepeatsPreservesManualAndPersists() {
        // 1. New user defaults to MANUAL (Random Auto OFF)
        val defaultSettings = MusicAudioSettings()
        assertEquals(VisualizerSelectionMode.MANUAL, defaultSettings.visualizerSelectionMode)

        // 2. Non-repeating helper over 100 consecutive transitions
        val seeded = kotlin.random.Random(42)
        var prev: VisualizerStyle? = null
        repeat(100) {
            val next = pickNextRandomVisualizerStyle(previous = prev, random = seeded)
            if (prev != null) {
                assertTrue("Style must not repeat back-to-back ($prev -> $next)", next != prev)
            }
            prev = next
        }

        // 3. Persistence round-trip + safe default for legacy JSON without mode field
        val savedManualAndRandom = MusicAudioSettings(
            visualizerStyle = VisualizerStyle.FIRE_SPECTRUM,
            visualizerSelectionMode = VisualizerSelectionMode.RANDOM_AUTO
        )
        val decoded = MusicLibraryRepository.decodeSettings(
            MusicLibraryRepository.encodeSettings(savedManualAndRandom)
        )
        assertEquals(VisualizerStyle.FIRE_SPECTRUM, decoded.visualizerStyle)
        assertEquals(VisualizerSelectionMode.RANDOM_AUTO, decoded.visualizerSelectionMode)

        val legacyDecoded = MusicLibraryRepository.decodeSettings("""{"visualizerStyle":"NEON_SPECTRUM"}""")
        assertEquals(VisualizerStyle.NEON_SPECTRUM, legacyDecoded.visualizerStyle)
        assertEquals(VisualizerSelectionMode.MANUAL, legacyDecoded.visualizerSelectionMode)

        // 4. Controller lifecycle: off by default, changes only on new track, manual style untouched
        val app = ApplicationProvider.getApplicationContext<SafiApplication>()
        val controller = MusicPlaybackController(
            context = app,
            repository = app.musicLibraryRepository,
            audioEngine = MusicAudioEngine(),
            sleepTimerManager = MusicSleepTimerManager(app, isTestMode = true),
            styleRandom = kotlin.random.Random(123)
        )
        try {
            val songA = MusicTrack(id = "a", uri = "content://media/audio/1", title = "Song A")
            val songB = MusicTrack(id = "b", uri = "content://media/audio/2", title = "Song B")

            controller.selectManualVisualizerStyle(VisualizerStyle.MOUNTAIN_SPECTRUM)
            controller.maybeRollRandomVisualizerForTrack(songA)
            assertNull("Manual mode must not roll random style", controller.state.value.activeRandomVisualizerStyle)
            assertEquals(VisualizerStyle.MOUNTAIN_SPECTRUM, controller.state.value.effectiveVisualizerStyle)

            // Enable Random Auto -> Song A gets a random style while manual choice stays saved
            controller.setVisualizerSelectionMode(VisualizerSelectionMode.RANDOM_AUTO)
            controller.maybeRollRandomVisualizerForTrack(songA)
            val styleForA = controller.state.value.effectiveVisualizerStyle
            assertNotNull(controller.state.value.activeRandomVisualizerStyle)
            assertEquals(VisualizerStyle.MOUNTAIN_SPECTRUM, controller.state.value.settings.visualizerStyle)

            // Same song re-notified -> style stays fixed during the same song
            controller.maybeRollRandomVisualizerForTrack(songA)
            assertEquals(styleForA, controller.state.value.effectiveVisualizerStyle)

            // Next song B -> picks a new style != styleForA
            controller.maybeRollRandomVisualizerForTrack(songB)
            val styleForB = controller.state.value.effectiveVisualizerStyle
            assertTrue("Song B must get a different style than Song A", styleForB != styleForA)

            // Switch back to Manual -> saved manual style restored immediately, random cleared
            controller.setVisualizerSelectionMode(VisualizerSelectionMode.MANUAL)
            assertNull(controller.state.value.activeRandomVisualizerStyle)
            assertEquals(VisualizerStyle.MOUNTAIN_SPECTRUM, controller.state.value.effectiveVisualizerStyle)
        } finally {
            controller.releaseController()
        }
    }

    @Test
    fun visualizerSettingsSheet_exposesManualAndRandomAutoModeToggles() {
        var modePicked: VisualizerSelectionMode? = null
        var manualStylePicked: VisualizerStyle? = null

        val state = MusicPlayerUiState(
            settings = MusicAudioSettings(
                visualizerStyle = VisualizerStyle.GRADIENT_SPECTRUM,
                visualizerSelectionMode = VisualizerSelectionMode.RANDOM_AUTO
            ),
            activeRandomVisualizerStyle = VisualizerStyle.NEON_SPECTRUM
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
                    onDismissError = {},
                    onVisualizerModeChange = { modePicked = it },
                    onSelectManualVisualizerStyle = { manualStylePicked = it }
                )
            }
        }

        // Badge shows active random style + Auto indicator
        composeRule.onNodeWithText("طيف نيون • عشوائي", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("music_quick_visualizer_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("visualizer_mode_MANUAL").performClick()
        assertEquals(VisualizerSelectionMode.MANUAL, modePicked)

        composeRule.onNodeWithTag("visualizer_mode_RANDOM_AUTO").performClick()
        assertEquals(VisualizerSelectionMode.RANDOM_AUTO, modePicked)

        // Category filter + preview before apply + explicit Confirm & Apply
        composeRule.onNodeWithTag("visualizer_cat_ENERGY_PARTICLES").performScrollTo().performClick()
        composeRule.onNodeWithTag("visualizer_style_chip_FIRE_SPECTRUM").performScrollTo().performClick()
        assertNull("Selecting a card must preview before explicit confirm", manualStylePicked)

        composeRule.onNodeWithTag("visualizer_confirm_apply_button").performScrollTo().performClick()
        assertEquals(VisualizerStyle.FIRE_SPECTRUM, manualStylePicked)

        // All 7 pro effect controls exist
        composeRule.onNodeWithTag("visualizer_dynamic_color_switch").assertExists()
        composeRule.onNodeWithTag("visualizer_bass_reaction_slider").assertExists()
        composeRule.onNodeWithTag("visualizer_glow_intensity_slider").assertExists()
        composeRule.onNodeWithTag("visualizer_sensitivity_slider").assertExists()
        composeRule.onNodeWithTag("visualizer_reflection_switch").assertExists()
        composeRule.onNodeWithTag("visualizer_reflection_intensity_slider").assertExists()
        composeRule.onNodeWithTag("visualizer_background_effects_switch").assertExists()
        composeRule.onNodeWithTag("visualizer_performance_mode_switch").assertExists()
    }

    @Test
    fun transportButtons_arabicRtlMatchesLeftNextAndRightPrevious() {
        var nextClicks = 0
        var prevClicks = 0
        var miniNextClicks = 0
        val track = MusicTrack(
            id = "t_rtl",
            uri = "content://media/external/audio/media/7",
            title = "اختبار التنقل",
            artist = "VIDOX",
            durationMs = 120_000L
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(track),
            queue = listOf(track),
            currentIndex = 0,
            isPlaying = true
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                Column {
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
                        onSkipNext = { nextClicks++ },
                        onSkipPrevious = { prevClicks++ },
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
                        onDismissError = {},
                        modifier = Modifier.weight(1f)
                    )
                    MusicMiniPlayerBar(
                        state = state,
                        repository = null,
                        onOpenPlayer = {},
                        onTogglePlayPause = {},
                        onSkipNext = { miniNextClicks++ },
                        onClose = {}
                    )
                }
            }
        }

        val nextNode = composeRule.onNodeWithTag("music_next_button").performScrollTo()
        val playNode = composeRule.onNodeWithTag("music_play_pause_button").performScrollTo()
        val prevNode = composeRule.onNodeWithTag("music_previous_button").performScrollTo()

        val nextBounds = nextNode.fetchSemanticsNode().boundsInRoot
        val playBounds = playNode.fetchSemanticsNode().boundsInRoot
        val prevBounds = prevNode.fetchSemanticsNode().boundsInRoot

        assertTrue(
            "In Arabic RTL, Next button (|<) must be physically LEFT of Play/Pause ($nextBounds vs $playBounds)",
            nextBounds.left < playBounds.left
        )
        assertTrue(
            "In Arabic RTL, Previous button (>|) must be physically RIGHT of Play/Pause ($prevBounds vs $playBounds)",
            prevBounds.left > playBounds.left
        )

        nextNode.performClick()
        assertEquals(1, nextClicks)
        assertEquals(0, prevClicks)

        prevNode.performClick()
        assertEquals(1, nextClicks)
        assertEquals(1, prevClicks)

        composeRule.onNodeWithTag("music_mini_next").performClick()
        assertEquals(1, miniNextClicks)
    }

    @Test
    fun radialTimerRing_rendersCenteredCounterAndPersists() {
        val snapshot = SpectrumSnapshot(
            bands = FloatArray(32) { i -> 0.25f + (i % 5) * 0.14f },
            peaks = FloatArray(32) { 0.8f },
            bassEnergy = 0.65f,
            timestampMs = 42L
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                Box(modifier = Modifier.size(width = 240.dp, height = 220.dp)) {
                    AudioSpectrumVisualizer(
                        snapshot = snapshot,
                        style = VisualizerStyle.RADIAL_TIMER_RING,
                        palette = VisualizerPalette.VIDOX_NEON,
                        enabled = true,
                        isPlaying = true,
                        playbackPositionMs = 129_000L, // 2:09
                        playbackDurationMs = 260_000L
                    )
                }
            }
        }
        composeRule.onNodeWithTag("audio_spectrum_visualizer_RADIAL_TIMER_RING").assertIsDisplayed()
        composeRule.onNodeWithTag("radial_timer_counter").assertIsDisplayed().assertTextContains("2:09")

        val encoded = MusicLibraryRepository.encodeSettings(
            MusicAudioSettings(visualizerStyle = VisualizerStyle.RADIAL_TIMER_RING)
        )
        val decoded = MusicLibraryRepository.decodeSettings(encoded)
        assertEquals(VisualizerStyle.RADIAL_TIMER_RING, decoded.visualizerStyle)
    }

    @Test
    fun whatsappAudio_omitsForcedMimeTypeForContainerSniffing() {
        val whatsappTrack = MusicTrack(
            id = "ms_wa_15",
            uri = "content://media/external/audio/media/5015",
            title = "AUD-20240916-WA0015",
            album = "اغاني حمدان",
            mimeType = "audio/mpeg",
            formatLabel = "MP3"
        )
        assertTrue(MusicPlaybackController.shouldOmitMimeTypeForSniff(whatsappTrack))

        val genericMimeTrack = MusicTrack(
            id = "ms_generic",
            uri = "content://media/external/audio/media/6001",
            title = "Voice Note",
            mimeType = "application/octet-stream",
            formatLabel = "AUDIO"
        )
        assertTrue(MusicPlaybackController.shouldOmitMimeTypeForSniff(genericMimeTrack))

        val pttTrack = MusicTrack(
            id = "ms_ptt",
            uri = "content://media/external/audio/media/6002",
            title = "PTT-20250101-WA0002",
            mimeType = "audio/ogg",
            formatLabel = "OGG"
        )
        assertTrue(MusicPlaybackController.shouldOmitMimeTypeForSniff(pttTrack))

        val normalMp3 = MusicTrack(
            id = "ms_ok",
            uri = "content://media/external/audio/media/7001/song.mp3",
            title = "Normal Song.mp3",
            mimeType = "audio/mpeg",
            formatLabel = "MP3"
        )
        assertFalse(MusicPlaybackController.shouldOmitMimeTypeForSniff(normalMp3))

        val app = ApplicationProvider.getApplicationContext<SafiApplication>()
        val controller = MusicPlaybackController(
            context = app,
            repository = app.musicLibraryRepository,
            audioEngine = MusicAudioEngine(),
            sleepTimerManager = MusicSleepTimerManager(app, isTestMode = true)
        )
        try {
            val waItem = controller.toMediaItem(whatsappTrack)
            assertNull(
                "WhatsApp audio MediaItem must omit forced MIME type so ExoPlayer sniffs real headers",
                waItem.localConfiguration?.mimeType
            )
            val forcedSniffItem = controller.toMediaItem(normalMp3, forceSniff = true)
            assertNull(forcedSniffItem.localConfiguration?.mimeType)
            val normalItem = controller.toMediaItem(normalMp3, forceSniff = false)
            assertEquals("audio/mpeg", normalItem.localConfiguration?.mimeType)
        } finally {
            controller.releaseController()
        }
    }

    @Test
    fun favorites_togglesOnNowPlayingLibraryAndPlaylistsCardAndLightModeRingRenders() {
        val toggledIds = mutableListOf<String>()
        var playedTracks: List<MusicTrack> = emptyList()
        val favTrack = MusicTrack(
            id = "t_fav_1",
            uri = "content://media/external/audio/media/101",
            title = "AUD-20240916-WA0015",
            artist = "",
            album = "اغاني حمدان",
            durationMs = 150_000L,
            mimeType = "audio/mpeg",
            formatLabel = "MP3"
        )
        val state = MusicPlayerUiState(
            libraryTracks = listOf(favTrack),
            queue = listOf(favTrack),
            currentIndex = 0,
            durationMs = 150_000L,
            settings = MusicAudioSettings(visualizerStyle = VisualizerStyle.RADIAL_TIMER_RING),
            hasAudioPermission = true,
            favoriteTrackIds = setOf("t_fav_1")
        )
        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                MusicPlayerScreen(
                    state = state,
                    spectrum = SpectrumSnapshot(bands = FloatArray(32) { 0.4f }, bassEnergy = 0.5f),
                    repository = null,
                    initialTab = MusicScreenTab.NOW_PLAYING,
                    onBack = {},
                    onVisibilityChanged = {},
                    onAddFolderClick = {},
                    onPickFilesClick = {},
                    onRemoveFolder = {},
                    onRefreshLibrary = {},
                    onPlayTrack = { _, list -> playedTracks = list },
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
                    onDismissError = {},
                    onToggleFavorite = { toggledIds.add(it) }
                )
            }
        }

        // Now Playing displays dark radial ring & Favorite ♡ button
        composeRule.onNodeWithTag("music_visualizer_container").assertIsDisplayed()
        composeRule.onNodeWithTag("radial_timer_counter", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("music_now_playing_favorite_button").performClick()
        assertEquals(listOf("t_fav_1"), toggledIds)

        // Library row displays Favorite ♡ button
        composeRule.onNodeWithTag("music_tab_LIBRARY").performClick()
        composeRule.onNodeWithTag("music_favorite_toggle_t_fav_1").performClick()
        assertEquals(listOf("t_fav_1", "t_fav_1"), toggledIds)

        // Playlists tab displays built-in Favorites card with count and plays favorites
        composeRule.onNodeWithTag("music_tab_PLAYLISTS").performClick()
        composeRule.onNodeWithTag("music_favorites_playlist_card").assertIsDisplayed().performClick()
        assertEquals(listOf("t_fav_1"), playedTracks.map { it.id })
    }
}
