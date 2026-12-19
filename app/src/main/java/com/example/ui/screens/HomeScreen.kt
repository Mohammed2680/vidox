package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DownloadRecordEntity
import com.example.domain.model.SocialPlatform
import com.example.ui.DetectedClipboardLink
import com.example.ui.ExtractionUiState
import com.example.ui.MainUiState
import com.example.ui.components.ActiveDownloadCard
import com.example.ui.components.DownloadRecordCard
import com.example.ui.components.PlatformBadge
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.VidoxSectionHeader
import com.example.ui.components.shareDownloadedMedia
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

@Composable
fun HomeScreen(
    uiState: MainUiState,
    onUrlChange: (String) -> Unit,
    onBatchModeChange: (Boolean) -> Unit = {},
    onPasteFromClipboard: (String?) -> Unit,
    onAcceptClipboardLink: () -> Unit,
    onDismissClipboardLink: () -> Unit,
    onClearUrl: () -> Unit,
    onAnalyzeUrl: () -> Unit,
    onOpenExtractionPopup: () -> Unit,
    onPauseDownload: (Long) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onRetryRecord: (DownloadRecordEntity) -> Unit,
    onDeleteRecord: (DownloadRecordEntity) -> Unit,
    onPlayRecord: (DownloadRecordEntity) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLinkHistory: () -> Unit = {},
    modifier: Modifier = Modifier,
    onReExtractUrl: (String) -> Unit = {}
) {
    val clipboardManager = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val strings = LocalAppStrings.current

    val recentDownloads = uiState.records.filter { !it.isTrashed && !it.isPrivate }.take(3)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .testTag("home_lazy_column"),
            contentPadding = PaddingValues(
                horizontal = VidoxTokens.ScreenHorizontal,
                vertical = VidoxTokens.ScreenVertical
            ),
            verticalArrangement = Arrangement.spacedBy(VidoxTokens.SectionGap)
        ) {
            item {
                AnimatedVisibility(
                    visible = uiState.detectedClipboardLink != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    uiState.detectedClipboardLink?.let { clipLink ->
                        DetectedClipboardBanner(
                            detected = clipLink,
                            onExtract = onAcceptClipboardLink,
                            onDismiss = onDismissClipboardLink
                        )
                    }
                }
            }

            item {
                StudioHeroBanner(
                    activeCount = uiState.activeDownloads.size
                )
            }

            item {
                LinkInputCard(
                    urlInput = uiState.urlInput,
                    detectedPlatform = uiState.detectedPlatform,
                    isLoading = uiState.extractionState is ExtractionUiState.Loading,
                    onUrlChange = onUrlChange,
                    onPasteClick = {
                        val clip = clipboardManager.getText()?.text
                        onPasteFromClipboard(clip)
                        focusManager.clearFocus()
                    },
                    onClearClick = onClearUrl,
                    onAnalyzeClick = {
                        focusManager.clearFocus()
                        onAnalyzeUrl()
                    }
                )
            }

            item {
                AnimatedVisibility(
                    visible = !uiState.isExtractionPopupVisible && uiState.extractionState !is ExtractionUiState.Idle,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    BackgroundExtractionStatusPill(
                        extractionState = uiState.extractionState,
                        onOpenPopup = onOpenExtractionPopup
                    )
                }
            }

            if (uiState.activeDownloads.isNotEmpty()) {
                item {
                    VidoxSectionHeader(
                        title = if (strings.isArabic) {
                            "التحميلات الجارية (${uiState.activeDownloads.size})"
                        } else {
                            "Active Downloads (${uiState.activeDownloads.size})"
                        },
                        actionLabel = if (strings.isArabic) "مدير التحميلات" else "Open Manager",
                        onAction = onOpenDownloads
                    )
                }
                items(uiState.activeDownloads.values.toList(), key = { "home_act_${it.recordId}" }) { active ->
                    ActiveDownloadCard(
                        state = active,
                        onPause = { onPauseDownload(active.recordId) },
                        onCancel = { onCancelDownload(active.recordId) }
                    )
                }
            }

            item { SupportedPlatformsSection() }

            if (recentDownloads.isNotEmpty()) {
                item {
                    VidoxSectionHeader(
                        title = if (strings.isArabic) "أحدث التحميلات" else "Recent Downloads",
                        actionLabel = if (strings.isArabic) "عرض الكل" else "View All",
                        onAction = onOpenDownloads,
                        actionTestTag = "view_all_downloads_button"
                    )
                }
                items(recentDownloads, key = { "recent_${it.id}" }) { record ->
                    DownloadRecordCard(
                        record = record,
                        onPlay = { onPlayRecord(record) },
                        onShare = { shareDownloadedMedia(context, record) },
                        onRetry = { onRetryRecord(record) },
                        onDelete = { onDeleteRecord(record) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun BackgroundExtractionStatusPill(
    extractionState: ExtractionUiState,
    onOpenPopup: () -> Unit
) {
    val strings = LocalAppStrings.current
    val label = when (extractionState) {
        is ExtractionUiState.Loading -> if (strings.isArabic) "جاري التحليل — عرض" else "Analyzing — View"
        is ExtractionUiState.Ready -> extractionState.video.title
        is ExtractionUiState.BatchReady -> if (strings.isArabic) "النتائج جاهزة — عرض" else "Results ready — View"
        is ExtractionUiState.Blocked -> if (strings.isArabic) "تم حظر المحتوى" else "Content blocked"
        is ExtractionUiState.Error -> if (strings.isArabic) "تعذر التحليل — عرض" else "Error — View"
        ExtractionUiState.Idle -> ""
    }

    Surface(
        onClick = onOpenPopup,
        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VidoxTokens.MinTouchTarget)
            .testTag("reopen_extraction_popup_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (extractionState is ExtractionUiState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(VidoxTokens.IconSm),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    imageVector = VidoxIcons.OpenExternal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(VidoxTokens.IconSm)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = VidoxIcons.ChevronEnd,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                modifier = Modifier.size(VidoxTokens.IconSm)
            )
        }
    }
}

@Composable
private fun DetectedClipboardBanner(
    detected: DetectedClipboardLink,
    onExtract: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detected_clipboard_banner"),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = VidoxIcons.Paste,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(VidoxTokens.IconSm)
                    )
                    Text(
                        text = if (strings.isArabic) {
                            com.example.ui.ClipboardUrlValidator.NOTIFICATION_ARABIC
                        } else {
                            com.example.ui.ClipboardUrlValidator.NOTIFICATION_ENGLISH
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                PlatformBadge(platform = detected.platform)
            }

            Text(
                text = detected.url,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onExtract,
                    modifier = Modifier
                        .weight(1f)
                        .height(VidoxTokens.MinTouchTarget)
                        .testTag("accept_clipboard_link_button"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl)
                ) {
                    Icon(VidoxIcons.Download, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconSm))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.extract)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .height(VidoxTokens.MinTouchTarget)
                        .testTag("dismiss_clipboard_link_button"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outline)
                ) {
                    Text(if (strings.isArabic) "تجاهل" else "Dismiss")
                }
            }
        }
    }
}

@Composable
private fun StudioHeroBanner(activeCount: Int) {
    val strings = LocalAppStrings.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(VidoxTokens.RadiusHero),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 116.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_banner_1797551606410),
                contentDescription = strings.appTitle,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0x940A0D12), Color(0xE00A0D12))
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp)
                    .align(Alignment.Center),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(15.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_safi_foreground_1797551605129),
                            contentDescription = strings.appTitle,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(5.dp)
                                .clip(RoundedCornerShape(11.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.heroTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = strings.heroSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE2E8F0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (activeCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                        color = Color(0xFF10D998).copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, Color(0xFF10D998))
                    ) {
                        Text(
                            text = "$activeCount",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF8CF7D0),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkInputCard(
    urlInput: String,
    detectedPlatform: SocialPlatform?,
    isLoading: Boolean,
    onUrlChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onAnalyzeClick: () -> Unit
) {
    val strings = LocalAppStrings.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(VidoxTokens.RadiusHero),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(VidoxTokens.CardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (detectedPlatform != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlatformBadge(platform = detectedPlatform)
                }
            }

            OutlinedTextField(
                value = urlInput,
                onValueChange = onUrlChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("url_input_field"),
                placeholder = {
                    Text(
                        text = strings.singleHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                singleLine = true,
                minLines = 1,
                maxLines = 1,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = {
                    Icon(
                        imageVector = VidoxIcons.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(VidoxTokens.IconMd)
                    )
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(onSearch = { onAnalyzeClick() }),
                trailingIcon = {
                    if (urlInput.isNotBlank()) {
                        IconButton(onClick = onClearClick, modifier = Modifier.testTag("clear_url_button")) {
                            Icon(
                                imageVector = VidoxIcons.Close,
                                contentDescription = if (strings.isArabic) "مسح الرابط" else "Clear link",
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onPasteClick,
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("paste_button"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(VidoxIcons.Paste, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconSm))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.paste, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }

                Button(
                    onClick = onAnalyzeClick,
                    enabled = !isLoading,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("extract_button"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp, pressedElevation = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(VidoxTokens.IconMd),
                            strokeWidth = 2.2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (strings.isArabic) "جاري التحميل..." else "Loading...", maxLines = 1)
                    } else {
                        Icon(VidoxIcons.Download, contentDescription = null, modifier = Modifier.size(VidoxTokens.IconMd))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.extract,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupportedPlatformsSection() {
    val isArabic = LocalAppStrings.current.isArabic
    val platforms = SocialPlatform.entries.filter { it != SocialPlatform.DIRECT }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("supported_platforms_section"),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(VidoxTokens.HairlineBorder, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(VidoxTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isArabic) "المنصات المدعومة" else "Supported Platforms",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                platforms.forEach { platform ->
                    PlatformBrandIcon(
                        platform = platform,
                        size = 46.dp,
                        modifier = Modifier.testTag("supported_platform_${platform.name}")
                    )
                }
            }
        }
    }
}
