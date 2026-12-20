package com.example

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import com.example.ui.PreviewMediaTarget
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.components.buildExternalPlayerIntent
import com.example.ui.components.buildShareMediaIntent
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import com.example.ui.components.computeCompactPopupMetrics
import com.example.ui.components.computeExpandedBottomBarMetrics
import com.example.ui.components.computeSafePlaybackTiming
import com.example.ui.components.formatPlaybackTimePair
import com.example.ui.components.formatTimeMs
import com.example.ui.theme.SafiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class VideoPlayerUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun safePlaybackTiming_clampsPositionSoItNeverExceedsDuration() {
        // Regression test for reported "07:20 / 00:41" bug
        val overflow = computeSafePlaybackTiming(
            rawPositionMs = 440_000L, // 07:20
            rawDurationMs = 41_000L   // 00:41
        )
        assertEquals(41_000L, overflow.positionMs)
        assertEquals(41_000L, overflow.durationMs)
        assertEquals(1f, overflow.progressFraction, 0.0001f)
        assertEquals("00:41 / 00:41", formatPlaybackTimePair(440_000L, 41_000L))

        // Unset / negative values degrade safely to 00:00
        assertEquals("00:00 / 00:00", formatPlaybackTimePair(C.TIME_UNSET, C.TIME_UNSET))
        assertEquals("00:00 / 00:41", formatPlaybackTimePair(-5_000L, 41_000L))
        assertEquals("00:00 / 00:00", formatPlaybackTimePair(440_000L, 0L))

        // Hour-long formatting
        assertEquals("1:02:05", formatTimeMs(3_725_000L))
        assertEquals("1:02:05 / 1:10:00", formatPlaybackTimePair(3_725_000L, 4_200_000L))
    }

    @Test
    fun shareAndExternalPlayerIntents_useProperMimeFlagsAndRespectPrivateVault() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val publicRecord = DownloadRecordEntity(
            id = 10L,
            sourceUrl = "https://example.com/watch?v=10",
            downloadUrl = "https://cdn.example.com/clip.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Sample Clip",
            author = "Creator",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/42",
            isPrivate = false
        )

        val shareIntent = buildShareMediaIntent(context, publicRecord)
        assertNotNull(shareIntent)
        assertEquals(Intent.ACTION_SEND, shareIntent!!.action)
        assertEquals("video/mp4", shareIntent.type)
        assertNotNull(shareIntent.clipData)
        assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val externalIntent = buildExternalPlayerIntent(context, publicRecord)
        assertNotNull(externalIntent)
        assertEquals(Intent.ACTION_VIEW, externalIntent!!.action)
        assertEquals("video/mp4", externalIntent.type)
        assertNotNull(externalIntent.clipData)
        assertTrue((externalIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val privateRecord = publicRecord.copy(isPrivate = true)
        assertNull(buildShareMediaIntent(context, privateRecord))
        assertNull(buildExternalPlayerIntent(context, privateRecord))
    }

    @Test
    fun videoPreviewDialog_displaysDistinctTimelineAndVolumeControlsWithAccessibilityLabels() {
        val record = DownloadRecordEntity(
            id = 1L,
            sourceUrl = "https://youtube.com/watch?v=clip1",
            downloadUrl = "https://cdn.example.com/clip1.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Clean Landscape Demo",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/1",
            durationSeconds = 41,
            lastPlaybackPositionMs = 440_000L // stale 07:20 > 00:41 must NEVER appear!
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    defaultSpeed = 1.0f,
                    backgroundAudioEnabled = true,
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Never show stale overflowing timestamp
        composeTestRule.onNodeWithText("07:20 / 00:41").assertDoesNotExist()
        composeTestRule.onNodeWithTag("player_time_display").assertIsDisplayed()

        // Single playback timeline + clearly labeled volume control
        composeTestRule.onNodeWithTag("player_timeline_slider").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Playback timeline").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_volume_label").assertIsDisplayed()
        composeTestRule.onNodeWithText("Volume").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_volume_slider").assertIsDisplayed()
        composeTestRule.onNodeWithText("100%").assertIsDisplayed()

        // Mute toggles volume to 0% and unmute restores 100%
        composeTestRule.onNodeWithTag("player_mute_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0%").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Unmute audio").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_mute_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("100%").assertIsDisplayed()

        // Transport controls & speed picker
        composeTestRule.onNodeWithTag("player_rewind_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_forward_button").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Rewind 10 seconds").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Forward 10 seconds").assertIsDisplayed()

        composeTestRule.onNodeWithTag("player_speed_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_speed_option_1.5x").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_speed_option_1.5x").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1.5x").assertIsDisplayed()

        // Bottom action buttons
        composeTestRule.onNodeWithTag("preview_open_external_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("External Player").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_share_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Share").assertIsDisplayed()

        // Fullscreen mode hides bottom action buttons and flips accessibility description
        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_open_external_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("preview_share_button").assertDoesNotExist()
    }

    @Test
    fun videoPreviewDialog_localizesArabicLabelsClearly() {
        val record = DownloadRecordEntity(
            id = 2L,
            sourceUrl = "https://youtube.com/watch?v=clip2",
            downloadUrl = "https://cdn.example.com/clip2.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "فيديو تجريبي",
            author = "VIDOX",
            qualityBadge = "720p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/2"
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("الصوت").assertIsDisplayed()
        composeTestRule.onNodeWithText("مشغل خارجي").assertIsDisplayed()
        composeTestRule.onNodeWithText("مشاركة").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("شريط تقدم الفيديو").assertIsDisplayed()
    }

    @Test
    fun videoPreviewDialog_defaultsTo1xSpeedAndShowsExactSpeedOptions() {
        val record = DownloadRecordEntity(
            id = 3L,
            sourceUrl = "https://youtube.com/watch?v=clip3",
            downloadUrl = "https://cdn.example.com/clip3.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Speed Test Video",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/3"
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    defaultSpeed = 1.5f, // Must still default to 1.0x for new video
                    backgroundAudioEnabled = true,
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("1.0x").assertIsDisplayed()
        composeTestRule.onNodeWithText("1.5x").assertDoesNotExist()

        composeTestRule.onNodeWithTag("player_speed_button").performClick()
        composeTestRule.waitForIdle()

        listOf("0.75x", "1.0x", "1.25x", "1.5x", "2.0x").forEach { speed ->
            composeTestRule.onNodeWithTag("player_speed_option_$speed").assertIsDisplayed()
        }
        composeTestRule.onNodeWithTag("player_speed_option_0.5x").assertDoesNotExist()
    }

    @Test
    fun compactPopupMetrics_scaleResponsivelyAcrossPhonesTabletsAndLandscape() {
        val compactPhone = computeCompactPopupMetrics(360.dp, 720.dp)
        assertTrue(compactPhone.maxWidth < 360.dp)
        assertTrue(compactPhone.maxHeight < 720.dp * 0.80f)
        assertTrue(compactPhone.maxVideoHeight <= 240.dp)
        assertTrue(!compactPhone.isSplitLayout)

        val standardPhone = computeCompactPopupMetrics(411.dp, 915.dp)
        assertTrue(standardPhone.maxWidth <= 400.dp)
        assertTrue(standardPhone.maxHeight <= 640.dp)
        assertTrue(standardPhone.maxVideoHeight == 240.dp)
        assertTrue(!standardPhone.isSplitLayout)

        val tablet = computeCompactPopupMetrics(800.dp, 1280.dp)
        assertTrue(tablet.maxWidth <= 480.dp)
        assertTrue(tablet.maxHeight <= 640.dp)
        assertTrue(!tablet.isSplitLayout)

        val landscape = computeCompactPopupMetrics(915.dp, 411.dp)
        assertTrue(landscape.maxWidth <= 640.dp)
        assertTrue(landscape.maxHeight < 411.dp)
        assertTrue(landscape.isSplitLayout)
    }

    @Test
    fun videoPreviewDialog_rendersCompactPopupAndReturnsFromFullscreen() {
        val record = DownloadRecordEntity(
            id = 4L,
            sourceUrl = "https://youtube.com/watch?v=clip4",
            downloadUrl = "https://cdn.example.com/clip4.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Compact Popup Demo",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/4",
            durationSeconds = 95
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    hasPrevious = true,
                    hasNext = true,
                    onPrevious = {},
                    onNext = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val compactBounds = composeTestRule.onNodeWithTag("in_app_video_player_dialog").getUnclippedBoundsInRoot()
        val compactWidth = compactBounds.right - compactBounds.left
        val compactHeight = compactBounds.bottom - compactBounds.top
        assertTrue("Expected compact width < 390dp, was $compactWidth", compactWidth < 390.dp)
        assertTrue("Expected compact height < 680dp, was $compactHeight", compactHeight < 680.dp)

        // All required controls remain accessible in compact mode
        composeTestRule.onNodeWithTag("player_previous_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_next_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_rewind_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_forward_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_volume_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_speed_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_fullscreen_button").assertIsDisplayed()

        // Enter fullscreen -> expands significantly
        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        val fullBounds = composeTestRule.onNodeWithTag("in_app_video_player_dialog").getUnclippedBoundsInRoot()
        val fullHeight = fullBounds.bottom - fullBounds.top
        assertTrue("Expected fullscreen height > compact height ($fullHeight vs $compactHeight)", fullHeight > compactHeight)

        // Exit fullscreen -> returns to compact popup
        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        val restoredBounds = composeTestRule.onNodeWithTag("in_app_video_player_dialog").getUnclippedBoundsInRoot()
        val restoredHeight = restoredBounds.bottom - restoredBounds.top
        assertEquals(compactHeight.value, restoredHeight.value, 2f)
    }

    @Test
    fun videoPreviewDialog_expandedModeMatchesReferenceLayoutAndPreservesState() {
        val record = DownloadRecordEntity(
            id = 5L,
            sourceUrl = "https://youtube.com/watch?v=clip5",
            downloadUrl = "https://cdn.example.com/clip5.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Mountain Village Tour",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/5",
            durationSeconds = 51
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ENGLISH) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    backgroundAudioEnabled = true,
                    hasPrevious = true,
                    hasNext = true,
                    onPrevious = {},
                    onNext = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Enter expanded fullscreen mode
        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()

        // Top bar with back, title, options menu
        composeTestRule.onNodeWithTag("expanded_player_top_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expanded_player_title").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mountain Village Tour").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_options_menu_button").assertIsDisplayed()

        // Floating controls over video
        composeTestRule.onNodeWithTag("player_lock_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_fullscreen_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_time_display").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_timeline_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_total_time_display").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_mute_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_rewind_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("1X").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_forward_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_repeat_button").assertIsDisplayed()

        // Black bottom control bar
        composeTestRule.onNodeWithTag("expanded_player_bottom_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_minimize_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_previous_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_next_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_rotate_button").assertIsDisplayed()

        // Change speed to 1.5X and enable repeat
        composeTestRule.onNodeWithTag("player_speed_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_speed_option_1.5x").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1.5X").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Repeat video").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_repeat_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Disable repeat").assertIsDisplayed()

        // Lock controls hides top and bottom bars, shows unlock button
        composeTestRule.onNodeWithTag("player_lock_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expanded_player_top_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("expanded_player_bottom_bar").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Unlock controls").assertIsDisplayed()

        // Unlock restores chrome
        composeTestRule.onNodeWithTag("player_lock_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expanded_player_top_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expanded_player_bottom_bar").assertIsDisplayed()

        // Options menu exposes background audio, external player, share, and close; tapping Mute closes menu cleanly
        composeTestRule.onNodeWithTag("player_options_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Background Playback").assertIsDisplayed()
        composeTestRule.onNodeWithText("External Player").assertIsDisplayed()
        composeTestRule.onNodeWithText("Share").assertIsDisplayed()
        composeTestRule.onNodeWithText("Close player").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mute audio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Audio muted").assertIsDisplayed()

        // Back button exits fullscreen to compact popup and preserves 1.5x speed and muted state
        composeTestRule.onNodeWithTag("player_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expanded_player_top_bar").assertDoesNotExist()
        composeTestRule.onNodeWithText("1.5x").assertIsDisplayed()
        composeTestRule.onNodeWithText("0%").assertIsDisplayed()
    }

    @Test
    fun expandedBottomBarMetrics_stayCompactWithAccessibleTouchTargetsAcrossSizes() {
        val portrait = computeExpandedBottomBarMetrics(availableHeight = 915.dp, isLandscape = false)
        assertTrue(portrait.playPauseButtonSize >= 48.dp)
        assertTrue(portrait.playPauseButtonSize + portrait.bottomBarVerticalPadding * 2 <= 56.dp)

        val compact = computeExpandedBottomBarMetrics(availableHeight = 640.dp, isLandscape = false)
        assertTrue(compact.playPauseButtonSize >= 48.dp)
        assertTrue(compact.playPauseButtonSize + compact.bottomBarVerticalPadding * 2 <= 54.dp)

        val landscape = computeExpandedBottomBarMetrics(availableHeight = 411.dp, isLandscape = true)
        assertTrue(landscape.playPauseButtonSize >= 48.dp)
        assertTrue(landscape.playPauseButtonSize + landscape.bottomBarVerticalPadding * 2 <= 52.dp)
        assertTrue(landscape.scrimTopPadding <= 4.dp)
    }

    @Test
    fun expandedPlayerBottomControls_fitCompletelyWithinBottomBarAndScreenBounds() {
        val record = DownloadRecordEntity(
            id = 6L,
            sourceUrl = "https://youtube.com/watch?v=clip6",
            downloadUrl = "https://cdn.example.com/clip6.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "Bottom Bounds Check",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/6",
            durationSeconds = 50
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    hasPrevious = true,
                    hasNext = true,
                    onPrevious = {},
                    onNext = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag("in_app_video_player_dialog").getUnclippedBoundsInRoot()
        val barBounds = composeTestRule.onNodeWithTag("expanded_player_bottom_bar").getUnclippedBoundsInRoot()
        val barHeight = barBounds.bottom - barBounds.top

        assertTrue("Expected bottom bar with reserved system-bar clearance <= 104dp, was $barHeight", barHeight <= 104.dp)
        assertTrue("Bottom bar bottom edge must not exceed root bottom", barBounds.bottom <= rootBounds.bottom + 1.dp)

        val bottomButtonTags = listOf(
            "player_minimize_button",
            "player_previous_button",
            "player_play_pause_button",
            "player_next_button",
            "player_rotate_button"
        )
        bottomButtonTags.forEach { tag ->
            val node = composeTestRule.onNodeWithTag(tag)
            val bounds = node.getUnclippedBoundsInRoot()
            val touchBounds = node.fetchSemanticsNode().touchBoundsInRoot
            val density = composeTestRule.density
            val touchWidthDp = with(density) { touchBounds.width.toDp() }
            val touchHeightDp = with(density) { touchBounds.height.toDp() }
            assertTrue("$tag touch width should be >= 48dp, was $touchWidthDp", touchWidthDp >= 47.dp)
            assertTrue("$tag touch height should be >= 48dp, was $touchHeightDp", touchHeightDp >= 47.dp)
            assertTrue("$tag top clipped above bottom bar", bounds.top >= barBounds.top - 1.dp)
            assertTrue("$tag bottom clipped below bottom bar", bounds.bottom <= barBounds.bottom + 1.dp)
            assertTrue("$tag bottom clipped below root", bounds.bottom <= rootBounds.bottom + 1.dp)
            assertTrue("$tag must keep at least 8dp of breathing room below its touch target", bounds.bottom <= rootBounds.bottom - 8.dp)
            assertTrue("$tag left clipped", bounds.left >= rootBounds.left - 1.dp)
            assertTrue("$tag right clipped", bounds.right <= rootBounds.right + 1.dp)
        }
    }

    @Test
    fun expandedPlayerOptionsMenu_toggleRepeatedly_keepsBottomControlsStableAndClickable() {
        val record = DownloadRecordEntity(
            id = 7L,
            sourceUrl = "https://youtube.com/watch?v=clip7",
            downloadUrl = "https://cdn.example.com/clip7.mp4",
            platformName = SocialPlatform.YOUTUBE.name,
            title = "اختبار ثبات القائمة السفلية",
            author = "VIDOX",
            qualityBadge = "1080p",
            extension = "mp4",
            mediaType = MediaType.VIDEO.name,
            isAudioOnly = false,
            status = DownloadStatus.COMPLETED.name,
            fileUri = "content://media/external/video/media/7",
            durationSeconds = 35
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                VideoPreviewDialog(
                    target = PreviewMediaTarget.LocalRecord(record),
                    hasPrevious = true,
                    hasNext = true,
                    onPrevious = {},
                    onNext = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()

        val rootBoundsBefore = composeTestRule.onNodeWithTag("in_app_video_player_dialog").getUnclippedBoundsInRoot()
        val barBoundsBefore = composeTestRule.onNodeWithTag("expanded_player_bottom_bar").getUnclippedBoundsInRoot()
        val topBarBefore = composeTestRule.onNodeWithTag("expanded_player_top_bar").getUnclippedBoundsInRoot()

        val bottomButtonTags = listOf(
            "player_minimize_button",
            "player_previous_button",
            "player_play_pause_button",
            "player_next_button",
            "player_rotate_button"
        )
        val buttonBoundsBefore = bottomButtonTags.associateWith { tag ->
            composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        }

        // Open and close the 3-dot options menu 3 times and assert zero layout shift & full visibility
        repeat(3) { cycle ->
            composeTestRule.onNodeWithTag("player_options_menu_button").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("expanded_player_options_menu").assertIsDisplayed()
            composeTestRule.onNodeWithText("كتم الصوت").assertIsDisplayed()
            composeTestRule.onNodeWithText("إغلاق المشغل").assertIsDisplayed()

            val barWhileOpen = composeTestRule.onNodeWithTag("expanded_player_bottom_bar").getUnclippedBoundsInRoot()
            val topWhileOpen = composeTestRule.onNodeWithTag("expanded_player_top_bar").getUnclippedBoundsInRoot()
            assertEquals("Top bar shifted on cycle $cycle", topBarBefore.top, topWhileOpen.top)
            assertEquals("Top bar bottom shifted on cycle $cycle", topBarBefore.bottom, topWhileOpen.bottom)
            assertEquals("Bottom bar top shifted on cycle $cycle", barBoundsBefore.top, barWhileOpen.top)
            assertEquals("Bottom bar bottom shifted on cycle $cycle", barBoundsBefore.bottom, barWhileOpen.bottom)

            bottomButtonTags.forEach { tag ->
                val bounds = composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
                val expected = buttonBoundsBefore.getValue(tag)
                assertEquals("$tag top shifted on cycle $cycle", expected.top, bounds.top)
                assertEquals("$tag bottom shifted on cycle $cycle", expected.bottom, bounds.bottom)
                assertTrue("$tag clipped below root on cycle $cycle", bounds.bottom <= rootBoundsBefore.bottom + 1.dp)
                composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
            }

            // Dismiss menu via scrim tap on even cycles, or menu button toggle on odd cycles
            if (cycle % 2 == 0) {
                composeTestRule.onNodeWithTag("expanded_player_options_scrim").performClick()
            } else {
                composeTestRule.onNodeWithTag("player_options_menu_button").performClick()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("expanded_player_options_menu").assertDoesNotExist()
        }

        // Bottom controls remain responsive after repeated menu toggles
        composeTestRule.onNodeWithTag("player_play_pause_button").performClick()
        composeTestRule.onNodeWithTag("player_rotate_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expanded_player_bottom_bar").assertIsDisplayed()
    }
}
