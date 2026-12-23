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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal fun DrawScope.drawNeonSpectrum(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = bands.size
    val gap = (size.width / count) * 0.28f
    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.5f)
    val baselineY = size.height * 0.80f
    val maxH = size.height * 0.72f
    val radius = CornerRadius(barW / 2f, barW / 2f)

    // Glowing floor horizon
    drawLine(
        brush = Brush.horizontalGradient(listOf(start, mid, end, accent)),
        start = Offset(0f, baselineY + 1.dp.toPx()),
        end = Offset(size.width, baselineY + 1.dp.toPx()),
        strokeWidth = 3.dp.toPx(),
        alpha = 0.28f
    )
    drawLine(
        brush = Brush.horizontalGradient(listOf(start, mid, end, accent)),
        start = Offset(0f, baselineY + 1.dp.toPx()),
        end = Offset(size.width, baselineY + 1.dp.toPx()),
        strokeWidth = 1.dp.toPx()
    )

    val peakLine = Path()
    for (i in 0 until count) {
        val x = i * (barW + gap)
        val cx = x + barW / 2f
        val level = if (hasEnergy) bands[i].coerceIn(0.04f, 1f) else 0.05f
        val h = (level * maxH).coerceAtLeast(4.dp.toPx())
        val topY = baselineY - h
        val col = bandColorHelper(i.toFloat() / max(1, count - 1), start, mid, end)

        // Wide outer neon bloom
        drawRoundRect(
            color = col.copy(alpha = 0.16f + level * 0.18f),
            topLeft = Offset(x - 3.dp.toPx(), (topY - 3.dp.toPx()).coerceAtLeast(0f)),
            size = Size(barW + 6.dp.toPx(), (h + 4.dp.toPx()).coerceAtMost(maxH + 4.dp.toPx())),
            cornerRadius = radius
        )
        // Bright neon tube core
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.90f), lerp(col, accent, 0.45f), col),
                startY = topY,
                endY = baselineY
            ),
            topLeft = Offset(x, topY),
            size = Size(barW, h),
            cornerRadius = radius
        )
        // Floor reflection
        val maxRefl = (size.height - baselineY - 3.dp.toPx()).coerceAtLeast(4f)
        val reflH = (h * 0.28f).coerceAtMost(maxRefl).coerceAtLeast(2f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(col.copy(alpha = 0.40f), Color.Transparent),
                startY = baselineY + 2.dp.toPx(),
                endY = baselineY + 2.dp.toPx() + reflH
            ),
            topLeft = Offset(x, baselineY + 2.dp.toPx()),
            size = Size(barW, reflH),
            cornerRadius = radius
        )

        val pVal = if (hasEnergy && i < peaks.size) peaks[i].coerceIn(0f, 1f) else 0.06f
        val py = (baselineY - pVal * maxH - 4.dp.toPx()).coerceAtLeast(2.dp.toPx())
        if (i == 0) peakLine.moveTo(cx, py) else peakLine.lineTo(cx, py)
    }

    if (hasEnergy) {
        drawPath(
            path = peakLine,
            brush = Brush.horizontalGradient(listOf(start, mid, accent)),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            alpha = 0.85f
        )
    }
}

internal fun DrawScope.drawEqualizer3D(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    // Use up to 20 wider columns so 3D isometric side/top faces read crisply.
    val step = max(1, bands.size / 18)
    val count = max(1, bands.size / step)
    val slotW = size.width / count
    val depthX = (slotW * 0.26f).coerceIn(3.dp.toPx(), 10.dp.toPx())
    val depthY = (depthX * 0.58f).coerceIn(2.dp.toPx(), 7.dp.toPx())
    val barW = (slotW * 0.60f).coerceAtLeast(4.dp.toPx())
    val baselineY = size.height * 0.86f
    val maxH = (size.height - depthY) * 0.78f

    // Subtle perspective floor lines
    for (g in 0..2) {
        val gy = baselineY + g * (size.height - baselineY) * 0.42f
        drawLine(
            color = mid.copy(alpha = 0.16f - g * 0.04f),
            start = Offset(0f, gy),
            end = Offset(size.width, gy),
            strokeWidth = 1.dp.toPx()
        )
    }

    val topPath = Path()
    val sidePath = Path()
    for (i in 0 until count) {
        val srcIdx = min(bands.lastIndex, i * step)
        var level = if (hasEnergy) bands[srcIdx] else 0.06f
        if (step > 1 && hasEnergy) {
            var sum = 0f
            var c = 0
            for (k in srcIdx until min(bands.size, srcIdx + step)) {
                sum += bands[k]
                c++
            }
            if (c > 0) level = sum / c
        }
        level = level.coerceIn(0.05f, 1f)
        val x = i * slotW + (slotW - barW - depthX) / 2f
        val barH = (level * maxH).coerceAtLeast(5.dp.toPx())
        val topY = baselineY - barH
        val baseCol = bandColorHelper(i.toFloat() / max(1, count - 1), start, mid, end)

        // Front face
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(lerp(baseCol, accent, 0.25f), baseCol.copy(alpha = 0.72f)),
                startY = topY,
                endY = baselineY
            ),
            topLeft = Offset(x, topY),
            size = Size(barW, barH)
        )

        // Top isometric cap
        topPath.reset()
        topPath.moveTo(x, topY)
        topPath.lineTo(x + depthX, topY - depthY)
        topPath.lineTo(x + barW + depthX, topY - depthY)
        topPath.lineTo(x + barW, topY)
        topPath.close()
        drawPath(path = topPath, color = lerp(baseCol, Color.White, 0.35f))

        // Right shaded side face
        sidePath.reset()
        sidePath.moveTo(x + barW, topY)
        sidePath.lineTo(x + barW + depthX, topY - depthY)
        sidePath.lineTo(x + barW + depthX, baselineY - depthY)
        sidePath.lineTo(x + barW, baselineY)
        sidePath.close()
        drawPath(path = sidePath, color = lerp(baseCol, Color.Black, 0.42f))

        // Peak floating plate
        val peakVal = if (hasEnergy && srcIdx < peaks.size) peaks[srcIdx] else 0f
        if (peakVal > level + 0.08f) {
            val py = (baselineY - peakVal * maxH).coerceAtLeast(depthY + 2f)
            topPath.reset()
            topPath.moveTo(x, py)
            topPath.lineTo(x + depthX, py - depthY)
            topPath.lineTo(x + barW + depthX, py - depthY)
            topPath.lineTo(x + barW, py)
            topPath.close()
            drawPath(path = topPath, color = accent.copy(alpha = 0.85f))
        }
    }
}

internal fun DrawScope.drawCircularWave(
    bands: FloatArray,
    waveform: FloatArray,
    bassEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.46f
    val baseR = maxR * (0.56f + bassEnergy * 0.09f)
    val samples = max(24, bands.size)
    val outerPath = Path()
    val innerPath = Path()

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(mid.copy(alpha = 0.24f * bassEnergy + 0.05f), Color.Transparent),
            center = center,
            radius = maxR
        ),
        radius = maxR,
        center = center
    )

    for (i in 0..samples) {
        val idx = i % samples
        val angle = (2.0 * PI * idx / samples) - PI / 2.0
        val bIdx = (idx * bands.size / samples).coerceIn(0, max(0, bands.lastIndex))
        val wIdx = (idx * waveform.size / samples).coerceIn(0, max(0, waveform.lastIndex))
        val band = if (hasEnergy && bands.isNotEmpty()) bands[bIdx].coerceIn(0f, 1f) else 0.04f
        val wave = if (hasEnergy && waveform.isNotEmpty()) waveform[wIdx] else 0f

        val rOut = baseR + band * (maxR - baseR) * 0.92f + wave * 6.dp.toPx()
        val rIn = (baseR - band * baseR * 0.28f - kotlin.math.abs(wave) * 4.dp.toPx()).coerceAtLeast(baseR * 0.35f)
        val ox = center.x + cos(angle).toFloat() * rOut
        val oy = center.y + sin(angle).toFloat() * rOut
        val ix = center.x + cos(angle).toFloat() * rIn
        val iy = center.y + sin(angle).toFloat() * rIn

        if (i == 0) {
            outerPath.moveTo(ox, oy)
            innerPath.moveTo(ix, iy)
        } else {
            outerPath.lineTo(ox, oy)
            innerPath.lineTo(ix, iy)
        }
    }
    outerPath.close()
    innerPath.close()

    drawPath(
        path = outerPath,
        brush = Brush.sweepGradient(listOf(start, mid, end, accent, start), center = center),
        style = Stroke(width = 5.dp.toPx(), join = StrokeJoin.Round),
        alpha = 0.25f
    )
    drawPath(
        path = outerPath,
        brush = Brush.sweepGradient(listOf(start, mid, end, accent, start), center = center),
        style = Stroke(width = 2.4.dp.toPx(), join = StrokeJoin.Round)
    )
    drawPath(
        path = innerPath,
        brush = Brush.sweepGradient(listOf(accent, end, mid, start, accent), center = center),
        style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round),
        alpha = 0.78f
    )
}

internal fun DrawScope.drawDualSpectrum(
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val halfCount = max(1, bands.size / 2)
    val gap = (size.width / (halfCount * 2)) * 0.24f
    val barW = ((size.width - gap * (halfCount * 2 - 1)) / (halfCount * 2)).coerceAtLeast(2.dp.toPx())
    val midY = size.height / 2f
    val maxHalf = size.height * 0.45f
    val centerX = size.width / 2f
    val radius = CornerRadius(barW / 2f, barW / 2f)

    // Luminous center divider
    drawLine(
        brush = Brush.horizontalGradient(listOf(end.copy(alpha = 0.25f), accent, end.copy(alpha = 0.25f))),
        start = Offset(0f, midY),
        end = Offset(size.width, midY),
        strokeWidth = 1.2.dp.toPx()
    )

    for (i in 0 until halfCount) {
        val level = if (hasEnergy) bands[min(bands.lastIndex, i * 2)].coerceIn(0.05f, 1f) else 0.06f
        val barH = (level * maxHalf).coerceAtLeast(3.dp.toPx())
        val offsetX = i * (barW + gap) + gap / 2f
        val col = bandColorHelper(i.toFloat() / max(1, halfCount - 1), start, mid, end)

        val rightX = centerX + offsetX
        val leftX = centerX - offsetX - barW

        // Top & bottom mirrored right side
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(accent, col), startY = midY - barH, endY = midY),
            topLeft = Offset(rightX, midY - barH),
            size = Size(barW, barH),
            cornerRadius = radius
        )
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(col, end.copy(alpha = 0.35f)), startY = midY, endY = midY + barH),
            topLeft = Offset(rightX, midY),
            size = Size(barW, barH),
            cornerRadius = radius
        )
        // Top & bottom mirrored left side
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(accent, col), startY = midY - barH, endY = midY),
            topLeft = Offset(leftX, midY - barH),
            size = Size(barW, barH),
            cornerRadius = radius
        )
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(col, end.copy(alpha = 0.35f)), startY = midY, endY = midY + barH),
            topLeft = Offset(leftX, midY),
            size = Size(barW, barH),
            cornerRadius = radius
        )
    }
}

internal fun DrawScope.drawMountainSpectrum(
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.size < 4) return
    val baseY = size.height * 0.94f
    val maxH = size.height * 0.80f
    val step = size.width / max(1, bands.size - 1).toFloat()

    // Draw 3 overlapping mountain ridges shifted slightly for depth
    val layerSpecs = listOf(
        Triple(0.95f, end.copy(alpha = 0.34f), 2),
        Triple(0.76f, mid.copy(alpha = 0.48f), 1),
        Triple(0.58f, start.copy(alpha = 0.65f), 0)
    )
    for ((scale, fillCol, shift) in layerSpecs) {
        val fillPath = Path()
        val crestPath = Path()
        fillPath.moveTo(0f, baseY)
        for (i in bands.indices) {
            val src = (i + shift) % bands.size
            val x = i * step
            val lvl = if (hasEnergy) bands[src].coerceIn(0.03f, 1f) else 0.06f
            val y = baseY - (lvl * maxH * scale)
            if (i == 0) {
                fillPath.lineTo(x, y)
                crestPath.moveTo(x, y)
            } else {
                val px = (i - 1) * step
                val prevSrc = (i - 1 + shift) % bands.size
                val prevLvl = if (hasEnergy) bands[prevSrc].coerceIn(0.03f, 1f) else 0.06f
                val py = baseY - (prevLvl * maxH * scale)
                val cx = (px + x) / 2f
                fillPath.cubicTo(cx, py, cx, y, x, y)
                crestPath.cubicTo(cx, py, cx, y, x, y)
            }
        }
        fillPath.lineTo(size.width, baseY)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(fillCol, fillCol.copy(alpha = 0.05f)),
                startY = baseY - maxH * scale,
                endY = baseY
            )
        )
        drawPath(
            path = crestPath,
            color = lerp(fillCol.copy(alpha = 1f), accent, 0.38f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

internal fun DrawScope.drawParticleSpectrum(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = bands.size
    val step = size.width / count
    val baselineY = size.height * 0.88f
    val maxH = size.height * 0.78f

    for (i in 0 until count) {
        val cx = i * step + step / 2f
        val lvl = if (hasEnergy) bands[i].coerceIn(0.03f, 1f) else 0.05f
        val col = bandColorHelper(i.toFloat() / max(1, count - 1), start, mid, end)
        val dotCount = if (hasEnergy) (1 + (lvl * 7f).toInt()) else 1

        for (d in 0 until dotCount) {
            val frac = d.toFloat() / 7f
            val y = baselineY - (frac * maxH)
            val dotR = (2.dp.toPx() + lvl * 2.4.dp.toPx()) * (1f - frac * 0.30f)
            val dotCol = lerp(col, accent, frac * 0.75f)
            drawCircle(
                color = dotCol.copy(alpha = 0.24f),
                radius = dotR * 2.1f,
                center = Offset(cx, y)
            )
            drawCircle(
                color = dotCol,
                radius = dotR,
                center = Offset(cx, y)
            )
        }

        // Peak floating spark driven strictly by FFT peak hold
        val peakVal = if (hasEnergy && i < peaks.size) peaks[i].coerceIn(0f, 1f) else 0f
        if (peakVal > 0.14f) {
            val py = (baselineY - peakVal * maxH - 4.dp.toPx()).coerceAtLeast(3.dp.toPx())
            drawCircle(
                color = accent,
                radius = 2.6.dp.toPx(),
                center = Offset(cx, py)
            )
        }
    }
}

internal fun DrawScope.drawTunnelSpectrum(
    bands: FloatArray,
    bassEnergy: Float,
    midEnergy: Float,
    trebleEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxW = size.width * 0.94f
    val maxH = size.height * 0.92f
    val ringCount = 9
    val energyPulse = if (hasEnergy) (bassEnergy * 0.16f + midEnergy * 0.10f) else 0f

    for (r in ringCount downTo 1) {
        val baseFrac = r.toFloat() / ringCount.toFloat()
        val bandIdx = ((r - 1) * bands.size / ringCount).coerceIn(0, max(0, bands.lastIndex))
        val bandBoost = if (hasEnergy && bands.isNotEmpty()) bands[bandIdx] * 0.12f else 0f
        val scale = (baseFrac + energyPulse * (1f - baseFrac * 0.45f) + bandBoost).coerceIn(0.10f, 1.0f)
        val rw = maxW * scale
        val rh = maxH * scale
        val col = bandColorHelper(1f - baseFrac, start, mid, end)
        val cornerR = min(rw, rh) * (0.18f + (1f - baseFrac) * 0.25f)

        drawRoundRect(
            color = lerp(col, accent, trebleEnergy * 0.45f).copy(alpha = (1f - baseFrac * 0.55f).coerceIn(0.22f, 0.95f)),
            topLeft = Offset(center.x - rw / 2f, center.y - rh / 2f),
            size = Size(rw, rh),
            cornerRadius = CornerRadius(cornerR, cornerR),
            style = Stroke(width = (1.6.dp.toPx() + (if (hasEnergy) bandBoost * 18.dp.toPx() else 0f)).coerceAtMost(4.5.dp.toPx()))
        )
    }

    // Center core glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.25f + bassEnergy * 0.55f), mid.copy(alpha = 0.12f), Color.Transparent),
            center = center,
            radius = min(maxW, maxH) * 0.22f
        ),
        radius = min(maxW, maxH) * 0.22f,
        center = center
    )
}

internal fun DrawScope.drawSmoothWave(
    waveform: FloatArray,
    bands: FloatArray,
    bassEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val midY = size.height / 2f
    val amp = size.height * 0.40f
    val count = max(16, waveform.size)
    val stepX = size.width / (count - 1).toFloat()

    // Draw 2 harmonic smooth curves blended from real PCM waveform + real FFT band envelope
    for (layer in 0..1) {
        val sign = if (layer == 0) 1f else -0.78f
        val path = Path()
        val fill = Path()
        fill.moveTo(0f, midY)
        for (i in 0 until count) {
            val x = i * stepX
            val wVal = if (hasEnergy && waveform.isNotEmpty()) waveform[min(waveform.lastIndex, i)] else 0f
            val bIdx = (i * bands.size / count).coerceIn(0, max(0, bands.lastIndex))
            val env = if (hasEnergy && bands.isNotEmpty()) (0.35f + bands[bIdx] * 0.85f) else 0.08f
            val y = midY - wVal * amp * env * sign
            if (i == 0) {
                path.moveTo(x, y)
                fill.lineTo(x, y)
            } else {
                val px = (i - 1) * stepX
                val pw = if (hasEnergy && waveform.isNotEmpty()) waveform[min(waveform.lastIndex, i - 1)] else 0f
                val pbIdx = ((i - 1) * bands.size / count).coerceIn(0, max(0, bands.lastIndex))
                val pEnv = if (hasEnergy && bands.isNotEmpty()) (0.35f + bands[pbIdx] * 0.85f) else 0.08f
                val py = midY - pw * amp * pEnv * sign
                val cx = (px + x) / 2f
                path.cubicTo(cx, py, cx, y, x, y)
                fill.cubicTo(cx, py, cx, y, x, y)
            }
        }
        fill.lineTo(size.width, midY)
        fill.close()

        val brush = Brush.horizontalGradient(
            if (layer == 0) listOf(start, mid, end) else listOf(accent, mid.copy(alpha = 0.7f), start)
        )
        drawPath(path = fill, brush = brush, alpha = if (layer == 0) 0.22f else 0.14f)
        drawPath(
            path = path,
            brush = brush,
            style = Stroke(
                width = if (layer == 0) (2.6.dp.toPx() + bassEnergy * 1.4.dp.toPx()) else 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            ),
            alpha = if (layer == 0) 1f else 0.76f
        )
    }
}

internal fun DrawScope.drawFireSpectrum(
    bands: FloatArray,
    peaks: FloatArray,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = bands.size
    val gap = (size.width / count) * 0.18f
    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3f)
    val baselineY = size.height * 0.90f
    val maxH = size.height * 0.84f

    val deepRed = Color(0xFFB71C1C)
    val emberOrange = Color(0xFFFF5722)
    val flameAmber = Color(0xFFFFAB00)
    val brightYellow = Color(0xFFFFF59D)

    val flamePath = Path()
    for (i in 0 until count) {
        val x = i * (barW + gap)
        val cx = x + barW / 2f
        val lvl = if (hasEnergy) bands[i].coerceIn(0.05f, 1f) else 0.06f
        val h = (lvl * maxH).coerceAtLeast(5.dp.toPx())
        val topY = baselineY - h

        // Tapered flame tongue polygon
        flamePath.reset()
        flamePath.moveTo(x, baselineY)
        flamePath.quadraticTo(x, topY + h * 0.35f, cx, topY)
        flamePath.quadraticTo(x + barW, topY + h * 0.35f, x + barW, baselineY)
        flamePath.close()

        drawPath(
            path = flamePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    if (lvl > 0.65f) brightYellow else flameAmber,
                    flameAmber,
                    emberOrange,
                    deepRed
                ),
                startY = topY,
                endY = baselineY
            )
        )

        // Glowing ember spark above peak
        val peakVal = if (hasEnergy && i < peaks.size) peaks[i] else 0f
        if (peakVal > 0.18f) {
            val py = (baselineY - peakVal * maxH - 4.dp.toPx()).coerceAtLeast(2.dp.toPx())
            drawCircle(
                color = brightYellow.copy(alpha = 0.85f),
                radius = (barW * 0.24f).coerceIn(1.8.dp.toPx(), 4.dp.toPx()),
                center = Offset(cx, py)
            )
        }
    }

    // Glowing coal bed line
    drawLine(
        brush = Brush.horizontalGradient(listOf(deepRed, emberOrange, flameAmber, emberOrange, deepRed)),
        start = Offset(0f, baselineY + 1.dp.toPx()),
        end = Offset(size.width, baselineY + 1.dp.toPx()),
        strokeWidth = 2.5.dp.toPx()
    )
}

internal fun DrawScope.drawPulseSpectrum(
    bands: FloatArray,
    bassEnergy: Float,
    midEnergy: Float,
    trebleEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxR = min(size.width, size.height) * 0.48f
    val coreR = maxR * (0.24f + (if (hasEnergy) bassEnergy * 0.24f else 0.02f))

    // Concentric beat-synced pulse rings driven by real bass, mid, treble energies
    val ring1R = (coreR + maxR * 0.18f + (if (hasEnergy) midEnergy * maxR * 0.16f else 0f)).coerceAtMost(maxR * 0.90f)
    val ring2R = (coreR + maxR * 0.34f + (if (hasEnergy) trebleEnergy * maxR * 0.20f else 0f)).coerceAtMost(maxR)

    drawCircle(
        color = end.copy(alpha = 0.18f + trebleEnergy * 0.35f),
        radius = ring2R,
        center = center,
        style = Stroke(width = 2.dp.toPx())
    )
    drawCircle(
        color = mid.copy(alpha = 0.28f + midEnergy * 0.42f),
        radius = ring1R,
        center = center,
        style = Stroke(width = 2.6.dp.toPx())
    )

    // Subtle radial frequency ticks between ring1 & ring2
    if (bands.isNotEmpty()) {
        val ticks = min(32, bands.size)
        for (i in 0 until ticks) {
            val rad = (2.0 * PI * i / ticks) - PI / 2.0
            val lvl = if (hasEnergy) bands[i * bands.size / ticks].coerceIn(0.05f, 1f) else 0.04f
            val r0 = coreR + 6.dp.toPx()
            val r1 = r0 + lvl * (maxR - r0) * 0.85f
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            drawLine(
                color = bandColorHelper(i.toFloat() / max(1, ticks - 1), start, mid, end),
                start = Offset(center.x + c * r0, center.y + s * r0),
                end = Offset(center.x + c * r1, center.y + s * r1),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                alpha = 0.85f
            )
        }
    }

    // Core bass orb
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.72f), accent.copy(alpha = 0.85f), start.copy(alpha = 0.45f), Color.Transparent),
            center = center,
            radius = coreR * 1.45f
        ),
        radius = coreR * 1.45f,
        center = center
    )
}

internal fun DrawScope.drawLedMatrix(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val cols = min(28, bands.size)
    val rows = 12
    val cellW = size.width / cols
    val cellH = (size.height * 0.90f) / rows
    val radius = (min(cellW, cellH) * 0.34f).coerceAtLeast(1.8.dp.toPx())
    val baseY = size.height * 0.94f

    for (c in 0 until cols) {
        val srcIdx = (c * bands.size / cols).coerceIn(0, bands.lastIndex)
        val lvl = if (hasEnergy) bands[srcIdx].coerceIn(0f, 1f) else 0.04f
        val litRows = if (hasEnergy) max(1, (lvl * rows).toInt()) else 1
        val peakRow = if (hasEnergy && srcIdx < peaks.size) ((peaks[srcIdx] * rows).toInt() - 1).coerceIn(0, rows - 1) else -1
        val cx = c * cellW + cellW / 2f
        val colBase = bandColorHelper(c.toFloat() / max(1, cols - 1), start, mid, end)

        for (r in 0 until rows) {
            val cy = baseY - r * cellH - cellH / 2f
            val isLit = r < litRows
            val isPeak = r == peakRow && peakRow >= litRows
            val dotColor = when {
                isPeak -> accent
                isLit -> lerp(colBase, accent, (r.toFloat() / rows) * 0.6f)
                else -> colBase.copy(alpha = 0.09f)
            }
            drawCircle(color = dotColor, radius = radius, center = Offset(cx, cy))
        }
    }
}

internal fun DrawScope.drawAuroraRibbon(
    bands: FloatArray,
    bassEnergy: Float,
    midEnergy: Float,
    trebleEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.size < 4) return
    val midY = size.height * 0.56f
    val maxAmp = size.height * 0.38f
    val stepX = size.width / max(1, bands.size - 1).toFloat()

    val ribbons = listOf(
        Triple(start, 0.35f + bassEnergy * 0.75f, -0.10f),
        Triple(mid, 0.30f + midEnergy * 0.75f, 0.0f),
        Triple(end, 0.28f + trebleEnergy * 0.75f, 0.12f)
    )
    for ((color, energyScale, yShift) in ribbons) {
        val topPath = Path()
        val bottomPath = Path()
        val baseOffsetY = midY + size.height * yShift

        for (i in bands.indices) {
            val x = i * stepX
            val lvl = if (hasEnergy) bands[i].coerceIn(0.04f, 1f) else 0.06f
            val offset = lvl * maxAmp * energyScale
            if (i == 0) {
                topPath.moveTo(x, baseOffsetY - offset)
                bottomPath.moveTo(x, baseOffsetY + offset * 0.42f)
            } else {
                val px = (i - 1) * stepX
                val plvl = if (hasEnergy) bands[i - 1].coerceIn(0.04f, 1f) else 0.06f
                val pOffset = plvl * maxAmp * energyScale
                val cx = (px + x) / 2f
                topPath.cubicTo(cx, baseOffsetY - pOffset, cx, baseOffsetY - offset, x, baseOffsetY - offset)
                bottomPath.cubicTo(cx, baseOffsetY + pOffset * 0.42f, cx, baseOffsetY + offset * 0.42f, x, baseOffsetY + offset * 0.42f)
            }
        }
        drawPath(
            path = topPath,
            brush = Brush.horizontalGradient(listOf(color, lerp(color, accent, 0.45f), color)),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            alpha = 0.22f
        )
        drawPath(
            path = topPath,
            brush = Brush.horizontalGradient(listOf(color, lerp(color, accent, 0.45f), color)),
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = bottomPath,
            color = color.copy(alpha = 0.35f),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun DrawScope.bandColorHelper(
    fraction: Float,
    start: Color,
    mid: Color,
    end: Color
): Color {
    val t = fraction.coerceIn(0f, 1f)
    return if (t < 0.5f) lerp(start, mid, t * 2f) else lerp(mid, end, (t - 0.5f) * 2f)
}
