package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.player.music.EQ_BAND_FREQUENCIES_HZ
import com.example.player.music.EQ_BAND_LABELS
import com.example.player.music.EQ_MAX_GAIN_DB
import com.example.player.music.EQ_MIN_GAIN_DB
import com.example.player.music.EqualizerPreset
import com.example.player.music.MAX_SPECTRUM_BAR_COUNT
import com.example.player.music.MIN_SPECTRUM_BAR_COUNT
import com.example.player.music.MusicAudioSettings
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerCategory
import com.example.player.music.VisualizerPalette
import com.example.player.music.VisualizerRenderConfig
import com.example.player.music.VisualizerSelectionMode
import com.example.player.music.VisualizerStyle
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens
import kotlin.math.roundToInt

enum class MusicControlTab {
    EQUALIZER,
    SPEED_PITCH,
    VISUALIZER
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicEqualizerSheet(
    settings: MusicAudioSettings,
    initialTab: MusicControlTab = MusicControlTab.EQUALIZER,
    spectrum: SpectrumSnapshot = SpectrumSnapshot(),
    isPlaying: Boolean = false,
    activeVisualizerStyle: VisualizerStyle = settings.visualizerStyle,
    playbackPositionMs: Long = 0L,
    playbackDurationMs: Long = 0L,
    onVisualizerModeChange: (VisualizerSelectionMode) -> Unit = {},
    onSelectManualStyle: (VisualizerStyle) -> Unit = {},
    onSettingsChange: (MusicAudioSettings) -> Unit,
    onPresetSelected: (EqualizerPreset) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isArabic = strings.isArabic
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sheet Header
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
                        imageVector = VidoxIcons.Equalizer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (isArabic) "أدوات التحكم الصوتي" else "Audio Controls & DSP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    onClick = onResetAll,
                    modifier = Modifier.testTag("music_dsp_reset_button")
                ) {
                    Text(if (isArabic) "إعادة ضبط" else "Reset")
                }
            }

            // Tab Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    MusicControlTab.EQUALIZER to (if (isArabic) "المعادل" else "Equalizer"),
                    MusicControlTab.SPEED_PITCH to (if (isArabic) "السرعة والطبقة" else "Speed & Pitch"),
                    MusicControlTab.VISUALIZER to (if (isArabic) "المُحلّل" else "Visualizer")
                )
                tabs.forEach { (tab, label) ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("music_sheet_tab_${tab.name}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (activeTab) {
                    MusicControlTab.EQUALIZER -> EqualizerDspTab(
                        settings = settings,
                        isArabic = isArabic,
                        onSettingsChange = onSettingsChange,
                        onPresetSelected = onPresetSelected,
                        onBandGainChange = onBandGainChange
                    )
                    MusicControlTab.SPEED_PITCH -> SpeedPitchTab(
                        settings = settings,
                        isArabic = isArabic,
                        onSettingsChange = onSettingsChange
                    )
                    MusicControlTab.VISUALIZER -> VisualizerSettingsTab(
                        settings = settings,
                        activeVisualizerStyle = activeVisualizerStyle,
                        spectrum = spectrum,
                        isPlaying = isPlaying,
                        playbackPositionMs = playbackPositionMs,
                        playbackDurationMs = playbackDurationMs,
                        isArabic = isArabic,
                        onVisualizerModeChange = onVisualizerModeChange,
                        onSelectManualStyle = onSelectManualStyle,
                        onSettingsChange = onSettingsChange
                    )
                }
            }
        }
    }
}

@Composable
private fun EqualizerDspTab(
    settings: MusicAudioSettings,
    isArabic: Boolean,
    onSettingsChange: (MusicAudioSettings) -> Unit,
    onPresetSelected: (EqualizerPreset) -> Unit,
    onBandGainChange: (Int, Float) -> Unit
) {
    // Master EQ enable row
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isArabic) "معادل صوتي 10 نطاقات" else "10-Band Equalizer",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isArabic) "حفظ تلقائي وتطبيق مباشر أثناء التشغيل" else "Auto-saved and applied live",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = settings.eqEnabled,
            onCheckedChange = { onSettingsChange(settings.copy(eqEnabled = it)) },
            modifier = Modifier.testTag("music_eq_enable_switch")
        )
    }

    // Presets
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(EqualizerPreset.entries) { preset ->
            FilterChip(
                selected = settings.preset == preset,
                onClick = { onPresetSelected(preset) },
                label = { Text(if (isArabic) preset.labelAr else preset.labelEn) },
                modifier = Modifier.testTag("eq_preset_${preset.name}")
            )
        }
    }

    // 10-Band Vertical Sliders
    Surface(
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(EQ_BAND_FREQUENCIES_HZ.size) { index ->
                val gain = settings.bandGainsDb.getOrElse(index) { 0f }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(48.dp)
                ) {
                    Text(
                        text = if (gain >= 0f) "+${gain.roundToInt()}" else "${gain.roundToInt()}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.eqEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    VerticalEqSlider(
                        value = gain,
                        enabled = settings.eqEnabled,
                        valueRange = EQ_MIN_GAIN_DB..EQ_MAX_GAIN_DB,
                        onValueChange = { onBandGainChange(index, it) },
                        modifier = Modifier
                            .height(148.dp)
                            .testTag("eq_band_slider_$index")
                    )
                    Text(
                        text = EQ_BAND_LABELS.getOrElse(index) { "" },
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Bass Boost, Treble, Balance, Volume
    LabeledDspSlider(
        label = if (isArabic) "تعزيز الجهير (Bass Boost)" else "Bass Boost",
        valueText = "${(settings.bassBoost * 100).roundToInt()}%",
        value = settings.bassBoost,
        valueRange = 0f..1f,
        onValueChange = { onSettingsChange(settings.copy(bassBoost = it, preset = EqualizerPreset.CUSTOM)) },
        testTag = "music_bass_boost_slider"
    )

    LabeledDspSlider(
        label = if (isArabic) "الترددات العالية (Treble)" else "Treble",
        valueText = formatSignedPercent(settings.treble),
        value = settings.treble,
        valueRange = -1f..1f,
        onValueChange = { onSettingsChange(settings.copy(treble = it, preset = EqualizerPreset.CUSTOM)) },
        testTag = "music_treble_slider"
    )

    LabeledDspSlider(
        label = if (isArabic) "توازن الصوت (يمين / يسار)" else "Balance (L / R)",
        valueText = when {
            settings.balance < -0.04f -> if (isArabic) "يسار ${(-settings.balance * 100).roundToInt()}%" else "L ${(-settings.balance * 100).roundToInt()}%"
            settings.balance > 0.04f -> if (isArabic) "يمين ${(settings.balance * 100).roundToInt()}%" else "R ${(settings.balance * 100).roundToInt()}%"
            else -> if (isArabic) "منتصف" else "Center"
        },
        value = settings.balance,
        valueRange = -1f..1f,
        onValueChange = { onSettingsChange(settings.copy(balance = it)) },
        testTag = "music_balance_slider"
    )

    LabeledDspSlider(
        label = if (isArabic) "مستوى الصوت" else "Volume",
        valueText = "${(settings.volume * 100).roundToInt()}%",
        value = settings.volume,
        valueRange = 0f..1f,
        onValueChange = { onSettingsChange(settings.copy(volume = it)) },
        testTag = "music_volume_slider"
    )

    // Soft Limiter Toggle
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isArabic) "مانع التشويه (Soft Limiter)" else "Anti-Clipping Soft Limiter",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isArabic) "يمنع التشويه عند رفع ترددات المعادل أو الجهير" else "Prevents distortion when boosting EQ or bass",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = settings.limiterEnabled,
            onCheckedChange = { onSettingsChange(settings.copy(limiterEnabled = it)) },
            modifier = Modifier.testTag("music_limiter_switch")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedPitchTab(
    settings: MusicAudioSettings,
    isArabic: Boolean,
    onSettingsChange: (MusicAudioSettings) -> Unit
) {
    val speedPresets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    LabeledDspSlider(
        label = if (isArabic) "سرعة التشغيل (Playback Speed)" else "Playback Speed",
        valueText = String.format("%.2fx", settings.speed),
        value = settings.speed,
        valueRange = 0.5f..2.0f,
        onValueChange = { onSettingsChange(settings.copy(speed = it)) },
        testTag = "music_speed_slider"
    )

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        speedPresets.forEach { preset ->
            FilterChip(
                selected = kotlin.math.abs(settings.speed - preset) < 0.03f,
                onClick = { onSettingsChange(settings.copy(speed = preset)) },
                label = { Text("${preset}x", fontFamily = JetBrainsMonoFontFamily) }
            )
        }
    }

    Spacer(Modifier.height(4.dp))

    LabeledDspSlider(
        label = if (isArabic) "درجة الصوت المستقلة (Pitch)" else "Pitch Control (Independent)",
        valueText = String.format("%.2fx", settings.pitch),
        value = settings.pitch,
        valueRange = 0.5f..2.0f,
        onValueChange = { onSettingsChange(settings.copy(pitch = it)) },
        testTag = "music_pitch_slider"
    )

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        speedPresets.forEach { preset ->
            FilterChip(
                selected = kotlin.math.abs(settings.pitch - preset) < 0.03f,
                onClick = { onSettingsChange(settings.copy(pitch = preset)) },
                label = { Text("${preset}x", fontFamily = JetBrainsMonoFontFamily) }
            )
        }
    }

    OutlinedButton(
        onClick = { onSettingsChange(settings.copy(speed = 1.0f, pitch = 1.0f)) },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("music_reset_speed_pitch_button")
    ) {
        Text(if (isArabic) "إعادة السرعة والطبقة إلى 1.0x" else "Reset Speed & Pitch to 1.0x")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualizerSettingsTab(
    settings: MusicAudioSettings,
    activeVisualizerStyle: VisualizerStyle,
    spectrum: SpectrumSnapshot,
    isPlaying: Boolean,
    playbackPositionMs: Long,
    playbackDurationMs: Long,
    isArabic: Boolean,
    onVisualizerModeChange: (VisualizerSelectionMode) -> Unit,
    onSelectManualStyle: (VisualizerStyle) -> Unit,
    onSettingsChange: (MusicAudioSettings) -> Unit
) {
    val staticPreview = remember { buildVisualizerPreviewSnapshot(barCount = 24) }
    val hasLiveSpectrum = isPlaying && spectrum.bands.any { it > 0.01f }
    val previewSnapshot = if (hasLiveSpectrum) spectrum else staticPreview
    val previewPosMs = if (playbackDurationMs > 0L) playbackPositionMs else 129_000L
    val previewDurMs = if (playbackDurationMs > 0L) playbackDurationMs else 260_000L
    val isRandomAuto = settings.visualizerSelectionMode == VisualizerSelectionMode.RANDOM_AUTO
    val fullRenderConfig = remember(settings) { settings.renderConfig() }
    val thumbRenderConfig = remember {
        VisualizerRenderConfig(
            dynamicColorEnabled = false,
            bassReaction = 1.0f,
            glowIntensity = 0f,
            reflectionEnabled = false,
            reflectionIntensity = 0f,
            backgroundEffectsEnabled = false,
            performanceMode = true
        )
    }

    var selectedCategory by remember { mutableStateOf<VisualizerCategory?>(null) }
    var draftStyle by remember(activeVisualizerStyle) { mutableStateOf(activeVisualizerStyle) }
    val filteredStyles = remember(selectedCategory) {
        if (selectedCategory == null) VisualizerStyle.entries
        else VisualizerStyle.entries.filter { it.category == selectedCategory }
    }
    val hasPendingDraft = draftStyle != activeVisualizerStyle || isRandomAuto

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isArabic) "مُحلّل الطيف الصوتي (FFT)" else "Real-Time FFT Visualizer",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isArabic) "يتفاعل مباشرة مع الترددات الفعلية ويتوقف تلقائياً بالخلفية" else "Driven by real audio samples; pauses automatically in background",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = settings.visualizerEnabled,
            onCheckedChange = { onSettingsChange(settings.copy(visualizerEnabled = it)) },
            modifier = Modifier.testTag("music_visualizer_enable_switch")
        )
    }

    // Independent Style Selection Mode (Manual by default / optional Random Auto)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isArabic) "وضع اختيار نمط الطيف" else "Style Selection Mode",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VisualizerSelectionMode.entries.forEach { mode ->
                    val selected = settings.visualizerSelectionMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onVisualizerModeChange(mode) },
                        enabled = settings.visualizerEnabled,
                        label = {
                            Text(
                                text = if (isArabic) mode.labelAr else mode.labelEn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("visualizer_mode_${mode.name}")
                    )
                }
            }
            Text(
                text = if (isRandomAuto) {
                    if (isArabic) "يختار تصميماً عشوائياً جديداً عند بدء كل أغنية دون تكرار المتتالي؛ حركة الطيف تبقى من تحليل FFT الحقيقي. اختيار نمط ثم تأكيد وتطبيق يعيدك للوضع اليدوي."
                    else "Picks a new style on each new song without back-to-back repeats; motion stays 100% real FFT. Confirming a style switches back to Manual."
                } else {
                    if (isArabic) "الاختيار اليدوي مفعّل: يبقى نمط الطيف الذي تختاره ثابتاً حتى تقوم بتغييره بنفسك."
                    else "Manual mode active: your selected style stays locked until you change it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // Live Draft Preview & Explicit Confirm / Apply Card
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            if (draftStyle != activeVisualizerStyle) 2.dp else 1.dp,
            if (draftStyle != activeVisualizerStyle) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("visualizer_preview_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0A0E17))
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                AudioSpectrumVisualizer(
                    snapshot = previewSnapshot,
                    style = draftStyle,
                    palette = settings.visualizerPalette,
                    enabled = settings.visualizerEnabled,
                    isPlaying = true,
                    config = fullRenderConfig,
                    playbackPositionMs = previewPosMs,
                    playbackDurationMs = previewDurMs,
                    accessibilityLabel = if (isArabic) draftStyle.labelAr else draftStyle.labelEn
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        text = if (isArabic) draftStyle.category.labelAr else draftStyle.category.labelEn,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isArabic) {
                        "${draftStyle.labelAr} • ${draftStyle.labelEn}"
                    } else {
                        "${draftStyle.labelEn} • ${draftStyle.labelAr}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isArabic) draftStyle.descAr else draftStyle.descEn,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = { onSelectManualStyle(draftStyle) },
                enabled = settings.visualizerEnabled && hasPendingDraft,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("visualizer_confirm_apply_button")
            ) {
                Text(
                    text = when {
                        !settings.visualizerEnabled -> if (isArabic) "فعّل المصوّر أولاً" else "Enable visualizer first"
                        hasPendingDraft -> if (isArabic) "تأكيد وتطبيق النمط" else "Confirm & Apply Style"
                        else -> if (isArabic) "مطبّق حالياً" else "Currently Applied"
                    }
                )
            }
        }
    }

    // Category Filter Chips
    Text(
        text = if (isArabic) {
            "مكتبة الأنماط (${VisualizerStyle.entries.size} نمطاً) — اختر للمعاينة"
        } else {
            "Style Library (${VisualizerStyle.entries.size} styles) — Tap to preview"
        },
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        FilterChip(
            selected = selectedCategory == null,
            onClick = { selectedCategory = null },
            label = {
                Text(
                    if (isArabic) "الكل (${VisualizerStyle.entries.size})"
                    else "All (${VisualizerStyle.entries.size})"
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.testTag("visualizer_cat_ALL")
        )
        VisualizerCategory.entries.forEach { category ->
            val count = remember(category) {
                VisualizerStyle.entries.count { it.category == category }
            }
            FilterChip(
                selected = selectedCategory == category,
                onClick = { selectedCategory = category },
                label = {
                    Text(
                        if (isArabic) "${category.labelAr} ($count)"
                        else "${category.labelEn} ($count)"
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.testTag("visualizer_cat_${category.name}")
            )
        }
    }

    // 2-Column Style Grid
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        filteredStyles.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { style ->
                    val isCurrentlyApplied = activeVisualizerStyle == style
                    val isDraftSelected = draftStyle == style
                    val highlighted = isCurrentlyApplied || isDraftSelected
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            if (highlighted) 2.dp else 1.dp,
                            when {
                                isDraftSelected -> MaterialTheme.colorScheme.primary
                                isCurrentlyApplied -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { draftStyle = style }
                            .testTag("visualizer_style_chip_${style.name}")
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0A0E17))
                                    .padding(horizontal = 5.dp, vertical = 5.dp)
                            ) {
                                AudioSpectrumVisualizer(
                                    snapshot = previewSnapshot,
                                    style = style,
                                    palette = settings.visualizerPalette,
                                    enabled = true,
                                    isPlaying = true,
                                    config = thumbRenderConfig,
                                    playbackPositionMs = previewPosMs,
                                    playbackDurationMs = previewDurMs,
                                    accessibilityLabel = if (isArabic) style.labelAr else style.labelEn
                                )
                                if (isCurrentlyApplied) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.align(Alignment.TopEnd)
                                    ) {
                                        Text(
                                            text = if (isArabic) "نشط" else "ON",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (isArabic) style.labelAr else style.labelEn,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = if (isArabic) style.labelEn else style.labelAr,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = if (isArabic) style.descAr else style.descEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    Text(
        text = if (isArabic) "لوحة الألوان" else "Color Palette",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VisualizerPalette.entries.forEach { palette ->
            val selected = settings.visualizerPalette == palette
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    if (selected) 2.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSettingsChange(settings.copy(visualizerPalette = palette)) }
                    .testTag("visualizer_palette_${palette.name}")
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(palette.startColorHex),
                                        Color(palette.midColorHex),
                                        Color(palette.endColorHex)
                                    )
                                )
                            )
                    )
                    Text(
                        text = if (isArabic) palette.labelAr else palette.labelEn,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    // 7 Optional Pro Visual Effects
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isArabic) "تأثيرات بصرية متقدمة (اختيارية)" else "Pro Visual Effects (Optional)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // 1. Dynamic Color
            VisualizerToggleRow(
                title = if (isArabic) "الألوان الديناميكية" else "Dynamic Color",
                subtitle = if (isArabic) "تدوير لوني سلس متفاعل مع إيقاع الجهير" else "Smooth hue shifting synced to bass energy",
                checked = settings.dynamicColorEnabled,
                enabled = settings.visualizerEnabled,
                onCheckedChange = { onSettingsChange(settings.copy(dynamicColorEnabled = it)) },
                testTag = "visualizer_dynamic_color_switch"
            )

            // 2. Bass Reaction
            LabeledDspSlider(
                label = if (isArabic) "التفاعل مع الجهير (Bass Reaction)" else "Bass Reaction",
                valueText = String.format("%.1fx", settings.bassReaction),
                value = settings.bassReaction,
                valueRange = 0.4f..2.0f,
                onValueChange = { onSettingsChange(settings.copy(bassReaction = it)) },
                testTag = "visualizer_bass_reaction_slider"
            )

            // 3. Glow Intensity
            LabeledDspSlider(
                label = if (isArabic) "شدة التوهج (Glow)" else "Glow Intensity",
                valueText = if (settings.performanceMode) {
                    if (isArabic) "موقوف" else "Off"
                } else {
                    "${(settings.glowIntensity * 100).roundToInt()}%"
                },
                value = settings.glowIntensity,
                valueRange = 0f..1.5f,
                enabled = !settings.performanceMode,
                onValueChange = { onSettingsChange(settings.copy(glowIntensity = it)) },
                testTag = "visualizer_glow_intensity_slider"
            )

            // 4. Sensitivity
            LabeledDspSlider(
                label = if (isArabic) "الحساسية (Sensitivity)" else "Sensitivity",
                valueText = String.format("%.1fx", settings.visualizerSensitivity),
                value = settings.visualizerSensitivity,
                valueRange = 0.5f..2.5f,
                onValueChange = { onSettingsChange(settings.copy(visualizerSensitivity = it)) },
                testTag = "visualizer_sensitivity_slider"
            )

            // 5. Reflection + Intensity
            VisualizerToggleRow(
                title = if (isArabic) "تأثير الانعكاس" else "Reflection Effect",
                subtitle = if (isArabic) "انعكاس ضوئي ناعم أسفل الطيف الصوتي" else "Soft mirror reflection beneath the spectrum",
                checked = settings.reflectionEnabled,
                enabled = settings.visualizerEnabled && !settings.performanceMode,
                onCheckedChange = { onSettingsChange(settings.copy(reflectionEnabled = it)) },
                testTag = "visualizer_reflection_switch"
            )
            LabeledDspSlider(
                label = if (isArabic) "قوة الانعكاس" else "Reflection Intensity",
                valueText = if (settings.performanceMode || !settings.reflectionEnabled) {
                    if (isArabic) "موقوف" else "Off"
                } else {
                    "${(settings.reflectionIntensity * 100).roundToInt()}%"
                },
                value = settings.reflectionIntensity,
                valueRange = 0f..1.0f,
                enabled = settings.reflectionEnabled && !settings.performanceMode,
                onValueChange = { onSettingsChange(settings.copy(reflectionIntensity = it)) },
                testTag = "visualizer_reflection_intensity_slider"
            )

            // 6. Background Effects
            VisualizerToggleRow(
                title = if (isArabic) "تأثيرات الخلفية" else "Background Effects",
                subtitle = if (isArabic) "هالة خلفية خافتة تتفاعل مع شدة الصوت" else "Subtle reactive ambient glow behind the spectrum",
                checked = settings.backgroundEffectsEnabled,
                enabled = settings.visualizerEnabled && !settings.performanceMode,
                onCheckedChange = { onSettingsChange(settings.copy(backgroundEffectsEnabled = it)) },
                testTag = "visualizer_background_effects_switch"
            )

            // 7. Performance Mode
            VisualizerToggleRow(
                title = if (isArabic) "وضع الأداء وتوفير البطارية" else "Performance Mode",
                subtitle = if (isArabic) "يعطّل التوهج والانعكاس والخلفيات لتقليل استهلاك المعالج والبطارية" else "Disables glow halos, reflections, and ambient backgrounds to save CPU & battery",
                checked = settings.performanceMode,
                enabled = settings.visualizerEnabled,
                onCheckedChange = { onSettingsChange(settings.copy(performanceMode = it)) },
                testTag = "visualizer_performance_mode_switch"
            )
        }
    }

    LabeledDspSlider(
        label = if (isArabic) "عدد الأعمدة / النطاقات" else "Bar Count",
        valueText = "${settings.visualizerBarCount}",
        value = settings.visualizerBarCount.toFloat(),
        valueRange = MIN_SPECTRUM_BAR_COUNT.toFloat()..MAX_SPECTRUM_BAR_COUNT.toFloat(),
        onValueChange = { onSettingsChange(settings.copy(visualizerBarCount = it.roundToInt())) },
        testTag = "visualizer_bar_count_slider"
    )

    LabeledDspSlider(
        label = if (isArabic) "الاستجابة والنعومة" else "Smoothing (Decay)",
        valueText = "${(settings.visualizerSmoothing * 100).roundToInt()}%",
        value = settings.visualizerSmoothing,
        valueRange = 0.15f..0.92f,
        onValueChange = { onSettingsChange(settings.copy(visualizerSmoothing = it)) },
        testTag = "visualizer_smoothing_slider"
    )
}

@Composable
private fun VisualizerToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f)
            )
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
private fun LabeledDspSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f)
            )
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun VerticalEqSlider(
    value: Float,
    enabled: Boolean,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        valueRange = valueRange,
        enabled = enabled,
        modifier = modifier
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxWidth
                    )
                )
                layout(placeable.height, placeable.width) {
                    placeable.place(-placeable.width, 0)
                }
            }
    )
}

private fun formatSignedPercent(value: Float): String {
    val pct = (value * 100f).roundToInt()
    return when {
        pct > 0 -> "+$pct%"
        else -> "$pct%"
    }
}
