package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LinkHistoryEntity
import com.example.domain.model.MediaType
import com.example.ui.DuplicateDownloadPrompt
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DuplicateDownloadDialog(
    prompt: DuplicateDownloadPrompt,
    onOpenExisting: () -> Unit,
    onDownloadAnyway: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            VidoxIconBadge(
                icon = VidoxIcons.Info,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = strings.duplicateAlertTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.duplicateAlertBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${prompt.existingRecord.title} (${prompt.existingRecord.qualityBadge})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenExisting,
                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                modifier = Modifier
                    .heightIn(min = VidoxTokens.MinTouchTarget)
                    .testTag("duplicate_open_existing_button")
            ) {
                Text(strings.openExisting, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                ) {
                    Text(strings.cancel)
                }
                OutlinedButton(
                    onClick = onDownloadAnyway,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                        .testTag("duplicate_download_anyway_button")
                ) {
                    Text(strings.downloadAnyway)
                }
            }
        }
    )
}

@Composable
fun VaultPinDialog(
    isSettingNewPin: Boolean,
    errorText: String?,
    onConfirmPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var pinInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            VidoxIconBadge(
                icon = VidoxIcons.Lock,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                tint = MaterialTheme.colorScheme.secondary
            )
        },
        title = {
            Text(
                text = when {
                    isSettingNewPin && strings.isArabic -> "تعيين رمز قفل المجلد الخاص"
                    isSettingNewPin -> "Set Private Vault PIN"
                    strings.isArabic -> "أدخل رمز المجلد الخاص"
                    else -> "Enter Vault PIN"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinInput = it },
                    label = { Text(if (strings.isArabic) "رمز PIN (4-8 أرقام)" else "PIN (4-8 digits)") },
                    singleLine = true,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.secondary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_pin_input")
                )
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (pinInput.length >= 4) onConfirmPin(pinInput) },
                enabled = pinInput.length >= 4,
                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                modifier = Modifier
                    .heightIn(min = VidoxTokens.MinTouchTarget)
                    .testTag("vault_pin_confirm_button")
            ) {
                Text(if (strings.isArabic) "تأكيد" else "Confirm", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
fun RenameAndFolderDialog(
    initialTitle: String,
    initialFolder: String,
    onConfirm: (newTitle: String, newFolder: String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var title by remember { mutableStateOf(initialTitle) }
    var folder by remember { mutableStateOf(initialFolder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            VidoxIconBadge(
                icon = VidoxIcons.Folder,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (strings.isArabic) "تعديل الاسم والمجلد" else "Rename & Move Folder",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (strings.isArabic) "اسم الملف" else "File name") },
                    singleLine = true,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text(strings.saveFolderLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, folder) },
                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(if (strings.isArabic) "حفظ" else "Save", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) { Text(strings.cancel) }
        }
    )
}

@Composable
fun MediaDetailsDialog(
    record: DownloadRecordEntity,
    onRenameClick: () -> Unit,
    onDismiss: () -> Unit,
    onTogglePrivateVault: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            VidoxIconBadge(
                icon = VidoxIcons.Info,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (strings.isArabic) "تفاصيل الملف" else "File Details",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DetailRow(if (strings.isArabic) "العنوان" else "Title", record.title)
                        DetailRow(if (strings.isArabic) "المنصة" else "Platform", if (strings.isArabic) record.platform.arabicName else record.platform.englishName)
                        DetailRow(if (strings.isArabic) "الصيغة والجودة" else "Format", "${record.extension.uppercase()} • ${record.qualityBadge}")
                        DetailRow(if (strings.isArabic) "الحجم" else "Size", formatFileSize(record.fileSizeBytes))
                        DetailRow(
                            if (strings.isArabic) "الموقع" else "Storage",
                            if (record.isPrivate) {
                                if (strings.isArabic) "تخزين داخلي خاص (محمي)" else "Private Internal Storage"
                            } else {
                                record.folderName
                            }
                        )
                        DetailRow(if (strings.isArabic) "تاريخ التحميل" else "Date", dateFormat.format(Date(record.createdAt)))
                        DetailRow(if (strings.isArabic) "الخصوصية" else "Privacy", if (record.isPrivate) strings.privateVaultTab else if (strings.isArabic) "مكتبة عامة" else "Public")
                    }
                }

                if (onTogglePrivateVault != null) {
                    OutlinedButton(
                        onClick = onTogglePrivateVault,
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
                            .testTag("details_toggle_vault_button")
                    ) {
                        Icon(
                            imageVector = if (record.isPrivate) VidoxIcons.LockOpen else VidoxIcons.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (record.isPrivate) strings.moveToPublic else strings.moveToPrivate,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRenameClick,
                shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(if (strings.isArabic) "تعديل الاسم / المجلد" else "Rename / Move", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(if (strings.isArabic) "إغلاق" else "Close")
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun LinkHistoryDialog(
    history: List<LinkHistoryEntity>,
    onReExtract: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.linkHistoryTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                if (history.isNotEmpty()) {
                    TextButton(
                        onClick = onClearAll,
                        modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
                    ) {
                        Text(
                            text = if (strings.isArabic) "مسح الكل" else "Clear All",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        text = {
            if (history.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (strings.isArabic) "لا توجد روابط مسجلة" else "No link history",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(
                                VidoxTokens.HairlineBorder,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (item.succeeded) VidoxIcons.CheckCircle else VidoxIcons.Error,
                                    contentDescription = null,
                                    tint = if (item.succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(VidoxTokens.IconSm)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title ?: item.url,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.url,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = {
                                    onReExtract(item.url)
                                    onDismiss()
                                }) {
                                    Icon(
                                        imageVector = VidoxIcons.Refresh,
                                        contentDescription = if (strings.isArabic) "إعادة الاستخراج" else "Re-extract"
                                    )
                                }
                                IconButton(onClick = { onDeleteItem(item.id) }) {
                                    Icon(
                                        imageVector = VidoxIcons.Delete,
                                        contentDescription = strings.delete,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(if (strings.isArabic) "إغلاق" else "Close")
            }
        }
    )
}

@Composable
fun StorageManagerDialog(
    records: List<DownloadRecordEntity>,
    availableStorageBytes: Long,
    onFilterLargeFiles: () -> Unit,
    onEmptyTrash: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val active = records.filter { it.downloadStatus == DownloadStatus.COMPLETED && !it.isTrashed }
    val videoBytes = active.filter { it.resolvedMediaType == MediaType.VIDEO }.sumOf { it.fileSizeBytes }
    val imageBytes = active.filter { it.resolvedMediaType == MediaType.IMAGE }.sumOf { it.fileSizeBytes }
    val audioBytes = active.filter { it.resolvedMediaType == MediaType.AUDIO }.sumOf { it.fileSizeBytes }
    val trashBytes = records.filter { it.isTrashed }.sumOf { it.fileSizeBytes }
    val totalUsed = (videoBytes + imageBytes + audioBytes + trashBytes).coerceAtLeast(1L)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(VidoxTokens.RadiusDialog),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            VidoxIconBadge(
                icon = VidoxIcons.Storage,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = strings.storageManagerTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DetailRow(
                            if (strings.isArabic) "المساحة المتاحة بالجهاز" else "Device Free Space",
                            formatFileSize(availableStorageBytes)
                        )
                        StorageBreakdownBar(strings.videosTab, videoBytes, totalUsed)
                        StorageBreakdownBar(strings.imagesTab, imageBytes, totalUsed)
                        StorageBreakdownBar(strings.audioTab, audioBytes, totalUsed)
                        StorageBreakdownBar(strings.trashTab, trashBytes, totalUsed)
                    }
                }

                OutlinedButton(
                    onClick = {
                        onFilterLargeFiles()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                    border = BorderStroke(
                        VidoxTokens.HairlineBorder,
                        MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = VidoxTokens.MinTouchTarget)
                ) {
                    Text(if (strings.isArabic) "عرض الملفات الأكبر حجماً" else "Show Largest Files")
                }

                if (trashBytes > 0L || records.any { it.isTrashed }) {
                    Button(
                        onClick = {
                            onEmptyTrash()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = VidoxTokens.MinTouchTarget),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(
                            imageVector = VidoxIcons.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(VidoxTokens.IconSm)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (strings.isArabic) "إفراغ سلة المحذوفات" else "Empty Trash")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VidoxTokens.MinTouchTarget)
            ) {
                Text(if (strings.isArabic) "تم" else "Done", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun StorageBreakdownBar(label: String, bytes: Long, total: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(
                text = formatFileSize(bytes),
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(VidoxTokens.RadiusPill))
        )
    }
}
