package com.example.player.music

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time Media3 AudioProcessor providing:
 * - 10-band ISO peaking biquad Equalizer (31Hz – 16kHz, -12dB..+12dB)
 * - Bass Boost (low-shelf filter @ 100Hz)
 * - Treble control (high-shelf filter @ 10kHz)
 * - Left / Right stereo balance
 * - Soft-knee tanh Limiter preventing digital clipping even at maximum EQ boost
 *
 * Works cleanly on 16-bit PCM and Float PCM across API 25–37 without extra permissions.
 */
@OptIn(UnstableApi::class)
class MusicDspAudioProcessor(
    initialSettings: MusicAudioSettings = MusicAudioSettings()
) : BaseAudioProcessor() {

    @Volatile
    private var settings: MusicAudioSettings = initialSettings.normalized()

    @Volatile
    private var coeffsDirty: Boolean = true

    private var currentSampleRate: Int = 44100
    private var currentChannelCount: Int = 2
    private var currentEncoding: Int = C.ENCODING_PCM_16BIT

    // 10 peaking EQ bands + low shelf (bass) + high shelf (treble) = 12 biquads per channel.
    private val filterCount = EQ_BAND_FREQUENCIES_HZ.size + 2
    private var coeffs: Array<BiquadCoeffs> = Array(filterCount) { BiquadCoeffs.IDENTITY }
    private var states: Array<Array<BiquadState>> = Array(2) { Array(filterCount) { BiquadState() } }

    fun updateSettings(newSettings: MusicAudioSettings) {
        val normalized = newSettings.normalized()
        if (normalized != settings) {
            settings = normalized
            coeffsDirty = true
        }
    }

    fun currentSettings(): MusicAudioSettings = settings

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        currentSampleRate = inputAudioFormat.sampleRate
        currentChannelCount = inputAudioFormat.channelCount
        currentEncoding = inputAudioFormat.encoding
        if (states.size != currentChannelCount) {
            states = Array(currentChannelCount) { Array(filterCount) { BiquadState() } }
        } else {
            resetFilterStates()
        }
        coeffsDirty = true
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        return inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val remainingBytes = inputBuffer.remaining()
        val output = replaceOutputBuffer(remainingBytes)
        output.order(ByteOrder.LITTLE_ENDIAN)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        val snap = settings
        if (coeffsDirty) {
            recomputeCoefficients(snap, currentSampleRate)
            coeffsDirty = false
        }

        val eqActive = snap.eqEnabled && (
            snap.bandGainsDb.any { abs(it) > 0.05f } ||
                snap.bassBoost > 0.01f ||
                abs(snap.treble) > 0.01f
            )
        val balance = snap.balance
        val leftGain = if (balance > 0f) (1f - balance).coerceIn(0f, 1f) else 1f
        val rightGain = if (balance < 0f) (1f + balance).coerceIn(0f, 1f) else 1f
        val balanceActive = abs(balance) > 0.01f
        val limiterActive = snap.limiterEnabled
        val passThrough = !eqActive && !balanceActive && !limiterActive

        if (passThrough) {
            output.put(inputBuffer)
            output.flip()
            return
        }

        val channels = currentChannelCount
        if (currentEncoding == C.ENCODING_PCM_16BIT) {
            val frameBytes = channels * 2
            val frameCount = remainingBytes / frameBytes
            for (f in 0 until frameCount) {
                for (ch in 0 until channels) {
                    val raw = inputBuffer.short.toFloat() / 32768f
                    var sample = raw
                    if (eqActive) {
                        val chStates = states[ch]
                        for (i in 0 until filterCount) {
                            sample = chStates[i].process(sample, coeffs[i])
                        }
                    }
                    if (balanceActive && channels >= 2) {
                        sample *= when (ch) {
                            0 -> leftGain
                            1 -> rightGain
                            else -> 1f
                        }
                    }
                    sample = if (limiterActive) applySoftLimiter(sample) else sample.coerceIn(-1f, 1f)
                    val outShort = (sample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    output.putShort(outShort)
                }
            }
            while (inputBuffer.hasRemaining()) {
                output.put(inputBuffer.get())
            }
        } else {
            // C.ENCODING_PCM_FLOAT
            val frameBytes = channels * 4
            val frameCount = remainingBytes / frameBytes
            for (f in 0 until frameCount) {
                for (ch in 0 until channels) {
                    var sample = inputBuffer.float
                    if (eqActive) {
                        val chStates = states[ch]
                        for (i in 0 until filterCount) {
                            sample = chStates[i].process(sample, coeffs[i])
                        }
                    }
                    if (balanceActive && channels >= 2) {
                        sample *= when (ch) {
                            0 -> leftGain
                            1 -> rightGain
                            else -> 1f
                        }
                    }
                    sample = if (limiterActive) applySoftLimiter(sample) else sample.coerceIn(-1f, 1f)
                    output.putFloat(sample)
                }
            }
            while (inputBuffer.hasRemaining()) {
                output.put(inputBuffer.get())
            }
        }
        output.flip()
    }

    override fun onFlush() {
        resetFilterStates()
    }

    override fun onReset() {
        resetFilterStates()
        coeffsDirty = true
    }

    private fun resetFilterStates() {
        for (ch in states.indices) {
            for (i in states[ch].indices) {
                states[ch][i].reset()
            }
        }
    }

    private fun recomputeCoefficients(snap: MusicAudioSettings, sampleRate: Int) {
        val sr = sampleRate.coerceAtLeast(8000).toDouble()
        val nyquist = sr * 0.48
        val newCoeffs = Array(filterCount) { BiquadCoeffs.IDENTITY }

        // 10 ISO peaking EQ filters
        for (i in EQ_BAND_FREQUENCIES_HZ.indices) {
            val gainDb = snap.bandGainsDb.getOrElse(i) { 0f }.toDouble()
            val freq = EQ_BAND_FREQUENCIES_HZ[i].toDouble().coerceIn(20.0, nyquist)
            newCoeffs[i] = if (abs(gainDb) < 0.05) {
                BiquadCoeffs.IDENTITY
            } else {
                designPeakingEq(sr, freq, q = 1.41, gainDb = gainDb)
            }
        }

        // Low-shelf Bass Boost (100Hz, up to +9dB)
        val bassDb = (snap.bassBoost * 9f).toDouble()
        newCoeffs[EQ_BAND_FREQUENCIES_HZ.size] = if (bassDb > 0.05) {
            designLowShelf(sr, 100.0.coerceAtMost(nyquist), slope = 0.85, gainDb = bassDb)
        } else {
            BiquadCoeffs.IDENTITY
        }

        // High-shelf Treble (10kHz, -8dB..+8dB)
        val trebleDb = (snap.treble * 8f).toDouble()
        newCoeffs[EQ_BAND_FREQUENCIES_HZ.size + 1] = if (abs(trebleDb) > 0.05) {
            designHighShelf(sr, 10000.0.coerceAtMost(nyquist), slope = 0.85, gainDb = trebleDb)
        } else {
            BiquadCoeffs.IDENTITY
        }

        coeffs = newCoeffs
    }

    /**
     * Direct processing helper for unit tests without requiring a full Media3 player instance.
     */
    fun processBlockForTest(
        samples: FloatArray,
        sampleRateHz: Int = 44100,
        channels: Int = 2
    ): FloatArray {
        val snap = settings
        recomputeCoefficients(snap, sampleRateHz)
        val chCount = channels.coerceAtLeast(1)
        val testStates = Array(chCount) { Array(filterCount) { BiquadState() } }
        val out = FloatArray(samples.size)
        val balance = snap.balance
        val leftGain = if (balance > 0f) (1f - balance).coerceIn(0f, 1f) else 1f
        val rightGain = if (balance < 0f) (1f + balance).coerceIn(0f, 1f) else 1f

        var idx = 0
        while (idx < samples.size) {
            for (ch in 0 until chCount) {
                if (idx >= samples.size) break
                var s = samples[idx]
                if (snap.eqEnabled) {
                    val chStates = testStates[ch]
                    for (i in 0 until filterCount) {
                        s = chStates[i].process(s, coeffs[i])
                    }
                }
                if (abs(balance) > 0.01f && chCount >= 2) {
                    s *= when (ch) {
                        0 -> leftGain
                        1 -> rightGain
                        else -> 1f
                    }
                }
                out[idx] = if (snap.limiterEnabled) applySoftLimiter(s) else s.coerceIn(-1f, 1f)
                idx++
            }
        }
        return out
    }

    companion object {
        private const val LIMITER_THRESHOLD = 0.82f
        private const val LIMITER_HEADROOM = 1f - LIMITER_THRESHOLD

        /**
         * Transparent below [LIMITER_THRESHOLD], smoothly compresses peaks asymptotically
         * toward +/-1.0 so output never clips.
         */
        fun applySoftLimiter(sample: Float): Float {
            if (sample.isNaN() || sample.isInfinite()) return 0f
            val absVal = abs(sample)
            if (absVal <= LIMITER_THRESHOLD) return sample
            val excess = (absVal - LIMITER_THRESHOLD) / LIMITER_HEADROOM
            val compressed = LIMITER_THRESHOLD + LIMITER_HEADROOM * tanh(excess.toDouble()).toFloat()
            val signed = if (sample < 0f) -compressed else compressed
            return signed.coerceIn(-0.999f, 0.999f)
        }

        private fun designPeakingEq(
            sampleRate: Double,
            centerFreq: Double,
            q: Double,
            gainDb: Double
        ): BiquadCoeffs {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * centerFreq / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q)

            val b0 = 1.0 + alpha * a
            val b1 = -2.0 * cosW0
            val b2 = 1.0 - alpha * a
            val a0 = 1.0 + alpha / a
            val a1 = -2.0 * cosW0
            val a2 = 1.0 - alpha / a
            return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }

        private fun designLowShelf(
            sampleRate: Double,
            cutoffFreq: Double,
            slope: Double,
            gainDb: Double
        ): BiquadCoeffs {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * cutoffFreq / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

            val b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
            val b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
            val b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            val a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
            val a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }

        private fun designHighShelf(
            sampleRate: Double,
            cutoffFreq: Double,
            slope: Double,
            gainDb: Double
        ): BiquadCoeffs {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * cutoffFreq / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

            val b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
            val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
            val b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
            val a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
    }

    private data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    ) {
        companion object {
            val IDENTITY = BiquadCoeffs(1.0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private class BiquadState {
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(input: Float, c: BiquadCoeffs): Float {
            val x = input.toDouble()
            val y = c.b0 * x + z1
            z1 = c.b1 * x - c.a1 * y + z2
            z2 = c.b2 * x - c.a2 * y
            return y.toFloat()
        }

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }
    }
}
