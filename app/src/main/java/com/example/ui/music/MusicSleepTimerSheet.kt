package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.player.music.SLEEP_TIMER_PRESET_MINUTES
import com.example.player.music.SleepTimerMode
import com.example.player.music.SleepTimerState
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicSleepTimerSheet(
    sleepTimer: SleepTimerState,
    hasCurrentTrack: Boolean,
    hasQueue: Boolean,
    onSelectPresetMinutes: (Int) -> Unit,
    onSetCustomDuration: (hours: Int, minutes: Int) -> Boolean,
    onSelectEndOfTrack: () -> Unit,
    onSelectEndOfPlaylist: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val isArabic = LocalAppStrings.current.isArabic
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var hoursText by remember { mutableStateOf("0") }
    var minutesText by remember { mutableStateOf("30") }
    var customError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = VidoxIcons.Bedtime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (isArabic) "مؤقت إيقاف الموسيقى" else "Sleep Timer",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (sleepTimer.isActive) {
                    TextButton(
                        onClick = onCancelTimer,
                        modifier = Modifier.testTag("sleep_timer_cancel_button")
                    ) {
                        Text(
                            text = if (isArabic) "إلغاء المؤقت" else "Cancel timer",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Active status banner
            if (sleepTimer.isActive) {
                Surface(
                    shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sleep_timer_active_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (sleepTimer.mode) {
                                    SleepTimerMode.DURATION -> if (isArabic) "الوقت المتبقي" else "Time remaining"
                                    SleepTimerMode.END_OF_TRACK -> if (isArabic) "إيقاف بعد نهاية الأغنية" else "Stops after current song"
                                    SleepTimerMode.END_OF_PLAYLIST -> if (isArabic) "إيقاف بعد نهاية القائمة" else "Stops after playlist ends"
                                    SleepTimerMode.OFF -> ""
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (isArabic) "يعمل في الخلفية وحتى عند قفل الشاشة" else "Works in background & with screen off",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            )
                        }
                        if (sleepTimer.mode == SleepTimerMode.DURATION) {
                            Text(
                                text = sleepTimer.formatRemaining(),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("sleep_timer_remaining_text")
                            )
                        }
                    }
                }
            }

            // Quick Presets
            Text(
                text = if (isArabic) "خيارات جاهزة" else "Quick Presets",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SLEEP_TIMER_PRESET_MINUTES.forEach { min ->
                    val label = if (isArabic) {
                        when {
                            min == 60 -> "ساعة"
                            min == 120 -> "ساعتان"
                            min == 90 -> "ساعة ونصف"
                            else -> "$min د"
                        }
                    } else {
                        when {
                            min >= 60 && min % 60 == 0 -> "${min / 60}h"
                            min == 90 -> "1h 30m"
                            else -> "${min}m"
                        }
                    }
                    val isSelected = sleepTimer.mode == SleepTimerMode.DURATION &&
                        kotlin.math.abs(sleepTimer.totalDurationMs - min * 60_000L) < 1000L
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onSelectPresetMinutes(min)
                            customError = null
                        },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("sleep_timer_preset_$min")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Custom Hours + Minutes
            Text(
                text = if (isArabic) "مدة مخصصة" else "Custom Duration",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { raw ->
                        hoursText = raw.filter(Char::isDigit).take(2)
                        customError = null
                    },
                    label = { Text(if (isArabic) "ساعات" else "Hours") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sleep_timer_custom_hours_input")
                )
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { raw ->
                        minutesText = raw.filter(Char::isDigit).take(2)
                        customError = null
                    },
                    label = { Text(if (isArabic) "دقائق" else "Minutes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sleep_timer_custom_minutes_input")
                )
                Button(
                    onClick = {
                        val h = hoursText.toIntOrNull()?.coerceIn(0, 23) ?: 0
                        val m = minutesText.toIntOrNull()?.coerceIn(0, 59) ?: 0
                        val ok = onSetCustomDuration(h, m)
                        if (!ok) {
                            customError = if (isArabic) "أدخل مدة دقيقة واحدة على الأقل" else "Enter at least 1 minute"
                        } else {
                            customError = null
                        }
                    },
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("sleep_timer_apply_custom_button")
                ) {
                    Text(if (isArabic) "تفعيل" else "Set")
                }
            }
            if (!customError.isNullOrBlank()) {
                Text(
                    text = customError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Playback Boundary Options
            Text(
                text = if (isArabic) "الإيقاف الذكي حسب التشغيل" else "Smart Stop",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (sleepTimer.mode == SleepTimerMode.END_OF_TRACK) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    1.dp,
                    if (sleepTimer.mode == SleepTimerMode.END_OF_TRACK) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = hasCurrentTrack, onClick = onSelectEndOfTrack)
                    .testTag("sleep_timer_end_of_track_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = VidoxIcons.MusicNote,
                        contentDescription = null,
                        tint = if (hasCurrentTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (isArabic) "إيقاف عند نهاية الأغنية الحالية" else "Stop at end of current song",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (hasCurrentTrack) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (sleepTimer.mode == SleepTimerMode.END_OF_PLAYLIST) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    1.dp,
                    if (sleepTimer.mode == SleepTimerMode.END_OF_PLAYLIST) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = hasQueue, onClick = onSelectEndOfPlaylist)
                    .testTag("sleep_timer_end_of_playlist_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = VidoxIcons.QueueMusic,
                        contentDescription = null,
                        tint = if (hasQueue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (isArabic) "إيقاف بعد انتهاء قائمة التشغيل" else "Stop after playlist ends",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (hasQueue) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (sleepTimer.isActive) {
                Spacer(Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onCancelTimer,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Spacer(Modifier.width(4.dp))
                    Text(if (isArabic) "إلغاء المؤقت وإكمال التشغيل" else "Cancel Timer & Keep Playing")
                }
            }
        }
    }
}
