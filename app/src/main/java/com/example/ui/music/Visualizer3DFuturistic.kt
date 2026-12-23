package com.example.ui.music

import androidx.compose.ui.geometry.CornerRadius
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

// ==================== 3D ====================

internal fun DrawScope.drawHologramSpectrum(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = min(28, bands.size)
    val gap = (size.width / count) * 0.22f
    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3f)
    val baselineY = size.height * 0.86f
    val maxH = size.height * 0.78f

    // Holographic projection base ellipse
    drawOval(
        brush = Brush.radialGradient(
            listOf(mid.copy(alpha = 0.28f), Color.Transparent),
            center = Offset(size.width / 2f, baselineY),
            radius = size.width * 0.50f
        ),
        topLeft = Offset(0f, baselineY - 12.dp.toPx()),
        size = Size(size.width, 24.dp.toPx())
    )

    for (i in 0 until count) {
        val x = i * (barW + gap)
        val src = i * bands.size / count
        val lvl = if (hasEnergy) bands[src].coerceIn(0.05f, 1f) else 0.06f
        val h = lvl * maxH
        val topY = baselineY - h
        val col = spectrumBandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        drawRect(
            brush = Brush.verticalGradient(listOf(col.copy(alpha = 0.55f), col.copy(alpha = 0.08f)), topY, baselineY),
            topLeft = Offset(x, topY),
            size = Size(barW, h)
        )
        drawRect(
            color = lerp(col, accent, 0.45f).copy(alpha = 0.85f),
            topLeft = Offset(x, topY),
            size = Size(barW, h),
            style = Stroke(width = 1.dp.toPx())
        )
        if (hasEnergy && src < peaks.size && peaks[src] > 0.1f) {
            val py = baselineY - peaks[src] * maxH
            drawLine(accent, Offset(x, py), Offset(x + barW, py), 2.dp.toPx())
        }
    }

    // Subtle horizontal CRT/hologram scanlines
    if (!config.performanceMode) {
        val step = 6.dp.toPx()
        var y = 0f
        while (y < baselineY) {
            drawLine(Color.White.copy(alpha = 0.04f), Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
    }
}

internal fun DrawScope.drawAudioLandscape3D(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    if (bands.size < 4) return
    val rows = if (config.performanceMode) 4 else 7
    val cols = min(22, bands.size)
    val horizonY = size.height * 0.22f
    val bottomY = size.height * 0.94f

    for (r in 0 until rows) {
        val depth = (r + 1).toFloat() / rows
        val baseY = horizonY + (bottomY - horizonY) * depth
        val rowW = size.width * (0.48f + depth * 0.56f)
        val startX = (size.width - rowW) / 2f
        val stepX = rowW / max(1, cols - 1)
        val path = Path()
        val fill = Path()
        fill.moveTo(startX, baseY)

        for (c in 0 until cols) {
            val src = ((c + r * 2) % bands.size)
            val lvl = if (hasEnergy) bands[src].coerceIn(0f, 1f) else 0.04f
            val h = lvl * size.height * 0.34f * (0.55f + depth * 0.55f) * (1f + bass * 0.12f)
            val x = startX + c * stepX
            val y = baseY - h
            if (c == 0) {
                path.moveTo(x, y)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(startX + rowW, baseY)
        fill.close()
        val col = spectrumBandColor(depth, end, mid, start)
        drawPath(fill, color = Color(0xFF0A0F1A).copy(alpha = 0.65f))
        drawPath(path, color = lerp(col, accent, (1f - depth) * 0.45f), style = Stroke(width = (1.2.dp.toPx() + depth * 0.9.dp.toPx())))
    }
}

internal fun DrawScope.drawFloating3DBars(
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    config: VisualizerRenderConfig,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = min(16, bands.size)
    val slotW = size.width / count
    val barW = (slotW * 0.56f).coerceAtLeast(4.dp.toPx())
    val depthX = (slotW * 0.20f).coerceAtLeast(2.5.dp.toPx())
    val depthY = depthX * 0.55f
    val floorY = size.height * 0.88f
    val maxLift = size.height * 0.56f
    val barThickness = 12.dp.toPx()
    val path = Path()

    for (i in 0 until count) {
        val src = i * bands.size / count
        val lvl = if (hasEnergy) bands[src].coerceIn(0.05f, 1f) else 0.06f
        val x = i * slotW + (slotW - barW - depthX) / 2f
        val lift = lvl * maxLift
        val bottomY = floorY - lift - 8.dp.toPx()
        val topY = (bottomY - barThickness - lvl * 18.dp.toPx()).coerceAtLeast(depthY + 2f)
        val col = spectrumBandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        // Floor shadow
        if (!config.performanceMode) {
            drawOval(
                color = col.copy(alpha = 0.22f * lvl + 0.08f),
                topLeft = Offset(x, floorY - 3.dp.toPx()),
                size = Size(barW + depthX, 6.dp.toPx())
            )
        }
        // Front face
        drawRect(col, Offset(x, topY), Size(barW, bottomY - topY))
        // Top cap
        path.reset()
        path.moveTo(x, topY); path.lineTo(x + depthX, topY - depthY)
        path.lineTo(x + barW + depthX, topY - depthY); path.lineTo(x + barW, topY); path.close()
        drawPath(path, lerp(col, Color.White, 0.35f))
        // Side face
        path.reset()
        path.moveTo(x + barW, topY); path.lineTo(x + barW + depthX, topY - depthY)
        path.lineTo(x + barW + depthX, bottomY - depthY); path.lineTo(x + barW, bottomY); path.close()
        drawPath(path, lerp(col, accent, 0.2f).copy(alpha = 0.6f))
    }
}

internal fun DrawScope.drawCubes3D(
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val cols = min(12, bands.size)
    val maxRows = 6
    val slotW = size.width / cols
    val cubeW = (slotW * 0.56f).coerceAtLeast(5.dp.toPx())
    val depthX = (slotW * 0.20f).coerceAtLeast(2.5.dp.toPx())
    val depthY = depthX * 0.52f
    val cubeH = ((size.height * 0.72f) / maxRows).coerceAtLeast(6.dp.toPx())
    val gap = 3.dp.toPx()
    val baseY = size.height * 0.90f
    val path = Path()

    for (c in 0 until cols) {
        val src = c * bands.size / cols
        val lvl = if (hasEnergy) bands[src].coerceIn(0.05f, 1f) else 0.08f
        val stack = max(1, (lvl * maxRows).toInt())
        val x = c * slotW + (slotW - cubeW - depthX) / 2f
        val baseCol = spectrumBandColor(c.toFloat() / max(1, cols - 1), start, mid, end)

        for (r in 0 until stack) {
            val yBottom = baseY - r * (cubeH + gap)
            val yTop = yBottom - cubeH
            val col = lerp(baseCol, accent, r.toFloat() / max(1, maxRows) * 0.55f)
            // Front
            drawRect(col, Offset(x, yTop), Size(cubeW, cubeH))
            // Top
            path.reset()
            path.moveTo(x, yTop); path.lineTo(x + depthX, yTop - depthY)
            path.lineTo(x + cubeW + depthX, yTop - depthY); path.lineTo(x + cubeW, yTop); path.close()
            drawPath(path, lerp(col, Color.White, 0.4f))
            // Right
            path.reset()
            path.moveTo(x + cubeW, yTop); path.lineTo(x + cubeW + depthX, yTop - depthY)
            path.lineTo(x + cubeW + depthX, yBottom - depthY); path.lineTo(x + cubeW, yBottom); path.close()
            drawPath(path, lerp(col, Color.Black, 0.4f))
        }
    }
}

internal fun DrawScope.drawLaserGrid(
    bands: FloatArray,
    bass: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val horizonY = size.height * 0.46f
    val cx = size.width / 2f

    // Glowing sun/core horizon bar
    drawLine(
        brush = Brush.horizontalGradient(listOf(start, accent, end)),
        start = Offset(0f, horizonY),
        end = Offset(size.width, horizonY),
        strokeWidth = 2.5.dp.toPx()
    )

    // Perspective vertical laser rails
    val rays = 10
    for (i in -rays..rays) {
        val bx = cx + i * (size.width * 0.14f)
        drawLine(
            color = mid.copy(alpha = 0.45f),
            start = Offset(cx, horizonY),
            end = Offset(bx, size.height),
            strokeWidth = 1.2.dp.toPx()
        )
    }
    // Perspective horizontal depth lines pulsing with bass
    for (r in 1..6) {
        val t = (r / 6f)
        val y = horizonY + (size.height - horizonY) * (t * t) * (1f + (if (hasEnergy) bass * 0.08f else 0f))
        drawLine(end.copy(alpha = 0.25f + t * 0.55f), Offset(0f, y), Offset(size.width, y), 1.4.dp.toPx())
    }

    // Frequency skyline standing along the horizon
    if (bands.isNotEmpty()) {
        val step = size.width / max(1, bands.size - 1)
        val skyline = Path()
        skyline.moveTo(0f, horizonY)
        for (i in bands.indices) {
            val lvl = if (hasEnergy) bands[i] else 0.04f
            skyline.lineTo(i * step, horizonY - lvl * horizonY * 0.85f)
        }
        skyline.lineTo(size.width, horizonY)
        skyline.close()
        drawPath(skyline, brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.55f), start.copy(alpha = 0.10f)), 0f, horizonY))
        drawPath(skyline, brush = Brush.horizontalGradient(listOf(start, mid, accent)), style = Stroke(2.dp.toPx()))
    }
}

internal fun DrawScope.drawCyberTunnel(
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
    val maxR = min(size.width, size.height) * 0.54f
    val sides = 8
    val rings = if (config.performanceMode) 5 else 8

    // Radial corridor spokes
    for (s in 0 until sides) {
        val angle = 2.0 * PI * s / sides + PI / 8.0
        drawLine(
            color = midCol.copy(alpha = 0.35f),
            start = Offset(cx, cy),
            end = Offset(cx + cos(angle).toFloat() * maxR * 1.4f, cy + sin(angle).toFloat() * maxR * 1.4f),
            strokeWidth = 1.2.dp.toPx()
        )
    }

    for (r in 1..rings) {
        val frac = r.toFloat() / rings
        val bIdx = ((r - 1) * bands.size / rings).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.04f
        val rad = maxR * (frac * frac) * (1f + bass * 0.14f + lvl * 0.10f)
        val path = Path()
        for (s in 0..sides) {
            val angle = 2.0 * PI * s / sides + PI / 8.0 + (if (hasEnergy) mid * 0.15 else 0.0)
            val x = cx + cos(angle).toFloat() * rad
            val y = cy + sin(angle).toFloat() * rad
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, lerp(spectrumBandColor(frac, start, midCol, end), accent, lvl * 0.5f), style = Stroke(1.6.dp.toPx() + frac * 1.8.dp.toPx()))
    }
}

internal fun DrawScope.drawInfinityTunnel(
    bands: FloatArray,
    bass: Float,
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
    val rings = if (config.performanceMode) 6 else 11
    for (r in rings downTo 1) {
        val frac = r.toFloat() / rings
        val bIdx = ((r - 1) * bands.size / rings).coerceIn(0, max(0, bands.lastIndex))
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[bIdx] else 0.04f
        val rw = size.width * (0.12f + frac * 0.86f) * (1f + lvl * 0.08f)
        val rh = size.height * (0.14f + frac * 0.82f) * (1f + bass * 0.09f)
        val col = lerp(spectrumBandColor(1f - frac, start, midCol, end), accent, treble * 0.35f)
        drawRoundRect(
            color = col.copy(alpha = (0.20f + frac * 0.72f).coerceIn(0f, 1f)),
            topLeft = Offset(cx - rw / 2f, cy - rh / 2f),
            size = Size(rw, rh),
            cornerRadius = CornerRadius(min(rw, rh) * 0.42f),
            style = Stroke(width = (1.5.dp.toPx() + lvl * 3.dp.toPx()))
        )
    }
}

// ==================== FUTURISTIC & TECH ====================

internal fun DrawScope.drawDigitalMatrix(
    bands: FloatArray,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val cols = min(24, bands.size)
    val rows = 10
    val cellW = size.width / cols
    val cellH = size.height / rows
    val pad = 2.dp.toPx()

    for (c in 0 until cols) {
        val src = c * bands.size / cols
        val lvl = if (hasEnergy) bands[src].coerceIn(0.05f, 1f) else 0.05f
        val activeCount = max(1, (lvl * rows).toInt())
        val baseCol = spectrumBandColor(c.toFloat() / max(1, cols - 1), start, midCol, end)
        for (r in 0 until activeCount) {
            val y = r * cellH
            val isHead = r == activeCount - 1
            drawRoundRect(
                color = if (isHead) Color.White.copy(alpha = 0.90f) else lerp(baseCol, accent, r.toFloat() / rows).copy(alpha = 0.30f + 0.65f * (r + 1).toFloat() / activeCount),
                topLeft = Offset(c * cellW + pad, y + pad),
                size = Size((cellW - pad * 2f).coerceAtLeast(2f), (cellH - pad * 2f).coerceAtLeast(2f)),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}

internal fun DrawScope.drawCrystalSpectrum(
    bands: FloatArray,
    start: Color,
    midCol: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = min(14, bands.size)
    val step = size.width / count
    val baseY = size.height * 0.92f
    val maxH = size.height * 0.84f
    val shard = Path()

    for (i in 0 until count) {
        val src = i * bands.size / count
        val lvl = if (hasEnergy) bands[src].coerceIn(0.06f, 1f) else 0.08f
        val h = lvl * maxH
        val cx = i * step + step / 2f
        val hw = step * 0.42f
        val topY = baseY - h
        val col = spectrumBandColor(i.toFloat() / max(1, count - 1), start, midCol, end)

        // Left facet
        shard.reset()
        shard.moveTo(cx, topY); shard.lineTo(cx - hw, baseY - h * 0.25f); shard.lineTo(cx, baseY); shard.close()
        drawPath(shard, brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.65f), col.copy(alpha = 0.72f)), topY, baseY))
        // Right facet
        shard.reset()
        shard.moveTo(cx, topY); shard.lineTo(cx + hw, baseY - h * 0.25f); shard.lineTo(cx, baseY); shard.close()
        drawPath(shard, brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.72f), col.copy(alpha = 0.35f)), topY, baseY))
        // Outline
        shard.reset()
        shard.moveTo(cx, topY); shard.lineTo(cx + hw, baseY - h * 0.25f); shard.lineTo(cx, baseY); shard.lineTo(cx - hw, baseY - h * 0.25f); shard.close()
        drawPath(shard, Color.White.copy(alpha = 0.45f), style = Stroke(1.dp.toPx()))
    }
}

internal fun DrawScope.drawSpectrumHud(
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
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = min(size.width, size.height) * 0.42f

    // Bass / Mid / Treble concentric gauge arcs
    val gauges = listOf(
        Triple(r, if (hasEnergy) bass else 0.08f, start),
        Triple(r * 0.78f, if (hasEnergy) mid else 0.06f, midCol),
        Triple(r * 0.56f, if (hasEnergy) treble else 0.05f, end)
    )
    gauges.forEach { (rad, valNorm, col) ->
        drawCircle(col.copy(alpha = 0.14f), rad, Offset(cx, cy), style = Stroke(5.dp.toPx()))
        drawArc(
            color = col,
            startAngle = 135f,
            sweepAngle = 270f * valNorm.coerceIn(0.04f, 1f),
            useCenter = false,
            topLeft = Offset(cx - rad, cy - rad),
            size = Size(rad * 2f, rad * 2f),
            style = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
        )
    }

    // Left & right frequency ladder bars
    val barCount = 8
    val stepY = (size.height * 0.76f) / barCount
    val startY = size.height * 0.12f
    for (i in 0 until barCount) {
        val lvl = if (hasEnergy && bands.isNotEmpty()) bands[(i * bands.size / barCount).coerceIn(0, bands.lastIndex)] else 0.06f
        val barW = size.width * 0.18f * lvl
        val y = startY + i * stepY
        val col = if (i < 3) accent else midCol
        drawLine(col, Offset(8.dp.toPx(), y), Offset(8.dp.toPx() + barW, y), 3.dp.toPx(), StrokeCap.Round)
        drawLine(col, Offset(size.width - 8.dp.toPx(), y), Offset(size.width - 8.dp.toPx() - barW, y), 3.dp.toPx(), StrokeCap.Round)
    }
}
