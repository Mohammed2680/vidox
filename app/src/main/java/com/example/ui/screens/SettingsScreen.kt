package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.LinkHistoryEntity
import com.example.data.local.PreferredQuality
import com.example.data.local.UrlSanitizer
import com.example.data.local.UserPreferences
import com.example.data.network.DownloadStorageHelper
import com.example.ui.components.VidoxIconBadge
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    records: List<DownloadRecordEntity>,
    onLanguageChange: (AppLanguage) -> Unit = {},
    onThemeModeChange: (AppThemeMode) -> Unit,
    onPreferredQualityChange: (PreferredQuality) -> Unit,
    onMaxSizeMbChange: (Int) -> Unit,
    onSaveSubfolderChange: (String) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onNotificationsChange: (Boolean) -> Unit = {},
    onAutoClipboardChange: (Boolean) -> Unit = {},
    onDefaultSpeedChange: (Float) -> Unit = {},
    onAutoPipChange: (Boolean) -> Unit = {},
    onBackgroundAudioChange: (Boolean) -> Unit = {},
    onBiometricChange: (Boolean) -> Unit,
    onConfigureVaultPin: () -> Unit,
    onOpenLinkHistory: () -> Unit = {},
    onOpenStorageManager: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
    linkHistory: List<LinkHistoryEntity> = emptyList(),
    onReExtractLink: (String) -> Unit = {},
    onDeleteLinkHistoryItem: (Long) -> Unit = {},
    onClearLinkHistory: () -> Unit = {},
    isRefreshingBlocklist: Boolean = false,
    blocklistSyncMessage: String? = null,
    onContentProtectionChange: (Boolean) -> Unit = {},
    onBlockAdultWebsitesChange: (Boolean) -> Unit = {},
    onDetectNudityScenesChange: (Boolean) -> Unit = {},
    onDetectExplicitKeywordsChange: (Boolean) -> Unit = {},
    onAnalyzeTextAndAudioChange: (Boolean) -> Unit = {},
    onScanEntireVideoChange: (Boolean) -> Unit = {},
    onBlocklistFeedUrlChange: (String) -> Unit = {},
    onRefreshBlocklistNow: () -> Unit = {},
    onAddCustomBlockedDomain: (String) -> Unit = {},
    onDownloadFolderSelected: (treeUri: String, folderName: String, displayPath: String) -> Unit = { _, _, _ -> },
    onResetDownloadFolder: () -> Unit = {},
    onLaunchFolderPickerOverride: (() -> Unit)? = null,
    onOpenAboutVidox: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val strings = LocalAppStrings.current
    var showClearDialog by remember { mutableStateOf(false) }
    var showClearLinkHistoryDialog by remember { mutableStateOf(false) }
    var copiedHistoryId by remember { mutableStateOf<Long?>(null) }

    RegisterTransientDismissHandler {
        showClearDialog = false
        showClearLinkHistoryDialog = false
    }

    LaunchedEffect(copiedHistoryId) {
        if (copiedHistoryId != null) {
            delay(1800)
            copiedHistoryId = null
        }
    }

    val orderedHistory = remember(linkHistory) {
        linkHistory.sortedByDescending { it.createdAt }
    }

    // All five organized sections start cleanly collapsed and expand smoothly on tap
    var isCustomizationExpanded by remember { mutableStateOf(false) }
    var isDownloadsExpanded by remember { mutableStateOf(false) }
    var isQualityExpanded by remember { mutableStateOf(false) }
    var isPrivacyExpanded by remember { mutableStateOf(false) }
    var isHistoryExpanded by remember { mutableStateOf(false) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            val meta = DownloadStorageHelper.persistAndDescribeTreeUri(context, treeUri)
            onDownloadFolderSelected(meta.treeUri, meta.folderName, meta.displayPath)
        }
    }

    val openDownloadFolderPicker: () -> Unit = {
        if (onLaunchFolderPickerOverride != null) {
            onLaunchFolderPickerOverride.invoke()
        } else {
            val initialUri = preferences.downloadTreeUri?.let { Uri.parse(it) }
            safFolderLauncher.launch(initialUri)
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .testTag("settings_lazy_column"),
            contentPadding = PaddingValues(
                horizontal = VidoxTokens.ScreenHorizontal,
                vertical = VidoxTokens.ScreenVertical
            ),
            verticalArrangement = Arrangement.spacedBy(VidoxTokens.CardGap)
        ) {
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(bottom = 2.dp)
                ) {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (strings.isArabic) "تفضيلات التطبيق والخصوصية والسجل" else "Preferences, privacy, and history",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Customization (Language & Appearance)
            item {
                ExpandableSettingsSectionCard(
                    title = strings.customizationSection,
                    icon = VidoxIcons.Palette,
                    expanded = isCustomizationExpanded,
                    onToggle = { isCustomizationExpanded = !isCustomizationExpanded },
                    cardTestTag = "settings_section_customization",
                    headerTestTag = "settings_header_customization"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                            Text(
                                text = strings.languageSection,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppLanguage.entries
                                .filter { it != AppLanguage.SYSTEM }
                                .forEach { lang ->
                                    val selected = if (lang == AppLanguage.ARABIC) strings.isArabic else !strings.isArabic
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onLanguageChange(lang) },
                                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                        label = {
                                            Text(
                                                text = if (strings.isArabic) lang.arabicLabel else lang.englishLabel,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        ),
                                        modifier = Modifier.testTag("lang_option_${lang.name}")
                                    )
                                }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconSm)
                            )
                            Text(
                                text = strings.appearanceSection,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppThemeMode.entries.forEach { mode ->
                                val selected = preferences.themeMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { onThemeModeChange(mode) },
                                    shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                    label = {
                                        Text(
                                            text = if (strings.isArabic) mode.arabicLabel else mode.englishLabel,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.testTag("theme_option_${mode.name}")
                                )
                            }
                        }
                    }
                }
            }

            // 2. Downloads (Download Folder + Preserved Download Preferences)
            item {
                ExpandableSettingsSectionCard(
                    title = strings.downloadSettingsSection,
                    icon = VidoxIcons.Download,
                    expanded = isDownloadsExpanded,
                    onToggle = { isDownloadsExpanded = !isDownloadsExpanded },
                    cardTestTag = "settings_section_downloads",
                    headerTestTag = "settings_header_downloads"
                ) {
                    Text(
                        text = if (strings.isArabic) "مجلد التحميل" else "Download Folder",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .clip(RoundedCornerShape(VidoxTokens.RadiusControl))
                            .clickable(onClick = openDownloadFolderPicker)
                            .testTag("settings_download_folder_row")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VidoxIconBadge(
                                icon = VidoxIcons.FolderOpen,
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                tint = MaterialTheme.colorScheme.primary,
                                size = 36.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = preferences.downloadFolderName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("settings_download_folder_name")
                                )
                                Text(
                                    text = preferences.downloadFolderDisplayPath,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("settings_download_folder_path")
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (strings.isArabic) "تغيير" else "Change",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(
                                    imageVector = VidoxIcons.ChevronEnd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(VidoxTokens.IconSm)
                                )
                            }
                        }
                    }

                    if (!preferences.downloadTreeUri.isNullOrBlank()) {
                        TextButton(
                            onClick = onResetDownloadFolder,
                            modifier = Modifier
                                .align(Alignment.End)
                                .heightIn(min = VidoxTokens.MinTouchTarget)
                                .testTag("reset_download_folder_button")
                        ) {
                            Text(if (strings.isArabic) "استعادة المجلد الافتراضي" else "Reset to default")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Text(
                        text = if (strings.isArabic) {
                            "التحميلات المتزامنة: ${preferences.maxConcurrentDownloads}"
                        } else {
                            "Concurrent Downloads: ${preferences.maxConcurrentDownloads}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = preferences.maxConcurrentDownloads.toFloat(),
                        onValueChange = { onMaxConcurrentChange(it.toInt().coerceIn(1, 5)) },
                        valueRange = 1f..5f,
                        steps = 3
                    )

                    Text(
                        text = if (strings.isArabic) "الحجم المفضل الأقصى:" else "Max Preferred Size:",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            0 to (if (strings.isArabic) "بلا حد" else "No Limit"),
                            25 to "25 MB",
                            50 to "50 MB",
                            150 to "150 MB"
                        ).forEach { (mb, label) ->
                            val selected = preferences.preferredMaxSizeMb == mb
                            FilterChip(
                                selected = selected,
                                onClick = { onMaxSizeMbChange(mb) },
                                shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                )
                            )
                        }
                    }

                    SettingsToggleRow(
                        label = if (strings.isArabic) "التحميل عبر Wi-Fi فقط" else "Download via Wi-Fi Only",
                        checked = preferences.wifiOnlyDownload,
                        onCheckedChange = onWifiOnlyChange,
                        testTag = "switch_wifi_only"
                    )
                }
            }

            // 3. Quality (All Quality & Audio Format Options)
            item {
                ExpandableSettingsSectionCard(
                    title = strings.qualitySection,
                    icon = VidoxIcons.Quality,
                    expanded = isQualityExpanded,
                    onToggle = { isQualityExpanded = !isQualityExpanded },
                    cardTestTag = "settings_section_quality",
                    headerTestTag = "settings_header_quality"
                ) {
                    PreferredQuality.entries.forEach { quality ->
                        val selected = preferences.preferredQuality == quality
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                Color.Transparent
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VidoxTokens.RadiusChip))
                                .clickable { onPreferredQualityChange(quality) }
                                .testTag("quality_option_${quality.name}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 10.dp, horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (selected) VidoxIcons.CheckCircle else VidoxIcons.RadioUnchecked,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(VidoxTokens.IconMd)
                                )
                                Text(
                                    text = if (strings.isArabic) quality.arabicLabel else quality.englishLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 4. Privacy & Security (Secure Folder, Fingerprint Lock, Change PIN)
            item {
                val hasPin = !preferences.vaultPinHash.isNullOrBlank()
                ExpandableSettingsSectionCard(
                    title = strings.privacySection,
                    icon = VidoxIcons.Lock,
                    badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    badgeIconTint = MaterialTheme.colorScheme.secondary,
                    expanded = isPrivacyExpanded,
                    onToggle = { isPrivacyExpanded = !isPrivacyExpanded },
                    cardTestTag = "settings_section_privacy",
                    headerTestTag = "settings_header_privacy"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (strings.isArabic) "حالة قفل المجلد الخاص" else "Secure Folder PIN",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                            color = if (hasPin) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.testTag("vault_pin_status_badge")
                        ) {
                            Text(
                                text = if (hasPin) {
                                    if (strings.isArabic) "مفعّل (PIN محدد)" else "Configured"
                                } else {
                                    if (strings.isArabic) "غير محدد" else "Not Set"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasPin) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    SettingsToggleRow(
                        label = if (strings.isArabic) "قفل البصمة" else "Fingerprint Lock",
                        checked = preferences.biometricEnabled,
                        onCheckedChange = onBiometricChange,
                        testTag = "switch_biometric_vault"
                    )

                    OutlinedButton(
                        onClick = onConfigureVaultPin,
                        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = VidoxTokens.MinTouchTarget)
                            .testTag("configure_vault_pin_button")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (!hasPin) {
                                if (strings.isArabic) "تعيين رمز PIN" else "Set PIN"
                            } else {
                                if (strings.isArabic) "تغيير رمز PIN" else "Change PIN"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 5. Unified Expandable History Section
            item {
                ExpandableSettingsSectionCard(
                    title = strings.historySection,
                    icon = VidoxIcons.History,
                    expanded = isHistoryExpanded,
                    onToggle = { isHistoryExpanded = !isHistoryExpanded },
                    cardTestTag = "settings_section_history",
                    headerTestTag = "settings_header_history"
                ) {
                    if (orderedHistory.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp)
                                .testTag("settings_history_empty_state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (strings.isArabic) "لا توجد روابط معالجة بعد" else "No links processed yet",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (strings.isArabic) {
                                    "ستظهر الروابط التي تتم معالجتها هنا تلقائياً"
                                } else {
                                    "Links you process will appear here automatically"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = if (strings.isArabic) {
                                        "${orderedHistory.size} روابط"
                                    } else if (orderedHistory.size == 1) {
                                        "1 link"
                                    } else {
                                        "${orderedHistory.size} links"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            TextButton(
                                onClick = { showClearLinkHistoryDialog = true },
                                modifier = Modifier
                                    .heightIn(min = VidoxTokens.MinTouchTarget)
                                    .testTag("settings_history_clear_all_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(VidoxTokens.IconSm)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (strings.isArabic) "مسح الكل" else "Clear All",
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        val dateFormat = remember(strings.isArabic) {
                            SimpleDateFormat("MMM d, HH:mm", if (strings.isArabic) Locale.forLanguageTag("ar") else Locale.getDefault())
                        }
                        val listModifier = if (orderedHistory.size > 5) {
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState())
                        } else {
                            Modifier.fillMaxWidth()
                        }
                        Column(
                            modifier = listModifier,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            orderedHistory.forEach { entry ->
                                val sanitizedUrl = remember(entry.url) {
                                    UrlSanitizer.sanitizeForHistory(entry.url)
                                }
                                val isCopied = copiedHistoryId == entry.id
                                val formattedDate = remember(entry.createdAt, dateFormat) {
                                    dateFormat.format(Date(entry.createdAt))
                                }
                                val platformLabel = remember(entry.platformName) {
                                    entry.platformName
                                        .lowercase()
                                        .replaceFirstChar { it.uppercase() }
                                }
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_history_item_${entry.id}"),
                                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        VidoxTokens.HairlineBorder,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onReExtractLink(sanitizedUrl) }
                                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                                .testTag("settings_history_open_${entry.id}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (entry.succeeded) VidoxIcons.CheckCircle else VidoxIcons.Error,
                                                contentDescription = null,
                                                tint = if (entry.succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(VidoxTokens.IconSm)
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = entry.title?.takeIf { it.isNotBlank() } ?: sanitizedUrl,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = sanitizedUrl,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = if (isCopied) {
                                                        if (strings.isArabic) "تم النسخ" else "Copied"
                                                    } else {
                                                        "$platformLabel • $formattedDate"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isCopied) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(sanitizedUrl))
                                                copiedHistoryId = entry.id
                                            },
                                            modifier = Modifier.testTag("settings_history_copy_${entry.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (isCopied) VidoxIcons.CheckCircle else VidoxIcons.Copy,
                                                contentDescription = if (strings.isArabic) "نسخ الرابط" else "Copy link",
                                                tint = if (isCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(VidoxTokens.IconSm)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteLinkHistoryItem(entry.id) },
                                            modifier = Modifier.testTag("settings_history_delete_${entry.id}")
                                        ) {
                                            Icon(
                                                imageVector = VidoxIcons.Delete,
                                                contentDescription = strings.delete,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(VidoxTokens.IconMd)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. About VIDOX (App Info, Privacy Policy, Contact Us)
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_section_about"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
                    border = BorderStroke(
                        width = VidoxTokens.HairlineBorder,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable(onClick = onOpenAboutVidox)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_about_vidox_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VidoxIconBadge(
                                icon = VidoxIcons.Info,
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                tint = MaterialTheme.colorScheme.primary,
                                size = VidoxTokens.IconBadgeBox
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (strings.isArabic) "حول التطبيق" else "About VIDOX",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (strings.isArabic) {
                                        "معلومات التطبيق، سياسة الخصوصية، تواصل معنا"
                                    } else {
                                        "App info, privacy policy & contact"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = VidoxIcons.ChevronEnd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(VidoxTokens.IconLg)
                        )
                    }
                }
            }

            // Storage Manager utility button
            item {
                OutlinedButton(
                    onClick = onOpenStorageManager,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .padding(top = 4.dp)
                        .testTag("settings_storage_button")
                ) {
                    Icon(
                        imageVector = VidoxIcons.Storage,
                        contentDescription = null,
                        modifier = Modifier.size(VidoxTokens.IconSm)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (strings.isArabic) "التخزين" else "Storage",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Clear Library History
            item {
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .testTag("settings_clear_history_button"),
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    )
                ) {
                    Icon(
                        imageVector = VidoxIcons.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(VidoxTokens.IconSm)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (strings.isArabic) "مسح سجل المكتبة" else "Clear Library History",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    if (showClearLinkHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearLinkHistoryDialog = false },
            shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                VidoxIconBadge(
                    icon = VidoxIcons.DeleteSweep,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = if (strings.isArabic) "مسح السجل؟" else "Clear history?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (strings.isArabic) {
                        "سيتم حذف جميع الروابط المعالجة سابقاً من السجل."
                    } else {
                        "All previously processed links will be removed from History."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearLinkHistoryDialog = false
                        onClearLinkHistory()
                    },
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .testTag("confirm_clear_link_history_button")
                ) {
                    Text(strings.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearLinkHistoryDialog = false },
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) { Text(strings.cancel) }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                VidoxIconBadge(
                    icon = VidoxIcons.DeleteSweep,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = if (strings.isArabic) "مسح سجل المكتبة؟" else "Clear library history?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (strings.isArabic) {
                        "سيتم مسح قائمة السجل داخل التطبيق فقط بينما تبقى الملفات المحفوظة آمنة."
                    } else {
                        "History list inside the app will be cleared while downloaded files remain safe."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearHistory()
                    },
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .testTag("confirm_clear_history_button")
                ) {
                    Text(strings.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VidoxTokens.MinTouchTarget)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ExpandableSettingsSectionCard(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    cardTestTag: String,
    headerTestTag: String,
    badgeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
    badgeIconTint: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit
) {
    val strings = LocalAppStrings.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "settings_section_arrow_rotation"
    )
    val stateLabel = if (expanded) {
        if (strings.isArabic) "موسّع" else "Expanded"
    } else {
        if (strings.isArabic) "مطوي" else "Collapsed"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = VidoxTokens.CardElevation),
        border = BorderStroke(
            width = if (expanded) VidoxTokens.ActiveBorder else VidoxTokens.HairlineBorder,
            color = if (expanded) {
                badgeIconTint.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(onClick = onToggle)
                    .semantics { stateDescription = stateLabel }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag(headerTestTag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VidoxIconBadge(
                        icon = icon,
                        containerColor = badgeContainerColor,
                        tint = badgeIconTint,
                        size = VidoxTokens.IconBadgeBox
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = VidoxIcons.ChevronDown,
                    contentDescription = if (expanded) {
                        if (strings.isArabic) "طي $title" else "Collapse $title"
                    } else {
                        if (strings.isArabic) "توسيع $title" else "Expand $title"
                    },
                    tint = if (expanded) badgeIconTint else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(VidoxTokens.IconXl)
                        .rotate(arrowRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
                exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    content()
                }
            }
        }
    }
}
