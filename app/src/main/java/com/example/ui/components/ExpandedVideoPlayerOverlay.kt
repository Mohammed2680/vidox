package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import kotlin.math.roundToInt

private val EXPANDED_SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Full-screen expanded video player chrome styled with:
 * - Solid black top title bar (back arrow, video title, options menu)
 * - Floating bottom-right circular lock & exit-fullscreen buttons over the video
 * - Translucent bottom scrim hosting the timeline (current / slider / total) and
 *   secondary playback controls (volume, rewind, speed "1X", fast-forward, repeat)
 * - Solid pure black bottom control bar (minimize/PiP, previous, prominent white play/pause, next, rotate)
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onClosePlayer: () -> Unit
) {
    val strings = LocalAppStrings.current
    var showOptionsMenu by remember { mutableStateOf(false) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var showVolumeBar by remember { mutableStateOf(false) }

    val volumePercent = (volumeLevel.coerceIn(0f, 1f) * 100f).roundToInt()
    val volumeIcon = when {
        volumeLevel <= 0f -> VidoxIcons.VolumeOff
        volumeLevel < 0.5f -> VidoxIcons.VolumeDown
        else -> VidoxIcons.VolumeUp
    }
    val expandedSpeedText = formatExpandedSpeedLabel(playbackSpeed)

    Box(modifier = Modifier.fillMaxSize()) {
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
                    .testTag("expanded_player_top_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.statusBars.only(WindowInsetsSides.Top)
                        )
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp)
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

                    Box {
                        IconButton(
                            onClick = { showOptionsMenu = true },
                            modifier = Modifier.testTag("player_options_menu_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.MoreVert,
                                contentDescription = if (strings.isArabic) "خيارات الفيديو" else "Video options",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showOptionsMenu,
                            onDismissRequest = { showOptionsMenu = false },
                            containerColor = Color(0xFF1A1F23)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (strings.isArabic) {
                                            if (volumeLevel <= 0f) "إلغاء كتم الصوت" else "كتم الصوت"
                                        } else {
                                            if (volumeLevel <= 0f) "Unmute audio" else "Mute audio"
                                        },
                                        color = Color.White
                                    )
                                },
                                leadingIcon = {
                                    Icon(volumeIcon, contentDescription = null, tint = Color.White)
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onToggleMute()
                                }
                            )

                            if (backgroundAudioEnabled) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (strings.isArabic) "تشغيل في الخلفية" else "Background Playback",
                                            color = Color.White
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(VidoxIcons.Headphones, contentDescription = null, tint = Color.White)
                                    },
                                    onClick = {
                                        showOptionsMenu = false
                                        onHandOffToBackground()
                                    }
                                )
                            }

                            if (canShareOrExternal && onOpenExternal != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (strings.isArabic) "مشغل خارجي" else "External Player",
                                            color = Color.White
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(VidoxIcons.OpenExternal, contentDescription = null, tint = Color.White)
                                    },
                                    onClick = {
                                        showOptionsMenu = false
                                        onOpenExternal()
                                    }
                                )
                            }

                            if (canShareOrExternal && onShare != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(text = strings.share, color = Color.White)
                                    },
                                    leadingIcon = {
                                        Icon(VidoxIcons.Share, contentDescription = null, tint = Color.White)
                                    },
                                    onClick = {
                                        showOptionsMenu = false
                                        onShare()
                                    }
                                )
                            }

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (strings.isArabic) "إغلاق المشغل" else "Close player",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(VidoxIcons.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onClosePlayer()
                                }
                            )
                        }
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
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(end = 16.dp, bottom = 28.dp)
        ) {
            FloatingCircularPlayerButton(
                onClick = onToggleLock,
                icon = VidoxIcons.Lock,
                contentDescription = if (strings.isArabic) "إلغاء قفل التحكم" else "Unlock controls",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("player_lock_button")
            )
        }

        // 3. Bottom Overlay Scrim + Floating Video Controls + Solid Black Bottom Bar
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
                                    Color.Black.copy(alpha = 0.48f),
                                    Color.Black.copy(alpha = 0.80f)
                                )
                            )
                        )
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                        )
                        .padding(top = 20.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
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
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FloatingCircularPlayerButton(
                            onClick = onToggleLock,
                            icon = VidoxIcons.LockOpen,
                            contentDescription = if (strings.isArabic) "قفل شاشة التحكم" else "Lock controls",
                            tint = Color.White,
                            modifier = Modifier.testTag("player_lock_button")
                        )
                        FloatingCircularPlayerButton(
                            onClick = onExitFullscreen,
                            icon = VidoxIcons.CloseFullscreen,
                            contentDescription = if (strings.isArabic) "إنهاء ملء الشاشة" else "Exit fullscreen",
                            tint = Color.White,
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

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = currentTimeText,
                                color = Color.White,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .widthIn(min = 42.dp)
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
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.38f),
                                    disabledThumbColor = Color.White.copy(alpha = 0.5f),
                                    disabledActiveTrackColor = Color.White.copy(alpha = 0.35f),
                                    disabledInactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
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
                                    .widthIn(min = 42.dp)
                                    .testTag("player_total_time_display")
                            )
                        }
                    }

                    // Floating 5-control secondary row (Volume | Rewind | Speed "1X" | Forward | Repeat)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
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
                                modifier = Modifier.size(24.dp)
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
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        // 3. Playback speed button ("1X")
                        IconButton(
                            onClick = {
                                showSpeedPicker = !showSpeedPicker
                                if (showSpeedPicker) showVolumeBar = false
                            },
                            modifier = Modifier
                                .widthIn(min = 56.dp)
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
                                style = MaterialTheme.typography.titleSmall,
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
                                modifier = Modifier.size(28.dp)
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
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                // 4. Solid Pure Black Bottom Control Panel
                Surface(
                    color = Color.Black,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expanded_player_bottom_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                modifier = Modifier.size(24.dp)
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
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        // Prominent White Circular Play / Pause Button
                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying && !isEnded) VidoxIcons.Pause else VidoxIcons.Play,
                                contentDescription = if (isPlaying && !isEnded) {
                                    strings.pause
                                } else {
                                    if (strings.isArabic) "تشغيل" else "Play"
                                },
                                modifier = Modifier.size(30.dp)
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
                                modifier = Modifier.size(28.dp)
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
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingCircularPlayerButton(
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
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
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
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
