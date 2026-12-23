package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.whatsapp.WhatsAppSource
import com.example.data.whatsapp.WhatsAppStatusItem
import com.example.data.whatsapp.WhatsAppStatusRepository
import com.example.data.whatsapp.WhatsAppStatusUiState
import com.example.ui.components.VidoxEmptyStateCard
import com.example.ui.components.VidoxIconBadge
import com.example.ui.components.formatDuration
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.navigation.RegisterTransientDismissHandler
import com.example.ui.theme.VidoxTokens

@Composable
fun WhatsAppStatusScreen(
    state: WhatsAppStatusUiState,
    requiresSafPermission: Boolean,
    onBack: () -> Unit,
    onSelectSource: (WhatsAppSource) -> Unit,
    onSelectTab: (showingSaved: Boolean) -> Unit,
    onRequestFolderAccess: (WhatsAppSource) -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onSaveSingle: (WhatsAppStatusItem) -> Unit,
    onSaveSelected: () -> Unit,
    onDeleteSaved: (WhatsAppStatusItem) -> Unit,
    onPreviewItem: (WhatsAppStatusItem, List<WhatsAppStatusItem>) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    var deleteConfirmTarget by remember { mutableStateOf<WhatsAppStatusItem?>(null) }

    RegisterTransientDismissHandler {
        deleteConfirmTarget = null
    }

    BackHandler {
        if (state.selectedIds.isNotEmpty()) {
            onClearSelection()
        } else {
            onBack()
        }
    }

    val activeList = if (state.showingSavedTab) state.savedStatuses else state.availableStatuses
    val selectionMode = !state.showingSavedTab && state.selectedIds.isNotEmpty()

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .testTag("whatsapp_status_screen"),
            contentPadding = PaddingValues(
                horizontal = VidoxTokens.ScreenHorizontal,
                vertical = VidoxTokens.ScreenVertical
            ),
            verticalArrangement = Arrangement.spacedBy(VidoxTokens.CardGap)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                VidoxTokens.HairlineBorder,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("whatsapp_back_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.Back,
                                    contentDescription = if (strings.isArabic) "رجوع" else "Back",
                                    modifier = Modifier.size(VidoxTokens.IconMd)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = strings.whatsappStatusesTitle,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = WhatsAppStatusRepository.SAVED_DISPLAY_PATH,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !state.isLoading,
                            modifier = Modifier.testTag("whatsapp_refresh_button")
                        ) {
                            Icon(
                                imageVector = VidoxIcons.Refresh,
                                contentDescription = if (strings.isArabic) "تحديث الحالات" else "Refresh statuses",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(VidoxTokens.IconMd)
                            )
                        }
                    }
                }
            }

            // Available / Saved Tabs
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !state.showingSavedTab,
                        onClick = { onSelectTab(false) },
                        label = {
                            Text(
                                text = if (strings.isArabic) {
                                    "المتاحة (${state.availableStatuses.size})"
                                } else {
                                    "Available (${state.availableStatuses.size})"
                                },
                                fontWeight = if (!state.showingSavedTab) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("whatsapp_tab_available")
                    )
                    FilterChip(
                        selected = state.showingSavedTab,
                        onClick = { onSelectTab(true) },
                        label = {
                            Text(
                                text = if (strings.isArabic) {
                                    "المحفوظة (${state.savedStatuses.size})"
                                } else {
                                    "Saved (${state.savedStatuses.size})"
                                },
                                fontWeight = if (state.showingSavedTab) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("whatsapp_tab_saved")
                    )
                }
            }

            // WhatsApp / WhatsApp Business Source Switcher (on Available tab)
            if (!state.showingSavedTab) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WhatsAppSource.entries.forEach { source ->
                            val selected = state.selectedSource == source
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSource(source) },
                                label = {
                                    Text(if (strings.isArabic) source.arabicLabel else source.englishLabel)
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = VidoxIcons.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                                modifier = Modifier.testTag("whatsapp_source_${source.name}")
                            )
                        }
                    }
                }
            }

            // Multi-Select Action Bar
            if (selectionMode) {
                item {
                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(
                            VidoxTokens.ActiveBorder,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.testTag("whatsapp_selection_bar")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (strings.isArabic) {
                                    "المحدد: ${state.selectedIds.size}"
                                } else {
                                    "Selected: ${state.selectedIds.size}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = onSaveSelected,
                                    enabled = !state.isSaving,
                                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                    modifier = Modifier
                                        .heightIn(min = VidoxTokens.MinTouchTarget)
                                        .testTag("whatsapp_save_selected_button")
                                ) {
                                    Icon(
                                        imageVector = VidoxIcons.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(VidoxTokens.IconSm)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (strings.isArabic) "تحميل المحدد" else "Save Selected")
                                }
                                IconButton(onClick = onClearSelection) {
                                    Icon(
                                        imageVector = VidoxIcons.Close,
                                        contentDescription = strings.cancel
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Main Content Area
            when {
                state.isLoading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                !state.showingSavedTab && state.needsFolderPermission -> {
                    item {
                        WhatsAppPermissionCard(
                            source = state.selectedSource,
                            requiresSaf = requiresSafPermission,
                            onGrantAccess = { onRequestFolderAccess(state.selectedSource) }
                        )
                    }
                }
                !state.errorMessage.isNullOrBlank() && activeList.isEmpty() -> {
                    item {
                        VidoxEmptyStateCard(
                            icon = VidoxIcons.Error,
                            title = if (strings.isArabic) "تعذر قراءة الحالات" else "Unable to Read Statuses",
                            subtitle = state.errorMessage,
                            actionLabel = strings.retry,
                            onAction = onRefresh
                        )
                    }
                }
                activeList.isEmpty() -> {
                    item {
                        VidoxEmptyStateCard(
                            icon = VidoxIcons.StatusSaver,
                            title = if (state.showingSavedTab) {
                                if (strings.isArabic) "لا توجد حالات محفوظة بعد" else "No Saved Statuses Yet"
                            } else {
                                if (strings.isArabic) "لا توجد حالات متاحة حالياً" else "No Available Statuses"
                            },
                            subtitle = if (state.showingSavedTab) {
                                if (strings.isArabic) {
                                    "ستظهر هنا الصور والفيديوهات التي تحفظها داخل مجلد VIDOX/WhatsApp Statuses."
                                } else {
                                    "Statuses you save will appear here inside VIDOX/WhatsApp Statuses."
                                }
                            } else {
                                if (strings.isArabic) {
                                    "شاهد الحالات داخل واتساب أولاً ثم اضغط تحديث. يمكنك أيضاً اختيار مجلد .Statuses يدوياً."
                                } else {
                                    "View statuses inside WhatsApp first, then tap Refresh. You can also re-select the .Statuses folder."
                                }
                            },
                            actionLabel = if (state.showingSavedTab) null else {
                                if (strings.isArabic) "تحديث" else "Refresh"
                            },
                            onAction = if (state.showingSavedTab) null else onRefresh
                        )
                    }
                }
                else -> {
                    val rows = activeList.chunked(2)
                    items(rows, key = { row -> "wa_row_${row.first().id}" }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { item ->
                                WhatsAppStatusGridCard(
                                    item = item,
                                    selected = state.selectedIds.contains(item.id),
                                    selectionMode = selectionMode,
                                    showingSavedTab = state.showingSavedTab,
                                    onClick = {
                                        if (selectionMode) onToggleSelect(item.id)
                                        else onPreviewItem(item, activeList)
                                    },
                                    onLongClick = {
                                        if (!state.showingSavedTab) onToggleSelect(item.id)
                                    },
                                    onSave = { onSaveSingle(item) },
                                    onShare = { shareWhatsAppStatus(context, item, strings.isArabic) },
                                    onDelete = { deleteConfirmTarget = item },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }

                    if (!state.showingSavedTab) {
                        item {
                            OutlinedButton(
                                onClick = { onRequestFolderAccess(state.selectedSource) },
                                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = VidoxTokens.MinTouchTarget)
                                    .testTag("whatsapp_change_folder_button")
                            ) {
                                Icon(
                                    imageVector = VidoxIcons.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(VidoxTokens.IconSm)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (strings.isArabic) "تغيير مجلد الحالات" else "Change Statuses Folder"
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                VidoxIconBadge(
                    icon = VidoxIcons.Delete,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = if (strings.isArabic) "حذف الحالة المحفوظة؟" else "Delete Saved Status?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (strings.isArabic) {
                        "سيتم حذف النسخة المحفوظة فقط ولن تتأثر ملفات واتساب الأصلية."
                    } else {
                        "Only the saved copy will be deleted. Original WhatsApp files are never modified."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSaved(target)
                        deleteConfirmTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) {
                    Text(strings.delete)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteConfirmTarget = null },
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@Composable
private fun WhatsAppPermissionCard(
    source: WhatsAppSource,
    requiresSaf: Boolean,
    onGrantAccess: () -> Unit
) {
    val strings = LocalAppStrings.current
    val sourceLabel = if (strings.isArabic) source.arabicLabel else source.englishLabel
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("whatsapp_permission_card"),
        shape = RoundedCornerShape(VidoxTokens.RadiusHero),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(
            VidoxTokens.HairlineBorder,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VidoxIconBadge(
                icon = VidoxIcons.FolderOpen,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.primary,
                size = 56.dp,
                iconSize = 28.dp
            )
            Text(
                text = if (strings.isArabic) {
                    "السماح بالوصول إلى حالات $sourceLabel"
                } else {
                    "Allow Access to $sourceLabel Statuses"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (requiresSaf) {
                    if (strings.isArabic) {
                        "لا يستخدم VIDOX صلاحيات وصول عامة للتخزين. اختر مجلد الحالات (.Statuses) مرة واحدة فقط لحفظ الصور والفيديوهات محلياً دون تعديل ملفات واتساب الأصلية."
                    } else {
                        "VIDOX uses Android's secure folder picker instead of broad storage permissions. Select the .Statuses folder once to save copies safely without altering original WhatsApp files."
                    }
                } else {
                    if (strings.isArabic) {
                        "يرجى منح صلاحية قراءة التخزين للعثور على حالات $sourceLabel التي شاهدتها وحفظ نسخ منها محلياً."
                    } else {
                        "Please grant storage read permission to detect viewed $sourceLabel statuses and save copies locally."
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (requiresSaf) {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusChip),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = source.safInitialRelativePath,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
            Button(
                onClick = onGrantAccess,
                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("whatsapp_grant_access_button")
            ) {
                Icon(
                    imageVector = VidoxIcons.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(VidoxTokens.IconSm)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (requiresSaf) {
                        if (strings.isArabic) "اختيار مجلد الحالات" else "Select Statuses Folder"
                    } else {
                        if (strings.isArabic) "منح الصلاحية" else "Grant Permission"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WhatsAppStatusGridCard(
    item: WhatsAppStatusItem,
    selected: Boolean,
    selectionMode: Boolean,
    showingSavedTab: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val itemDescription = if (item.isVideo) {
        if (strings.isArabic) "حالة فيديو" else "Video status"
    } else {
        if (strings.isArabic) "حالة صورة" else "Photo status"
    }

    Card(
        modifier = modifier
            .clip(RoundedCornerShape(VidoxTokens.RadiusCard))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = "$itemDescription, ${item.displayName}" }
            .testTag("whatsapp_status_card_${item.id}"),
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(
            width = if (selected) VidoxTokens.ActiveBorder else VidoxTokens.HairlineBorder,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.95f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                AsyncImage(
                    model = item.uri,
                    contentDescription = itemDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x28000000), Color.Transparent, Color(0x88000000))
                            )
                        )
                )

                // Type badge
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (item.isVideo) VidoxIcons.Video else VidoxIcons.Image,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        if (item.isVideo && item.durationMs > 0L) {
                            Text(
                                text = formatDuration((item.durationMs / 1000L).toInt()) ?: "",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                // Selection indicator or Saved badge
                if (selectionMode || selected) {
                    Icon(
                        imageVector = if (selected) VidoxIcons.CheckCircle else VidoxIcons.RadioUnchecked,
                        contentDescription = if (selected) {
                            if (strings.isArabic) "محدد" else "Selected"
                        } else {
                            if (strings.isArabic) "غير محدد" else "Not selected"
                        },
                        tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                    )
                } else if (item.isSaved && !showingSavedTab) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.DownloadDone,
                            contentDescription = if (strings.isArabic) "محفوظ" else "Saved",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                }

                if (item.isVideo) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = VidoxIcons.Play,
                                contentDescription = if (strings.isArabic) "تشغيل" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            // Action row with strict 48.dp touch targets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showingSavedTab) {
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("whatsapp_share_${item.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Share,
                            contentDescription = strings.share,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("whatsapp_delete_${item.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Delete,
                            contentDescription = strings.delete,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onSave,
                        enabled = !item.isSaved,
                        modifier = Modifier.testTag("whatsapp_save_${item.id}")
                    ) {
                        Icon(
                            imageVector = if (item.isSaved) VidoxIcons.DownloadDone else VidoxIcons.Download,
                            contentDescription = if (item.isSaved) {
                                if (strings.isArabic) "تم الحفظ" else "Saved"
                            } else {
                                if (strings.isArabic) "تحميل" else "Save"
                            },
                            tint = if (item.isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                    }
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("whatsapp_share_${item.id}")
                    ) {
                        Icon(
                            imageVector = VidoxIcons.Share,
                            contentDescription = strings.share,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                    }
                }
            }
        }
    }
}

private fun shareWhatsAppStatus(context: Context, item: WhatsAppStatusItem, isArabic: Boolean) {
    try {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooserTitle = if (isArabic) "مشاركة الحالة" else "Share Status"
        context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
    } catch (_: Exception) {
        Toast.makeText(
            context,
            if (isArabic) "تعذر مشاركة هذه الحالة" else "Unable to share status",
            Toast.LENGTH_SHORT
        ).show()
    }
}
