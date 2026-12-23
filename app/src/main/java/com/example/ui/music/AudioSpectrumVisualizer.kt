package com.example.ui.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.player.music.SpectrumSnapshot
import com.example.player.music.VisualizerPalette
import com.example.player.music.VisualizerRenderConfig
import com.example.player.music.VisualizerStyle
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Jetpack Compose Canvas visualizer rendering real FFT magnitudes and PCM waveforms
 * across all 62 selectable styles. Completely decoupled from audio FFT calculation.
 */
@Composable
fun AudioSpectrumVisualizer(
    snapshot: SpectrumSnapshot,
    style: VisualizerStyle,
    palette: VisualizerPalette,
    enabled: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    config: VisualizerRenderConfig = VisualizerRenderConfig(),
    playbackPositionMs: Long = 0L,
    playbackDurationMs: Long = 0L,
    accessibilityLabel: String = "Audio spectrum visualizer"
) {
    val baseStart = remember(palette) { Color(palette.startColorHex) }
    val baseMid = remember(palette) { Color(palette.midColorHex) }
    val baseEnd = remember(palette) { Color(palette.endColorHex) }
    val baseAccent = remember(palette) { Color(palette.accentHex) }
    val idleTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val progressFraction = if (playbackDurationMs > 0L) {
        (playbackPositionMs.toFloat() / playbackDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val hasActiveEnergy = isPlaying && (
        snapshot.bands.any { it > 0.008f } || snapshot.waveform.any { kotlin.math.abs(it) > 0.008f }
    )
    val phase = if (config.dynamicColorEnabled && hasActiveEnergy) {
        (((snapshot.timestampMs / 45L) % 360L) + snapshot.bassEnergy * 42f)
    } else 0f

    val canvasBlock: @Composable (Modifier) -> Unit = { canvasModifier ->
        Canvas(
            modifier = canvasModifier
                .fillMaxSize()
                .testTag("audio_spectrum_visualizer_${style.name}")
                .semantics { contentDescription = accessibilityLabel }
        ) {
        if (!enabled) {
            drawLine(
                color = idleTrackColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            return@Canvas
        }

        val bands = snapshot.bands
        val peaks = snapshot.peaks
        val waveform = snapshot.waveform
        val hasEnergy = hasActiveEnergy

        val startColor = if (phase != 0f) shiftDynamicColor(baseStart, phase) else baseStart
        val midColor = if (phase != 0f) shiftDynamicColor(baseMid, phase) else baseMid
        val endColor = if (phase != 0f) shiftDynamicColor(baseEnd, phase) else baseEnd
        val accentColor = if (phase != 0f) shiftDynamicColor(baseAccent, phase) else baseAccent
        val scaledBass = (snapshot.bassEnergy * config.bassReaction).coerceIn(0f, 1.35f)
        val scaledMid = snapshot.midEnergy.coerceIn(0f, 1f)
        val scaledTreble = snapshot.trebleEnergy.coerceIn(0f, 1f)

        drawOptionalBackgroundEffect(
            bassEnergy = scaledBass,
            midEnergy = scaledMid,
            trebleEnergy = scaledTreble,
            start = startColor,
            mid = midColor,
            end = endColor,
            config = config,
            hasEnergy = hasEnergy
        )

        when (style) {
            // --- Classic & Wave ---
            VisualizerStyle.CLASSIC_EQUALIZER -> drawClassicEqualizer(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.GRADIENT_SPECTRUM -> drawGradientSpectrum(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.NEON_SPECTRUM -> drawNeonSpectrum(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.WAVEFORM -> drawWaveform(
                waveform, scaledBass, startColor, midColor, endColor, hasEnergy
            )
            VisualizerStyle.OSCILLOSCOPE_PRO -> drawOscilloscopePro(
                waveform, bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.DIGITAL_OSCILLOSCOPE -> drawDigitalOscilloscope(
                waveform, bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.RAINBOW_RIBBON -> drawRainbowRibbon(
                bands, scaledBass, config, hasEnergy
            )
            VisualizerStyle.INFINITY_WAVE -> drawInfinityWave(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.FREQUENCY_WAVES -> drawFrequencyWaves(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.MIRROR_SPECTRUM -> drawMirrorSpectrum(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.DUAL_SPECTRUM -> drawDualSpectrum(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.SMOOTH_WAVE -> drawSmoothWave(
                waveform, bands, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.MINIMAL_SPECTRUM -> drawMinimalSpectrum(
                bands, peaks, startColor, endColor, idleTrackColor, hasEnergy
            )

            // --- Circular & Geometric ---
            VisualizerStyle.CIRCULAR_SPECTRUM -> drawCircularSpectrum(
                bands, scaledBass, startColor, midColor, endColor, accentColor
            )
            VisualizerStyle.RADIAL_BARS -> drawRadialBars(
                bands, scaledBass, startColor, midColor, endColor, accentColor
            )
            VisualizerStyle.CIRCULAR_WAVE -> drawCircularWave(
                bands, waveform, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.PULSE_SPECTRUM -> drawPulseSpectrum(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.GALAXY_RING -> drawGalaxyRing(
                bands, scaledBass, scaledTreble, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.SONIC_RADAR -> drawSonicRadar(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.HOLOGRAPHIC_RADAR -> drawHolographicRadar(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.SONIC_RINGS_3D -> drawSonicRings3D(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.AUDIO_MANDALA -> drawAudioMandala(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.VINYL_PULSE -> drawVinylPulse(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.WATER_RIPPLE -> drawWaterRipple(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, config, hasEnergy
            )
            VisualizerStyle.GEOMETRY_BEATS -> drawGeometryBeats(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.REACTOR_CORE -> drawReactorCore(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.RADIAL_TIMER_RING -> drawRadialTimerRing(
                bands = bands,
                bass = scaledBass,
                progressFraction = progressFraction,
                config = config,
                hasEnergy = hasEnergy,
                phaseShiftDeg = phase
            )

            // --- 3D ---
            VisualizerStyle.EQUALIZER_3D -> drawEqualizer3D(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.MOUNTAIN_SPECTRUM -> drawMountainSpectrum(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.TUNNEL_SPECTRUM -> drawTunnelSpectrum(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.HOLOGRAM_SPECTRUM -> drawHologramSpectrum(
                bands, peaks, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.AUDIO_LANDSCAPE_3D -> drawAudioLandscape3D(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.FLOATING_3D_BARS -> drawFloating3DBars(
                bands, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.CUBES_3D -> drawCubes3D(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.LASER_GRID -> drawLaserGrid(
                bands, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.CYBER_TUNNEL -> drawCyberTunnel(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.INFINITY_TUNNEL -> drawInfinityTunnel(
                bands, scaledBass, scaledTreble, startColor, midColor, endColor, accentColor, config, hasEnergy
            )

            // --- Futuristic & Tech ---
            VisualizerStyle.LED_MATRIX -> drawLedMatrix(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.DIGITAL_MATRIX -> drawDigitalMatrix(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.CRYSTAL_SPECTRUM -> drawCrystalSpectrum(
                bands, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.SPECTRUM_HUD -> drawSpectrumHud(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )

            // --- Energy, Light & Particles ---
            VisualizerStyle.PARTICLE_SPECTRUM -> drawParticleSpectrum(
                bands, peaks, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.FIRE_SPECTRUM -> drawFireSpectrum(
                bands, peaks, hasEnergy
            )
            VisualizerStyle.INFERNO_FLAME -> drawInfernoFlame(
                bands, peaks, scaledBass, config, hasEnergy
            )
            VisualizerStyle.PLASMA_ENERGY -> drawPlasmaEnergy(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.PLASMA_WAVES -> drawPlasmaWaves(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.ELECTRIC_STORM -> drawElectricStorm(
                bands, scaledTreble, startColor, midColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.PARTICLE_GALAXY -> drawParticleGalaxy(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.PARTICLE_EXPLOSION -> drawParticleExplosion(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.LIGHT_TRAILS -> drawLightTrails(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.DUAL_LASER -> drawDualLaser(
                bands, scaledBass, scaledTreble, startColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.MAGNETIC_FIELD -> drawMagneticField(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, config, hasEnergy
            )

            // --- Artistic, Liquid & Galactic ---
            VisualizerStyle.AURORA_RIBBON -> drawAuroraRibbon(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.AURORA_FLOW -> drawAuroraFlow(
                bands, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.LIQUID_FLOW -> drawLiquidFlow(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, hasEnergy
            )
            VisualizerStyle.LIQUID_SPECTRUM -> drawLiquidSpectrum(
                bands, startColor, midColor, endColor, hasEnergy
            )
            VisualizerStyle.LIQUID_METAL -> drawLiquidMetal(
                waveform, bands, hasEnergy
            )
            VisualizerStyle.GALAXY_VORTEX -> drawGalaxyVortex(
                bands, scaledBass, scaledMid, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.SOUND_GALAXY -> drawSoundGalaxy(
                bands, scaledBass, startColor, midColor, endColor, accentColor, config, hasEnergy
            )
            VisualizerStyle.DNA_SPECTRUM -> drawDnaSpectrum(
                bands, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.KINETIC_SHAPES -> drawKineticShapes(
                bands, scaledBass, scaledMid, scaledTreble, startColor, midColor, endColor, accentColor, hasEnergy
            )
            VisualizerStyle.KINETIC_TYPOGRAPHY -> drawKineticTypography(
                bands, scaledBass, startColor, midColor, endColor, accentColor, hasEnergy
            )
        }
        }
    }

    if (style == VisualizerStyle.RADIAL_TIMER_RING && enabled) {
        BoxWithConstraints(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            canvasBlock(Modifier.fillMaxSize())
            val minDimDp = minOf(maxWidth, maxHeight)
            if (minDimDp >= 44.dp) {
                val fontSizeSp = (minDimDp.value * 0.145f).coerceIn(8.5f, 34f).sp
                val glowActive = !config.performanceMode && config.glowIntensity > 0.05f
                val shadowColor = if (glowActive) {
                    radialTimerRingColor(progressFraction, phase).copy(alpha = 0.78f)
                } else {
                    Color.Transparent
                }
                Text(
                    text = formatRadialTimerText(playbackPositionMs),
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = fontSizeSp,
                        color = Color.White,
                        fontFeatureSettings = "tnum",
                        shadow = if (glowActive) {
                            Shadow(
                                color = shadowColor,
                                offset = Offset.Zero,
                                blurRadius = (fontSizeSp.value * 0.7f).coerceAtLeast(4f)
                            )
                        } else null
                    ),
                    maxLines = 1,
                    modifier = Modifier.testTag("radial_timer_counter")
                )
            }
        }
    } else {
        canvasBlock(modifier)
    }
}

/**
 * Deterministic static spectrum snapshot used strictly inside the style selector preview
 * cards when audio is paused so users can visually compare styles before choosing.
 * The live Now Playing visualizer never uses this helper.
 */
internal fun buildVisualizerPreviewSnapshot(barCount: Int = 24): SpectrumSnapshot {
    val bands = FloatArray(barCount) { i ->
        val t = i.toFloat() / max(1, barCount - 1)
        (0.28f + 0.56f * kotlin.math.abs(sin(t * PI * 2.4).toFloat()) * (1f - t * 0.25f)).coerceIn(0.12f, 0.96f)
    }
    val peaks = FloatArray(barCount) { i -> (bands[i] + 0.10f).coerceAtMost(1f) }
    val waveform = FloatArray(48) { i -> (sin(i * 0.34) * 0.65 + cos(i * 0.17) * 0.28).toFloat() }
    return SpectrumSnapshot(
        bands = bands,
        peaks = peaks,
        waveform = waveform,
        bassEnergy = 0.72f,
        midEnergy = 0.54f,
        trebleEnergy = 0.38f,
        timestampMs = 0L
    )
}

private fun DrawScope.bandColor(
    fraction: Float,
    start: Color,
    mid: Color,
    end: Color
): Color {
    val t = fraction.coerceIn(0f, 1f)
    return if (t < 0.5f) lerp(start, mid, t * 2f) else lerp(mid, end, (t - 0.5f) * 2f)
}

private fun DrawScope.drawClassicEqualizer(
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
    val gap = (size.width / count) * 0.24f
    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.5f)
    val mainHeight = size.height * 0.76f
    val baselineY = mainHeight
    val segmentCount = 14
    val segGap = 2.dp.toPx()
    val segH = ((mainHeight - segGap * (segmentCount - 1)) / segmentCount).coerceAtLeast(2.5f)

    // Subtle reflective floor line
    drawLine(
        brush = Brush.horizontalGradient(listOf(start.copy(alpha = 0.25f), mid.copy(alpha = 0.45f), end.copy(alpha = 0.25f))),
        start = Offset(0f, baselineY + 1.5.dp.toPx()),
        end = Offset(size.width, baselineY + 1.5.dp.toPx()),
        strokeWidth = 1.dp.toPx()
    )

    for (i in 0 until count) {
        val x = i * (barW + gap)
        val level = if (hasEnergy) bands[i].coerceIn(0.03f, 1f) else 0.05f
        val litSegments = max(1, (level * segmentCount).toInt())
        val baseCol = bandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        for (s in 0 until litSegments) {
            val topY = baselineY - (s + 1) * segH - s * segGap
            val vertFrac = s.toFloat() / max(1, segmentCount - 1)
            val segCol = lerp(baseCol, accent, vertFrac * 0.55f)
            drawRoundRect(
                color = segCol.copy(alpha = 0.22f),
                topLeft = Offset(x - 1.5f, topY - 1.5f),
                size = Size(barW + 3f, segH + 3f),
                cornerRadius = CornerRadius(3.5f, 3.5f)
            )
            drawRoundRect(
                color = segCol,
                topLeft = Offset(x, topY),
                size = Size(barW, segH),
                cornerRadius = CornerRadius(2.5f, 2.5f)
            )
        }

        val peakVal = if (hasEnergy && i < peaks.size) peaks[i].coerceIn(0f, 1f) else 0f
        if (peakVal > 0.08f) {
            val capY = baselineY - peakVal * mainHeight
            drawRoundRect(
                color = accent,
                topLeft = Offset(x, (capY - segH * 0.6f).coerceAtLeast(0f)),
                size = Size(barW, (segH * 0.55f).coerceAtLeast(2f)),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }

        // Reflection underneath
        val maxRefl = (size.height - baselineY - 4.dp.toPx()).coerceAtLeast(4f)
        val refH = (level * maxRefl * 0.9f).coerceAtLeast(3f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(baseCol.copy(alpha = 0.30f), Color.Transparent),
                startY = baselineY + 3.dp.toPx(),
                endY = baselineY + 3.dp.toPx() + refH
            ),
            topLeft = Offset(x, baselineY + 3.dp.toPx()),
            size = Size(barW, refH),
            cornerRadius = CornerRadius(2.5f, 2.5f)
        )
    }
}

private fun DrawScope.drawGradientSpectrum(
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
    val gap = (size.width / count) * 0.25f
    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3f)
    val mainHeight = size.height * 0.76f
    val baselineY = mainHeight
    val radius = CornerRadius(barW / 2f, barW / 2f)

    // Luminous floor baseline separating bars from their reflection
    drawLine(
        brush = Brush.horizontalGradient(
            listOf(start.copy(alpha = 0.28f), mid.copy(alpha = 0.55f), end.copy(alpha = 0.35f), accent.copy(alpha = 0.28f))
        ),
        start = Offset(0f, baselineY + 1.5.dp.toPx()),
        end = Offset(size.width, baselineY + 1.5.dp.toPx()),
        strokeWidth = 1.dp.toPx()
    )

    for (i in 0 until count) {
        val x = i * (barW + gap)
        val frac = i.toFloat() / max(1, count - 1)
        val level = if (hasEnergy) bands[i].coerceIn(0.04f, 1f) else 0.055f
        val barH = (level * mainHeight).coerceAtLeast(4.dp.toPx())
        val topY = baselineY - barH
        val baseCol = bandColor(frac, start, mid, end)
        val upperCol = lerp(baseCol, accent, (0.28f + level * 0.38f).coerceIn(0f, 0.75f))

        // Ambient soft glow behind active bar
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(upperCol.copy(alpha = 0.24f * level + 0.06f), baseCol.copy(alpha = 0.08f)),
                startY = (topY - 3.dp.toPx()).coerceAtLeast(0f),
                endY = baselineY
            ),
            topLeft = Offset(x - 2.5.dp.toPx(), (topY - 3.dp.toPx()).coerceAtLeast(0f)),
            size = Size(barW + 5.dp.toPx(), (barH + 3.dp.toPx()).coerceAtMost(mainHeight)),
            cornerRadius = radius
        )

        // Primary luminous multi-color bar
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(upperCol, baseCol, baseCol.copy(alpha = 0.72f)),
                startY = topY,
                endY = baselineY
            ),
            topLeft = Offset(x, topY),
            size = Size(barW, barH),
            cornerRadius = radius
        )

        // Peak indicator cap
        val peakVal = if (hasEnergy && i < peaks.size) peaks[i] else 0f
        if (peakVal > 0.10f) {
            val peakY = (baselineY - peakVal * mainHeight - 3.5.dp.toPx()).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = upperCol.copy(alpha = 0.95f),
                topLeft = Offset(x, peakY),
                size = Size(barW, 2.5.dp.toPx()),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }

        // Clean soft reflection beneath the floor line
        val maxRefl = (size.height - baselineY - 4.dp.toPx()).coerceAtLeast(4f)
        val reflH = (barH * 0.34f).coerceAtMost(maxRefl).coerceAtLeast(3f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(baseCol.copy(alpha = 0.34f), baseCol.copy(alpha = 0.08f), Color.Transparent),
                startY = baselineY + 3.dp.toPx(),
                endY = baselineY + 3.dp.toPx() + reflH
            ),
            topLeft = Offset(x, baselineY + 3.dp.toPx()),
            size = Size(barW, reflH),
            cornerRadius = radius
        )
    }
}

private fun DrawScope.drawCircularSpectrum(
    bands: FloatArray,
    bassEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color
) {
    val count = max(1, bands.size)
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxRadius = min(size.width, size.height) * 0.48f
    val innerRadius = maxRadius * (0.48f + bassEnergy * 0.08f)
    val maxBarLen = (maxRadius - innerRadius).coerceAtLeast(8f)

    // Ambient bass halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(mid.copy(alpha = 0.25f * bassEnergy + 0.06f), Color.Transparent),
            center = center,
            radius = innerRadius * 1.35f
        ),
        radius = innerRadius * 1.35f,
        center = center
    )

    drawCircle(
        brush = Brush.sweepGradient(listOf(start, mid, end, start), center = center),
        radius = innerRadius,
        center = center,
        style = Stroke(width = 2.dp.toPx())
    )

    val strokeW = (2.2f * PI.toFloat() * innerRadius / count * 0.58f).coerceIn(2.dp.toPx(), 7.dp.toPx())
    for (i in 0 until count) {
        val angleDeg = (360f / count) * i - 90f
        val rad = angleDeg * (PI / 180.0)
        val level = bands[i].coerceIn(0.05f, 1f)
        val len = level * maxBarLen
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val p0 = Offset(center.x + cosA * (innerRadius + 3.dp.toPx()), center.y + sinA * (innerRadius + 3.dp.toPx()))
        val p1 = Offset(center.x + cosA * (innerRadius + 3.dp.toPx() + len), center.y + sinA * (innerRadius + 3.dp.toPx() + len))
        val col = bandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        drawLine(
            color = if (level > 0.72f) accent else col,
            start = p0,
            end = p1,
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawWaveform(
    waveform: FloatArray,
    bassEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    hasEnergy: Boolean
) {
    val midY = size.height / 2f
    val amp = size.height * 0.42f
    val points = max(2, waveform.size)
    val stepX = size.width / (points - 1).toFloat()

    val primaryPath = Path()
    val fillPath = Path()
    val firstVal = if (hasEnergy) waveform[0] else 0f
    primaryPath.moveTo(0f, midY - firstVal * amp)
    fillPath.moveTo(0f, midY)
    fillPath.lineTo(0f, midY - firstVal * amp)

    for (i in 1 until points) {
        val prevVal = if (hasEnergy) waveform[i - 1] else 0f
        val curVal = if (hasEnergy) waveform[i] else 0f
        val x0 = (i - 1) * stepX
        val y0 = midY - prevVal * amp
        val x1 = i * stepX
        val y1 = midY - curVal * amp
        val ctrlX = (x0 + x1) / 2f
        primaryPath.cubicTo(ctrlX, y0, ctrlX, y1, x1, y1)
        fillPath.cubicTo(ctrlX, y0, ctrlX, y1, x1, y1)
    }
    fillPath.lineTo(size.width, midY)
    fillPath.close()

    drawPath(
        path = fillPath,
        brush = Brush.horizontalGradient(
            listOf(start.copy(alpha = 0.22f), mid.copy(alpha = 0.16f), end.copy(alpha = 0.22f))
        )
    )
    // Soft glow stroke
    drawPath(
        path = primaryPath,
        brush = Brush.horizontalGradient(listOf(start, mid, end)),
        style = Stroke(width = (5.dp.toPx() + bassEnergy * 3.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round),
        alpha = 0.28f
    )
    // Crisp main line
    drawPath(
        path = primaryPath,
        brush = Brush.horizontalGradient(listOf(start, mid, end)),
        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawRadialBars(
    bands: FloatArray,
    bassEnergy: Float,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color
) {
    val count = max(1, bands.size)
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxRadius = min(size.width, size.height) * 0.49f
    val coreRadius = maxRadius * (0.20f + bassEnergy * 0.06f)

    // Symmetric mirrored radial rays
    for (i in 0 until count) {
        val angleDeg = (360f / count) * i - 90f
        val rad = angleDeg * (PI / 180.0)
        val level = bands[i].coerceIn(0.06f, 1f)
        val outerR = coreRadius + level * (maxRadius - coreRadius)
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val col = bandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(col.copy(alpha = 0.55f), if (level > 0.7f) accent else end),
                start = Offset(center.x + cosA * coreRadius, center.y + sinA * coreRadius),
                end = Offset(center.x + cosA * outerR, center.y + sinA * outerR)
            ),
            start = Offset(center.x + cosA * coreRadius, center.y + sinA * coreRadius),
            end = Offset(center.x + cosA * outerR, center.y + sinA * outerR),
            strokeWidth = 3.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.75f), mid.copy(alpha = 0.4f), Color.Transparent),
            center = center,
            radius = coreRadius * 1.4f
        ),
        radius = coreRadius * 1.4f,
        center = center
    )
}

private fun DrawScope.drawFrequencyWaves(
    bands: FloatArray,
    start: Color,
    mid: Color,
    end: Color,
    accent: Color,
    hasEnergy: Boolean
) {
    if (bands.size < 3) return
    val third = max(1, bands.size / 3)
    val layers = listOf(
        Triple(bands.copyOfRange(0, third), start, 0.90f),
        Triple(bands.copyOfRange(third, min(bands.size, third * 2)), mid, 0.78f),
        Triple(bands.copyOfRange(min(bands.size - 1, third * 2), bands.size), end, 0.65f)
    )
    val baseline = size.height * 0.92f

    for ((slice, color, heightScale) in layers) {
        if (slice.isEmpty()) continue
        val path = Path()
        val linePath = Path()
        val segW = size.width / max(1, slice.size).toFloat()

        path.moveTo(0f, baseline)
        val firstH = if (hasEnergy) slice[0] * baseline * heightScale else 4.dp.toPx()
        path.lineTo(0f, baseline - firstH)
        linePath.moveTo(0f, baseline - firstH)

        for (i in 1..slice.size) {
            val prev = if (hasEnergy) slice[i - 1] else 0.04f
            val cur = if (hasEnergy) slice[min(i, slice.size - 1)] else 0.04f
            val x0 = (i - 1) * segW
            val x1 = i * segW
            val y0 = baseline - (prev * baseline * heightScale).coerceAtLeast(3.dp.toPx())
            val y1 = baseline - (cur * baseline * heightScale).coerceAtLeast(3.dp.toPx())
            val cx = (x0 + x1) / 2f
            path.cubicTo(cx, y0, cx, y1, x1, y1)
            linePath.cubicTo(cx, y0, cx, y1, x1, y1)
        }
        path.lineTo(size.width, baseline)
        path.close()

        drawPath(
            path = path,
            brush = Brush.verticalGradient(
                colors = listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0.04f)),
                startY = 0f,
                endY = baseline
            )
        )
        drawPath(
            path = linePath,
            color = lerp(color, accent, 0.25f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawMirrorSpectrum(
    bands: FloatArray,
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
    val midY = size.height / 2f
    val maxHalf = size.height * 0.46f
    val corner = CornerRadius(barW / 2f, barW / 2f)

    // Luminous center axis
    drawLine(
        brush = Brush.horizontalGradient(listOf(start.copy(alpha = 0.35f), accent.copy(alpha = 0.5f), end.copy(alpha = 0.35f))),
        start = Offset(0f, midY),
        end = Offset(size.width, midY),
        strokeWidth = 1.dp.toPx()
    )

    for (i in 0 until count) {
        val x = i * (barW + gap)
        val level = if (hasEnergy) bands[i].coerceIn(0.05f, 1f) else 0.06f
        val halfH = (level * maxHalf).coerceAtLeast(2.dp.toPx())
        val col = bandColor(i.toFloat() / max(1, count - 1), start, mid, end)

        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(accent, col, accent),
                startY = midY - halfH,
                endY = midY + halfH
            ),
            topLeft = Offset(x, midY - halfH),
            size = Size(barW, halfH * 2f),
            cornerRadius = corner
        )
    }
}

private fun DrawScope.drawMinimalSpectrum(
    bands: FloatArray,
    peaks: FloatArray,
    start: Color,
    end: Color,
    idleTrackColor: Color,
    hasEnergy: Boolean
) {
    if (bands.isEmpty()) return
    val count = bands.size
    val step = size.width / max(1, count).toFloat()
    val strokeW = (step * 0.32f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())
    val baselineY = size.height * 0.90f
    val maxH = size.height * 0.78f

    drawLine(
        color = idleTrackColor,
        start = Offset(0f, baselineY),
        end = Offset(size.width, baselineY),
        strokeWidth = 1.dp.toPx()
    )

    for (i in 0 until count) {
        val cx = i * step + step / 2f
        val level = if (hasEnergy) bands[i].coerceIn(0.03f, 1f) else 0.04f
        val topY = baselineY - level * maxH
        val col = lerp(start, end, i.toFloat() / max(1, count - 1))
        drawLine(
            color = col,
            start = Offset(cx, baselineY),
            end = Offset(cx, topY),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        if (hasEnergy && i < peaks.size && peaks[i] > 0.14f) {
            val dotY = (baselineY - peaks[i] * maxH - 4.dp.toPx()).coerceAtLeast(2.dp.toPx())
            drawCircle(color = col.copy(alpha = 0.85f), radius = strokeW * 0.52f, center = Offset(cx, dotY))
        }
    }
}
