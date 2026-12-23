package com.example.ui.music

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.example.player.music.VisualizerRenderConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val RadialTimerStops = listOf(
    Color(0xFF6A5CFF), // Top (12 o'clock): indigo-violet
    Color(0xFFB44CFF), // Upper-right: neon purple
    Color(0xFFF444C8), // Lower-right: vivid magenta-pink
    Color(0xFF9B5BFF), // Bottom: royal violet
    Color(0xFF2E7BFF), // Lower-left: electric blue
    Color(0xFF00E5FF), // Upper-left: neon cyan
    Color(0xFF6A5CFF)  // Wrap back to top
)

internal fun radialTimerRingColor(fraction: Float, phaseShiftDeg: Float = 0f): Color {
    val wrapped = ((fraction % 1f) + 1f) % 1f
    val scaled = wrapped * (RadialTimerStops.size - 1)
    val idx = scaled.toInt().coerceIn(0, RadialTimerStops.size - 2)
    val localT = scaled - idx
    val base = lerp(RadialTimerStops[idx], RadialTimerStops[idx + 1], localT)
    return if (phaseShiftDeg != 0f) shiftDynamicColor(base, phaseShiftDeg) else base
}

internal fun formatRadialTimerText(positionMs: Long): String {
    val totalSeconds = (positionMs.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}

/**
 * Draws a neon cyan-to-purple radial audio spectrum ring with dense reactive bars,
 * resting orbit dots, a glowing inner ring, and a clockwise playback progress arc.
 * Strictly driven by real FFT magnitudes from [bands].
 */
internal fun DrawScope.drawRadialTimerRing(
    bands: FloatArray,
    bass: Float,
    progressFraction: Float,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean,
    phaseShiftDeg: Float = 0f
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val minDim = min(size.width, size.height)
    if (minDim <= 8f) return

    val innerRingR = minDim * 0.285f
    val dotOrbitR = innerRingR + minDim * 0.048f
    val maxBarLen = minDim * 0.148f
    val glowActive = !config.performanceMode && config.glowIntensity > 0.05f
    val glowFactor = if (glowActive) config.glowIntensity.coerceIn(0f, 1.5f) else 0f
    val clampedProgress = progressFraction.coerceIn(0f, 1f)

    // Subtle dark midnight backing halo behind the ring for contrast & depth
    if (!config.performanceMode) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0A0B1E).copy(alpha = 0.85f),
                    Color(0xFF1A1446).copy(alpha = (0.28f + bass * 0.18f).coerceAtMost(0.50f)),
                    Color.Transparent
                ),
                center = center,
                radius = minDim * 0.56f
            ),
            radius = minDim * 0.56f,
            center = center
        )
    } else {
        drawCircle(
            color = Color(0xFF070712).copy(alpha = 0.6f),
            radius = innerRingR,
            center = center
        )
    }

    // Outer dense ring of reactive radial bars + resting dots
    val barCount = if (minDim < 140f) 56 else 96
    val barStroke = (2f * PI.toFloat() * dotOrbitR / barCount * 0.46f).coerceIn(1.2f, 4.2f)
    val dotRadius = (barStroke * 0.62f).coerceIn(0.9f, 2.5f)
    val safeBandCount = max(1, bands.size)

    for (i in 0 until barCount) {
        val fraction = i.toFloat() / barCount.toFloat()
        val angleRad = (-90.0 + fraction * 360.0) * (PI / 180.0)
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()

        // Smooth bilateral frequency mapping: creates natural wave lobes around the circle
        val rawMirror = if (fraction < 0.5f) fraction * 2f else (1f - fraction) * 2f
        val shifted = ((rawMirror * 0.88f + 0.04f) * (safeBandCount - 1))
        val idx0 = shifted.toInt().coerceIn(0, safeBandCount - 1)
        val idx1 = (idx0 + 1).coerceIn(0, safeBandCount - 1)
        val fracIdx = shifted - idx0
        val energy = if (hasEnergy && bands.isNotEmpty()) {
            ((bands[idx0] * (1f - fracIdx) + bands[idx1] * fracIdx) * 1.15f).coerceIn(0f, 1f)
        } else {
            0f
        }

        val barColor = radialTimerRingColor(fraction, phaseShiftDeg)
        val startOffset = Offset(center.x + cosA * dotOrbitR, center.y + sinA * dotOrbitR)

        // Base resting dot on the outer orbit circle
        drawCircle(
            color = lerp(barColor, Color.White, 0.25f).copy(alpha = if (hasEnergy) 0.92f else 0.62f),
            radius = dotRadius,
            center = startOffset
        )

        if (energy > 0.03f) {
            val curved = energy * (0.65f + 0.35f * energy)
            val barLen = max(dotRadius * 1.4f, curved * maxBarLen)
            val endOffset = Offset(
                center.x + cosA * (dotOrbitR + barLen),
                center.y + sinA * (dotOrbitR + barLen)
            )
            if (glowActive) {
                drawLine(
                    color = barColor.copy(alpha = (0.20f * glowFactor * (0.6f + energy * 0.4f)).coerceAtMost(0.45f)),
                    start = startOffset,
                    end = endOffset,
                    strokeWidth = barStroke * 2.35f,
                    cap = StrokeCap.Round
                )
            }
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(barColor, Color.White, 0.38f),
                        barColor,
                        barColor.copy(alpha = 0.85f)
                    ),
                    start = startOffset,
                    end = endOffset
                ),
                start = startOffset,
                end = endOffset,
                strokeWidth = barStroke,
                cap = StrokeCap.Round
            )
        }
    }

    // Inner glowing ring (smooth neon cyan -> blue -> violet -> magenta sweep)
    val baseRingStroke = max(1.6.dp.toPx(), minDim * 0.015f)
    val arcRectTopLeft = Offset(center.x - innerRingR, center.y - innerRingR)
    val arcRectSize = Size(innerRingR * 2f, innerRingR * 2f)

    // Draw the ring with segmented gradient arcs starting cleanly at 12 o'clock (-90°)
    val ringSegments = if (config.performanceMode) 48 else 72
    val segSweep = 360f / ringSegments + 0.8f
    for (s in 0 until ringSegments) {
        val f = s.toFloat() / ringSegments.toFloat()
        val col = radialTimerRingColor(f, phaseShiftDeg)
        val aStart = -90f + f * 360f
        if (glowActive) {
            drawArc(
                color = col.copy(alpha = (0.20f * glowFactor).coerceAtMost(0.42f)),
                startAngle = aStart,
                sweepAngle = segSweep,
                useCenter = false,
                topLeft = arcRectTopLeft,
                size = arcRectSize,
                style = Stroke(width = baseRingStroke * 3.2f, cap = StrokeCap.Butt)
            )
        }
        drawArc(
            color = col,
            startAngle = aStart,
            sweepAngle = segSweep,
            useCenter = false,
            topLeft = arcRectTopLeft,
            size = arcRectSize,
            style = Stroke(width = baseRingStroke, cap = StrokeCap.Butt)
        )
    }

    // Bright clockwise playback progress arc overlaid along the inner ring
    if (clampedProgress > 0.004f) {
        val progressSweep = clampedProgress * 360f
        val progressStroke = baseRingStroke * 1.9f
        val progressSegments = max(4, (progressSweep / 6f).toInt())
        val pStep = progressSweep / progressSegments

        // Soft outer bloom layer
        if (glowActive) {
            for (p in 0 until progressSegments) {
                val segFrac = (p + 0.5f) / progressSegments.toFloat() * clampedProgress
                val col = radialTimerRingColor(segFrac, phaseShiftDeg)
                drawArc(
                    color = lerp(col, Color.White, 0.25f).copy(alpha = (0.30f * glowFactor).coerceAtMost(0.55f)),
                    startAngle = -90f + p * pStep,
                    sweepAngle = pStep + 1.2f,
                    useCenter = false,
                    topLeft = arcRectTopLeft,
                    size = arcRectSize,
                    style = Stroke(width = progressStroke * 2.5f, cap = StrokeCap.Round)
                )
            }
        }
        // Bright neon core arc
        for (p in 0 until progressSegments) {
            val segFrac = (p + 0.5f) / progressSegments.toFloat() * clampedProgress
            val col = radialTimerRingColor(segFrac, phaseShiftDeg)
            drawArc(
                color = lerp(col, Color.White, 0.52f),
                startAngle = -90f + p * pStep,
                sweepAngle = pStep + 0.9f,
                useCenter = false,
                topLeft = arcRectTopLeft,
                size = arcRectSize,
                style = Stroke(width = progressStroke, cap = StrokeCap.Round)
            )
        }
    }
}
