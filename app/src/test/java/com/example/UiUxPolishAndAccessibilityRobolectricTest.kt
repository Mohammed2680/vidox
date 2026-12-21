package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.UserPreferences
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.ui.DownloadTabFilter
import com.example.ui.LibraryCategory
import com.example.ui.LibrarySortOrder
import com.example.ui.MainUiState
import com.example.ui.PreviewMediaTarget
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class UiUxPolishAndAccessibilityRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun homeScreen_hidesLinkHistoryAndRecentLinks_andShowsAllSupportedPlatformsWithoutClipping() {
        val emptyState = MainUiState(
            preferences = UserPreferences(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.LIGHT),
            records = emptyList(),
            linkHistory = emptyList()
        )

        var usePopulated by mutableStateOf(false)
        val populatedState = emptyState.copy(
            linkHistory = listOf(
                LinkHistoryEntity(
                    id = 42L,
                    url = "https://www.instagram.com/reel/abc123",
                    platformName = SocialPlatform.INSTAGRAM.name,
                    title = "Travel Vlog Clip",
                    succeeded = true
                )
            )
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                Box(modifier = Modifier.width(320.dp).height(640.dp)) {
                    HomeScreen(
                        uiState = if (usePopulated) populatedState else emptyState,
                        onUrlChange = {},
                        onBatchModeChange = {},
                        onPasteFromClipboard = {},
                        onAcceptClipboardLink = {},
                        onDismissClipboardLink = {},
                        onClearUrl = {},
                        onAnalyzeUrl = {},
                        onOpenExtractionPopup = {},
                        onPauseDownload = {},
                        onCancelDownload = {},
                        onRetryRecord = {},
                        onDeleteRecord = {},
                        onPlayRecord = {},
                        onOpenDownloads = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Supported platforms FlowRow renders all 8 supported platforms and excludes YouTube
        SocialPlatform.supportedForDownload
            .forEach { platform ->
                composeTestRule.onNodeWithTag("supported_platform_${platform.name}")
                    .performScrollTo()
                    .assertIsDisplayed()
            }
        composeTestRule.onNodeWithTag("supported_platform_${SocialPlatform.YOUTUBE.name}")
            .assertDoesNotExist()

        // Primary action touch target >= 48dp
        composeTestRule.onNodeWithTag("extract_button").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("paste_button").performScrollTo().assertHeightIsAtLeast(48.dp)

        // No link-mode selector chips on Home
        composeTestRule.onNodeWithTag("mode_single_chip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mode_batch_chip").assertDoesNotExist()
        composeTestRule.onNodeWithText("Single").assertDoesNotExist()
        composeTestRule.onNodeWithText("Batch").assertDoesNotExist()

        // No history UI on Home when empty
        composeTestRule.onNodeWithTag("home_empty_recent_links_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("open_link_history_button").assertDoesNotExist()

        // Switch to populated linkHistory and confirm still absent from Home
        usePopulated = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_recent_links_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("home_reextract_link_42").assertDoesNotExist()
        composeTestRule.onNodeWithTag("home_view_all_links_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("open_link_history_button").assertDoesNotExist()
    }

    @Test
    fun downloadsScreen_supportsPausedCancelAction_andActionableEmptyStates() {
        var pausedCanceledId: Long? = null
        var resumedRecordId: Long? = null
        var goHomeClicks = 0
        var activeTab by mutableStateOf(DownloadTabFilter.ACTIVE)
        var records by mutableStateOf(
            listOf(
                DownloadRecordEntity(
                    id = 77L,
                    sourceUrl = "https://tiktok.com/@u/video/77",
                    downloadUrl = "https://cdn.example.com/77.mp4",
                    platformName = SocialPlatform.TIKTOK.name,
                    title = "Paused Travel Reel",
                    author = "creator",
                    qualityBadge = "1080p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO.name,
                    isAudioOnly = false,
                    downloadedBytes = 5_000_000L,
                    totalBytes = 10_000_000L,
                    durationSeconds = 95,
                    status = DownloadStatus.PAUSED.name,
                    folderName = "VIDOX"
                )
            )
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                Box(modifier = Modifier.width(320.dp).height(640.dp)) {
                    DownloadsScreen(
                        uiState = MainUiState(
                            preferences = UserPreferences(language = AppLanguage.ENGLISH),
                            records = records,
                            downloadTabFilter = activeTab
                        ),
                        onTabChange = { activeTab = it },
                        onToggleSelection = {},
                        onClearSelection = {},
                        onDeleteSelected = {},
                        onPauseDownload = {},
                        onResumeDownload = { resumedRecordId = it.id },
                        onCancelDownload = { pausedCanceledId = it },
                        onRetryRecord = {},
                        onDeleteRecord = {},
                        onPlayRecord = {},
                        onGoHome = { goHomeClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify PAUSED download shows both Resume and Cancel buttons with >=48dp touch targets
        composeTestRule.onNodeWithTag("resume_record_77").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cancel_paused_77").assertIsDisplayed()
        val resumeTouchHeight = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag("resume_record_77").fetchSemanticsNode().touchBoundsInRoot.height.toDp()
        }
        val cancelTouchHeight = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag("cancel_paused_77").fetchSemanticsNode().touchBoundsInRoot.height.toDp()
        }
        assertTrue("Expected resume touch height >= 48dp but was $resumeTouchHeight", resumeTouchHeight >= 47.5.dp)
        assertTrue("Expected cancel touch height >= 48dp but was $cancelTouchHeight", cancelTouchHeight >= 47.5.dp)
        composeTestRule.onNodeWithTag("cancel_paused_77").performClick()
        assertEquals(77L, pausedCanceledId)

        composeTestRule.onNodeWithTag("resume_record_77").performClick()
        assertEquals(77L, resumedRecordId)

        // Verify Empty States for Active, Completed, Failed tabs + CTA triggers onGoHome
        records = emptyList()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("downloads_empty_active_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_empty_go_home_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, goHomeClicks)

        composeTestRule.onNodeWithTag("downloads_tab_completed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("downloads_empty_completed_card").assertIsDisplayed()

        composeTestRule.onNodeWithTag("downloads_tab_failed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("downloads_empty_failed_card").assertIsDisplayed()
    }

    @Test
    fun libraryScreen_rendersGridAudioFallback_activeSortIndicator_andSearchEmptyStateReset() {
        var isGrid by mutableStateOf(true)
        var searchQuery by mutableStateOf("")
        var currentSort by mutableStateOf(LibrarySortOrder.DATE_DESC)
        var currentCategory by mutableStateOf(LibraryCategory.ALL)
        var platformFilter by mutableStateOf<SocialPlatform?>(null)

        val audioRecord = DownloadRecordEntity(
            id = 55L,
            sourceUrl = "https://soundcloud.com/track/55",
            downloadUrl = "https://cdn.example.com/audio55.mp3",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Podcast Episode 55",
            author = "Host",
            qualityBadge = "MP3",
            extension = "mp3",
            mediaType = MediaType.AUDIO.name,
            isAudioOnly = true,
            fileSizeBytes = 4_200_000L,
            durationSeconds = 185,
            status = DownloadStatus.COMPLETED.name,
            folderName = "VIDOX"
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                LibraryScreen(
                    uiState = MainUiState(
                        preferences = UserPreferences(language = AppLanguage.ENGLISH),
                        records = listOf(audioRecord),
                        libraryGridView = isGrid,
                        librarySearchQuery = searchQuery,
                        librarySortOrder = currentSort,
                        libraryCategory = currentCategory,
                        selectedPlatformFilter = platformFilter
                    ),
                    onCategoryChange = { currentCategory = it },
                    onSortChange = { currentSort = it },
                    onToggleGridView = { isGrid = !isGrid },
                    onToggleDuplicatesFilter = {},
                    onToggleLargeFilesFilter = {},
                    onSearchChange = { searchQuery = it },
                    onPlatformFilterChange = { platformFilter = it },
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
                    onDeleteRecord = {},
                    onMoveRecordPrivate = { _, _ -> },
                    onGoHome = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Audio record renders cleanly in Grid mode with duration and size info
        composeTestRule.onNodeWithTag("grid_media_tile_55").assertIsDisplayed()
        composeTestRule.onNodeWithText("03:05").assertIsDisplayed()

        // Open Sort Menu and change sort option
        composeTestRule.onNodeWithTag("library_sort_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sort_option_SIZE_DESC").assertIsDisplayed().performClick()
        assertEquals(LibrarySortOrder.SIZE_DESC, currentSort)

        // Apply unmatched search query -> triggers empty search card + Clear Filters button resets state
        searchQuery = "nonexistent-video-query"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_empty_search_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_clear_filters_button").assertIsDisplayed().performClick()
        assertEquals("", searchQuery)
        assertEquals(LibraryCategory.ALL, currentCategory)
    }

    @Test
    fun settingsAndPlayer_wireBackgroundAudioPreference_vaultStatus_andRtlHighFontScale() {
        var detectedLayoutDirection: LayoutDirection? = null
        var bgAudioEnabled by mutableStateOf(true)
        var pinConfigured by mutableStateOf(false)

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                detectedLayoutDirection = LocalLayoutDirection.current
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    Box(modifier = Modifier.width(340.dp).height(700.dp)) {
                        SettingsScreen(
                            preferences = UserPreferences(
                                language = AppLanguage.ARABIC,
                                backgroundAudioPlay = bgAudioEnabled,
                                vaultPinHash = if (pinConfigured) "hashed-pin" else null,
                                contentProtectionEnabled = true
                            ),
                            records = emptyList(),
                                                        onThemeModeChange = {},
                            onPreferredQualityChange = {},
                            onMaxSizeMbChange = {},
                            onSaveSubfolderChange = {},
                            onMaxConcurrentChange = {},
                            onWifiOnlyChange = {},
                            onNotificationsChange = {},
                            onAutoClipboardChange = {},
                            onDefaultSpeedChange = {},
                            onAutoPipChange = {},
                            onBackgroundAudioChange = { bgAudioEnabled = it },
                            onBiometricChange = {},
                            onConfigureVaultPin = { pinConfigured = true },
                            onOpenLinkHistory = {},
                            onOpenStorageManager = {},
                            onClearHistory = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Arabic triggers RTL layout
        assertEquals(LayoutDirection.Rtl, detectedLayoutDirection)

        // Expand Privacy & Security section and verify Vault PIN status badge reflects Not Set -> Configured
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_header_privacy"))
        composeTestRule.onNodeWithTag("settings_header_privacy").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("vault_pin_status_badge"))
        composeTestRule.onNodeWithTag("vault_pin_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("غير محدد").assertIsDisplayed()

        composeTestRule.onNodeWithTag("configure_vault_pin_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("مفعّل (PIN محدد)").assertIsDisplayed()

        // Verify Content Protection controls are completely hidden from Settings UI
        composeTestRule.onNodeWithTag("settings_content_protection_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("content_protection_status_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_content_protection").assertDoesNotExist()
    }

    @Test
    fun videoPreviewDialog_respectsBackgroundAudioEnabledSetting_andLocalizesDescriptions() {
        var backgroundAllowed by mutableStateOf(true)

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.ExtractedStream(
                        title = "Audio Track",
                        platform = SocialPlatform.YOUTUBE,
                        streamUrl = "https://cdn.example.com/88.mp3",
                        mediaType = MediaType.AUDIO
                    ),
                    backgroundAudioEnabled = backgroundAllowed,
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("player_background_audio_button").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Background Playback").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close").assertIsDisplayed()

        // Turning off Background Audio Playback in Settings removes the background handoff button from player
        backgroundAllowed = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_background_audio_button").assertDoesNotExist()
    }

    @Test
    fun arabicHomeAndPopup_showSimplifiedDownloadLabels_noPathOnHome_andIconOnlyPlatformsWithTalkBack() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                Box(modifier = Modifier.width(340.dp).height(700.dp)) {
                    HomeScreen(
                        uiState = MainUiState(
                            preferences = UserPreferences(language = AppLanguage.ARABIC, themeMode = AppThemeMode.LIGHT)
                        ),
                        onUrlChange = {},
                        onBatchModeChange = {},
                        onPasteFromClipboard = {},
                        onAcceptClipboardLink = {},
                        onDismissClipboardLink = {},
                        onClearUrl = {},
                        onAnalyzeUrl = {},
                        onOpenExtractionPopup = {},
                        onPauseDownload = {},
                        onCancelDownload = {},
                        onRetryRecord = {},
                        onDeleteRecord = {},
                        onPlayRecord = {},
                        onOpenDownloads = {},
                        onOpenLinkHistory = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Primary button displays "تحميل" and NOT old "تنزيل" or "استخراج الوسائط"
        composeTestRule.onNodeWithTag("extract_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("تحميل").assertIsDisplayed()
        composeTestRule.onNodeWithText("تنزيل").assertDoesNotExist()
        composeTestRule.onNodeWithText("استخراج الوسائط").assertDoesNotExist()

        // Mode selector chips and labels removed from Home
        composeTestRule.onNodeWithTag("mode_single_chip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mode_batch_chip").assertDoesNotExist()
        composeTestRule.onNodeWithText("رابط واحد").assertDoesNotExist()
        composeTestRule.onNodeWithText("متعدد").assertDoesNotExist()

        // Download folder path is removed from Home screen
        composeTestRule.onNodeWithText(com.example.data.network.DownloadStorageHelper.VIDOX_DISPLAY_PATH)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(com.example.data.network.DownloadStorageHelper.DEFAULT_DISPLAY_PATH)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("الحفظ التلقائي").assertDoesNotExist()

        // Supported platforms heading is concise without "بدون علامة مائية"
        composeTestRule.onNodeWithTag("supported_platforms_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("المنصات المدعومة").assertIsDisplayed()
        composeTestRule.onNodeWithText("بدون علامة مائية").assertDoesNotExist()
        composeTestRule.onNodeWithText("No Watermark").assertDoesNotExist()

        // Every supported platform renders icon-only (zero platform text names) with TalkBack contentDescription
        SocialPlatform.supportedForDownload
            .forEach { platform ->
                composeTestRule.onNodeWithTag("supported_platform_${platform.name}")
                    .performScrollTo()
                    .assertIsDisplayed()
                composeTestRule.onNodeWithContentDescription(platform.arabicName)
                    .assertIsDisplayed()
                composeTestRule.onNodeWithText(platform.arabicName).assertDoesNotExist()
                composeTestRule.onNodeWithText(platform.englishName).assertDoesNotExist()
            }
        composeTestRule.onNodeWithTag("supported_platform_${SocialPlatform.YOUTUBE.name}")
            .assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(SocialPlatform.YOUTUBE.arabicName)
            .assertDoesNotExist()
    }

    @Test
    fun extractionPopup_arabicShowsDownloadAudioLabel_andDynamicSafDisplayPath() {
        val sampleVideo = com.example.domain.model.ExtractedVideo(
            sourceUrl = "https://www.youtube.com/watch?v=test99",
            platform = SocialPlatform.YOUTUBE,
            title = "Sample Clip",
            author = "@channel",
            durationSeconds = 60,
            thumbnailUrl = null,
            formats = listOf(
                com.example.domain.model.MediaFormatOption(
                    id = "v_720",
                    label = "720p",
                    qualityBadge = "720p",
                    extension = "mp4",
                    mediaType = MediaType.VIDEO,
                    isAudioOnly = false,
                    downloadUrl = "https://cdn.example.com/v720.mp4",
                    estimatedSizeBytes = 5_000_000L
                ),
                com.example.domain.model.MediaFormatOption(
                    id = "a_mp3",
                    label = "MP3",
                    qualityBadge = "MP3",
                    extension = "mp3",
                    mediaType = MediaType.AUDIO,
                    isAudioOnly = true,
                    downloadUrl = "https://cdn.example.com/audio.mp3",
                    estimatedSizeBytes = 1_200_000L
                )
            )
        )
        val customPath = "Internal Storage/Movies/MyVidox"

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ARABIC) {
                com.example.ui.components.ExtractionResultBottomSheet(
                    extractionState = com.example.ui.ExtractionUiState.Ready(
                        video = sampleVideo,
                        selectedFormatId = "v_720",
                        selectedAudioFormatId = "a_mp3",
                        recommendedFormatId = "v_720",
                        customFileName = "Sample Clip",
                        customFolder = "MyVidox",
                        availableStorageBytes = 1_000_000_000L
                    ),
                    preferences = UserPreferences(
                        language = AppLanguage.ARABIC,
                        downloadTreeUri = "content://com.example.test.documents/tree/primary%3AMovies%2FMyVidox",
                        downloadFolderName = "MyVidox",
                        downloadFolderDisplayPath = customPath
                    ),
                    onDismiss = {},
                    onRetry = {},
                    onSelectFormat = {},
                    onSelectAudioFormat = {},
                    onCustomFileNameChange = {},
                    onToggleCarouselItem = {},
                    onDownloadCarouselClick = {},
                    onDownloadVideoClick = {},
                    onDownloadAudioOnlyClick = {},
                    onDownloadAllBatch = {},
                    onDownloadSingleBatch = {},
                    onToggleWifiOnly = {},
                    onOpenFullscreenPreview = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("popup_download_audio_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("تحميل صوت", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("تحميل الصوت فقط", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("تنزيل صوت", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("تنزيل الصوت فقط", substring = true).assertDoesNotExist()

        composeTestRule.onNodeWithTag("popup_storage_path_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(customPath).assertIsDisplayed()
    }

    @Test
    fun settingsDownloadFolder_rendersSelectedFolderAndPersistsSafFolderInDataStoreAcrossRestarts() =
        kotlinx.coroutines.test.runTest {
            val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            val firstRepo = com.example.data.local.PreferencesRepository(context)
            firstRepo.resetDownloadFolderToDefault()

            val customUri = "content://com.example.test.documents/tree/primary%3AMovies%2FVIDOX_Clips"
            firstRepo.setDownloadTreeFolder(
                treeUri = customUri,
                folderName = "VIDOX_Clips",
                displayPath = "Internal Storage/Movies/VIDOX_Clips"
            )

            // Re-instantiate repository to simulate app restart and verify persistence
            val secondRepo = com.example.data.local.PreferencesRepository(context)
            val persisted = secondRepo.preferencesFlow.first()
            assertEquals(customUri, persisted.downloadTreeUri)
            assertEquals("VIDOX_Clips", persisted.downloadFolderName)
            assertEquals("Internal Storage/Movies/VIDOX_Clips", persisted.downloadFolderDisplayPath)

            var pickerLaunched = false
            var resetClicked = false
            composeTestRule.setContent {
                SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    SettingsScreen(
                        preferences = persisted.copy(language = AppLanguage.ENGLISH),
                        records = emptyList(),
                                                onThemeModeChange = {},
                        onPreferredQualityChange = {},
                        onMaxSizeMbChange = {},
                        onSaveSubfolderChange = {},
                        onMaxConcurrentChange = {},
                        onWifiOnlyChange = {},
                        onNotificationsChange = {},
                        onAutoClipboardChange = {},
                        onDefaultSpeedChange = {},
                        onAutoPipChange = {},
                        onBackgroundAudioChange = {},
                        onBiometricChange = {},
                        onConfigureVaultPin = {},
                        onOpenLinkHistory = {},
                        onOpenStorageManager = {},
                        onClearHistory = {},
                        onResetDownloadFolder = { resetClicked = true },
                        onLaunchFolderPickerOverride = { pickerLaunched = true }
                    )
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("settings_lazy_column")
                .performScrollToNode(hasTestTag("settings_header_downloads"))
            composeTestRule.onNodeWithTag("settings_header_downloads").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("settings_lazy_column")
                .performScrollToNode(hasTestTag("settings_section_downloads"))
            composeTestRule.onNodeWithText("Download Folder").assertIsDisplayed()
            composeTestRule.onNodeWithText("VIDOX_Clips").assertIsDisplayed()
            composeTestRule.onNodeWithText("Internal Storage/Movies/VIDOX_Clips").assertIsDisplayed()

            composeTestRule.onNodeWithTag("settings_download_folder_row")
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            assertTrue(pickerLaunched)

            composeTestRule.onNodeWithTag("reset_download_folder_button")
                .performScrollTo()
                .performClick()
            assertTrue(resetClicked)

            secondRepo.resetDownloadFolderToDefault()
            val reverted = secondRepo.preferencesFlow.first()
            assertEquals(null, reverted.downloadTreeUri)
            assertEquals("VIDOX", reverted.downloadFolderName)
            assertEquals(com.example.data.network.DownloadStorageHelper.VIDOX_DISPLAY_PATH, reverted.downloadFolderDisplayPath)
        }

    @Test
    fun safSelectedFolder_savesMediaIntoChosenDocumentsProviderWithoutOverwriting() =
        kotlinx.coroutines.test.runTest {
            val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            org.robolectric.Shadows.shadowOf(context).grantPermissions(
                android.Manifest.permission.MANAGE_DOCUMENTS
            )
            val safRootDir = java.io.File(context.cacheDir, "saf_test_root_${System.nanoTime()}").apply { mkdirs() }
            val chosenSubDir = java.io.File(safRootDir, "MySelectedFolder").apply { mkdirs() }
            FakeTestDocumentsProvider.rootDir = safRootDir

            val authority = "com.example.test.documents"
            val providerInfo = android.content.pm.ProviderInfo().apply {
                this.authority = authority
                this.packageName = context.packageName
                this.name = FakeTestDocumentsProvider::class.java.name
                this.exported = true
                this.grantUriPermissions = true
                this.readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                this.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            org.robolectric.Robolectric.buildContentProvider(FakeTestDocumentsProvider::class.java)
                .create(providerInfo)

            val treeUri = android.provider.DocumentsContract.buildTreeDocumentUri(
                authority,
                "primary:MySelectedFolder"
            )
            val meta = com.example.data.network.DownloadStorageHelper.persistAndDescribeTreeUri(context, treeUri)
            assertEquals("MySelectedFolder", meta.folderName)
            assertEquals("Internal Storage/MySelectedFolder", meta.displayPath)

            // First download into chosen SAF folder
            val target1 = com.example.data.network.DownloadStorageHelper.createVidoxOutputTarget(
                context = context,
                rawTitle = "Vacation Clip",
                extension = "mp4",
                mediaType = MediaType.VIDEO,
                customTreeUri = meta.treeUri
            )
            assertEquals("Vacation Clip.mp4", target1.resolvedFileName)
            assertTrue("Expected target1.safDocumentUri", target1.safDocumentUri != null)
            target1.outputStream.use { it.write("FIRST_VIDEO_BYTES".toByteArray()) }
            val uri1 = com.example.data.network.DownloadStorageHelper.finalizeVidoxOutput(context, target1, "video/mp4")

            // Second download with the same title must create "Vacation Clip (1).mp4" without overwriting
            val target2 = com.example.data.network.DownloadStorageHelper.createVidoxOutputTarget(
                context = context,
                rawTitle = "Vacation Clip",
                extension = "mp4",
                mediaType = MediaType.VIDEO,
                customTreeUri = meta.treeUri
            )
            assertTrue("Expected target2.safDocumentUri (got ${target2.mediaStoreUri} / ${target2.legacyFile})", target2.safDocumentUri != null)
            assertEquals("Vacation Clip (1).mp4", target2.resolvedFileName)
            target2.outputStream.use { it.write("SECOND_VIDEO_BYTES".toByteArray()) }
            val uri2 = com.example.data.network.DownloadStorageHelper.finalizeVidoxOutput(context, target2, "video/mp4")

            val actualFiles = chosenSubDir.listFiles()?.map { it.name }.orEmpty()
            val file1 = java.io.File(chosenSubDir, "Vacation Clip.mp4")
            val file2 = java.io.File(chosenSubDir, "Vacation Clip (1).mp4")
            assertTrue("Expected file1 inside chosen SAF folder, actual=$actualFiles, uri1=$uri1", file1.exists())
            assertTrue("Expected file2 inside chosen SAF folder, actual=$actualFiles, uri2=$uri2", file2.exists())
            assertEquals("FIRST_VIDEO_BYTES", file1.readText())
            assertEquals("SECOND_VIDEO_BYTES", file2.readText())
            assertTrue(uri1 != uri2)

            safRootDir.deleteRecursively()
        }

    @Test
    fun settingsReorganization_rendersFourCollapsibleSectionsAndHidesRemovedSettings() {
        var selectedQuality by mutableStateOf(com.example.data.local.PreferredQuality.AUTO_BEST)
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                SettingsScreen(
                    preferences = UserPreferences(
                        language = AppLanguage.ENGLISH,
                        preferredQuality = selectedQuality
                    ),
                    records = emptyList(),
                                        onThemeModeChange = {},
                    onPreferredQualityChange = { selectedQuality = it },
                    onMaxSizeMbChange = {},
                    onSaveSubfolderChange = {},
                    onMaxConcurrentChange = {},
                    onWifiOnlyChange = {},
                    onNotificationsChange = {},
                    onAutoClipboardChange = {},
                    onDefaultSpeedChange = {},
                    onAutoPipChange = {},
                    onBackgroundAudioChange = {},
                    onBiometricChange = {},
                    onConfigureVaultPin = {},
                    onOpenLinkHistory = {},
                    onOpenStorageManager = {},
                    onClearHistory = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // All 4 main sections exist and start collapsed
        composeTestRule.onNodeWithTag("settings_section_customization").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_section_downloads").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_section_quality").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_section_privacy").assertIsDisplayed()

        composeTestRule.onNodeWithTag("lang_option_ENGLISH").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_download_folder_row").assertDoesNotExist()
        composeTestRule.onNodeWithTag("quality_option_AUTO_BEST").assertDoesNotExist()
        composeTestRule.onNodeWithTag("configure_vault_pin_button").assertDoesNotExist()

        // Removed settings must not appear anywhere
        composeTestRule.onNodeWithTag("switch_notifications").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_auto_clipboard").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_auto_pip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("switch_bg_audio").assertDoesNotExist()
        composeTestRule.onNodeWithText("Media Player").assertDoesNotExist()
        composeTestRule.onNodeWithText("Download completion notifications").assertDoesNotExist()
        composeTestRule.onNodeWithText("Automatically Detect Links from Clipboard").assertDoesNotExist()

        // Expand Customization -> Arabic/English choices appear; automatic system mode stays hidden.
        composeTestRule.onNodeWithTag("settings_header_customization").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lang_option_ARABIC").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lang_option_ENGLISH").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lang_option_SYSTEM").assertDoesNotExist()
        composeTestRule.onNodeWithTag("theme_option_SYSTEM").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_header_customization").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lang_option_ENGLISH").assertDoesNotExist()
        composeTestRule.onNodeWithTag("theme_option_SYSTEM").assertDoesNotExist()

        // Expand Quality -> all 6 options appear and selection updates
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_header_quality"))
        composeTestRule.onNodeWithTag("settings_header_quality").performClick()
        composeTestRule.waitForIdle()
        com.example.data.local.PreferredQuality.entries.forEach { quality ->
            composeTestRule.onNodeWithTag("settings_lazy_column")
                .performScrollToNode(hasTestTag("quality_option_${quality.name}"))
            composeTestRule.onNodeWithTag("quality_option_${quality.name}").assertIsDisplayed()
        }
        composeTestRule.onNodeWithTag("quality_option_HD_1080").performClick()
        composeTestRule.waitForIdle()
        assertEquals(com.example.data.local.PreferredQuality.HD_1080, selectedQuality)
    }

    @Test
    fun preferencesRepository_keepsNotificationsClipboardPipAndBackgroundAudioAlwaysEnabled() =
        kotlinx.coroutines.test.runTest {
            val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            val repo = com.example.data.local.PreferencesRepository(context)
            repo.setNotificationsEnabled(false)
            repo.setAutoClipboardDetection(false)
            repo.setAutoEnterPip(false)
            repo.setBackgroundAudioPlay(false)
            repo.setDefaultPlaybackSpeed(1.5f)

            val prefs = repo.preferencesFlow.first()
            assertTrue(prefs.notificationsEnabled)
            assertTrue(prefs.autoClipboardDetection)
            assertTrue(prefs.autoEnterPip)
            assertTrue(prefs.backgroundAudioPlay)
            assertEquals(1.0f, prefs.defaultPlaybackSpeed, 0.0001f)
        }
}

class FakeTestDocumentsProvider : android.provider.DocumentsProvider() {
    companion object {
        var rootDir: java.io.File = java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        private val DEFAULT_DOC_PROJECTION = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            android.provider.DocumentsContract.Document.COLUMN_FLAGS,
            android.provider.DocumentsContract.Document.COLUMN_SIZE
        )
    }

    override fun onCreate(): Boolean = true

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val parent = resolveDoc(parentDocumentId).canonicalFile
        val child = resolveDoc(documentId).canonicalFile
        return child == parent || child.path.startsWith(parent.path + java.io.File.separator)
    }

    override fun queryRoots(projection: Array<out String>?): android.database.Cursor {
        return android.database.MatrixCursor(projection ?: arrayOf("root_id"))
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): android.database.Cursor {
        val cols = projection ?: DEFAULT_DOC_PROJECTION
        val cursor = android.database.MatrixCursor(cols)
        val file = resolveDoc(documentId)
        if (file.exists()) {
            addRow(cursor, cols, documentId, file)
        }
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): android.database.Cursor {
        val cols = projection ?: DEFAULT_DOC_PROJECTION
        val cursor = android.database.MatrixCursor(cols)
        val parent = resolveDoc(parentDocumentId)
        parent.listFiles()?.forEach { child ->
            val rel = child.relativeTo(rootDir).path
            addRow(cursor, cols, "primary:$rel", child)
        }
        return cursor
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = resolveDoc(parentDocumentId).apply { mkdirs() }
        val file = java.io.File(parent, displayName)
        if (mimeType == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
            file.mkdirs()
        } else {
            file.createNewFile()
        }
        val rel = file.relativeTo(rootDir).path
        return "primary:$rel"
    }

    override fun deleteDocument(documentId: String) {
        resolveDoc(documentId).delete()
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: android.os.CancellationSignal?
    ): android.os.ParcelFileDescriptor {
        val file = resolveDoc(documentId)
        val accessMode = android.os.ParcelFileDescriptor.parseMode(mode)
        return android.os.ParcelFileDescriptor.open(file, accessMode)
    }

    private fun resolveDoc(documentId: String): java.io.File {
        val rel = documentId.substringAfter("primary:", documentId).trim('/')
        return if (rel.isBlank()) rootDir else java.io.File(rootDir, rel)
    }

    private fun addRow(
        cursor: android.database.MatrixCursor,
        cols: Array<out String>,
        docId: String,
        file: java.io.File
    ) {
        val row = cursor.newRow()
        cols.forEach { col ->
            when (col) {
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID -> row.add(col, docId)
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME -> row.add(col, file.name)
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE -> row.add(
                    col,
                    if (file.isDirectory) android.provider.DocumentsContract.Document.MIME_TYPE_DIR else "video/mp4"
                )
                android.provider.DocumentsContract.Document.COLUMN_FLAGS -> row.add(
                    col,
                    android.provider.DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                        android.provider.DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                )
                android.provider.DocumentsContract.Document.COLUMN_SIZE -> row.add(col, file.length())
                else -> row.add(col, null)
            }
        }
    }
}
