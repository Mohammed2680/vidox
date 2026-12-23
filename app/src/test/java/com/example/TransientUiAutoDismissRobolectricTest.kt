package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SafiDatabase
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository
import com.example.data.whatsapp.WhatsAppSource
import com.example.data.whatsapp.WhatsAppStatusItem
import com.example.data.whatsapp.WhatsAppStatusUiState
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.player.music.MusicPlayerUiState
import com.example.player.music.MusicTrack
import com.example.player.music.SpectrumSnapshot
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.PreviewMediaTarget
import com.example.ui.music.MusicPlayerScreen
import com.example.ui.music.MusicScreenTab
import com.example.ui.navigation.ProvideTransientUiController
import com.example.ui.navigation.TransientUiController
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WhatsAppStatusScreen
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TransientUiAutoDismissRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleTrack() = MusicTrack(
        id = "track-1",
        uri = "content://media/external/audio/media/1",
        title = "Morning Oud",
        artist = "Artist One",
        album = "Album One",
        durationMs = 180_000L,
        sizeBytes = 4_000_000L,
        mimeType = "audio/mpeg",
        formatLabel = "MP3",
        folderName = "Music",
        dateAddedMs = 1_700_000_000_000L
    )

    private fun sampleRecord() = DownloadRecordEntity(
        id = 42L,
        sourceUrl = "https://example.com/v/42",
        downloadUrl = "https://example.com/v/42.mp4",
        platformName = SocialPlatform.TIKTOK.name,
        title = "Sample Video",
        author = "Creator",
        qualityBadge = "1080p",
        extension = "mp4",
        mediaType = MediaType.VIDEO.name,
        isAudioOnly = false,
        fileUri = "content://media/external/video/media/42",
        fileSizeBytes = 12_000_000L,
        status = DownloadStatus.COMPLETED.name
    )

    @Test
    fun controller_incrementsOnlyOnRealDestinationChanges_andConsumesPreservationTokenOnce() {
        val controller = TransientUiController()

        // Initial attachment must NOT trigger dismissal (preserves incoming cold-start intent popups)
        assertFalse(controller.onDestinationChanged("home"))
        assertEquals(0, controller.dismissSignal.value)
        assertEquals("home", controller.activeRoute.value)

        // Same route re-emission must NOT trigger dismissal
        assertFalse(controller.onDestinationChanged("home"))
        assertEquals(0, controller.dismissSignal.value)

        // Real transition MUST trigger dismissal
        assertTrue(controller.onDestinationChanged("settings"))
        assertEquals(1, controller.dismissSignal.value)
        assertEquals("settings", controller.activeRoute.value)

        // Preservation token matches only its target route and is consumed once
        controller.preserveExtractionPopupForRoute("home")
        assertTrue(controller.consumePreserveExtractionPopup("home"))
        assertFalse(controller.consumePreserveExtractionPopup("home"))

        // Preservation token does NOT match a different route
        controller.preserveExtractionPopupForRoute("home")
        assertFalse(controller.consumePreserveExtractionPopup("library"))
        assertFalse(controller.consumePreserveExtractionPopup("home"))

        // Explicit dismissAll increments signal without changing activeRoute
        controller.dismissAll()
        assertEquals(2, controller.dismissSignal.value)
        assertEquals("settings", controller.activeRoute.value)
    }

    @Test
    fun musicPlayer_dismissesEqSleepTimerAndPlaylistDialogsOnNavigation_withoutStoppingPlayback() {
        val controller = TransientUiController().apply { onDestinationChanged("music_player") }
        val track = sampleTrack()
        val state = MusicPlayerUiState(
            hasAudioPermission = true,
            libraryTracks = listOf(track),
            queue = listOf(track),
            currentIndex = 0,
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = 180_000L
        )
        var togglePauseCalls = 0
        var backCalls = 0

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideTransientUiController(controller) {
                    MusicPlayerScreen(
                        state = state,
                        spectrum = SpectrumSnapshot(),
                        repository = null,
                        initialTab = MusicScreenTab.NOW_PLAYING,
                        onBack = { backCalls++ },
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
                        onTogglePlayPause = { togglePauseCalls++ },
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
        }
        composeRule.waitForIdle()

        // 1. Open Equalizer sheet -> navigate away -> verify closed & playback untouched
        composeRule.onNodeWithTag("music_open_eq_topbar").performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithTag("music_visualizer_enable_switch").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("music_limiter_switch").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("music_reset_speed_pitch_button").fetchSemanticsNodes().isNotEmpty()
        )
        controller.onDestinationChanged("home")
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("music_visualizer_enable_switch").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("music_limiter_switch").fetchSemanticsNodes().isEmpty())

        // 2. Open Sleep Timer sheet -> navigate away -> verify closed
        composeRule.onNodeWithTag("music_open_sleep_timer_topbar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sleep_timer_preset_15").assertIsDisplayed()
        controller.onDestinationChanged("library")
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("sleep_timer_preset_15").fetchSemanticsNodes().isEmpty())

        // 3. Open Add-to-Playlist dialog -> navigate away -> verify closed
        composeRule.onNodeWithTag("music_quick_playlist_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Create a playlist from the Playlists tab first.").assertIsDisplayed()
        controller.onDestinationChanged("settings")
        composeRule.waitForIdle()
        assertTrue(composeRule.isTextAbsent("Create a playlist from the Playlists tab first."))

        // 4. Open Music Library Sort dropdown -> navigate away -> verify closed
        composeRule.onNodeWithTag("music_tab_LIBRARY").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_library_sort_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_sort_TITLE_ASC").assertIsDisplayed()
        controller.onDestinationChanged("downloads")
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("music_sort_TITLE_ASC").fetchSemanticsNodes().isEmpty())

        // 5. Open Create Playlist dialog -> navigate away -> verify closed
        composeRule.onNodeWithTag("music_tab_PLAYLISTS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_create_playlist_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playlist_name_input").assertIsDisplayed()
        controller.onDestinationChanged("about_vidox")
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("playlist_name_input").fetchSemanticsNodes().isEmpty())

        // Playback state must never be stopped or altered by overlay dismissal
        assertTrue(state.isPlaying)
        assertEquals(track.id, state.currentTrack?.id)
        assertEquals(0, togglePauseCalls)
        assertEquals(0, backCalls)
    }

    @Test
    fun whatsAppStatusScreen_dismissesDeleteConfirmDialogOnNavigation() {
        val controller = TransientUiController().apply { onDestinationChanged("whatsapp_statuses") }
        val savedItem = WhatsAppStatusItem(
            id = "st1",
            displayName = "status_video.mp4",
            uri = Uri.parse("content://media/external/video/media/9"),
            mediaType = MediaType.VIDEO,
            mimeType = "video/mp4",
            sizeBytes = 2_000_000L,
            lastModifiedMs = 1_700_000_000_000L,
            source = WhatsAppSource.WHATSAPP,
            isSaved = true
        )

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideTransientUiController(controller) {
                    WhatsAppStatusScreen(
                        state = WhatsAppStatusUiState(
                            showingSavedTab = true,
                            savedStatuses = listOf(savedItem),
                            needsFolderPermission = false
                        ),
                        requiresSafPermission = false,
                        onBack = {},
                        onSelectSource = {},
                        onSelectTab = {},
                        onRequestFolderAccess = {},
                        onRefresh = {},
                        onToggleSelect = {},
                        onClearSelection = {},
                        onSaveSingle = {},
                        onSaveSelected = {},
                        onDeleteSaved = {},
                        onPreviewItem = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("whatsapp_delete_st1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete Saved Status?").assertIsDisplayed()

        controller.onDestinationChanged("library")
        composeRule.waitForIdle()

        assertTrue(composeRule.isTextAbsent("Delete Saved Status?"))
    }

    @Test
    fun settingsScreen_dismissesClearHistoryDialogOnNavigation() {
        val controller = TransientUiController().apply { onDestinationChanged("settings") }

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideTransientUiController(controller) {
                    SettingsScreen(
                        preferences = UserPreferences(language = AppLanguage.ENGLISH),
                        records = listOf(sampleRecord()),
                        onThemeModeChange = {},
                        onPreferredQualityChange = {},
                        onMaxSizeMbChange = {},
                        onSaveSubfolderChange = {},
                        onMaxConcurrentChange = {},
                        onWifiOnlyChange = {},
                        onBiometricChange = {},
                        onConfigureVaultPin = {},
                        onOpenStorageManager = {},
                        onClearHistory = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_clear_history_button"))
        composeRule.onNodeWithTag("settings_clear_history_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_clear_history_button").assertIsDisplayed()

        controller.onDestinationChanged("home")
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithTag("confirm_clear_history_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun downloadsScreen_dismissesBatchDeleteDialogOnNavigation() {
        val controller = TransientUiController().apply { onDestinationChanged("downloads") }
        val record = sampleRecord()

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideTransientUiController(controller) {
                    DownloadsScreen(
                        uiState = MainUiState(
                            records = listOf(record),
                            selectedDownloadIds = setOf(record.id)
                        ),
                        onTabChange = {},
                        onToggleSelection = {},
                        onClearSelection = {},
                        onDeleteSelected = {},
                        onPauseDownload = {},
                        onResumeDownload = {},
                        onCancelDownload = {},
                        onRetryRecord = {},
                        onDeleteRecord = {},
                        onPlayRecord = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("downloads_batch_delete_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete selected items?").assertIsDisplayed()

        controller.onDestinationChanged("library")
        composeRule.waitForIdle()

        assertTrue(composeRule.isTextAbsent("Delete selected items?"))
    }

    @Test
    fun libraryScreen_dismissesSortDropdownOnNavigation() {
        val controller = TransientUiController().apply { onDestinationChanged("library") }

        composeRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideTransientUiController(controller) {
                    LibraryScreen(
                        uiState = MainUiState(records = listOf(sampleRecord())),
                        onCategoryChange = {},
                        onSortChange = {},
                        onToggleGridView = {},
                        onToggleDuplicatesFilter = {},
                        onToggleLargeFilesFilter = {},
                        onSearchChange = {},
                        onPlatformFilterChange = {},
                        onToggleSelect = {},
                        onClearSelection = {},
                        onToggleFavorite = {},
                        onRenameAndMove = { _, _, _ -> },
                        onMoveSelectedFolder = {},
                        onMoveSelectedPrivate = {},
                        onMoveSelectedToTrash = {},
                        onRestoreSelected = {},
                        onDeleteSelectedForever = {},
                        onEmptyTrash = {},
                        onRequestVaultUnlock = {},
                        onLockVault = {},
                        onOpenStorageManager = {},
                        onPlayRecord = {},
                        onRetryRecord = {},
                        onDeleteRecord = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sort_option_SIZE_DESC").assertIsDisplayed()

        controller.onDestinationChanged("settings")
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithTag("sort_option_SIZE_DESC").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun mainViewModel_dismissTransientOverlaysForNavigation_respectsPipAndExtractionPreservation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        prefs.setLanguage(AppLanguage.ENGLISH)
        val client = OkHttpClient.Builder().build()
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(client),
            mediaDownloader = MediaDownloader(context, client)
        )
        val vm = MainViewModel(repo, prefs)
        val collector = launch(Dispatchers.Unconfined) {
            vm.uiState.collect { }
        }
        suspend fun awaitState(predicate: (MainUiState) -> Boolean): MainUiState {
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper()
                if (predicate(vm.uiState.value)) return vm.uiState.value
                delay(20L)
            }
            ShadowLooper.idleMainLooper()
            return vm.uiState.value
        }

        try {
            val preview = PreviewMediaTarget.ExtractedStream(
                title = "Preview Clip",
                platform = SocialPlatform.DIRECT,
                streamUrl = "https://example.com/clip.mp4",
                mediaType = MediaType.VIDEO
            )

            // Open preview & unsupported notice
            vm.openCustomPreviewWithPlaylist(preview, listOf(preview))
            vm.onClipboardTextChecked("https://www.youtube.com/watch?v=dQw4w9WgXcQ", forcePaste = true)
            val opened = awaitState { it.previewTarget != null && it.isUnsupportedPlatformNoticeVisible }
            assertNotNull(opened.previewTarget)
            assertTrue(opened.isUnsupportedPlatformNoticeVisible)

            // Preserve preview while in PiP mode
            vm.dismissTransientOverlaysForNavigation(preservePreview = true, preserveExtractionPopup = false)
            val pipPreserved = awaitState { !it.isUnsupportedPlatformNoticeVisible }
            assertNotNull(pipPreserved.previewTarget)
            assertFalse(pipPreserved.isUnsupportedPlatformNoticeVisible)
            assertNull(pipPreserved.duplicatePrompt)

            // Dismiss preview when NOT in PiP mode
            vm.dismissTransientOverlaysForNavigation(preservePreview = false, preserveExtractionPopup = false)
            val closed = awaitState { it.previewTarget == null }
            assertNull(closed.previewTarget)
            assertTrue(closed.previewPlaylist.isEmpty())
            assertEquals(-1, closed.previewIndex)
        } finally {
            collector.cancel()
            db.close()
        }
    }

    private fun ComposeContentTestRule.isTextAbsent(text: String): Boolean {
        return try {
            onNodeWithText(text).fetchSemanticsNode()
            false
        } catch (_: AssertionError) {
            true
        }
    }
}
