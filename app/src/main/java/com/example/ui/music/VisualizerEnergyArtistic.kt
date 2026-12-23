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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ==================== ENERGY, LIGHT & PARTICLES ====================

internal fun DrawScope.drawInfernoFlame(
    bands: FloatArray,
    peaks: FloatArray,
    bass: Float,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val baseY = size.height * 0.96f
    val maxH = size.height * 0.88f
    val layers = if (config.performanceMode) 2 else 3
    val colors = listOf(Color(0xFFB71C1C), Color(0xFFFF5722), Color(0xFFFFD54F))

    for (l in 0 until layers) {
        val scale = 1f - l * 0.22f
        val path = Path()
        path.moveTo(0f, baseY)
        val count = max(4, bands.size)
        val step = size.width / (count - 1).toFloat()
        for (i in 0 until count) {
            val lvl = if (hasEnergy) bands[i].coerceIn(0.05f, 1f) else 0.08f
            val tongue = (0.72f + 0.28f * sin(i * 1.15 + l * 1.4 + bass * 4.0).toFloat())
            val y = baseY - lvl * maxH * scale * tongue
            path.lineTo(i * step, y)
        }
        path.lineTo(size.width, baseY)
        path.close()
        drawPath(
            path,
            brush = Brush.verticalGradient(listOf(colors[l].copy(alpha = 0.85f), colors[l].copy(alpha = 0.35f)), baseY - maxH * scale, baseY)
        )
    }

    // Rising deterministic embers driven by FFT peaks
    if (hasEnergy && !config.performanceMode) {
        val step = size.width / max(1, peaks.size)
        for (i in peaks.indices step 2) {
            val p = peaks[i]
            if (p > 0.25f) {
                drawCircle(
                    Color(0xFFFFF59D),
                    radius = (1.6.dp.toPx() + p * 2.dp.toPx()),
                    center = Offset(i * step + step / 2f, (baseY - p * maxH - 6.dp.toPx()).coerceAtLeast(3f))
                )
            }
        }
    }
}

internal fun DrawScope.drawPlasmaEnergy(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxR = min(size.width, size.height) * 0.48f
    val filaments = if (config.performanceMode) 8 else 14

    drawCircle(
        brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), accent, Color.Transparent), Offset(cx, cy), maxR * (0.28f + bass * 0.14f)),
        radius = maxR * (0.28f + bass * 0.14f),
        center = Offset(cx, cy)
    )

    val path = Path()
    for (f in 0 until filaments) {
        val angle = 2.0 * PI * f / filaments
        val bIdx = (f * bands.size / filaments).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.08f
        val endR = maxR * (0.35f + lvl * 0.65f)
        path.reset()
        path.moveTo(cx, cy)
        val segs = 5
        for (s in 1..segs) {
            val t = s.toFloat() / segs
            val perp = sin(t * PI * 2.0 + f + bass * 5.0).toFloat() * lvl * 14.dp.toPx() * (1f - t * 0.3f)
            val px = cx + cos(angle).toFloat() * (endR * t) - sin(angle).toFloat() * perp
            val py = cy + sin(angle).toFloat() * (endR * t) + cos(angle).toFloat() * perp
            path.lineTo(px, py)
        }
        drawPath(
            path,
            color = spectrumBandColor(f.toFloat() / max(1, filaments - 1), start, mid, end),
            style = Stroke(width = 2.dp.toPx() + lvl * 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

internal fun DrawScope.drawPlasmaWaves(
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
    if (bands.size < 4) return
    val cy = size.height / 2f
    val maxAmp = size.height * 0.42f
    val waves = if (config.performanceMode) 2 else 4
    val step = size.width / max(1, bands.size - 1)
    val cols = listOf(start, midCol, end, accent)

    for (w in 0 until waves) {
        val path = Path()
        for (i in bands.indices) {
            val lvl = if (hasEnergy) bands[i] else 0.05f
            val y = cy + sin(i * 0.45 + w * 1.2 + bass * 3.0 + mid * 2.0).toFloat() * lvl * maxAmp
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * step, y)
        }
        if (config.glowIntensity > 0.05f && !config.performanceMode) {
            drawPath(path, cols[w].copy(alpha = 0.25f), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
        }
        drawPath(path, cols[w], style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
    }
}

internal fun DrawScope.drawElectricStorm(
    bands: FloatArray,
    treble: Float,
    start: Color,
    mid: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val bolts = if (config.performanceMode) 2 else 4
    val pts = 14
    val stepX = size.width / (pts - 1)
    val midY = size.height / 2f

    for (b in 0 until bolts) {
        val path = Path()
        val yBase = size.height * (0.25f + 0.50f * b / max(1, bolts - 1))
        for (i in 0 until pts) {
            val bIdx = ((i + b * 3) % max(1, bands.size))
            val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.02f
            val zigzag = (if (i % 2 == 0) 1f else -1f) * lvl * size.height * 0.28f * (0.6f + treble * 0.6f)
            val y = if (i == 0 || i == pts - 1) midY else (yBase + zigzag).coerceIn(8f, size.height - 8f)
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * stepX, y)
        }
        val col = if (b == 0) Color.White.copy(alpha = 0.9f) else lerp(mid, accent, b.toFloat() / bolts)
        drawPath(path, start.copy(alpha = 0.22f), style = Stroke(6.dp.toPx(), join = StrokeJoin.Miter))
        drawPath(path, col, style = Stroke(1.9.dp.toPx(), join = StrokeJoin.Miter))
    }
}

internal fun DrawScope.drawParticleGalaxy(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxR = min(size.width, size.height) * 0.47f
    val count = if (config.performanceMode) 36 else 72

    for (i in 0 until count) {
        val t = i.toFloat() / count
        val bIdx = (i * bands.size / count).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.05f
        val armAngle = t * 6.0 * PI + (if (hasEnergy) bass * 1.4 else 0.0)
        val rad = maxR * (0.12f + t * 0.78f + lvl * 0.16f)
        val px = cx + cos(armAngle).toFloat() * rad
        val py = cy + sin(armAngle).toFloat() * rad
        val col = lerp(spectrumBandColor(t, start, mid, end), accent, lvl * 0.5f)
        drawCircle(col, radius = 1.4.dp.toPx() + lvl * 2.8.dp.toPx(), center = Offset(px, py))
    }
}

internal fun DrawScope.drawParticleExplosion(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxR = min(size.width, size.height) * 0.48f
    val rays = if (config.performanceMode) 20 else 36

    for (i in 0 until rays) {
        val angle = 2.0 * PI * i / rays
        val bIdx = (i * bands.size / rays).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.04f
        val dist = maxR * (0.18f + (lvl * 0.72f + bass * 0.22f).coerceAtMost(0.82f))
        val col = spectrumBandColor(i.toFloat() / max(1, rays - 1), start, mid, end)
        drawLine(
            color = col.copy(alpha = 0.35f),
            start = Offset(cx + cos(angle).toFloat() * dist * 0.45f, cy + sin(angle).toFloat() * dist * 0.45f),
            end = Offset(cx + cos(angle).toFloat() * dist, cy + sin(angle).toFloat() * dist),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            if (lvl > 0.6f) accent else col,
            radius = 2.dp.toPx() + lvl * 3.2.dp.toPx(),
            center = Offset(cx + cos(angle).toFloat() * dist, cy + sin(angle).toFloat() * dist)
        )
    }
}

internal fun DrawScope.drawLightTrails(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val count = 4
    val step = size.width / max(1, bands.size - 1)
    val cols = listOf(start, midCol, end, accent)
    for (t in 0 until count) {
        val path = Path()
        for (i in bands.indices) {
            val lvl = if (hasEnergy) bands[i] else 0.04f
            val y = size.height * 0.5f + sin(i * 0.32 + t * 1.1 + bass * 2.5 + mid * 2.0).toFloat() * lvl * size.height * 0.42f
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * step, y)
        }
        drawPath(
            path,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, cols[t], Color.White.copy(alpha = 0.85f))),
            style = Stroke(width = 2.6.dp.toPx() - t * 0.3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

internal fun DrawScope.drawDualLaser(
    bands: FloatArray,
    bass: Float,
    treble: Float,
    start: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val leftOrigin = Offset(0f, size.height)
    val rightOrigin = Offset(size.width, size.height)
    val beams = 6
    for (b in 0 until beams) {
        val bIdx = (b * bands.size / beams).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.06f
        val targetXL = size.width * (0.28f + b * 0.13f + bass * 0.08f)
        val targetXR = size.width * (0.72f - b * 0.13f - treble * 0.08f)
        drawLine(lerp(start, accent, b.toFloat() / beams).copy(alpha = 0.45f + lvl * 0.5f), leftOrigin, Offset(targetXL, 0f), 1.8.dp.toPx() + lvl * 2.dp.toPx())
        drawLine(lerp(end, accent, b.toFloat() / beams).copy(alpha = 0.45f + lvl * 0.5f), rightOrigin, Offset(targetXR, 0f), 1.8.dp.toPx() + lvl * 2.dp.toPx())
    }
}

internal fun DrawScope.drawMagneticField(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val leftPole = Offset(size.width * 0.22f, size.height / 2f)
    val rightPole = Offset(size.width * 0.78f, size.height / 2f)
    val arcs = if (config.performanceMode) 4 else 7

    for (a in 1..arcs) {
        val frac = a.toFloat() / arcs
        val bIdx = ((a - 1) * bands.size / arcs).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.05f
        val spread = size.height * (0.14f + frac * 0.42f) * (1f + lvl * 0.25f + bass * 0.12f)
        val col = spectrumBandColor(frac, start, midCol, end)
        val topArc = Path().apply {
            moveTo(leftPole.x, leftPole.y)
            cubicTo(size.width * 0.32f, leftPole.y - spread, size.width * 0.68f, rightPole.y - spread, rightPole.x, rightPole.y)
        }
        val botArc = Path().apply {
            moveTo(leftPole.x, leftPole.y)
            cubicTo(size.width * 0.32f, leftPole.y + spread * (1f + mid * 0.1f), size.width * 0.68f, rightPole.y + spread, rightPole.x, rightPole.y)
        }
        drawPath(topArc, col.copy(alpha = 0.72f), style = Stroke(1.6.dp.toPx() + lvl * 1.4.dp.toPx()))
        drawPath(botArc, col.copy(alpha = 0.72f), style = Stroke(1.6.dp.toPx() + lvl * 1.4.dp.toPx()))
    }
    drawCircle(start, 6.dp.toPx(), leftPole)
    drawCircle(end, 6.dp.toPx(), rightPole)
}

// ==================== ARTISTIC, LIQUID & GALACTIC ====================

internal fun DrawScope.drawAuroraFlow(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = min(24, bands.size)
    val colW = size.width / count
    for (i in 0 until count) {
        val src = i * bands.size / count
        val lvl = if (hasEnergy) bands[src].coerceIn(0.08f, 1f) else 0.10f
        val x = i * colW
        val curtainTop = size.height * (0.10f + 0.18f * sin(i * 0.5 + bass * 2.0).toFloat())
        val curtainH = (size.height * (0.35f + lvl * 0.55f)).coerceAtMost(size.height - curtainTop)
        val col = spectrumBandColor(i.toFloat() / max(1, count - 1), start, mid, end)
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, col.copy(alpha = 0.65f), lerp(col, accent, 0.3f).copy(alpha = 0.25f), Color.Transparent), curtainTop, curtainTop + curtainH),
            topLeft = Offset(x, curtainTop),
            size = Size(colW * 1.3f, curtainH)
        )
    }
}

internal fun DrawScope.drawLiquidFlow(
    bands: FloatArray,
    bass: Float,
    mid: Float,
    start: Color,
    midCol: Color,
    end: Color,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxR = min(size.width, size.height) * 0.44f
    val steps = 48
    listOf(Triple(1.0f, start, 0.40f), Triple(0.78f, midCol, 0.50f), Triple(0.56f, end, 0.58f)).forEachIndexed { idx, (sc, col, alpha) ->
        val path = Path()
        for (i in 0..steps) {
            val a = 2.0 * PI * (i % steps) / steps
            val bIdx = ((i % steps) * bands.size / steps).coerceIn(0, max(0, bands.lastIndex))
            val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.05f
            val r = maxR * sc * (0.76f + 0.20f * sin(a * (3 + idx) + bass * 3.0 + mid * 2.0).toFloat() + lvl * 0.22f)
            val x = cx + cos(a).toFloat() * r * 1.25f
            val y = cy + sin(a).toFloat() * r * 0.85f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, col.copy(alpha = alpha))
    }
}

internal fun DrawScope.drawLiquidSpectrum(
    bands: FloatArray,
    start: Color,
    midCol: Color,
    end: Color,
    hasEnergy: Boolean
) {
    if (bands.size < 4) return
    val baseY = size.height * 0.94f
    val step = size.width / max(1, bands.size - 1)
    listOf(Triple(0, end, 0.40f), Triple(2, midCol, 0.52f), Triple(4, start, 0.65f)).forEach { (shift, col, alpha) ->
        val path = Path().apply { moveTo(0f, baseY) }
        for (i in bands.indices) {
            val src = (i + shift) % bands.size
            val lvl = if (hasEnergy) bands[src] else 0.08f
            val y = baseY - lvl * size.height * 0.78f - 8.dp.toPx()
            val x = i * step
            if (i == 0) path.lineTo(x, y) else {
                val px = (i - 1) * step
                val psrc = (i - 1 + shift) % bands.size
                val py = baseY - (if (hasEnergy) bands[psrc] else 0.08f) * size.height * 0.78f - 8.dp.toPx()
                path.cubicTo((px + x) / 2f, py, (px + x) / 2f, y, x, y)
            }
        }
        path.lineTo(size.width, baseY); path.close()
        drawPath(path, brush = Brush.verticalGradient(listOf(col.copy(alpha = alpha), col.copy(alpha = 0.08f)), 0f, baseY))
    }
}

internal fun DrawScope.drawLiquidMetal(
    waveform: FloatArray,
    bands: FloatArray,
    hasEnergy: Boolean
) {
    val midY = size.height / 2f
    val step = size.width / max(1, bands.size - 1)
    val path = Path()
    val chrome = listOf(Color(0xFF455A64), Color(0xFFCFD8DC), Color.White, Color(0xFF90A4AE), Color(0xFF37474F))
    for (i in bands.indices) {
        val wVal = if (hasEnergy && i < waveform.size) waveform[i] * 0.45f else 0f
        val bVal = if (hasEnergy) bands[i] else 0.08f
        val y = midY - (bVal * 0.55f + wVal) * size.height * 0.46f
        val x = i * step
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    for (i in bands.indices.reversed()) {
        val bVal = if (hasEnergy) bands[i] else 0.08f
        val y = midY + bVal * size.height * 0.30f
        path.lineTo(i * step, y)
    }
    path.close()
    drawPath(path, brush = Brush.verticalGradient(chrome, 0f, size.height))
    drawPath(path, color = Color.White.copy(alpha = 0.65f), style = Stroke(1.6.dp.toPx()))
}

internal fun DrawScope.drawGalaxyVortex(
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
    val maxR = min(size.width, size.height) * 0.47f
    val arms = if (config.performanceMode) 2 else 4
    val pts = 24
    for (arm in 0 until arms) {
        val baseAngle = 2.0 * PI * arm / arms + (if (hasEnergy) mid * 1.6 else 0.0)
        val path = Path()
        for (i in 0 until pts) {
            val t = i.toFloat() / (pts - 1)
            val bIdx = (i * bands.size / pts).coerceIn(0, max(0, bands.lastIndex))
            val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.04f
            val a = baseAngle + t * 2.8 * PI
            val r = maxR * (0.10f + t * 0.88f) * (1f + lvl * 0.12f + bass * 0.06f)
            val x = cx + cos(a).toFloat() * r
            val y = cy + sin(a).toFloat() * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, spectrumBandColor(arm.toFloat() / max(1, arms - 1), start, midCol, end), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
    drawCircle(accent.copy(alpha = 0.8f), 5.dp.toPx() + bass * 6.dp.toPx(), Offset(cx, cy))
}

internal fun DrawScope.drawSoundGalaxy(
    bands: FloatArray,
    bass: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val maxR = min(size.width, size.height) * 0.47f
    val stars = if (config.performanceMode) 28 else 56

    drawCircle(
        brush = Brush.radialGradient(listOf(midCol.copy(alpha = 0.25f + bass * 0.28f), end.copy(alpha = 0.08f), Color.Transparent), Offset(cx, cy), maxR),
        radius = maxR,
        center = Offset(cx, cy)
    )
    for (i in 0 until stars) {
        val phi = i * 2.3999632 // Golden angle phyllotaxis
        val bIdx = (i * bands.size / stars).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.06f
        val r = maxR * kotlin.math.sqrt((i + 1).toFloat() / stars) * (0.90f + lvl * 0.16f)
        val p = Offset(cx + cos(phi).toFloat() * r, cy + sin(phi).toFloat() * r)
        drawCircle(lerp(spectrumBandColor(i.toFloat() / stars, start, midCol, end), accent, lvl * 0.6f), 1.4.dp.toPx() + lvl * 2.6.dp.toPx(), p)
    }
}

internal fun DrawScope.drawDnaSpectrum(
    bands: FloatArray,
    bass: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val count = min(24, max(6, bands.size))
    val stepX = size.width / (count - 1).toFloat()
    val midY = size.height / 2f
    val baseAmp = size.height * 0.34f
    val strandA = Path()
    val strandB = Path()

    for (i in 0 until count) {
        val src = i * bands.size / count
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[src] else 0.08f
        val x = i * stepX
        val wave = sin(i * 0.55 + bass * 2.5).toFloat()
        val yA = midY + wave * (baseAmp * (0.45f + lvl * 0.65f))
        val yB = midY - wave * (baseAmp * (0.45f + lvl * 0.65f))

        // Base-pair rung connecting the two strands
        drawLine(
            color = spectrumBandColor(i.toFloat() / max(1, count - 1), start, midCol, end).copy(alpha = 0.55f),
            start = Offset(x, yA),
            end = Offset(x, yB),
            strokeWidth = 2.dp.toPx()
        )
        drawCircle(accent, 3.dp.toPx(), Offset(x, yA))
        drawCircle(midCol, 3.dp.toPx(), Offset(x, yB))
        if (i == 0) {
            strandA.moveTo(x, yA); strandB.moveTo(x, yB)
        } else {
            strandA.lineTo(x, yA); strandB.lineTo(x, yB)
        }
    }
    drawPath(strandA, start, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    drawPath(strandB, end, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
}

internal fun DrawScope.drawKineticShapes(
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
    val count = 7
    val slot = size.width / count
    val midY = size.height / 2f
    val path = Path()
    val cols = listOf(start, midCol, end, accent)

    for (i in 0 until count) {
        val bIdx = (i * bands.size / count).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.08f
        val cx = i * slot + slot / 2f
        val cy = midY + sin(i * 1.1 + bass * 3.0).toFloat() * size.height * 0.16f * (if (hasEnergy) 1f else 0.2f)
        val r = (slot * 0.24f + lvl * slot * 0.28f).coerceAtMost(size.height * 0.36f)
        val sides = 3 + (i % 4)
        val rot = (if (hasEnergy) mid * 2.0 + treble + i * 0.5 else i * 0.4)
        path.reset()
        for (s in 0..sides) {
            val a = rot + 2.0 * PI * s / sides
            val x = cx + cos(a).toFloat() * r
            val y = cy + sin(a).toFloat() * r
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val col = cols[i % cols.size]
        drawPath(path, col.copy(alpha = 0.26f))
        drawPath(path, col, style = Stroke(2.2.dp.toPx()))
    }
}

internal fun DrawScope.drawKineticTypography(
    bands: FloatArray,
    bass: Float,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    // Bold abstract VIDOX geometric letterforms constructed purely from vector paths
    // so they scale smoothly across all screen sizes and pulse cleanly to real FFT energy.
    val glyphCount = 5 // V I D O X
    val slotW = size.width / glyphCount
    val cy = size.height / 2f
    val baseH = size.height * 0.52f
    val strokeW = (slotW * 0.14f).coerceIn(3.dp.toPx(), 10.dp.toPx())
    val cols = listOf(start, midCol, end, accent, start)

    for (g in 0 until glyphCount) {
        val bIdx = (g * bands.size / glyphCount).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.08f
        val scale = 0.72f + lvl * 0.42f + (if (hasEnergy) bass * 0.08f else 0f)
        val h = (baseH * scale).coerceAtMost(size.height * 0.86f)
        val w = (slotW * 0.58f * scale).coerceAtMost(slotW * 0.86f)
        val cx = g * slotW + slotW / 2f
        val col = cols[g]
        val st = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (g) {
            0 -> { // V
                val p = Path().apply { moveTo(cx - w / 2f, cy - h / 2f); lineTo(cx, cy + h / 2f); lineTo(cx + w / 2f, cy - h / 2f) }
                drawPath(p, col, style = st)
            }
            1 -> { // I
                drawLine(col, Offset(cx, cy - h / 2f), Offset(cx, cy + h / 2f), strokeW, StrokeCap.Round)
            }
            2 -> { // D
                val p = Path().apply {
                    moveTo(cx - w / 2f, cy - h / 2f)
                    lineTo(cx - w / 2f, cy + h / 2f)
                    cubicTo(cx + w * 0.65f, cy + h / 2f, cx + w * 0.65f, cy - h / 2f, cx - w / 2f, cy - h / 2f)
                }
                drawPath(p, col, style = st)
            }
            3 -> { // O
                drawOval(col, Offset(cx - w / 2f, cy - h / 2f), Size(w, h), style = st)
            }
            4 -> { // X
                drawLine(col, Offset(cx - w / 2f, cy - h / 2f), Offset(cx + w / 2f, cy + h / 2f), strokeW, StrokeCap.Round)
                drawLine(col, Offset(cx + w / 2f, cy - h / 2f), Offset(cx - w / 2f, cy + h / 2f), strokeW, StrokeCap.Round)
            }
        }
    }
}
