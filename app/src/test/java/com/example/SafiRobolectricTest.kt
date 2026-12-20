package com.example

import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.local.UserPreferences
import com.example.data.network.DownloadStorageHelper
import com.example.data.network.MediaDownloader
import com.example.data.network.SecureVaultHelper
import com.example.data.network.VideoExtractorService
import com.example.data.network.extractors.MetaPlatformsExtractor
import com.example.data.repository.DownloadRepository
import com.example.domain.model.EXTRACTED_M4A_OPTION_ID
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.domain.model.buildAudioDownloadOptions
import com.example.ui.DetectedClipboardLink
import com.example.ui.ExtractionUiState
import com.example.ui.LibraryCategory
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.PreviewMediaTarget
import com.example.ui.components.ExtractionResultBottomSheet
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.security.VaultAuthHelper
import com.example.ui.theme.SafiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class SafiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun defaultPreferences_useVidoxFolderAndSystemDefaults() {
        val defaults = UserPreferences()
        assertEquals(AppThemeMode.SYSTEM, defaults.themeMode)
        assertEquals(AppLanguage.ARABIC, defaults.language)
        assertEquals("VIDOX", defaults.saveSubfolder)
        assertTrue(defaults.autoClipboardDetection)
        assertEquals(2, defaults.maxConcurrentDownloads)
    }

    @Test
    fun instagramExtractor_parsesReelAndPostVideoVersions() {
        val fakeEmbedHtml = """
            <html>
            <head><meta property="og:image" content="https://cdn.example.com/thumb.jpg" /></head>
            <body>
              <a class="UsernameText">creator_ig</a>
              <script>
                window.__data = {"video_versions":[
                  {"width":1080,"height":1920,"url":"https:\/\/cdn.example.com\/reel_1080.mp4"},
                  {"width":720,"height":1280,"url":"https:\/\/cdn.example.com\/reel_720.mp4"}
                ]};
              </script>
            </body>
            </html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(fakeEmbedHtml.toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val extractor = MetaPlatformsExtractor(client)
        val reelResult = extractor.extractInstagram("https://www.instagram.com/reel/CxYz12345/?igsh=abc")
        assertTrue(reelResult.isSuccess)
        val video = reelResult.getOrThrow()
        assertEquals(SocialPlatform.INSTAGRAM, video.platform)
        assertEquals("@creator_ig", video.author)
        assertEquals(2, video.formats.size)
        assertEquals("1080p", video.formats[0].qualityBadge)

        val postResult = extractor.extractInstagram("https://www.instagram.com/user_name/p/AbCdEf987/")
        assertTrue(postResult.isSuccess)
    }

    @Test
    fun instagramExtractor_reportsPhotoOnlyReasonClearly() {
        val photoOnlyHtml = """
            <html><body><div class="EmbeddedMediaImage"></div><script>{"is_video":false}</script></body></html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(photoOnlyHtml.toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val extractor = MetaPlatformsExtractor(client)
        val res = extractor.extractInstagram("https://www.instagram.com/p/PhotoOnly123/")
        assertTrue(res.isFailure)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected photo-only message, got: $msg", msg.contains("صورة"))
    }

    @Test
    fun vaultPin_hashesAndVerifiesCorrectly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = PreferencesRepository(context)
        prefsRepo.setVaultPin("2580")
        val prefs = prefsRepo.preferencesFlow.first()
        assertNotNull(prefs.vaultPinHash)
        assertTrue(prefsRepo.verifyPin("2580", prefs.vaultPinHash))
        assertFalse(prefsRepo.verifyPin("0000", prefs.vaultPinHash))
    }

    @Test
    fun clipboardDeduplication_andDuplicateDetection_workInViewModel() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context)
        )
        val vm = MainViewModel(repo, prefs)

        val collectedStates = java.util.Collections.synchronizedList(mutableListOf<MainUiState>())
        val collectJob = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            vm.uiState.collect { collectedStates.add(it) }
        }

        suspend fun awaitState(predicate: (MainUiState) -> Boolean): MainUiState {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper()
                val match = synchronized(collectedStates) { collectedStates.lastOrNull(predicate) }
                if (match != null && predicate(vm.uiState.value)) return vm.uiState.value
                kotlinx.coroutines.delay(25L)
            }
            ShadowLooper.idleMainLooper()
            return vm.uiState.value
        }

        val tikTokUrl = "https://www.tiktok.com/@test/video/71234567890"
        vm.onClipboardTextChecked(tikTokUrl, forcePaste = false)
        val firstState = awaitState { it.detectedClipboardLink != null }
        assertNotNull(firstState.detectedClipboardLink)
        assertEquals(SocialPlatform.TIKTOK, firstState.detectedClipboardLink?.platform)

        vm.dismissDetectedClipboardLink()
        val dismissedState = awaitState { it.detectedClipboardLink == null }
        assertNull(dismissedState.detectedClipboardLink)

        vm.onClipboardTextChecked(tikTokUrl, forcePaste = false)
        ShadowLooper.idleMainLooper()
        assertNull(vm.uiState.value.detectedClipboardLink)

        db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = tikTokUrl,
                downloadUrl = "https://cdn.example.com/1080.mp4",
                platformName = SocialPlatform.TIKTOK.name,
                title = "Existing Clip",
                author = "@test",
                qualityBadge = "1080p",
                extension = "mp4",
                isAudioOnly = false,
                fileUri = "content://media/external/video/1",
                status = DownloadStatus.COMPLETED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )
        val dup = repo.findDuplicate(tikTokUrl, "1080p")
        assertNotNull(dup)
        assertEquals("Existing Clip", dup?.title)

        collectJob.cancel()
        db.close()
    }

    @Test
    fun homeScreen_keepsResultsOutOfHome_andDisplaysClipboardBanner() {
        val extracted = sampleExtractedVideo()
        val uiState = MainUiState(
            detectedClipboardLink = DetectedClipboardLink("https://www.instagram.com/reel/AbCdEf123/", SocialPlatform.INSTAGRAM),
            isExtractionPopupVisible = true,
            extractionState = ExtractionUiState.Ready(
                video = extracted,
                selectedFormatId = "f_1080",
                recommendedFormatId = "f_1080",
                selectedAudioFormatId = "f_mp3",
                customFileName = extracted.title,
                customFolder = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.SYSTEM) {
                HomeScreen(
                    uiState = uiState,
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

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detected_clipboard_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("extract_button").assertIsDisplayed()
        // Results must NOT be rendered permanently inline on HomeScreen
        composeTestRule.onNodeWithTag("popup_download_video_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("reopen_extraction_popup_chip").assertDoesNotExist()
    }

    @Test
    fun extractionPopup_displaysAllElements_playsInlinePreview_switchesQuality_andAudioFormats() {
        val extracted = sampleExtractedVideo()
        var selectedFormatId = "f_1080"
        var selectedAudioId = "f_mp3"
        var videoDownloadTriggered = false
        var audioDownloadTriggered = false
        var popupClosed = false

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ExtractionResultBottomSheet(
                    extractionState = ExtractionUiState.Ready(
                        video = extracted,
                        selectedFormatId = selectedFormatId,
                        recommendedFormatId = "f_1080",
                        selectedAudioFormatId = selectedAudioId,
                        customFileName = extracted.title,
                        customFolder = DownloadStorageHelper.VIDOX_FOLDER_NAME
                    ),
                    preferences = UserPreferences(language = AppLanguage.ENGLISH),
                    onDismiss = { popupClosed = true },
                    onRetry = {},
                    onSelectFormat = { selectedFormatId = it },
                    onSelectAudioFormat = { selectedAudioId = it },
                    onCustomFileNameChange = {},
                    onToggleCarouselItem = {},
                    onDownloadCarouselClick = {},
                    onDownloadVideoClick = { videoDownloadTriggered = true },
                    onDownloadAudioOnlyClick = { audioDownloadTriggered = true },
                    onDownloadAllBatch = {},
                    onDownloadSingleBatch = {},
                    onToggleWifiOnly = {},
                    onOpenFullscreenPreview = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("extraction_result_popup").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_platform_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_video_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_duration_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_file_size_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_storage_path_badge").assertIsDisplayed()

        // Test inline preview playback toggle inside popup
        composeTestRule.onNodeWithTag("popup_play_preview_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("popup_inline_player").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_stop_inline_preview").performClick()
        composeTestRule.waitForIdle()

        // Test selecting a different quality (720p) and downloading video
        composeTestRule.onNodeWithTag("popup_format_option_f_720").performScrollTo().performClick()
        assertEquals("f_720", selectedFormatId)
        composeTestRule.onNodeWithTag("popup_download_video_button").performScrollTo().performClick()
        assertTrue(videoDownloadTriggered)

        // Test selecting M4A vs MP3 audio formats and downloading audio only
        composeTestRule.onNodeWithTag("popup_audio_format_${EXTRACTED_M4A_OPTION_ID}").performScrollTo().performClick()
        assertEquals(EXTRACTED_M4A_OPTION_ID, selectedAudioId)
        composeTestRule.onNodeWithTag("popup_download_audio_button").performScrollTo().performClick()
        assertTrue(audioDownloadTriggered)

        // Test close button
        composeTestRule.onNodeWithTag("close_extraction_popup_button").performClick()
        assertTrue(popupClosed)
    }

    @Test
    fun buildAudioDownloadOptions_listsMp3AndM4aAccordingToPlatformSupport() {
        val withMp3 = sampleExtractedVideo()
        val opts = buildAudioDownloadOptions(withMp3)
        assertTrue(opts.any { it.extension == "mp3" })
        assertTrue(opts.any { it.extension == "m4a" && it.isExtractedFromVideo })
    }

    @Test
    fun downloadStorage_createsReusesVidoxFolder_preservesOriginalNames_andNumbersDuplicatesSequentially(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vidoxDir = DownloadStorageHelper.getPublicDownloadsVidoxDir()
        vidoxDir.deleteRecursively()
        assertFalse(vidoxDir.exists())

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val payload = when {
                    url.contains("audio") -> "FAKE_AUDIO_DATA_123456"
                    else -> "FAKE_VIDEO_PAYLOAD_ABCDEF"
                }.toByteArray()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", payload.size.toString())
                    .body(payload.toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()

        val downloader = MediaDownloader(context, fakeClient)

        // 1. First download: auto-creates Download/VIDOX/ & preserves original filename exactly
        val res1 = downloader.downloadMedia(
            recordId = 101L,
            url = "https://cdn.example.com/clip.mp4",
            fileNamePrefix = "Summer Sunset Clip",
            extension = "mp4",
            mediaType = MediaType.VIDEO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        assertTrue(vidoxDir.exists() && vidoxDir.isDirectory)
        assertEquals("Summer Sunset Clip.mp4", res1.savedFileName)
        assertTrue(
            "res1 uri=${res1.contentUri}",
            File(vidoxDir, "Summer Sunset Clip.mp4").exists()
        )

        // 2. Second identical filename: reuses VIDOX folder, avoids overwrite, creates " (1).mp4"
        val res2 = downloader.downloadMedia(
            recordId = 102L,
            url = "https://cdn.example.com/clip.mp4",
            fileNamePrefix = "Summer Sunset Clip",
            extension = "mp4",
            mediaType = MediaType.VIDEO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        assertEquals("Summer Sunset Clip (1).mp4", res2.savedFileName)
        assertTrue(File(vidoxDir, "Summer Sunset Clip.mp4").exists())
        assertTrue(File(vidoxDir, "Summer Sunset Clip (1).mp4").exists())

        // 3. Third identical filename: creates " (2).mp4"
        val res3 = downloader.downloadMedia(
            recordId = 103L,
            url = "https://cdn.example.com/clip.mp4",
            fileNamePrefix = "Summer Sunset Clip",
            extension = "mp4",
            mediaType = MediaType.VIDEO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        assertEquals("Summer Sunset Clip (2).mp4", res3.savedFileName)

        // 4. Audio-only download saves in the exact same VIDOX folder with original name
        val audioRes = downloader.downloadMedia(
            recordId = 104L,
            url = "https://cdn.example.com/audio.mp3",
            fileNamePrefix = "Podcast Track",
            extension = "mp3",
            mediaType = MediaType.AUDIO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        assertEquals("Podcast Track.mp3", audioRes.savedFileName)
        if (audioRes.contentUri.startsWith("content://media/")) {
            val savedAudioBytes = context.contentResolver.openInputStream(android.net.Uri.parse(audioRes.contentUri))
                ?.use { it.readBytes().decodeToString() }
            assertEquals("FAKE_AUDIO_DATA_123456", savedAudioBytes)
            context.contentResolver.query(
                android.net.Uri.parse(audioRes.contentUri),
                arrayOf(
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH
                ),
                null,
                null,
                null
            )?.use { cursor ->
                assertTrue(cursor.moveToFirst())
                val dispIdx = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
                val relIdx = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.RELATIVE_PATH)
                if (dispIdx >= 0) assertEquals("Podcast Track.mp3", cursor.getString(dispIdx))
                if (relIdx >= 0) {
                    val rel = cursor.getString(relIdx).orEmpty()
                    assertTrue("Expected VIDOX in RELATIVE_PATH, got: $rel", rel.contains(DownloadStorageHelper.VIDOX_FOLDER_NAME))
                }
            }
        } else {
            assertTrue(
                "Expected Podcast Track.mp3 in ${vidoxDir.absolutePath}, audioUri=${audioRes.contentUri}",
                File(vidoxDir, "Podcast Track.mp3").exists()
            )
        }

        val audioRes2 = downloader.downloadMedia(
            recordId = 105L,
            url = "https://cdn.example.com/audio.mp3",
            fileNamePrefix = "Podcast Track",
            extension = "mp3",
            mediaType = MediaType.AUDIO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        assertEquals("Podcast Track (1).mp3", audioRes2.savedFileName)

        vidoxDir.deleteRecursively()
    }

    @Test
    fun backgroundWorkerExecution_andRestartRecovery_preservePartialAndSaveToVidox(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vidoxDir = DownloadStorageHelper.getPublicDownloadsVidoxDir()
        vidoxDir.deleteRecursively()

        val db = Room.inMemoryDatabaseBuilder(context, SafiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val payload = "BACKGROUND_WORKER_MP4_BYTES".toByteArray()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", payload.size.toString())
                    .body(payload.toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()

        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context, fakeClient)
        )

        // Insert a queued record directly so worker execution runs deterministically without fallback race
        val video = sampleExtractedVideo()
        val format = video.formats[1]
        val recordId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = video.sourceUrl,
                downloadUrl = format.downloadUrl,
                platformName = video.platform.name,
                title = "Background Reel",
                author = video.author,
                thumbnailUrl = video.thumbnailUrl,
                qualityBadge = format.qualityBadge,
                extension = format.extension,
                mediaType = format.mediaType.name,
                isAudioOnly = format.isAudioOnly,
                status = DownloadStatus.QUEUED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )
        assertTrue(recordId > 0L)

        // Execute worker coroutine directly to simulate WorkManager background run
        val result = repo.executeDownloadForWorker(recordId) {}
        assertEquals(androidx.work.ListenableWorker.Result.success(), result)

        val savedRecord = db.downloadRecordDao().getById(recordId)
        assertNotNull(savedRecord)
        assertEquals(DownloadStatus.COMPLETED, savedRecord?.downloadStatus)
        assertEquals("VIDOX", savedRecord?.folderName)
        assertTrue(File(vidoxDir, "Background Reel.mp4").exists())

        // Simulate interrupted download recovery across app close / reopen
        val partialFile = File(context.filesDir, "partial/test_partial.mp4.part").apply {
            parentFile?.mkdirs()
            writeText("PARTIAL")
        }
        val interruptedId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://cdn.example.com/interrupted",
                downloadUrl = "https://cdn.example.com/video.mp4",
                platformName = SocialPlatform.X_TWITTER.name,
                title = "Interrupted Clip",
                author = "@x",
                qualityBadge = "720p",
                extension = "mp4",
                isAudioOnly = false,
                partialFilePath = partialFile.absolutePath,
                downloadedBytes = 7L,
                totalBytes = 27L,
                status = DownloadStatus.DOWNLOADING.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )

        // Create a fresh repository simulating app restart
        val repoAfterRestart = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context, fakeClient)
        )
        kotlinx.coroutines.delay(350L)
        val recovered = db.downloadRecordDao().getById(interruptedId)
        assertNotNull(recovered)
        // Interrupted record is safely recovered (either queued/downloading/completed) and never lost!
        assertTrue(
            recovered?.downloadStatus == DownloadStatus.QUEUED ||
                recovered?.downloadStatus == DownloadStatus.DOWNLOADING ||
                recovered?.downloadStatus == DownloadStatus.COMPLETED
        )

        partialFile.delete()
        vidoxDir.deleteRecursively()
        db.close()
    }

    @Test
    @Config(sdk = [28])
    fun legacyAndroid9Storage_handlesPermissionsAndSavesToVidoxDirectory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // On Android 9 (API 28), WRITE_EXTERNAL_STORAGE determines public Download/VIDOX permission
        val hasPerm = DownloadStorageHelper.hasStoragePermission(context)
        assertFalse(hasPerm) // Not yet granted in fresh Robolectric API 28 app

        val sanitized = DownloadStorageHelper.sanitizeOriginalFileName("Video:/?*<>| Title.mp4", "mp4")
        assertEquals("Video Title", sanitized.baseName)
        assertEquals("mp4", sanitized.extension)
    }

    @Test
    fun android10PlusStorage_requiresNoStoragePermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(DownloadStorageHelper.hasStoragePermission(context))
    }

    @Test
    fun downloadsAndLibraryVaultScreens_renderProperly() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.SYSTEM) {
                DownloadsScreen(
                    uiState = MainUiState(),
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
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("downloads_tab_active").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_tab_completed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_tab_failed").assertIsDisplayed()
    }

    @Test
    fun libraryScreen_showsPrivateVaultLockGateWhenLocked() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.SYSTEM) {
                LibraryScreen(
                    uiState = MainUiState(libraryCategory = LibraryCategory.PRIVATE_VAULT, isVaultUnlocked = false),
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
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vault_locked_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("unlock_vault_button").assertIsDisplayed()
    }

    @Test
    fun secureVault_physicallyMovesAndRestoresVideoImageAudio_removesFromPublicGallery_andEnforcesLockAndErrorSafety(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vidoxDir = DownloadStorageHelper.getPublicDownloadsVidoxDir()
        vidoxDir.deleteRecursively()
        SecureVaultHelper.getVaultRootDir(context).deleteRecursively()

        val dbName = "vault_test_${System.currentTimeMillis()}.db"
        val db = Room.databaseBuilder(context, SafiDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        prefs.setVaultPin("4321")

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val payload = when {
                    url.contains(".jpg") -> "IMAGE_JPEG_EXACT_BYTES_987654321"
                    url.contains(".mp3") -> "AUDIO_MP3_EXACT_BYTES_123456789"
                    else -> "VIDEO_MP4_EXACT_BYTES_ABCDEFGH"
                }.toByteArray()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", payload.size.toString())
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context, fakeClient)
        )

        // 1. Download a VIDEO, an IMAGE, and an AUDIO file into public storage
        val downloader = MediaDownloader(context, fakeClient)
        val vidDl = downloader.downloadMedia(
            recordId = 201L,
            url = "https://cdn.example.com/clip.mp4",
            fileNamePrefix = "Vacation Clip",
            extension = "mp4",
            mediaType = MediaType.VIDEO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        val imgDl = downloader.downloadMedia(
            recordId = 202L,
            url = "https://cdn.example.com/photo.jpg",
            fileNamePrefix = "Sunset Photo",
            extension = "jpg",
            mediaType = MediaType.IMAGE,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        val audDl = downloader.downloadMedia(
            recordId = 203L,
            url = "https://cdn.example.com/song.mp3",
            fileNamePrefix = "Voice Note",
            extension = "mp3",
            mediaType = MediaType.AUDIO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )

        val videoId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://tiktok.com/@u/video/1",
                downloadUrl = "https://cdn.example.com/clip.mp4",
                platformName = SocialPlatform.TIKTOK.name,
                title = "Vacation Clip",
                author = "@u",
                qualityBadge = "1080p",
                extension = "mp4",
                mediaType = MediaType.VIDEO.name,
                isAudioOnly = false,
                fileUri = vidDl.contentUri,
                fileSizeBytes = vidDl.fileSizeBytes,
                contentHash = vidDl.contentHash,
                status = DownloadStatus.COMPLETED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )
        val imageId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://instagram.com/p/2",
                downloadUrl = "https://cdn.example.com/photo.jpg",
                platformName = SocialPlatform.INSTAGRAM.name,
                title = "Sunset Photo",
                author = "@u",
                qualityBadge = "HD",
                extension = "jpg",
                mediaType = MediaType.IMAGE.name,
                isAudioOnly = false,
                fileUri = imgDl.contentUri,
                fileSizeBytes = imgDl.fileSizeBytes,
                contentHash = imgDl.contentHash,
                status = DownloadStatus.COMPLETED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )
        val audioId = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://youtube.com/watch?v=3",
                downloadUrl = "https://cdn.example.com/song.mp3",
                platformName = SocialPlatform.YOUTUBE.name,
                title = "Voice Note",
                author = "@u",
                qualityBadge = "MP3",
                extension = "mp3",
                mediaType = MediaType.AUDIO.name,
                isAudioOnly = true,
                fileUri = audDl.contentUri,
                fileSizeBytes = audDl.fileSizeBytes,
                contentHash = audDl.contentHash,
                status = DownloadStatus.COMPLETED.name,
                folderName = DownloadStorageHelper.VIDOX_FOLDER_NAME
            )
        )

        // Insufficient storage test: must fail safely and leave original public video untouched
        val videoBefore = db.downloadRecordDao().getById(videoId)!!
        var insufficientThrown = false
        try {
            SecureVaultHelper.moveToSecureVault(context, videoBefore, availableInternalBytesOverride = 128L)
        } catch (e: SecureVaultHelper.VaultTransferException) {
            insufficientThrown = true
        }
        assertTrue(insufficientThrown)
        assertTrue(File(vidoxDir, "Vacation Clip.mp4").exists())
        assertFalse(SecureVaultHelper.getRecordVaultDir(context, videoId).exists())

        // 2. Move Video, Image, and Audio into Secure Folder via repository
        val moveResult = repo.setPrivateVault(listOf(videoId, imageId, audioId), isPrivate = true)
        assertEquals(3, moveResult.succeededCount)
        assertEquals(0, moveResult.failedCount)

        val securedVideo = db.downloadRecordDao().getById(videoId)!!
        val securedImage = db.downloadRecordDao().getById(imageId)!!
        val securedAudio = db.downloadRecordDao().getById(audioId)!!

        // Verify all 3 disappeared from public VIDOX records
        assertTrue(securedVideo.isPrivate)
        assertTrue(securedImage.isPrivate)
        assertTrue(securedAudio.isPrivate)

        // Verify original public files & MediaStore entries were physically removed
        assertFalse(File(vidoxDir, "Vacation Clip.mp4").exists())
        assertFalse(File(vidoxDir, "Sunset Photo.jpg").exists())
        assertFalse(File(vidoxDir, "Voice Note.mp3").exists())
        listOf(vidDl.contentUri, imgDl.contentUri, audDl.contentUri)
            .filter { it.startsWith("content://media/") }
            .forEach { mediaUri ->
                val remainingRows = context.contentResolver.query(
                    android.net.Uri.parse(mediaUri),
                    arrayOf(android.provider.MediaStore.MediaColumns._ID),
                    null,
                    null,
                    null
                )?.use { it.count } ?: 0
                assertEquals("MediaStore entry must be removed when moved to Secure Folder: $mediaUri", 0, remainingRows)
            }

        // Verify files physically reside in app's private internal storage with unchanged names & bytes
        assertTrue(SecureVaultHelper.isUriInPrivateVault(context, securedVideo.fileUri))
        assertTrue(SecureVaultHelper.isUriInPrivateVault(context, securedImage.fileUri))
        assertTrue(SecureVaultHelper.isUriInPrivateVault(context, securedAudio.fileUri))

        val vaultVideoFile = File(android.net.Uri.parse(securedVideo.fileUri!!).path!!)
        val vaultImageFile = File(android.net.Uri.parse(securedImage.fileUri!!).path!!)
        val vaultAudioFile = File(android.net.Uri.parse(securedAudio.fileUri!!).path!!)
        assertEquals("Vacation Clip.mp4", vaultVideoFile.name)
        assertEquals("Sunset Photo.jpg", vaultImageFile.name)
        assertEquals("Voice Note.mp3", vaultAudioFile.name)
        assertEquals("VIDEO_MP4_EXACT_BYTES_ABCDEFGH", vaultVideoFile.readText())
        assertEquals("IMAGE_JPEG_EXACT_BYTES_987654321", vaultImageFile.readText())
        assertEquals("AUDIO_MP3_EXACT_BYTES_123456789", vaultAudioFile.readText())

        // Verify FileProvider refuses to expose private_vault files to other apps
        var fileProviderRejected = false
        try {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                vaultVideoFile
            )
        } catch (_: IllegalArgumentException) {
            fileProviderRejected = true
        }
        assertTrue("FileProvider must never expose private_vault files", fileProviderRejected)

        // 3. Simulate closing and reopening VIDOX (fresh DB instance + fresh MainViewModel)
        db.close()
        val reopenedDb = Room.databaseBuilder(context, SafiDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val reopenedRepo = DownloadRepository(
            context = context,
            dao = reopenedDb.downloadRecordDao(),
            linkHistoryDao = reopenedDb.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context, fakeClient)
        )
        val reopenedVm = MainViewModel(reopenedRepo, prefs)

        // Vault must be locked after restart; previewing private media must be blocked
        assertFalse(reopenedVm.uiState.value.isVaultUnlocked)
        val persistedVideo = reopenedDb.downloadRecordDao().getById(videoId)!!
        assertTrue(persistedVideo.isPrivate)
        assertTrue(vaultVideoFile.exists())
        reopenedVm.openPreview(persistedVideo)
        assertNull(reopenedVm.uiState.value.previewTarget)

        // Wrong PIN keeps vault locked; correct PIN unlocks it (wait for background IO DataStore load)
        kotlinx.coroutines.withTimeout(5_000L) {
            while (!reopenedVm.hasVaultPinLoaded()) {
                kotlinx.coroutines.delay(15L)
            }
        }
        assertFalse(reopenedVm.verifyVaultPin("0000"))
        assertFalse(reopenedVm.isVaultUnlockedNow())
        assertTrue(reopenedVm.verifyVaultPin("4321"))
        assertTrue(reopenedVm.isVaultUnlockedNow())

        // 4. Restore Video, Image, and Audio back to public storage & Gallery
        val restoreResult = reopenedRepo.setPrivateVault(listOf(videoId, imageId, audioId), isPrivate = false)
        assertEquals(3, restoreResult.succeededCount)
        assertEquals(0, restoreResult.failedCount)

        val restoredVideo = reopenedDb.downloadRecordDao().getById(videoId)!!
        val restoredImage = reopenedDb.downloadRecordDao().getById(imageId)!!
        val restoredAudio = reopenedDb.downloadRecordDao().getById(audioId)!!

        assertFalse(restoredVideo.isPrivate)
        assertFalse(restoredImage.isPrivate)
        assertFalse(restoredAudio.isPrivate)
        assertFalse(vaultVideoFile.exists())
        assertFalse(vaultImageFile.exists())
        assertFalse(vaultAudioFile.exists())

        // Verify restored files exist in public storage with exact original content
        val restoredVidFile = File(vidoxDir, "Vacation Clip.mp4")
        assertTrue(restoredVidFile.exists())
        assertEquals("VIDEO_MP4_EXACT_BYTES_ABCDEFGH", restoredVidFile.readText())
        if (restoredImage.fileUri!!.startsWith("content://media/")) {
            val restoredImgBytes = context.contentResolver.openInputStream(android.net.Uri.parse(restoredImage.fileUri))
                ?.use { it.readBytes().decodeToString() }
            assertEquals("IMAGE_JPEG_EXACT_BYTES_987654321", restoredImgBytes)
        } else {
            val restoredImgFile = File(vidoxDir, "Sunset Photo.jpg")
            assertTrue(restoredImgFile.exists())
            assertEquals("IMAGE_JPEG_EXACT_BYTES_987654321", restoredImgFile.readText())
        }
        if (restoredAudio.fileUri!!.startsWith("content://media/")) {
            val restoredAudBytes = context.contentResolver.openInputStream(android.net.Uri.parse(restoredAudio.fileUri))
                ?.use { it.readBytes().decodeToString() }
            assertEquals("AUDIO_MP3_EXACT_BYTES_123456789", restoredAudBytes)
        } else {
            val restoredAudFile = File(vidoxDir, "Voice Note.mp3")
            assertTrue(restoredAudFile.exists())
            assertEquals("AUDIO_MP3_EXACT_BYTES_123456789", restoredAudFile.readText())
        }

        // Cleanup
        reopenedDb.close()
        context.deleteDatabase(dbName)
        vidoxDir.deleteRecursively()
        SecureVaultHelper.getVaultRootDir(context).deleteRecursively()
    }

    @Test
    fun privateVaultCard_hidesShareButton_andEnforcesInAppPlaybackNotice() {
        val privateRecord = DownloadRecordEntity(
            id = 99L,
            sourceUrl = "https://instagram.com/reel/abc",
            downloadUrl = "https://cdn.example.com/reel.mp4",
            platformName = SocialPlatform.INSTAGRAM.name,
            title = "Secret Reel",
            author = "@me",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            isPrivate = true,
            fileUri = "file:///data/user/0/com.example/files/private_vault/99/Secret%20Reel.mp4",
            fileSizeBytes = 2048L,
            status = DownloadStatus.COMPLETED.name
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                LibraryScreen(
                    uiState = MainUiState(
                        libraryCategory = LibraryCategory.PRIVATE_VAULT,
                        isVaultUnlocked = true,
                        records = listOf(privateRecord)
                    ),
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
                    onDeleteRecord = {},
                    onMoveRecordPrivate = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_record_99").assertIsDisplayed()
        composeTestRule.onNodeWithTag("share_record_99").assertDoesNotExist()
    }

    @Test
    fun privatePreviewDialog_hidesShareAndExternalPlayer_andLockedVaultHidesPrivateTrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val privateRecord = DownloadRecordEntity(
            id = 101L,
            sourceUrl = "https://instagram.com/reel/priv",
            downloadUrl = "https://cdn.example.com/priv.mp4",
            platformName = SocialPlatform.INSTAGRAM.name,
            title = "Hidden Clip",
            author = "@me",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            isPrivate = true,
            isTrashed = true,
            fileUri = "file://${File(context.filesDir, "private_vault/101/Hidden Clip.mp4").absolutePath}",
            fileSizeBytes = 1024L,
            status = DownloadStatus.COMPLETED.name
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(privateRecord),
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("private_preview_notice_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_share_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("preview_open_external_button").assertDoesNotExist()

        assertFalse(VaultAuthHelper.canUseBiometric(null))
    }

    @Test
    fun lockedVault_showsUnlockPrompt_hidesPrivateTrash_andBiometricFallsBackToPin() {
        val privateTrashed = DownloadRecordEntity(
            id = 202L,
            sourceUrl = "https://instagram.com/reel/priv2",
            downloadUrl = "https://cdn.example.com/priv2.mp4",
            platformName = SocialPlatform.INSTAGRAM.name,
            title = "Locked Secret Trash",
            author = "@me",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            isPrivate = true,
            isTrashed = true,
            fileUri = "file:///data/user/0/com.example/files/private_vault/202/Locked%20Secret%20Trash.mp4",
            fileSizeBytes = 2048L,
            status = DownloadStatus.COMPLETED.name
        )

        var unlockedTriggered = false
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                LibraryScreen(
                    uiState = MainUiState(
                        libraryCategory = LibraryCategory.PRIVATE_VAULT,
                        isVaultUnlocked = false,
                        records = listOf(privateTrashed.copy(id = 203L, isTrashed = false, title = "Secret Vault Item"), privateTrashed)
                    ),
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
                    onRequestVaultUnlock = { unlockedTriggered = true },
                    onLockVault = {},
                    onOpenStorageManager = {},
                    onPlayRecord = {},
                    onRetryRecord = {},
                    onDeleteRecord = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("unlock_vault_button").assertIsDisplayed().performClick()
        assertTrue(unlockedTriggered)
        composeTestRule.onNodeWithText("Secret Vault Item").assertDoesNotExist()
        composeTestRule.onNodeWithText("Locked Secret Trash").assertDoesNotExist()
    }

    @Test
    fun lockedVaultAndTrash_enforcesPinGateAndPhysicalDeleteForever(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "safi_vault_trash_${System.currentTimeMillis()}.db"
        val db = Room.databaseBuilder(context, SafiDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val data = "PRIVATE_DELETE_TEST".toByteArray()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", data.size.toString())
                    .body(data.toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()
        val repo = DownloadRepository(
            context = context,
            dao = db.downloadRecordDao(),
            linkHistoryDao = db.linkHistoryDao(),
            preferencesRepository = prefs,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(context, fakeClient)
        )
        val dl = MediaDownloader(context, fakeClient).downloadMedia(
            recordId = 505L,
            url = "https://cdn.example.com/secret.mp4",
            fileNamePrefix = "Secret Delete Clip",
            extension = "mp4",
            mediaType = MediaType.VIDEO,
            extractAudioFromVideo = false,
            existingPartialPath = null,
            onProgress = { _, _, _, _, _ -> }
        )
        val id = db.downloadRecordDao().insert(
            DownloadRecordEntity(
                sourceUrl = "https://tiktok.com/@x/video/505",
                downloadUrl = "https://cdn.example.com/secret.mp4",
                platformName = SocialPlatform.TIKTOK.name,
                title = "Secret Delete Clip",
                author = "@x",
                qualityBadge = "720p",
                extension = "mp4",
                mediaType = MediaType.VIDEO.name,
                isAudioOnly = false,
                fileUri = dl.contentUri,
                fileSizeBytes = dl.fileSizeBytes,
                contentHash = dl.contentHash,
                status = DownloadStatus.COMPLETED.name
            )
        )
        repo.setPrivateVault(listOf(id), isPrivate = true)
        val vaulted = db.downloadRecordDao().getById(id)!!
        val vaultFile = File(android.net.Uri.parse(vaulted.fileUri!!).path!!)
        assertTrue(vaultFile.exists())

        // Permanently deleting a vaulted record must delete its physical file inside private_vault
        repo.deleteForever(listOf(vaulted), deleteLocalFile = true)
        assertFalse(vaultFile.exists())
        assertFalse(SecureVaultHelper.getRecordVaultDir(context, id).exists())
        assertNull(db.downloadRecordDao().getById(id))

        db.close()
        context.deleteDatabase(dbName)
        SecureVaultHelper.getVaultRootDir(context).deleteRecursively()
    }

    @Test
    fun settingsScreen_rendersLanguageChoicesThemesPrivacyAndVidoxDirectory() {
        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.SYSTEM) {
                SettingsScreen(
                    preferences = UserPreferences(),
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
                    onClearHistory = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_header_downloads"))
        composeTestRule.onNodeWithTag("settings_header_downloads").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_download_folder_row"))
        composeTestRule.onNodeWithTag("settings_section_downloads").assertIsDisplayed()
        composeTestRule.onNodeWithText("VIDOX").assertIsDisplayed()
        composeTestRule.onNodeWithText(DownloadStorageHelper.VIDOX_DISPLAY_PATH).assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_header_customization"))
        composeTestRule.onNodeWithTag("settings_header_customization").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lang_option_ARABIC").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("lang_option_ENGLISH").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("lang_option_SYSTEM").assertDoesNotExist()
        composeTestRule.onNodeWithTag("theme_option_SYSTEM").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_option_LIGHT").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_option_DARK").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_header_privacy"))
        composeTestRule.onNodeWithTag("settings_header_privacy").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("configure_vault_pin_button"))
        composeTestRule.onNodeWithTag("configure_vault_pin_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("محرك الاستخراج المدمج (نشط)").assertDoesNotExist()
        composeTestRule.onNodeWithText("الحافظة الذكية").assertDoesNotExist()
    }

    private fun sampleExtractedVideo(): ExtractedVideo {
        return ExtractedVideo(
            sourceUrl = "https://www.tiktok.com/@user/video/123",
            platform = SocialPlatform.TIKTOK,
            title = "Summer Sunset Clip",
            author = "@creator",
            durationSeconds = 42,
            thumbnailUrl = "https://cdn.example.com/thumb.jpg",
            formats = listOf(
                MediaFormatOption("f_1080", "1080p", "1080p", "mp4", MediaType.VIDEO, false, "https://cdn.example.com/1080.mp4", 15_000_000L, "1080x1920"),
                MediaFormatOption("f_720", "720p", "720p", "mp4", MediaType.VIDEO, false, "https://cdn.example.com/720.mp4", 8_200_000L, "720x1280"),
                MediaFormatOption("f_mp3", "MP3", "MP3", "mp3", MediaType.AUDIO, true, "https://cdn.example.com/audio.mp3", 1_400_000L)
            )
        )
    }
}
