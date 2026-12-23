package com.example.ui.components

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.domain.model.MediaType
import com.example.player.SafiPlaybackService
import com.example.player.StreamPlaybackHelper
import com.example.ui.PreviewMediaTarget
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal data class CompactPopupMetrics(
    val maxWidth: Dp,
    val maxHeight: Dp,
    val maxVideoHeight: Dp,
    val horizontalMargin: Dp,
    val verticalMargin: Dp,
    val isSplitLayout: Boolean
)

internal fun computeCompactPopupMetrics(
    availableWidth: Dp,
    availableHeight: Dp
): CompactPopupMetrics {
    val isLandscape = availableWidth > availableHeight
    return if (isLandscape) {
        CompactPopupMetrics(
            maxWidth = (availableWidth * 0.80f).coerceAtMost(640.dp),
            maxHeight = (availableHeight * 0.88f).coerceAtMost(420.dp),
            maxVideoHeight = (availableHeight * 0.72f).coerceAtMost(320.dp),
            horizontalMargin = 20.dp,
            verticalMargin = 14.dp,
            isSplitLayout = availableWidth >= 560.dp
        )
    } else {
        val isTablet = availableWidth >= 600.dp
        CompactPopupMetrics(
            maxWidth = if (isTablet) {
                (availableWidth * 0.70f).coerceAtMost(480.dp)
            } else {
                (availableWidth * 0.90f).coerceAtMost(400.dp)
            },
            maxHeight = (availableHeight * 0.78f).coerceAtMost(640.dp),
            maxVideoHeight = (availableHeight * 0.27f).coerceIn(160.dp, 240.dp),
            horizontalMargin = if (isTablet) 32.dp else 20.dp,
            verticalMargin = 24.dp,
            isSplitLayout = false
        )
    }
}

@Composable
fun VideoPreviewDialog(
    target: PreviewMediaTarget,
    defaultSpeed: Float = 1.0f,
    isInPipMode: Boolean = false,
    backgroundAudioEnabled: Boolean = true,
    onSavePlaybackPosition: (recordId: Long, positionMs: Long) -> Unit = { _, _ -> },
    onPipActiveChanged: (Boolean) -> Unit = {},
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val strings = LocalAppStrings.current

    val isExternalMedia = target is PreviewMediaTarget.ExternalMedia
    val title = when (target) {
        is PreviewMediaTarget.LocalRecord -> target.record.title
        is PreviewMediaTarget.ExtractedStream -> target.title
        is PreviewMediaTarget.ExternalMedia -> target.title
    }
    val platform = when (target) {
        is PreviewMediaTarget.LocalRecord -> target.record.platform
        is PreviewMediaTarget.ExtractedStream -> target.platform
        is PreviewMediaTarget.ExternalMedia -> com.example.domain.model.SocialPlatform.DIRECT
    }
    val mediaType = when (target) {
        is PreviewMediaTarget.LocalRecord -> target.record.resolvedMediaType
        is PreviewMediaTarget.ExtractedStream -> target.mediaType
        is PreviewMediaTarget.ExternalMedia -> target.mediaType
    }
    val mediaMimeType = when (target) {
        is PreviewMediaTarget.LocalRecord -> resolvedMimeTypeFor(target.record)
        is PreviewMediaTarget.ExtractedStream -> null
        is PreviewMediaTarget.ExternalMedia -> target.mimeType
    }
    val initialPositionMs = when (target) {
        is PreviewMediaTarget.LocalRecord -> target.record.lastPlaybackPositionMs.coerceAtLeast(0L)
        is PreviewMediaTarget.ExtractedStream -> 0L
        is PreviewMediaTarget.ExternalMedia -> 0L
    }
    val recordId = (target as? PreviewMediaTarget.LocalRecord)?.record?.id
    val mediaUri = remember(target) {
        when (target) {
            is PreviewMediaTarget.LocalRecord -> target.record.fileUri?.let(Uri::parse)
            is PreviewMediaTarget.ExtractedStream -> Uri.parse(target.streamUrl)
            is PreviewMediaTarget.ExternalMedia -> Uri.parse(target.uriString)
        }
    }

    var isFullscreen by remember(target) { mutableStateOf(isExternalMedia) }
    var isLandscape by remember { mutableStateOf(false) }
    var isExpandedOptionsMenuOpen by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onPipActiveChanged(mediaType == MediaType.VIDEO)
        onDispose {
            onPipActiveChanged(false)
            if (isLandscape) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (isFullscreen && isExpandedOptionsMenuOpen) {
                isExpandedOptionsMenuOpen = false
            } else if (isFullscreen) {
                isExpandedOptionsMenuOpen = false
                isFullscreen = false
                if (isLandscape) {
                    isLandscape = false
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // Keep the dialog window genuinely full-bleed across all Android versions (API 25-37)
        // so toggling fullscreen never leaves a top status-bar offset that clips the bottom controls.
        val dialogView = LocalView.current
        DisposableEffect(isFullscreen, isInPipMode) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                window.setGravity(Gravity.CENTER)
                window.setBackgroundDrawable(
                    ColorDrawable(
                        if (isFullscreen || isInPipMode) {
                            android.graphics.Color.BLACK
                        } else {
                            android.graphics.Color.TRANSPARENT
                        }
                    )
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = if (isFullscreen || isInPipMode) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        @Suppress("DEPRECATION")
                        window.isStatusBarContrastEnforced = false
                    }
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                }
                val controller = WindowCompat.getInsetsController(window, dialogView)
                if (isFullscreen && !isInPipMode) {
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose {
                val w = (dialogView.parent as? DialogWindowProvider)?.window
                if (w != null && isFullscreen) {
                    WindowCompat.getInsetsController(w, dialogView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (!isFullscreen && !isInPipMode) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val availableHeight = maxHeight
            val metrics = computeCompactPopupMetrics(maxWidth, availableHeight)
            val isSplitCompactLayout = !isFullscreen && !isInPipMode && metrics.isSplitLayout

            val surfaceModifier = when {
                isFullscreen || isInPipMode -> Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                else -> Modifier
                    .padding(
                        horizontal = metrics.horizontalMargin,
                        vertical = metrics.verticalMargin
                    )
                    .fillMaxWidth()
                    .widthIn(max = metrics.maxWidth)
                    .heightIn(max = metrics.maxHeight)
            }

            Surface(
                modifier = surfaceModifier.testTag("in_app_video_player_dialog"),
                shape = RoundedCornerShape(if (isFullscreen || isInPipMode) 0.dp else 22.dp),
                color = if (isFullscreen || isInPipMode) Color.Black else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = if (isFullscreen || isInPipMode) null else BorderStroke(
                    VidoxTokens.HairlineBorder,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                ),
                tonalElevation = if (isFullscreen || isInPipMode) 0.dp else 6.dp,
                shadowElevation = if (isFullscreen || isInPipMode) 0.dp else 12.dp
            ) {
                val columnScrollModifier = if (!isFullscreen && !isInPipMode && !isSplitCompactLayout) {
                    Modifier.verticalScroll(rememberScrollState())
                } else {
                    Modifier
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isFullscreen || isInPipMode) Modifier.fillMaxSize() else columnScrollModifier)
                        .padding(
                            horizontal = if (isInPipMode || isFullscreen) 0.dp else 12.dp,
                            vertical = if (isInPipMode || isFullscreen) 0.dp else 10.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isFullscreen || isInPipMode) 0.dp else if (isSplitCompactLayout) 6.dp else 8.dp)
                ) {
                    if (!isInPipMode && (!isFullscreen || mediaType == MediaType.IMAGE)) {
                        val headerIconTint = if (isFullscreen) Color.White else MaterialTheme.colorScheme.onSurface
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (isExternalMedia) {
                                    Surface(
                                        shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                        modifier = Modifier.testTag("external_video_source_badge")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = VidoxIcons.Video,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = if (strings.isArabic) "فيديو من الجهاز" else "Device Video",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                } else {
                                    PlatformBadge(platform = platform)
                                }
                                if (isFullscreen) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (mediaType == MediaType.VIDEO) {
                                    IconButton(
                                        onClick = {
                                            isLandscape = !isLandscape
                                            activity?.requestedOrientation = if (isLandscape) {
                                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                            } else {
                                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                            }
                                        },
                                        modifier = Modifier.testTag("player_rotate_button")
                                    ) {
                                        Icon(
                                            imageVector = VidoxIcons.ScreenRotation,
                                            contentDescription = if (strings.isArabic) {
                                                if (isLandscape) "العودة للوضع الرأسي" else "تدوير للوضع الأفقي"
                                            } else {
                                                if (isLandscape) "Exit landscape orientation" else "Rotate to landscape"
                                            },
                                            tint = headerIconTint,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                                        IconButton(
                                            onClick = { enterPipSafely(activity) },
                                            modifier = Modifier.testTag("player_pip_button")
                                        ) {
                                            Icon(
                                                imageVector = VidoxIcons.Pip,
                                                contentDescription = if (strings.isArabic) "صورة داخل صورة" else "Picture-in-Picture",
                                                tint = headerIconTint,
                                                modifier = Modifier.size(VidoxTokens.IconMd)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            isFullscreen = !isFullscreen
                                            if (!isFullscreen && isLandscape) {
                                                isLandscape = false
                                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                            }
                                        },
                                        modifier = Modifier.testTag("player_fullscreen_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isFullscreen) VidoxIcons.FullscreenExit else VidoxIcons.Fullscreen,
                                            contentDescription = if (strings.isArabic) {
                                                if (isFullscreen) "إنهاء ملء الشاشة" else "ملء الشاشة"
                                            } else {
                                                if (isFullscreen) "Exit fullscreen" else "Enter fullscreen"
                                            },
                                            tint = headerIconTint,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.testTag("close_preview_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Close,
                                        contentDescription = if (strings.isArabic) "إغلاق" else "Close",
                                        tint = headerIconTint,
                                        modifier = Modifier.size(VidoxTokens.IconMd)
                                    )
                                }
                            }
                        }

                        if (!isFullscreen && !isSplitCompactLayout) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )
                        }
                    }

                    if (mediaUri != null) {
                        if (mediaType == MediaType.IMAGE) {
                            val imageMaxHeight = if (isFullscreen) availableHeight else metrics.maxVideoHeight
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = imageMaxHeight)
                                    .clip(RoundedCornerShape(if (isFullscreen) 0.dp else 14.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = mediaUri,
                                    contentDescription = title,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = imageMaxHeight),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        } else {
                            val canShareOrExternal = when (target) {
                                is PreviewMediaTarget.LocalRecord -> !target.record.isPrivate
                                is PreviewMediaTarget.ExternalMedia -> true
                                is PreviewMediaTarget.ExtractedStream -> false
                            }
                            val canUsePip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null
                            Media3InteractivePlayer(
                                mediaUri = mediaUri,
                                mimeType = mediaMimeType,
                                isExternalMedia = isExternalMedia,
                                title = title,
                                isAudioOnly = mediaType == MediaType.AUDIO,
                                initialPositionMs = initialPositionMs,
                                defaultSpeed = defaultSpeed,
                                isFullscreen = isFullscreen || isInPipMode,
                                isInPipMode = isInPipMode,
                                isSplitCompactLayout = isSplitCompactLayout,
                                maxCompactVideoHeight = metrics.maxVideoHeight,
                                backgroundAudioEnabled = backgroundAudioEnabled,
                                isLandscape = isLandscape,
                                canUsePip = canUsePip,
                                canShareOrExternal = canShareOrExternal,
                                onExitFullscreen = {
                                    isFullscreen = false
                                    if (isLandscape) {
                                        isLandscape = false
                                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    }
                                },
                                onMinimizeAction = {
                                    if (canUsePip) {
                                        enterPipSafely(requireNotNull(activity))
                                    } else {
                                        isFullscreen = false
                                        if (isLandscape) {
                                            isLandscape = false
                                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                        }
                                    }
                                },
                                onToggleRotate = {
                                    isLandscape = !isLandscape
                                    activity?.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    }
                                },
                                onShare = when {
                                    target is PreviewMediaTarget.LocalRecord && !target.record.isPrivate -> {
                                        { shareDownloadedMedia(context, target.record) }
                                    }
                                    target is PreviewMediaTarget.ExternalMedia -> {
                                        { shareExternalMediaUri(context, mediaUri, title, target.mimeType) }
                                    }
                                    else -> null
                                },
                                onOpenExternal = when {
                                    target is PreviewMediaTarget.LocalRecord && !target.record.isPrivate -> {
                                        { openInExternalPlayer(context, target.record) }
                                    }
                                    target is PreviewMediaTarget.ExternalMedia -> {
                                        { openExternalMediaUri(context, mediaUri, title, target.mimeType) }
                                    }
                                    else -> null
                                },
                                onClosePlayer = onDismiss,
                                isOptionsMenuOpen = isExpandedOptionsMenuOpen,
                                onOptionsMenuOpenChange = { isExpandedOptionsMenuOpen = it },
                                onSavePosition = { posMs ->
                                    if (recordId != null) {
                                        onSavePlaybackPosition(recordId, posMs)
                                    }
                                },
                                onHandOffToBackground = { posMs, speed ->
                                    handOffToBackgroundService(
                                        context = context,
                                        mediaUri = mediaUri,
                                        title = title,
                                        mimeType = mediaMimeType,
                                        positionMs = posMs,
                                        speed = speed,
                                        toastMessage = if (strings.isArabic) "جاري التشغيل في الخلفية" else "Playing in background"
                                    )
                                    onDismiss()
                                },
                                hasPrevious = hasPrevious,
                                hasNext = hasNext,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                modifier = if (isFullscreen || isInPipMode || isSplitCompactLayout) {
                                    Modifier.weight(1f)
                                } else {
                                    Modifier
                                }
                            )
                        }
                    }

                    if (!isFullscreen && !isInPipMode) {
                        if (target is PreviewMediaTarget.LocalRecord && target.record.isPrivate) {
                            OutlinedButton(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("private_preview_notice_button")
                            ) {
                                Text(
                                    if (strings.isArabic) {
                                        "محمي داخل المجلد الخاص • تشغيل داخل VIDOX فقط"
                                    } else {
                                        "Protected in Secure Folder • In-app playback only"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (target is PreviewMediaTarget.LocalRecord) {
                            val externalLabel = if (strings.isArabic) "مشغل خارجي" else "External Player"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { openInExternalPlayer(context, target.record) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .semantics { contentDescription = externalLabel }
                                        .testTag("preview_open_external_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.OpenExternal,
                                        contentDescription = null,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = externalLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = { shareDownloadedMedia(context, target.record) },
                                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .semantics { contentDescription = strings.share }
                                        .testTag("preview_share_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = strings.share,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else if (target is PreviewMediaTarget.ExternalMedia && mediaUri != null) {
                            val externalLabel = if (strings.isArabic) "مشغل خارجي" else "External Player"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { openExternalMediaUri(context, mediaUri, title, target.mimeType) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .semantics { contentDescription = externalLabel }
                                        .testTag("preview_open_external_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.OpenExternal,
                                        contentDescription = null,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = externalLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = { shareExternalMediaUri(context, mediaUri, title, target.mimeType) },
                                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .semantics { contentDescription = strings.share }
                                        .testTag("preview_share_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = strings.share,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("close_stream_preview_button")
                            ) {
                                Text(
                                    text = if (strings.isArabic) "العودة لخيارات التحميل" else "Back to options",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Media3InteractivePlayer(
    mediaUri: Uri,
    mimeType: String?,
    isExternalMedia: Boolean,
    title: String,
    isAudioOnly: Boolean,
    initialPositionMs: Long,
    defaultSpeed: Float,
    isFullscreen: Boolean,
    isInPipMode: Boolean,
    isSplitCompactLayout: Boolean,
    maxCompactVideoHeight: Dp,
    backgroundAudioEnabled: Boolean,
    isLandscape: Boolean,
    canUsePip: Boolean,
    canShareOrExternal: Boolean,
    onExitFullscreen: () -> Unit,
    onMinimizeAction: () -> Unit,
    onToggleRotate: () -> Unit,
    onShare: (() -> Unit)?,
    onOpenExternal: (() -> Unit)?,
    onClosePlayer: () -> Unit,
    onSavePosition: (Long) -> Unit,
    onHandOffToBackground: (Long, Float) -> Unit,
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    isOptionsMenuOpen: Boolean = false,
    onOptionsMenuOpenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current

    var isPlaying by remember(mediaUri) { mutableStateOf(true) }
    var isBuffering by remember(mediaUri) { mutableStateOf(true) }
    var isEnded by remember(mediaUri) { mutableStateOf(false) }
    var hasError by remember(mediaUri) { mutableStateOf(false) }
    var playbackError by remember(mediaUri) { mutableStateOf<PlaybackException?>(null) }
    var durationMs by remember(mediaUri) { mutableLongStateOf(0L) }
    var positionMs by remember(mediaUri) { mutableLongStateOf(0L) }
    var hasValidatedInitialSeek by remember(mediaUri) { mutableStateOf(initialPositionMs <= 0L) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember(mediaUri) { mutableFloatStateOf(1.0f) }
    var volumeLevel by remember { mutableFloatStateOf(1.0f) }
    var lastNonZeroVolume by remember { mutableFloatStateOf(1.0f) }
    var repeatOneEnabled by remember(mediaUri) { mutableStateOf(false) }
    var isControlsLocked by remember(isFullscreen) { mutableStateOf(false) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var videoAspectRatio by remember(mediaUri) { mutableFloatStateOf(16f / 9f) }
    var fullscreenControlsVisible by remember(isFullscreen) { mutableStateOf(true) }

    val exoPlayer = remember(mediaUri, mimeType) {
        try {
            StreamPlaybackHelper.buildExoPlayerForUri(context, mediaUri).apply {
                val item = StreamPlaybackHelper.buildMediaItem(
                    uri = mediaUri,
                    title = title,
                    mimeType = mimeType
                )
                setMediaItem(item)
                setPlaybackSpeed(1.0f)
                prepare()
                playWhenReady = true
            }
        } catch (_: Exception) {
            hasError = true
            isBuffering = false
            null
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val ratio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                        if (ratio.isFinite() && ratio > 0f) {
                            videoAspectRatio = ratio.coerceIn(0.56f, 2.2f)
                        }
                    }
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    val rawDur = exoPlayer.duration
                    if (rawDur > 0L && rawDur != C.TIME_UNSET) {
                        durationMs = rawDur
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    isEnded = playbackState == Player.STATE_ENDED
                    val rawDur = exoPlayer.duration
                    if (rawDur > 0L && rawDur != C.TIME_UNSET) {
                        durationMs = rawDur
                        if (!hasValidatedInitialSeek) {
                            hasValidatedInitialSeek = true
                            if (initialPositionMs in 1L until (rawDur - 500L).coerceAtLeast(1L)) {
                                exoPlayer.seekTo(initialPositionMs)
                                positionMs = initialPositionMs
                            } else {
                                exoPlayer.seekTo(0L)
                                positionMs = 0L
                            }
                        }
                    }
                    if (playbackState == Player.STATE_ENDED && durationMs > 0L) {
                        positionMs = durationMs
                        isPlaying = false
                        onSavePosition(0L)
                    } else if (playbackState == Player.STATE_READY && !isUserSeeking) {
                        val safe = computeSafePlaybackTiming(exoPlayer.currentPosition, durationMs)
                        positionMs = safe.positionMs
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlayerError(error: PlaybackException) {
                    playbackError = error
                    hasError = true
                    isBuffering = false
                    fullscreenControlsVisible = true
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                val safe = computeSafePlaybackTiming(exoPlayer.currentPosition, durationMs)
                if (!isEnded && safe.positionMs > 0L) {
                    onSavePosition(safe.positionMs)
                }
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, isUserSeeking) {
        var tickCount = 0
        while (exoPlayer != null) {
            val rawDur = exoPlayer.duration
            val effectiveDur = if (rawDur > 0L && rawDur != C.TIME_UNSET) {
                rawDur
            } else {
                durationMs
            }
            if (effectiveDur > 0L && effectiveDur != durationMs) {
                durationMs = effectiveDur
            }
            if (!isUserSeeking) {
                val safe = computeSafePlaybackTiming(exoPlayer.currentPosition, effectiveDur)
                positionMs = safe.positionMs
                tickCount++
                if (isPlaying && !isEnded && safe.positionMs > 1000L && tickCount % 4 == 0) {
                    onSavePosition(safe.positionMs)
                }
            }
            delay(250L)
        }
    }

    val safeTiming = computeSafePlaybackTiming(
        rawPositionMs = if (isUserSeeking) seekPreviewMs else positionMs,
        rawDurationMs = durationMs
    )
    val effectivePos = safeTiming.positionMs
    val effectiveDur = safeTiming.durationMs
    val timePairText = formatPlaybackTimePair(effectivePos, effectiveDur)
    val currentTimeText = formatTimeMs(effectivePos)
    val totalTimeText = formatTimeMs(effectiveDur)
    val volumePercent = (volumeLevel.coerceIn(0f, 1f) * 100f).roundToInt()

    val videoContainerShape = RoundedCornerShape(if (isInPipMode || isFullscreen) 0.dp else 14.dp)

    val videoSurfaceSlot: @Composable (Modifier) -> Unit = { containerMod ->
        val innerVideoModifier = when {
            isFullscreen -> Modifier.fillMaxSize()
            isAudioOnly -> Modifier
                .fillMaxWidth()
                .height(if (isSplitCompactLayout) 136.dp else 88.dp)
            isSplitCompactLayout -> Modifier
                .fillMaxWidth()
                .heightIn(max = maxCompactVideoHeight)
                .aspectRatio(
                    videoAspectRatio.coerceIn(0.56f, 2.2f),
                    matchHeightConstraintsFirst = videoAspectRatio < 1f
                )
            else -> Modifier
                .heightIn(max = maxCompactVideoHeight)
                .aspectRatio(
                    videoAspectRatio.coerceIn(0.56f, 2.2f),
                    matchHeightConstraintsFirst = videoAspectRatio < 1f
                )
        }

        Box(
            modifier = containerMod,
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = innerVideoModifier
                    .clip(videoContainerShape)
                    .background(if (isAudioOnly) MaterialTheme.colorScheme.surfaceVariant else Color.Black)
                    .then(
                        if (isFullscreen && !isInPipMode) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { fullscreenControlsVisible = !fullscreenControlsVisible }
                        } else {
                            Modifier
                        }
                    )
                    .testTag("player_video_surface"),
                contentAlignment = Alignment.Center
            ) {
                if (isAudioOnly) {
                    if (isSplitCompactLayout) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Audio,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Audio,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else if (exoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                setBackgroundColor(android.graphics.Color.BLACK)
                                keepScreenOn = isPlaying
                            }
                        },
                        update = { view ->
                            view.player = exoPlayer
                            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            view.keepScreenOn = isPlaying
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (isBuffering && !hasError) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                if (hasError) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                            .testTag("player_error_message")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Error,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = StreamPlaybackHelper.classifyPlaybackError(
                                error = playbackError,
                                isArabic = strings.isArabic,
                                isExternalMedia = isExternalMedia
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isAudioOnly) MaterialTheme.colorScheme.onSurface else Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    val controlsCardSlot: @Composable (Modifier) -> Unit = { controlsMod ->
        if (!isInPipMode && (!isFullscreen || fullscreenControlsVisible)) {
            val controlsSurfaceColor = if (isFullscreen) {
                Color.Black.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
            val controlsContentColor = if (isFullscreen) {
                Color.White
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val controlsMutedColor = if (isFullscreen) {
                Color.White.copy(alpha = 0.78f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = controlsSurfaceColor,
                contentColor = controlsContentColor,
                border = if (isFullscreen) null else BorderStroke(
                    VidoxTokens.HairlineBorder,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                ),
                modifier = controlsMod
                    .fillMaxWidth()
                    .testTag("player_controls_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isSplitCompactLayout) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    // 1. Single Primary Green Playback Timeline (LTR so seeking never reverses in RTL)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        val timelineDescription = if (strings.isArabic) {
                            "شريط تقدم الفيديو"
                        } else {
                            "Playback timeline"
                        }
                        val timelineState = if (strings.isArabic) {
                            "$currentTimeText من $totalTimeText"
                        } else {
                            "$currentTimeText of $totalTimeText"
                        }

                        Slider(
                            value = if (effectiveDur > 0L) effectivePos.toFloat() else 0f,
                            onValueChange = { newPos ->
                                if (effectiveDur > 0L) {
                                    isUserSeeking = true
                                    seekPreviewMs = newPos.toLong().coerceIn(0L, effectiveDur)
                                }
                            },
                            onValueChangeFinished = {
                                if (effectiveDur > 0L) {
                                    val targetSeek = seekPreviewMs.coerceIn(0L, effectiveDur)
                                    positionMs = targetSeek
                                    isEnded = false
                                    exoPlayer?.seekTo(targetSeek)
                                }
                                isUserSeeking = false
                            },
                            enabled = effectiveDur > 0L,
                            valueRange = 0f..(if (effectiveDur > 0L) effectiveDur.toFloat() else 1f),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = if (isFullscreen) {
                                    Color.White.copy(alpha = 0.28f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = timelineDescription
                                    stateDescription = timelineState
                                }
                                .testTag("player_timeline_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = timePairText,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = controlsMutedColor,
                                modifier = Modifier
                                    .semantics {
                                        contentDescription = timelineState
                                    }
                                    .testTag("player_time_display")
                            )
                            Text(
                                text = if (isEnded) {
                                    if (strings.isArabic) "انتهى" else "Ended"
                                } else if (effectiveDur > 0L) {
                                    "${(safeTiming.progressFraction * 100f).roundToInt()}%"
                                } else {
                                    "—"
                                },
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = controlsMutedColor
                            )
                        }
                    }

                    // 2. Centered, Evenly Spaced Primary Transport Controls (Previous / -10s / Play-Pause / +10s / Next)
                    val showPlaylistButtons = onPrevious != null || onNext != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            if (showPlaylistButtons) 4.dp else 14.dp,
                            Alignment.CenterHorizontally
                        )
                    ) {
                        if (showPlaylistButtons) {
                            IconButton(
                                onClick = { onPrevious?.invoke() },
                                enabled = hasPrevious && onPrevious != null,
                                modifier = Modifier.testTag("player_previous_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.SkipPrevious,
                                    contentDescription = if (strings.isArabic) "الفيديو السابق" else "Previous video",
                                    tint = if (hasPrevious && onPrevious != null) {
                                        controlsContentColor
                                    } else {
                                        controlsMutedColor.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                val base = if (isUserSeeking) seekPreviewMs else positionMs
                                val target = computeSafePlaybackTiming(base - 10_000L, effectiveDur).positionMs
                                positionMs = target
                                isEnded = false
                                exoPlayer?.seekTo(target)
                            },
                            modifier = Modifier.testTag("player_rewind_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Replay10,
                                contentDescription = if (strings.isArabic) "تراجع 10 ثوانٍ" else "Rewind 10 seconds",
                                tint = controlsContentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        FilledIconButton(
                            onClick = {
                                exoPlayer?.let { p ->
                                    if (isEnded || p.playbackState == Player.STATE_ENDED) {
                                        p.seekTo(0L)
                                        positionMs = 0L
                                        isEnded = false
                                        p.play()
                                    } else if (p.isPlaying) {
                                        p.pause()
                                    } else {
                                        p.play()
                                    }
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) VidoxIcons.Pause else VidoxIcons.Play,
                                contentDescription = if (isPlaying) {
                                    strings.pause
                                } else {
                                    if (strings.isArabic) "تشغيل" else "Play"
                                },
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                val base = if (isUserSeeking) seekPreviewMs else positionMs
                                val rawTarget = base + 10_000L
                                val target = if (effectiveDur > 0L) {
                                    rawTarget.coerceIn(0L, effectiveDur)
                                } else {
                                    rawTarget.coerceAtLeast(0L)
                                }
                                positionMs = target
                                exoPlayer?.seekTo(target)
                            },
                            modifier = Modifier.testTag("player_forward_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Forward10,
                                contentDescription = if (strings.isArabic) "تقديم 10 ثوانٍ" else "Forward 10 seconds",
                                tint = controlsContentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        if (showPlaylistButtons) {
                            IconButton(
                                onClick = { onNext?.invoke() },
                                enabled = hasNext && onNext != null,
                                modifier = Modifier.testTag("player_next_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.SkipNext,
                                    contentDescription = if (strings.isArabic) "الفيديو التالي" else "Next video",
                                    tint = if (hasNext && onNext != null) {
                                        controlsContentColor
                                    } else {
                                        controlsMutedColor.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = if (isFullscreen) {
                            Color.White.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                        }
                    )

                    // 3. Clearly Identified Volume Control (neutral track distinct from green playback timeline)
                    val volumeLabel = if (strings.isArabic) "الصوت" else "Volume"
                    val volumeIcon = when {
                        volumeLevel <= 0f -> VidoxIcons.VolumeOff
                        volumeLevel < 0.5f -> VidoxIcons.VolumeDown
                        else -> VidoxIcons.VolumeUp
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (volumeLevel > 0f) {
                                    lastNonZeroVolume = volumeLevel
                                    volumeLevel = 0f
                                } else {
                                    volumeLevel = lastNonZeroVolume.coerceIn(0.2f, 1.0f)
                                }
                                exoPlayer?.volume = volumeLevel
                            },
                            modifier = Modifier.testTag("player_mute_button")
                        ) {
                            Icon(
                                imageVector = volumeIcon,
                                contentDescription = if (volumeLevel <= 0f) {
                                    if (strings.isArabic) "إلغاء كتم الصوت" else "Unmute audio"
                                } else {
                                    if (strings.isArabic) "كتم الصوت" else "Mute audio"
                                },
                                tint = controlsContentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Text(
                            text = volumeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = controlsMutedColor,
                            maxLines = 1,
                            modifier = Modifier.testTag("player_volume_label")
                        )

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Slider(
                                value = volumeLevel,
                                onValueChange = { vol ->
                                    val clamped = vol.coerceIn(0f, 1f)
                                    volumeLevel = clamped
                                    if (clamped > 0f) {
                                        lastNonZeroVolume = clamped
                                    }
                                    exoPlayer?.volume = clamped
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = controlsMutedColor,
                                    activeTrackColor = controlsMutedColor,
                                    inactiveTrackColor = if (isFullscreen) {
                                        Color.White.copy(alpha = 0.22f)
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics {
                                        contentDescription = volumeLabel
                                        stateDescription = "$volumePercent%"
                                    }
                                    .testTag("player_volume_slider")
                            )
                        }

                        Text(
                            text = "$volumePercent%",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = controlsMutedColor,
                            modifier = Modifier.testTag("player_volume_percent")
                        )
                    }

                    // 4. Secondary Controls: Playback Speed & Optional Background Playback
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val speedLabel = formatSpeedLabel(playbackSpeed)
                        FilledTonalButton(
                            onClick = { showSpeedPicker = !showSpeedPicker },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .semantics {
                                    contentDescription = if (strings.isArabic) {
                                        "سرعة التشغيل، $speedLabel"
                                    } else {
                                        "Playback speed, $speedLabel"
                                    }
                                }
                                .testTag("player_speed_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = speedLabel,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        if (backgroundAudioEnabled) {
                            IconButton(
                                onClick = { onHandOffToBackground(effectivePos, playbackSpeed) },
                                modifier = Modifier.testTag("player_background_audio_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.Headphones,
                                    contentDescription = if (strings.isArabic) "تشغيل في الخلفية" else "Background Playback",
                                    tint = controlsContentColor,
                                    modifier = Modifier.size(VidoxTokens.IconLg)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showSpeedPicker,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SPEED_OPTIONS.forEach { speed ->
                                val label = formatSpeedLabel(speed)
                                FilterChip(
                                    selected = playbackSpeed == speed,
                                    onClick = {
                                        playbackSpeed = speed
                                        exoPlayer?.setPlaybackSpeed(speed)
                                        showSpeedPicker = false
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            fontFamily = JetBrainsMonoFontFamily
                                        )
                                    },
                                    modifier = Modifier.testTag("player_speed_option_$label")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isFullscreen && !isInPipMode) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            videoSurfaceSlot(Modifier.fillMaxSize())
            ExpandedVideoPlayerOverlay(
                title = title,
                isPlaying = isPlaying,
                isEnded = isEnded,
                isControlsVisible = fullscreenControlsVisible,
                isControlsLocked = isControlsLocked,
                isRepeatOne = repeatOneEnabled,
                effectivePositionMs = effectivePos,
                effectiveDurationMs = effectiveDur,
                currentTimeText = currentTimeText,
                totalTimeText = totalTimeText,
                playbackSpeed = playbackSpeed,
                volumeLevel = volumeLevel,
                backgroundAudioEnabled = backgroundAudioEnabled,
                canShareOrExternal = canShareOrExternal,
                isLandscape = isLandscape,
                hasPrevious = hasPrevious,
                hasNext = hasNext,
                canUsePip = canUsePip,
                onBackToCompact = onExitFullscreen,
                onExitFullscreen = onExitFullscreen,
                onMinimizeAction = onMinimizeAction,
                onToggleLock = {
                    isControlsLocked = !isControlsLocked
                    fullscreenControlsVisible = true
                },
                onTogglePlayPause = {
                    exoPlayer?.let { p ->
                        if (isEnded || p.playbackState == Player.STATE_ENDED) {
                            p.seekTo(0L)
                            positionMs = 0L
                            isEnded = false
                            p.play()
                        } else if (p.isPlaying) {
                            p.pause()
                        } else {
                            p.play()
                        }
                    }
                },
                onRewind10 = {
                    val base = if (isUserSeeking) seekPreviewMs else positionMs
                    val target = computeSafePlaybackTiming(base - 10_000L, effectiveDur).positionMs
                    positionMs = target
                    isEnded = false
                    exoPlayer?.seekTo(target)
                },
                onForward10 = {
                    val base = if (isUserSeeking) seekPreviewMs else positionMs
                    val rawTarget = base + 10_000L
                    val target = if (effectiveDur > 0L) rawTarget.coerceIn(0L, effectiveDur) else rawTarget.coerceAtLeast(0L)
                    positionMs = target
                    exoPlayer?.seekTo(target)
                },
                onSeekPreview = { newPos ->
                    isUserSeeking = true
                    seekPreviewMs = newPos
                },
                onSeekCommit = {
                    if (effectiveDur > 0L) {
                        val targetSeek = seekPreviewMs.coerceIn(0L, effectiveDur)
                        positionMs = targetSeek
                        isEnded = false
                        exoPlayer?.seekTo(targetSeek)
                    }
                    isUserSeeking = false
                },
                onSpeedSelected = { speed ->
                    playbackSpeed = speed
                    exoPlayer?.setPlaybackSpeed(speed)
                },
                onVolumeChange = { vol ->
                    val clamped = vol.coerceIn(0f, 1f)
                    volumeLevel = clamped
                    if (clamped > 0f) lastNonZeroVolume = clamped
                    exoPlayer?.volume = clamped
                },
                onToggleMute = {
                    if (volumeLevel > 0f) {
                        lastNonZeroVolume = volumeLevel
                        volumeLevel = 0f
                    } else {
                        volumeLevel = lastNonZeroVolume.coerceIn(0.2f, 1.0f)
                    }
                    exoPlayer?.volume = volumeLevel
                },
                onToggleRepeatOne = {
                    repeatOneEnabled = !repeatOneEnabled
                    exoPlayer?.repeatMode = if (repeatOneEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                },
                onToggleRotate = onToggleRotate,
                onPrevious = onPrevious,
                onNext = onNext,
                onHandOffToBackground = { onHandOffToBackground(effectivePos, playbackSpeed) },
                onShare = onShare,
                onOpenExternal = onOpenExternal,
                onClosePlayer = onClosePlayer,
                isOptionsMenuVisibleOverride = isOptionsMenuOpen,
                onOptionsMenuVisibleChange = onOptionsMenuOpenChange
            )
        }
    } else if (isSplitCompactLayout && !isInPipMode) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            videoSurfaceSlot(Modifier.weight(1f))
            controlsCardSlot(Modifier.weight(1f))
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            videoSurfaceSlot(
                if (isInPipMode) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                } else {
                    Modifier.fillMaxWidth()
                }
            )
            controlsCardSlot(Modifier)
        }
    }
}

private fun formatSpeedLabel(speed: Float): String {
    return if (speed % 1f == 0f) {
        "${speed.toInt()}.0x"
    } else {
        "${speed}x"
    }
}

private fun enterPipSafely(activity: Activity) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            activity.enterPictureInPictureMode(params)
        } catch (_: Exception) {
        }
    }
}

private fun handOffToBackgroundService(
    context: Context,
    mediaUri: Uri,
    title: String,
    mimeType: String? = null,
    positionMs: Long,
    speed: Float,
    toastMessage: String
) {
    try {
        val token = SessionToken(context, ComponentName(context, SafiPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                try {
                    val controller = future.get()
                    val item = StreamPlaybackHelper.buildMediaItem(
                        uri = mediaUri,
                        title = title,
                        mimeType = mimeType
                    )
                    controller.setMediaItem(item, positionMs)
                    controller.setPlaybackSpeed(speed)
                    controller.prepare()
                    controller.play()
                    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    } catch (_: Exception) {
    }
}
