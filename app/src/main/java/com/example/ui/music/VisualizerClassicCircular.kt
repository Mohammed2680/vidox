package com.example.ui.music

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.example.player.music.VisualizerRenderConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ==================== CLASSIC & WAVE ====================

internal fun DrawScope.drawOscilloscopePro(
    waveform: FloatArray,
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    // Precision graticule grid
    val gridColor = mid.copy(alpha = 0.12f)
    for (r in 1..3) {
        val y = size.height * r / 4f
        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }
    for (c in 1..7) {
        val x = size.width * c / 8f
        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }

    val midY = size.height / 2f
    val amp = size.height * 0.40f
    val pts = max(2, waveform.size)
    val stepX = size.width / (pts - 1).toFloat()

    // Secondary delayed envelope trace from FFT bands
    val envPath = Path()
    for (i in 0 until pts) {
        val x = i * stepX
        val bIdx = (i * bands.size / pts).coerceIn(0, max(0, bands.lastIndex))
        val bv = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.03f
        val y = midY + sin(i * 0.35 + bass * 4.0).toFloat() * bv * amp * 0.65f
        if (i == 0) envPath.moveTo(x, y) else envPath.lineTo(x, y)
    }
    drawPath(envPath, color = end.copy(alpha = 0.50f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))

    // Primary phosphor trace
    val mainPath = Path()
    for (i in 0 until pts) {
        val x = i * stepX
        val w = if (hasEnergy) waveform[i] else 0f
        val y = midY - w * amp
        if (i == 0) mainPath.moveTo(x, y) else mainPath.lineTo(x, y)
    }
    if (config.glowIntensity > 0.05f && !config.performanceMode) {
        drawPath(
            mainPath,
            brush = Brush.horizontalGradient(listOf(start, mid, accent)),
            style = Stroke(width = (6.dp.toPx() * config.glowIntensity).coerceAtLeast(2f), cap = StrokeCap.Round, join = StrokeJoin.Round),
            alpha = 0.28f
        )
    }
    drawPath(
        mainPath,
        brush = Brush.horizontalGradient(listOf(start, Color.White.copy(alpha = 0.85f), mid)),
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

internal fun DrawScope.drawDigitalOscilloscope(
    waveform: FloatArray,
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val channels = 3
    val chH = size.height / channels
    val samples = min(32, max(2, waveform.size))
    val stepX = size.width / (samples - 1).toFloat()
    val colors = listOf(start, mid, end)

    for (ch in 0 until channels) {
        val cy = chH * ch + chH / 2f
        val amp = chH * 0.36f
        // Baseline ruler ticks
        drawLine(colors[ch].copy(alpha = 0.16f), Offset(0f, cy), Offset(size.width, cy), 1.dp.toPx())
        val path = Path()
        for (i in 0 until samples) {
            val srcIdx = (i * waveform.size / samples).coerceIn(0, max(0, waveform.lastIndex))
            val bIdx = (i * bands.size / samples).coerceIn(0, max(0, bands.lastIndex))
            val valRaw = if (hasEnergy) {
                when (ch) {
                    0 -> waveform[srcIdx]
                    1 -> bands[bIdx] * 0.9f * (if (i % 2 == 0) 1f else -1f)
                    else -> waveform[srcIdx] * 0.6f + (if (bands.isNotEmpty()) bands[bIdx] * 0.4f else 0f)
                }
            } else 0f
            val x = i * stepX
            val y = cy - valRaw.coerceIn(-1f, 1f) * amp
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                // Digital stepped square hold
                val prevX = (i - 1) * stepX
                path.lineTo(x, cy - (if (hasEnergy) (if (ch == 1) bands[(max(0, i - 1) * bands.size / samples).coerceIn(0, max(0, bands.lastIndex))] * 0.9f * (if ((i - 1) % 2 == 0) 1f else -1f) else waveform[(max(0, i - 1) * waveform.size / samples).coerceIn(0, max(0, waveform.lastIndex))]) else 0f).coerceIn(-1f, 1f) * amp)
                path.lineTo(x, y)
                if (i % 4 == 0) {
                    drawLine(accent.copy(alpha = 0.25f), Offset(prevX, cy - 3.dp.toPx()), Offset(prevX, cy + 3.dp.toPx()), 1.dp.toPx())
                }
            }
        }
        drawPath(path, color = colors[ch], style = Stroke(width = 1.9.dp.toPx(), join = StrokeJoin.Miter))
    }
}

internal fun DrawScope.drawRainbowRibbon(
    bands: FloatArray,
    bass: Float,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    if (bands.size < 4) return
    val rainbow = listOf(
        Color(0xFFFF1744), Color(0xFFFF9100), Color(0xFFFFEA00),
        Color(0xFF00E676), Color(0xFF00E5FF), Color(0xFF2979FF), Color(0xFFD500F9)
    )
    val midY = size.height / 2f
    val maxAmp = size.height * 0.42f
    val stepX = size.width / max(1, bands.size - 1).toFloat()
    val ribbons = if (config.performanceMode) 3 else 5

    for (r in 0 until ribbons) {
        val offsetScale = 0.35f + r * 0.16f
        val path = Path()
        for (i in bands.indices) {
            val lvl = if (hasEnergy) bands[i].coerceIn(0.03f, 1f) else 0.05f
            val sign = if (r % 2 == 0) 1f else -1f
            val wave = sin(i * 0.42 + bass * 3.0 + r * 0.7).toFloat()
            val y = midY + sign * lvl * maxAmp * offsetScale * (0.65f + 0.35f * wave)
            val x = i * stepX
            if (i == 0) path.moveTo(x, y) else {
                val px = (i - 1) * stepX
                val plvl = if (hasEnergy) bands[i - 1].coerceIn(0.03f, 1f) else 0.05f
                val pwave = sin((i - 1) * 0.42 + bass * 3.0 + r * 0.7).toFloat()
                val py = midY + sign * plvl * maxAmp * offsetScale * (0.65f + 0.35f * pwave)
                val cx = (px + x) / 2f
                path.cubicTo(cx, py, cx, y, x, y)
            }
        }
        drawPath(
            path,
            brush = Brush.horizontalGradient(rainbow),
            style = Stroke(width = (3.6.dp.toPx() - r * 0.35.dp.toPx()).coerceAtLeast(1.4.dp.toPx()), cap = StrokeCap.Round),
            alpha = 0.92f - r * 0.13f
        )
    }
}

internal fun DrawScope.drawInfinityWave(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    treble: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val rx = size.width * 0.42f
    val ry = size.height * 0.38f
    val steps = if (config.performanceMode) 56 else 96
    val loops = if (config.performanceMode) 1 else 2

    for (l in 0 until loops) {
        val path = Path()
        val scale = if (l == 0) 1f else 0.76f
        for (i in 0..steps) {
            val t = (2.0 * PI * i / steps)
            val bIdx = (i * bands.size / steps).coerceIn(0, max(0, bands.lastIndex))
            val energy = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.06f
            val mod = 1f + energy * 0.28f * (if (l == 0) 1f else -1f) + bass * 0.10f
            val denom = 1.0 + sin(t) * sin(t)
            val x = cx + ((rx * scale * mod * cos(t)) / denom).toFloat()
            val y = cy + ((ry * scale * mod * sin(t) * cos(t) * 1.45) / denom).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        if (config.glowIntensity > 0.05f && !config.performanceMode && l == 0) {
            drawPath(
                path,
                brush = Brush.horizontalGradient(listOf(start, midCol, end, accent)),
                style = Stroke(width = 7.dp.toPx() * config.glowIntensity, join = StrokeJoin.Round),
                alpha = 0.24f
            )
        }
        drawPath(
            path,
            brush = Brush.horizontalGradient(if (l == 0) listOf(start, midCol, end) else listOf(accent, midCol, start)),
            style = Stroke(width = (2.6.dp.toPx() + (mid + treble) * 1.5.dp.toPx()), join = StrokeJoin.Round),
            alpha = if (l == 0) 0.96f else 0.60f
        )
    }
}

// ==================== CIRCULAR & GEOMETRIC ====================

internal fun DrawScope.drawGalaxyRing(
    bands: FloatArray,
    bass: Float,
    treble: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val ringR = maxR * (0.56f + (if (hasEnergy) bass * 0.10f else 0f))

    if (!config.performanceMode) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(accent.copy(alpha = 0.22f + bass * 0.35f), mid.copy(alpha = 0.12f), Color.Transparent),
                center = center,
                radius = ringR * 1.45f
            ),
            radius = ringR * 1.45f,
            center = center
        )
    }
    drawCircle(
        brush = Brush.sweepGradient(listOf(start, mid, end, accent, start), center = center),
        radius = ringR,
        center = center,
        style = Stroke(width = (2.8.dp.toPx() + bass * 2.5.dp.toPx()))
    )

    val starCount = if (config.performanceMode) 24 else 42
    for (i in 0 until starCount) {
        val angle = (2.0 * PI * i / starCount) + (if (hasEnergy) treble * 1.8 else 0.0)
        val bIdx = (i * bands.size / starCount).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.05f
        val orbitOffset = ((i % 5) - 2) * 0.08f * maxR + lvl * maxR * 0.26f
        val r = (ringR + orbitOffset).coerceIn(maxR * 0.22f, maxR)
        val pos = Offset(center.x + cos(angle).toFloat() * r, center.y + sin(angle).toFloat() * r)
        val col = spectrumBandColor(i.toFloat() / max(1, starCount - 1), start, mid, end)
        drawCircle(col, radius = (1.5.dp.toPx() + lvl * 2.4.dp.toPx()), center = pos)
    }
}

internal fun DrawScope.drawSonicRadar(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val rings = 5
    for (i in 1..rings) {
        val frac = i.toFloat() / rings
        val r = maxR * frac * (1f + (if (hasEnergy) bass * 0.08f * frac else 0f))
        drawCircle(
            color = lerp(start, midCol, frac).copy(alpha = 0.22f + (if (hasEnergy) mid * 0.35f else 0f)),
            radius = r,
            center = center,
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
    // Crosshair axes
    drawLine(midCol.copy(alpha = 0.16f), Offset(center.x - maxR, center.y), Offset(center.x + maxR, center.y), 1.dp.toPx())
    drawLine(midCol.copy(alpha = 0.16f), Offset(center.x, center.y - maxR), Offset(center.x, center.y + maxR), 1.dp.toPx())

    // Frequency blips
    val blips = min(24, bands.size)
    for (i in 0 until blips) {
        val lvl = if (hasEnergy) bands[i * bands.size / blips] else 0.06f
        val angle = (2.0 * PI * i / blips) - PI / 2.0
        val r = maxR * (0.18f + lvl * 0.78f)
        val p = Offset(center.x + cos(angle).toFloat() * r, center.y + sin(angle).toFloat() * r)
        drawCircle(if (lvl > 0.6f) accent else end, radius = 2.dp.toPx() + lvl * 3.dp.toPx(), center = p)
    }
}

internal fun DrawScope.drawHolographicRadar(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    treble: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f

    drawCircle(midCol.copy(alpha = 0.25f), maxR, center, style = Stroke(1.5.dp.toPx()))
    drawCircle(start.copy(alpha = 0.30f), maxR * 0.72f, center, style = Stroke(1.2.dp.toPx()))
    drawCircle(end.copy(alpha = 0.35f), maxR * 0.44f, center, style = Stroke(1.5.dp.toPx()))

    // Sweep arc angle driven deterministically by real mid + treble energy
    val sweepStart = (if (hasEnergy) (mid * 240f + treble * 180f + bass * 90f) else 0f) % 360f
    drawArc(
        brush = Brush.sweepGradient(listOf(Color.Transparent, midCol.copy(alpha = 0.55f), accent), center = center),
        startAngle = sweepStart,
        sweepAngle = 72f,
        useCenter = true,
        topLeft = Offset(center.x - maxR, center.y - maxR),
        size = Size(maxR * 2f, maxR * 2f),
        alpha = if (hasEnergy) 0.42f else 0.16f
    )

    // Segmented outer telemetry ticks
    val count = min(32, max(8, bands.size))
    for (i in 0 until count) {
        val angle = (2.0 * PI * i / count) - PI / 2.0
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[i * bands.size / count] else 0.05f
        val r0 = maxR * 0.84f
        val r1 = r0 + lvl * maxR * 0.16f
        drawLine(
            color = spectrumBandColor(i.toFloat() / max(1, count - 1), start, midCol, end),
            start = Offset(center.x + cos(angle).toFloat() * r0, center.y + sin(angle).toFloat() * r0),
            end = Offset(center.x + cos(angle).toFloat() * r1, center.y + sin(angle).toFloat() * r1),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

internal fun DrawScope.drawSonicRings3D(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxRx = size.width * 0.44f
    val maxRy = size.height * 0.24f
    val ringCount = if (config.performanceMode) 4 else 7

    for (i in 0 until ringCount) {
        val frac = (i + 1).toFloat() / ringCount
        val bIdx = (i * bands.size / ringCount).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.05f
        val rx = maxRx * (0.35f + frac * 0.65f) * (1f + lvl * 0.12f)
        val ry = maxRy * (0.35f + frac * 0.65f) * (1f + bass * 0.18f)
        val yOffset = (i - ringCount / 2f) * (size.height * 0.085f) * (1f + mid * 0.25f)
        val col = lerp(spectrumBandColor(frac, start, midCol, end), accent, lvl * 0.45f)
        drawOval(
            color = col,
            topLeft = Offset(cx - rx, cy + yOffset - ry),
            size = Size(rx * 2f, ry * 2f),
            style = Stroke(width = (1.8.dp.toPx() + lvl * 2.5.dp.toPx()))
        )
    }
}

internal fun DrawScope.drawAudioMandala(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val petals = if (config.performanceMode) 8 else 12
    val layers = if (config.performanceMode) 2 else 3

    for (layer in layers downTo 1) {
        val layerFrac = layer.toFloat() / layers
        val path = Path()
        val steps = petals * 6
        for (i in 0..steps) {
            val idx = i % steps
            val angle = 2.0 * PI * idx / steps
            val bIdx = (idx * bands.size / steps).coerceIn(0, max(0, bands.lastIndex))
            val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.06f
            val lobe = abs(sin(angle * (petals / 2.0))).toFloat()
            val r = maxR * layerFrac * (0.42f + lobe * (0.36f + lvl * 0.30f) + bass * 0.08f)
            val x = center.x + cos(angle).toFloat() * r
            val y = center.y + sin(angle).toFloat() * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val col = spectrumBandColor(layerFrac, start, mid, end)
        drawPath(path, color = col.copy(alpha = 0.20f))
        drawPath(path, color = lerp(col, accent, 0.35f), style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
    }
}

internal fun DrawScope.drawVinylPulse(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val discR = maxR * 0.72f

    // Vinyl dark disc
    drawCircle(color = Color(0xFF10131C), radius = discR, center = center)
    for (g in 1..4) {
        drawCircle(
            color = Color.White.copy(alpha = 0.06f),
            radius = discR * (0.45f + g * 0.12f),
            center = center,
            style = Stroke(1.dp.toPx())
        )
    }
    // Center pulsing label
    drawCircle(
        brush = Brush.radialGradient(listOf(accent, midCol, start), center = center, radius = discR * 0.32f),
        radius = discR * (0.28f + bass * 0.06f),
        center = center
    )
    drawCircle(color = Color(0xFF0B0E16), radius = discR * 0.07f, center = center)

    // Rotating light glint arc based on mid energy
    drawArc(
        color = Color.White.copy(alpha = 0.22f + mid * 0.25f),
        startAngle = (mid * 180f) - 45f,
        sweepAngle = 55f,
        useCenter = false,
        topLeft = Offset(center.x - discR * 0.85f, center.y - discR * 0.85f),
        size = Size(discR * 1.7f, discR * 1.7f),
        style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
    )

    // Outer frequency meter ring
    val count = min(32, max(8, bands.size))
    for (i in 0 until count) {
        val angle = (2.0 * PI * i / count) - PI / 2.0
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[i * bands.size / count] else 0.05f
        val r0 = discR + 3.dp.toPx()
        val r1 = r0 + lvl * (maxR - r0)
        drawLine(
            color = spectrumBandColor(i.toFloat() / max(1, count - 1), start, midCol, end),
            start = Offset(center.x + cos(angle).toFloat() * r0, center.y + sin(angle).toFloat() * r0),
            end = Offset(center.x + cos(angle).toFloat() * r1, center.y + sin(angle).toFloat() * r1),
            strokeWidth = 2.6.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

internal fun DrawScope.drawWaterRipple(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    treble: Float,
    start: Color,
    midCol: Color,
    end: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f
    val ripples = if (config.performanceMode) 4 else 6
    val steps = 48

    for (r in 1..ripples) {
        val frac = r.toFloat() / ripples
        val path = Path()
        val baseR = maxR * frac * (0.88f + (if (hasEnergy) bass * 0.14f else 0f))
        for (i in 0..steps) {
            val idx = i % steps
            val angle = 2.0 * PI * idx / steps
            val bIdx = (idx * bands.size / steps).coerceIn(0, max(0, bands.lastIndex))
            val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.02f
            val wave = sin(angle * (3 + r % 3) + mid * 4.0 + treble * 2.0).toFloat() * lvl * 7.dp.toPx()
            val rad = (baseR + wave).coerceAtLeast(4f)
            val x = center.x + cos(angle).toFloat() * rad
            val y = center.y + sin(angle).toFloat() * rad
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(
            path,
            color = spectrumBandColor(frac, start, midCol, end).copy(alpha = (1f - frac * 0.55f).coerceIn(0.22f, 0.9f)),
            style = Stroke(width = (2.6.dp.toPx() - frac * 1.1.dp.toPx()).coerceAtLeast(1.2.dp.toPx()))
        )
    }
}

internal fun DrawScope.drawGeometryBeats(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    treble: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.46f
    val specs = listOf(
        Triple(8, end, 0.90f + treble * 0.14f),
        Triple(6, midCol, 0.68f + mid * 0.18f),
        Triple(4, start, 0.46f + bass * 0.22f),
        Triple(3, accent, 0.28f + bass * 0.20f)
    )
    specs.forEachIndexed { idx, (sides, col, scale) ->
        val rot = (if (hasEnergy) (bass * 0.8 + mid * 1.2 + idx * 0.4) else idx * 0.35)
        val r = (maxR * scale).coerceAtMost(maxR)
        val path = Path()
        for (s in 0..sides) {
            val angle = rot + 2.0 * PI * s / sides
            val x = center.x + cos(angle).toFloat() * r
            val y = center.y + sin(angle).toFloat() * r
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color = col.copy(alpha = 0.14f))
        drawPath(path, color = col, style = Stroke(width = (2.2.dp.toPx() + (if (hasEnergy && idx < bands.size) bands[idx] * 2.dp.toPx() else 0f))))
    }
}

internal fun DrawScope.drawReactorCore(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    treble: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.47f

    // Glowing inner plasma core
    val coreR = maxR * (0.28f + (if (hasEnergy) bass * 0.12f else 0f))
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.88f), midCol, start.copy(alpha = 0.4f), Color.Transparent),
            center = center,
            radius = coreR * 1.55f
        ),
        radius = coreR * 1.55f,
        center = center
    )

    // Segmented turbine coils
    val segments = 10
    val arcGap = 8f
    val arcSpan = (360f / segments) - arcGap
    val rotOffset = if (hasEnergy) (mid * 180f + treble * 90f) else 0f
    for (s in 0 until segments) {
        val bIdx = (s * bands.size / segments).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.08f
        val r = maxR * 0.72f
        val col = lerp(midCol, accent, lvl)
        drawArc(
            color = col,
            startAngle = rotOffset + s * (360f / segments),
            sweepAngle = arcSpan,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = 6.dp.toPx() + lvl * 5.dp.toPx(), cap = StrokeCap.Butt)
        )
    }

    // Outer stabilizer ring
    if (!config.performanceMode) {
        drawCircle(end.copy(alpha = 0.55f), maxR * 0.94f, center, style = Stroke(2.dp.toPx()))
    }
}
