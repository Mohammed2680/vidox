package com.example.ui.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerPalette
import kotlin.math.max
import kotlin.math.min

/**
 * Compact standalone multi-color Mini Audio Visualizer driven strictly by real FFT bands
 * from the shared [SpectrumSnapshot]. Zero random motion, stops immediately when paused
 * or disabled, and consumes no extra processing when hidden.
 */
@Composable
fun MiniAudioVisualizer(
    snapshot: SpectrumSnapshot,
    isPlaying: Boolean,
    enabled: Boolean = true,
    palette: VisualizerPalette = VisualizerPalette.VIDOX_NEON,
    performanceMode: Boolean = false,
    barCount: Int = 7,
    width: Dp = 28.dp,
    height: Dp = 20.dp,
    modifier: Modifier = Modifier,
    accessibilityLabel: String = "Mini Audio Visualizer"
) {
    if (!enabled) return
    val startCol = Color(palette.startColorHex)
    val midCol = Color(palette.midColorHex)
    val endCol = Color(palette.endColorHex)
    val accentCol = Color(palette.accentHex)

    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .testTag("mini_audio_visualizer")
            .semantics { contentDescription = accessibilityLabel }
    ) {
        val safeBars = barCount.coerceIn(4, 12)
        val gap = (size.width / safeBars) * 0.28f
        val barW = ((size.width - gap * (safeBars - 1)) / safeBars).coerceAtLeast(1.8.dp.toPx())
        val radius = CornerRadius(barW / 2f, barW / 2f)
        val bands = snapshot.bands
        val hasEnergy = isPlaying && bands.any { it > 0.008f }

        for (i in 0 until safeBars) {
            val x = i * (barW + gap)
            val level = if (hasEnergy && bands.isNotEmpty()) {
                val startIdx = (i * bands.size) / safeBars
                val endIdx = max(startIdx + 1, min(bands.size, ((i + 1) * bands.size) / safeBars))
                var maxVal = 0f
                for (b in startIdx until endIdx) {
                    if (bands[b] > maxVal) maxVal = bands[b]
                }
                maxVal.coerceIn(0.14f, 1f)
            } else {
                0.16f // Calm idle resting bars when paused
            }

            val barH = (level * size.height).coerceAtLeast(3.dp.toPx())
            val topY = (size.height - barH) / 2f
            val baseCol = spectrumBandColor(i.toFloat() / max(1, safeBars - 1), startCol, midCol, endCol)
            val tipCol = lerp(baseCol, accentCol, if (hasEnergy) level * 0.45f else 0.1f)

            if (hasEnergy && !performanceMode) {
                drawRoundRect(
                    color = baseCol.copy(alpha = 0.24f),
                    topLeft = Offset(x - 1.dp.toPx(), (topY - 1.dp.toPx()).coerceAtLeast(0f)),
                    size = Size(barW + 2.dp.toPx(), (barH + 2.dp.toPx()).coerceAtMost(size.height)),
                    cornerRadius = radius
                )
            }

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(tipCol, baseCol),
                    startY = topY,
                    endY = topY + barH
                ),
                topLeft = Offset(x, topY),
                size = Size(barW, barH),
                cornerRadius = radius
            )
        }
    }
}
