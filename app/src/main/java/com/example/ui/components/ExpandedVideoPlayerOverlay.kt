package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import kotlin.math.roundToInt

private val EXPANDED_SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal data class ExpandedBottomBarMetrics(
    val bottomBarVerticalPadding: Dp,
    val bottomBarSafetyMargin: Dp,
    val bottomBarHorizontalPadding: Dp,
    val playPauseButtonSize: Dp,
    val playPauseIconSize: Dp,
    val sideButtonIconSize: Dp,
    val navButtonIconSize: Dp,
    val scrimTopPadding: Dp,
    val floatingCircleSize: Dp,
    val floatingIconSize: Dp,
    val secondarySeekIconSize: Dp,
    val secondarySideIconSize: Dp
)

internal fun computeExpandedBottomBarMetrics(
    availableHeight: Dp,
    isLandscape: Boolean
): ExpandedBottomBarMetrics {
    val isShortScreen = isLandscape || availableHeight < 480.dp
    val isCompactHeight = !isShortScreen && availableHeight < 680.dp
    return when {
        isShortScreen -> ExpandedBottomBarMetrics(
            bottomBarVerticalPadding = 2.dp,
            bottomBarSafetyMargin = 8.dp,
            bottomBarHorizontalPadding = 8.dp,
            playPauseButtonSize = 48.dp,
            playPauseIconSize = 24.dp,
            sideButtonIconSize = 20.dp,
            navButtonIconSize = 24.dp,
            scrimTopPadding = 4.dp,
            floatingCircleSize = 34.dp,
            floatingIconSize = 18.dp,
            secondarySeekIconSize = 22.dp,
            secondarySideIconSize = 20.dp
        )
        isCompactHeight -> ExpandedBottomBarMetrics(
            bottomBarVerticalPadding = 3.dp,
            bottomBarSafetyMargin = 10.dp,
            bottomBarHorizontalPadding = 10.dp,
            playPauseButtonSize = 48.dp,
            playPauseIconSize = 25.dp,
            sideButtonIconSize = 21.dp,
            navButtonIconSize = 25.dp,
            scrimTopPadding = 6.dp,
            floatingCircleSize = 35.dp,
            floatingIconSize = 18.dp,
            secondarySeekIconSize = 23.dp,
            secondarySideIconSize = 21.dp
        )
        else -> ExpandedBottomBarMetrics(
            bottomBarVerticalPadding = 3.dp,
            bottomBarSafetyMargin = 12.dp,
            bottomBarHorizontalPadding = 12.dp,
            playPauseButtonSize = 48.dp,
            playPauseIconSize = 26.dp,
            sideButtonIconSize = 22.dp,
            navButtonIconSize = 26.dp,
            scrimTopPadding = 8.dp,
            floatingCircleSize = 36.dp,
            floatingIconSize = 18.dp,
            secondarySeekIconSize = 24.dp,
            secondarySideIconSize = 22.dp
        )
    }
}

/**
 * Full-screen expanded video player chrome styled with:
 * - Solid black top title bar (back arrow, video title, options menu)
 * - Floating bottom-right circular lock & exit-fullscreen buttons over the video
 * - Translucent bottom scrim hosting the timeline (current / slider / total) and
 *   secondary playback controls (volume, rewind, speed "1X", fast-forward, repeat)
 * - Solid pure black bottom control bar (minimize/PiP, previous, prominent white play/pause, next, rotate)
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ExpandedVideoPlayerOverlay(
    title: String,
    isPlaying: Boolean,
    isEnded: Boolean,
    isControlsVisible: Boolean,
    isControlsLocked: Boolean,
    isRepeatOne: Boolean,
    effectivePositionMs: Long,
    effectiveDurationMs: Long,
    currentTimeText: String,
    totalTimeText: String,
    playbackSpeed: Float,
    volumeLevel: Float,
    backgroundAudioEnabled: Boolean,
    canShareOrExternal: Boolean,
    isLandscape: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    canUsePip: Boolean,
    onBackToCompact: () -> Unit,
    onExitFullscreen: () -> Unit,
    onMinimizeAction: () -> Unit,
    onToggleLock: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleRepeatOne: () -> Unit,
    onToggleRotate: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onHandOffToBackground: () -> Unit,
    onShare: (() -> Unit)?,
    onOpenExternal: (() -> Unit)?,
    onClosePlayer: () -> Unit,
    onOptionsMenuOpenChanged: (Boolean) -> Unit = {},
    isOptionsMenuVisibleOverride: Boolean? = null,
    onOptionsMenuVisibleChange: ((Boolean) -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    var internalShowOptionsMenu by remember { mutableStateOf(false) }
    val showOptionsMenu = isOptionsMenuVisibleOverride ?: internalShowOptionsMenu
    val setShowOptionsMenu: (Boolean) -> Unit = { open ->
        internalShowOptionsMenu = open
        onOptionsMenuVisibleChange?.invoke(open)
        onOptionsMenuOpenChanged(open)
    }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var showVolumeBar by remember { mutableStateOf(false) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(isControlsVisible, isControlsLocked) {
        if ((!isControlsVisible || isControlsLocked) && showOptionsMenu) {
            setShowOptionsMenu(false)
        }
    }

    BackHandler(enabled = showOptionsMenu) {
        setShowOptionsMenu(false)
    }

    val volumePercent = (volumeLevel.coerceIn(0f, 1f) * 100f).roundToInt()
    val volumeIcon = when {
        volumeLevel <= 0f -> VidoxIcons.VolumeOff
        volumeLevel < 0.5f -> VidoxIcons.VolumeDown
        else -> VidoxIcons.VolumeUp
    }
    val expandedSpeedText = formatExpandedSpeedLabel(playbackSpeed)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val bottomMetrics = computeExpandedBottomBarMetrics(
            availableHeight = maxHeight,
            isLandscape = isLandscape || maxWidth > maxHeight
        )
        // Use visibility-independent insets so transient system bars (e.g. screenshot UI)
        // cannot remeasure and shift the fullscreen controls while they are visible.
        val topSafeInsets = WindowInsets.statusBarsIgnoringVisibility
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top)
        val bottomSafeInsets = WindowInsets.navigationBarsIgnoringVisibility
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom)
        val horizontalSafeInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Horizontal)

        // 1. Solid Black Top Title Bar (hidden when locked or controls hidden)
        AnimatedVisibility(
            visible = isControlsVisible && !isControlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.94f),
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { topBarHeightPx = it.height }
                    .testTag("expanded_player_top_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(topSafeInsets)
                        .windowInsetsPadding(horizontalSafeInsets)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackToCompact,
                        modifier = Modifier.testTag("player_back_button")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Back,
                            contentDescription = if (strings.isArabic) "رجوع" else "Back",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .testTag("expanded_player_title")
                    )

                    IconButton(
                        onClick = {
                            val next = !showOptionsMenu
                            if (next) {
                                showVolumeBar = false
                                showSpeedPicker = false
                            }
                            setShowOptionsMenu(next)
                        },
                        modifier = Modifier.testTag("player_options_menu_button")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.MoreVert,
                            contentDescription = if (strings.isArabic) "خيارات الفيديو" else "Video options",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        // 2. Locked-state floating unlock pill only (prevents accidental touches)
        AnimatedVisibility(
            visible = isControlsLocked && isControlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(bottomSafeInsets)
                .windowInsetsPadding(horizontalSafeInsets)
                .padding(end = 14.dp, bottom = 16.dp)
        ) {
            FloatingCircularPlayerButton(
                onClick = onToggleLock,
                icon = VidoxIcons.Lock,
                contentDescription = if (strings.isArabic) "إلغاء قفل التحكم" else "Unlock controls",
                tint = MaterialTheme.colorScheme.primary,
                circleSize = bottomMetrics.floatingCircleSize,
                iconSize = bottomMetrics.floatingIconSize,
                modifier = Modifier.testTag("player_lock_button")
            )
        }

        // 3. Bottom Overlay Scrim + Floating Video Controls + Compact Solid Black Bottom Bar
        AnimatedVisibility(
            visible = isControlsVisible && !isControlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Floating controls directly over the bottom portion of the video with smooth gradient scrim
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.80f)
                                )
                            )
                        )
                        .windowInsetsPadding(horizontalSafeInsets)
                        .padding(top = bottomMetrics.scrimTopPadding),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    // Optional floating Volume Slider popover
                    AnimatedVisibility(visible = showVolumeBar, enter = fadeIn(), exit = fadeOut()) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = onToggleMute,
                                    modifier = Modifier.testTag("player_popup_mute_button")
                                ) {
                                    Icon(
                                        imageVector = volumeIcon,
                                        contentDescription = if (volumeLevel <= 0f) {
                                            if (strings.isArabic) "إلغاء كتم الصوت" else "Unmute audio"
                                        } else {
                                            if (strings.isArabic) "كتم الصوت" else "Mute audio"
                                        },
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Slider(
                                        value = volumeLevel,
                                        onValueChange = onVolumeChange,
                                        valueRange = 0f..1f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = MaterialTheme.colorScheme.primary,
                                            activeTrackColor = MaterialTheme.colorScheme.primary,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.30f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .semantics {
                                                contentDescription = if (strings.isArabic) "الصوت" else "Volume"
                                                stateDescription = "$volumePercent%"
                                            }
                                            .testTag("player_volume_slider")
                                    )
                                }
                                Text(
                                    text = "$volumePercent%",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        }
                    }

                    // Optional floating Speed Picker chips
                    AnimatedVisibility(visible = showSpeedPicker, enter = fadeIn(), exit = fadeOut()) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .align(Alignment.CenterHorizontally)
                        ) {
                            FlowRow(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                EXPANDED_SPEED_OPTIONS.forEach { speed ->
                                    val label = formatSpeedLabelForTag(speed)
                                    val isSelected = playbackSpeed == speed
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            onSpeedSelected(speed)
                                            showSpeedPicker = false
                                        },
                                        label = {
                                            Text(
                                                text = formatExpandedSpeedLabel(speed),
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = if (isSelected) Color.Black else Color.White
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            containerColor = Color.White.copy(alpha = 0.12f)
                                        ),
                                        border = null,
                                        modifier = Modifier.testTag("player_speed_option_$label")
                                    )
                                }
                            }
                        }
                    }

                    // Floating Lock & Exit-Fullscreen buttons (bottom-end of the video frame)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FloatingCircularPlayerButton(
                            onClick = onToggleLock,
                            icon = VidoxIcons.LockOpen,
                            contentDescription = if (strings.isArabic) "قفل شاشة التحكم" else "Lock controls",
                            tint = Color.White,
                            circleSize = bottomMetrics.floatingCircleSize,
                            iconSize = bottomMetrics.floatingIconSize,
                            modifier = Modifier.testTag("player_lock_button")
                        )
                        FloatingCircularPlayerButton(
                            onClick = onExitFullscreen,
                            icon = VidoxIcons.CloseFullscreen,
                            contentDescription = if (strings.isArabic) "إنهاء ملء الشاشة" else "Exit fullscreen",
                            tint = Color.White,
                            circleSize = bottomMetrics.floatingCircleSize,
                            iconSize = bottomMetrics.floatingIconSize,
                            modifier = Modifier.testTag("player_fullscreen_button")
                        )
                    }

                    // Timeline Row: Current Time • Progress Slider • Total Duration (always LTR)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        val timelineDescription = if (strings.isArabic) "شريط تقدم الفيديو" else "Playback timeline"
                        val timelineState = if (strings.isArabic) {
                            "$currentTimeText من $totalTimeText"
                        } else {
                            "$currentTimeText of $totalTimeText"
                        }
                        val progressFraction = if (effectiveDurationMs > 0L) {
                            (effectivePositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = currentTimeText,
                                color = Color.White,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .widthIn(min = 40.dp)
                                    .semantics { contentDescription = timelineState }
                                    .testTag("player_time_display")
                            )

                            Slider(
                                value = if (effectiveDurationMs > 0L) effectivePositionMs.toFloat() else 0f,
                                onValueChange = { newPos ->
                                    if (effectiveDurationMs > 0L) {
                                        onSeekPreview(newPos.toLong().coerceIn(0L, effectiveDurationMs))
                                    }
                                },
                                onValueChangeFinished = onSeekCommit,
                                enabled = effectiveDurationMs > 0L,
                                valueRange = 0f..(if (effectiveDurationMs > 0L) effectiveDurationMs.toFloat() else 1f),
                                thumb = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .background(
                                                color = if (effectiveDurationMs > 0L) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    Color.White.copy(alpha = 0.5f)
                                                },
                                                shape = CircleShape
                                            )
                                    )
                                },
                                track = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.White.copy(alpha = 0.34f))
                                    ) {
                                        if (progressFraction > 0f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(progressFraction)
                                                    .height(3.dp)
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics {
                                        contentDescription = timelineDescription
                                        stateDescription = timelineState
                                    }
                                    .testTag("player_timeline_slider")
                            )

                            Text(
                                text = totalTimeText,
                                color = Color.White,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .widthIn(min = 40.dp)
                                    .testTag("player_total_time_display")
                            )
                        }
                    }

                    // Floating 5-control secondary row (Volume | Rewind | Speed "1X" | Forward | Repeat)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Volume / Mute control popover toggle
                        IconButton(
                            onClick = {
                                showVolumeBar = !showVolumeBar
                                if (showVolumeBar) showSpeedPicker = false
                            },
                            modifier = Modifier.testTag("player_mute_button")
                        ) {
                            Icon(
                                imageVector = volumeIcon,
                                contentDescription = if (volumeLevel <= 0f) {
                                    if (strings.isArabic) "الصوت مكتوم" else "Audio muted"
                                } else {
                                    if (strings.isArabic) "التحكم في الصوت" else "Volume control"
                                },
                                tint = if (showVolumeBar || volumeLevel <= 0f) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.85f)
                                },
                                modifier = Modifier.size(bottomMetrics.secondarySideIconSize)
                            )
                        }

                        // 2. Rewind 10s
                        IconButton(
                            onClick = onRewind10,
                            modifier = Modifier.testTag("player_rewind_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.FastRewind,
                                contentDescription = if (strings.isArabic) "تراجع 10 ثوانٍ" else "Rewind 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(bottomMetrics.secondarySeekIconSize)
                            )
                        }

                        // 3. Playback speed button ("1X")
                        IconButton(
                            onClick = {
                                showSpeedPicker = !showSpeedPicker
                                if (showSpeedPicker) showVolumeBar = false
                            },
                            modifier = Modifier
                                .widthIn(min = 52.dp)
                                .semantics {
                                    contentDescription = if (strings.isArabic) {
                                        "سرعة التشغيل، $expandedSpeedText"
                                    } else {
                                        "Playback speed, $expandedSpeedText"
                                    }
                                }
                                .testTag("player_speed_button")
                        ) {
                            Text(
                                text = expandedSpeedText,
                                color = if (showSpeedPicker || playbackSpeed != 1.0f) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White
                                },
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        // 4. Fast-Forward 10s
                        IconButton(
                            onClick = onForward10,
                            modifier = Modifier.testTag("player_forward_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.FastForward,
                                contentDescription = if (strings.isArabic) "تقديم 10 ثوانٍ" else "Forward 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(bottomMetrics.secondarySeekIconSize)
                            )
                        }

                        // 5. Repeat One toggle
                        IconButton(
                            onClick = onToggleRepeatOne,
                            modifier = Modifier.testTag("player_repeat_button")
                        ) {
                            Icon(
                                imageVector = if (isRepeatOne) VidoxIcons.RepeatOne else VidoxIcons.Repeat,
                                contentDescription = if (strings.isArabic) {
                                    if (isRepeatOne) "إيقاف تكرار الفيديو" else "تكرار الفيديو"
                                } else {
                                    if (isRepeatOne) "Disable repeat" else "Repeat video"
                                },
                                tint = if (isRepeatOne) Color.White else Color.White.copy(alpha = 0.58f),
                                modifier = Modifier.size(bottomMetrics.secondarySideIconSize)
                            )
                        }
                    }
                }

                // 4. Compact Solid Pure Black Bottom Control Panel (stays above Android system nav bar)
                Surface(
                    color = Color.Black,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expanded_player_bottom_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(bottomSafeInsets)
                            .windowInsetsPadding(horizontalSafeInsets)
                            .padding(
                                start = bottomMetrics.bottomBarHorizontalPadding,
                                end = bottomMetrics.bottomBarHorizontalPadding,
                                top = bottomMetrics.bottomBarVerticalPadding,
                                bottom = bottomMetrics.bottomBarVerticalPadding + bottomMetrics.bottomBarSafetyMargin
                            ),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Expand/Minimize (PiP or return to compact popup)
                        IconButton(
                            onClick = onMinimizeAction,
                            modifier = Modifier.testTag("player_minimize_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Pip,
                                contentDescription = if (canUsePip) {
                                    if (strings.isArabic) "تصغير المشغل (صورة داخل صورة)" else "Minimize to Picture-in-Picture"
                                } else {
                                    if (strings.isArabic) "تصغير المشغل" else "Minimize player"
                                },
                                tint = Color.White,
                                modifier = Modifier.size(bottomMetrics.sideButtonIconSize)
                            )
                        }

                        // Previous Video
                        IconButton(
                            onClick = { onPrevious?.invoke() },
                            enabled = hasPrevious && onPrevious != null,
                            modifier = Modifier.testTag("player_previous_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.SkipPrevious,
                                contentDescription = if (strings.isArabic) "الفيديو السابق" else "Previous video",
                                tint = if (hasPrevious && onPrevious != null) {
                                    Color.White
                                } else {
                                    Color.White.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(bottomMetrics.navButtonIconSize)
                            )
                        }

                        // Prominent White Circular Play / Pause Button (48dp touch target, compact profile)
                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier
                                .size(bottomMetrics.playPauseButtonSize)
                                .testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying && !isEnded) VidoxIcons.Pause else VidoxIcons.Play,
                                contentDescription = if (isPlaying && !isEnded) {
                                    strings.pause
                                } else {
                                    if (strings.isArabic) "تشغيل" else "Play"
                                },
                                modifier = Modifier.size(bottomMetrics.playPauseIconSize)
                            )
                        }

                        // Next Video
                        IconButton(
                            onClick = { onNext?.invoke() },
                            enabled = hasNext && onNext != null,
                            modifier = Modifier.testTag("player_next_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.SkipNext,
                                contentDescription = if (strings.isArabic) "الفيديو التالي" else "Next video",
                                tint = if (hasNext && onNext != null) {
                                    Color.White
                                } else {
                                    Color.White.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(bottomMetrics.navButtonIconSize)
                            )
                        }

                        // Screen Rotation
                        IconButton(
                            onClick = onToggleRotate,
                            modifier = Modifier.testTag("player_rotate_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.ScreenRotation,
                                contentDescription = if (strings.isArabic) {
                                    if (isLandscape) "العودة للوضع الرأسي" else "تدوير للوضع الأفقي"
                                } else {
                                    if (isLandscape) "Exit landscape orientation" else "Rotate to landscape"
                                },
                                tint = if (isLandscape) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(bottomMetrics.sideButtonIconSize)
                            )
                        }
                    }
                }
            }
        }

        // 5. Isolated In-Hierarchy Options Menu (avoids Android PopupWindow focus steal & system bar flicker)
        if (showOptionsMenu && isControlsVisible && !isControlsLocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { setShowOptionsMenu(false) }
                    )
                    .testTag("expanded_player_options_scrim")
            )
        }

        AnimatedVisibility(
            visible = showOptionsMenu && isControlsVisible && !isControlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(
                    top = if (topBarHeightPx > 0) {
                        with(density) { topBarHeightPx.toDp() } + 4.dp
                    } else {
                        56.dp
                    }
                )
                .windowInsetsPadding(horizontalSafeInsets)
                .padding(end = 8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1A1F23),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                shadowElevation = 10.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .widthIn(min = 196.dp, max = 260.dp)
                    .testTag("expanded_player_options_menu")
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    ExpandedOptionsMenuItem(
                        icon = volumeIcon,
                        label = if (strings.isArabic) {
                            if (volumeLevel <= 0f) "إلغاء كتم الصوت" else "كتم الصوت"
                        } else {
                            if (volumeLevel <= 0f) "Unmute audio" else "Mute audio"
                        },
                        tint = Color.White,
                        onClick = {
                            setShowOptionsMenu(false)
                            onToggleMute()
                        }
                    )

                    if (backgroundAudioEnabled) {
                        ExpandedOptionsMenuItem(
                            icon = VidoxIcons.Headphones,
                            label = if (strings.isArabic) "تشغيل في الخلفية" else "Background Playback",
                            tint = Color.White,
                            onClick = {
                                setShowOptionsMenu(false)
                                onHandOffToBackground()
                            }
                        )
                    }

                    if (canShareOrExternal && onOpenExternal != null) {
                        ExpandedOptionsMenuItem(
                            icon = VidoxIcons.OpenExternal,
                            label = if (strings.isArabic) "مشغل خارجي" else "External Player",
                            tint = Color.White,
                            onClick = {
                                setShowOptionsMenu(false)
                                onOpenExternal()
                            }
                        )
                    }

                    if (canShareOrExternal && onShare != null) {
                        ExpandedOptionsMenuItem(
                            icon = VidoxIcons.Share,
                            label = strings.share,
                            tint = Color.White,
                            onClick = {
                                setShowOptionsMenu(false)
                                onShare()
                            }
                        )
                    }

                    ExpandedOptionsMenuItem(
                        icon = VidoxIcons.Close,
                        label = if (strings.isArabic) "إغلاق المشغل" else "Close player",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = {
                            setShowOptionsMenu(false)
                            onClosePlayer()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedOptionsMenuItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FloatingCircularPlayerButton(
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    circleSize: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.52f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier.size(circleSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

private fun formatExpandedSpeedLabel(speed: Float): String {
    return if (speed % 1f == 0f) {
        "${speed.toInt()}X"
    } else {
        "${speed}X"
    }
}

private fun formatSpeedLabelForTag(speed: Float): String {
    return if (speed % 1f == 0f) {
        "${speed.toInt()}.0x"
    } else {
        "${speed}x"
    }
}
