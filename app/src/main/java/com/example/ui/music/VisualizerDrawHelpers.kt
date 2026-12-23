package com.example.ui.music

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import com.example.player.music.VisualizerRenderConfig
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

internal fun spectrumBandColor(
    fraction: Float,
    start: Color,
    mid: Color,
    end: Color
): Color {
    val t = fraction.coerceIn(0f, 1f)
    return if (t < 0.5f) lerp(start, mid, t * 2f) else lerp(mid, end, (t - 0.5f) * 2f)
}

/**
 * Smoothly shifts a palette color using real audio phase (timestamp + bass/mid/treble)
 * when Dynamic Color is enabled. Uses HSV rotation without random values.
 */
internal fun shiftDynamicColor(base: Color, phaseDegrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.argb(
            (base.alpha * 255f).toInt().coerceIn(0, 255),
            (base.red * 255f).toInt().coerceIn(0, 255),
            (base.green * 255f).toInt().coerceIn(0, 255),
            (base.blue * 255f).toInt().coerceIn(0, 255)
        ),
        hsv
    )
    hsv[0] = ((hsv[0] + phaseDegrees) % 360f + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor((base.alpha * 255f).toInt().coerceIn(0, 255), hsv))
}

internal fun DrawScope.drawOptionalBackgroundEffect(
    bassEnergy: Float,
    midEnergy: Float,
    trebleEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    if (!config.backgroundEffectsEnabled || config.performanceMode) return
    val bass = if (hasEnergy) (bassEnergy * config.bassReaction).coerceIn(0f, 1f) else 0.06f
    val m = if (hasEnergy) midEnergy.coerceIn(0f, 1f) else 0.04f
    val t = if (hasEnergy) trebleEnergy.coerceIn(0f, 1f) else 0.04f
    val maxR = min(size.width, size.height) * (0.62f + bass * 0.25f)

    // Left bass nebula glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(start.copy(alpha = 0.08f + bass * 0.16f), Color.Transparent),
            center = Offset(size.width * 0.22f, size.height * 0.65f),
            radius = maxR
        ),
        radius = maxR,
        center = Offset(size.width * 0.22f, size.height * 0.65f)
    )
    // Right treble/mid nebula glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(end.copy(alpha = 0.07f + t * 0.14f + m * 0.08f), Color.Transparent),
            center = Offset(size.width * 0.78f, size.height * 0.35f),
            radius = maxR * 0.9f
        ),
        radius = maxR * 0.9f,
        center = Offset(size.width * 0.78f, size.height * 0.35f)
    )
    // Center ambient pulse band
    val midPulse = (0.04f + m * 0.08f + bass * 0.06f) * (0.85f + 0.15f * sin(bass * PI).toFloat())
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, mid.copy(alpha = midPulse), Color.Transparent)
        )
    )
}
