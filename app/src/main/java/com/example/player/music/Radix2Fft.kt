package com.example.player.music

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-dependency iterative Radix-2 Cooley-Tukey FFT with Hann windowing
 * and logarithmic frequency band mapping for real-time audio visualization.
 */
class Radix2Fft(val size: Int = 1024) {
    init {
        require(size > 0 && (size and (size - 1)) == 0) {
            "FFT size must be a power of 2, got $size"
        }
    }

    private val hannWindow = DoubleArray(size) { i ->
        0.5 * (1.0 - cos((2.0 * PI * i) / (size - 1)))
    }
    private val real = DoubleArray(size)
    private val imag = DoubleArray(size)
    private val magnitudes = DoubleArray(size / 2)

    private val bitReverseTable = IntArray(size).also { table ->
        val bits = (ln(size.toDouble()) / ln(2.0)).toInt()
        for (i in 0 until size) {
            var x = i
            var rev = 0
            for (b in 0 until bits) {
                rev = (rev shl 1) or (x and 1)
                x = x ushr 1
            }
            table[i] = rev
        }
    }

    /**
     * Computes magnitude spectrum (length = size / 2) from normalized PCM samples in [-1, 1].
     * Returns an internal reusable array; copy if retaining across calls.
     */
    fun computeMagnitudes(samples: FloatArray): DoubleArray {
        val count = min(samples.size, size)
        for (i in 0 until size) {
            val windowed = if (i < count) samples[i].toDouble() * hannWindow[i] else 0.0
            val rev = bitReverseTable[i]
            real[rev] = windowed
            imag[rev] = 0.0
        }

        var halfStep = 1
        while (halfStep < size) {
            val step = halfStep shl 1
            val angleStep = -PI / halfStep
            val wStepReal = cos(angleStep)
            val wStepImag = sin(angleStep)

            var start = 0
            while (start < size) {
                var wReal = 1.0
                var wImag = 0.0
                for (k in 0 until halfStep) {
                    val evenIdx = start + k
                    val oddIdx = evenIdx + halfStep

                    val tReal = wReal * real[oddIdx] - wImag * imag[oddIdx]
                    val tImag = wReal * imag[oddIdx] + wImag * real[oddIdx]

                    real[oddIdx] = real[evenIdx] - tReal
                    imag[oddIdx] = imag[evenIdx] - tImag
                    real[evenIdx] += tReal
                    imag[evenIdx] += tImag

                    val nextWReal = wReal * wStepReal - wImag * wStepImag
                    val nextWImag = wReal * wStepImag + wImag * wStepReal
                    wReal = nextWReal
                    wImag = nextWImag
                }
                start += step
            }
            halfStep = step
        }

        // Normalize for Hann coherent gain (0.5) and half-spectrum symmetry.
        val scale = 4.0 / size.toDouble()
        for (i in 0 until size / 2) {
            magnitudes[i] = sqrt(real[i] * real[i] + imag[i] * imag[i]) * scale
        }
        return magnitudes
    }

    /**
     * Maps raw FFT magnitudes onto [barCount] logarithmically spaced frequency bars
     * spanning [minFreqHz]..[maxFreqHz] with perceptual dB compression.
     */
    fun computeLogBands(
        samples: FloatArray,
        sampleRateHz: Int,
        barCount: Int,
        sensitivity: Float = 1.2f,
        outBands: FloatArray = FloatArray(barCount),
        minFreqHz: Double = 35.0,
        maxFreqHz: Double = 16000.0
    ): FloatArray {
        val safeSampleRate = max(sampleRateHz, 8000)
        val mags = computeMagnitudes(samples)
        val nyquist = safeSampleRate / 2.0
        val effectiveMax = min(maxFreqHz, nyquist * 0.96).coerceAtLeast(minFreqHz * 2.0)
        val freqResolution = safeSampleRate.toDouble() / size.toDouble()
        val ratio = (effectiveMax / minFreqHz)

        val logFloorDb = -62.0
        val logCeilingDb = -4.0
        val dbRange = logCeilingDb - logFloorDb

        for (bar in 0 until barCount) {
            val f0 = minFreqHz * ratio.pow(bar.toDouble() / barCount.toDouble())
            val f1 = minFreqHz * ratio.pow((bar + 1).toDouble() / barCount.toDouble())

            val rawStart = (f0 / freqResolution).toInt()
            val rawEnd = max(rawStart, (f1 / freqResolution).toInt())
            val startBin = rawStart.coerceIn(1, mags.size - 1)
            val endBin = rawEnd.coerceIn(startBin, mags.size - 1)

            // Peak energy preserves crisp transients (kicks, snares, hi-hats).
            var energy = 0.0
            var sum = 0.0
            var count = 0
            for (bin in startBin..endBin) {
                val m = mags[bin]
                if (m > energy) energy = m
                sum += m
                count++
            }
            val blended = if (count > 0) (energy * 0.65) + ((sum / count) * 0.35) else 0.0

            // Subtle high-frequency tilt so treble bars respond clearly next to bass.
            val positionTilt = 0.85 + (bar.toDouble() / max(1, barCount - 1)) * 0.45
            val tilted = max(1e-7, blended * positionTilt * sensitivity)
            val db = 20.0 * log10(tilted)
            val normalized = ((db - logFloorDb) / dbRange).toFloat().coerceIn(0f, 1f)
            outBands[bar] = normalized
        }
        return outBands
    }

    /**
     * Finds the dominant frequency (Hz) in the current sample frame; useful for verification tests.
     */
    fun dominantFrequencyHz(samples: FloatArray, sampleRateHz: Int): Double {
        val mags = computeMagnitudes(samples)
        var peakBin = 1
        var peakMag = -1.0
        for (bin in 1 until mags.size) {
            if (mags[bin] > peakMag) {
                peakMag = mags[bin]
                peakBin = bin
            }
        }
        return peakBin.toDouble() * sampleRateHz.toDouble() / size.toDouble()
    }
}
