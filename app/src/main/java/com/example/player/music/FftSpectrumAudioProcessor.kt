package com.example.player.music

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Pass-through Media3 AudioProcessor that performs real FFT analysis on decoded PCM frames.
 *
 * Requires NO RECORD_AUDIO permission and works identically across API 25–37.
 * Automatically idles (zero FFT cost) whenever [setCaptureActive] is false (UI hidden/paused).
 */
@OptIn(UnstableApi::class)
class FftSpectrumAudioProcessor(
    private val fftSize: Int = 1024
) : BaseAudioProcessor() {

    private val fft = Radix2Fft(fftSize)
    private val ringBuffer = FloatArray(fftSize)
    private val frameBuffer = FloatArray(fftSize)
    private val waveformBuffer = FloatArray(64)
    private var ringWritePos = 0
    private var samplesSinceLastEmit = 0

    private var smoothedBands = FloatArray(DEFAULT_SPECTRUM_BAR_COUNT)
    private var peakCaps = FloatArray(DEFAULT_SPECTRUM_BAR_COUNT)
    private var lastEmitTimeMs = 0L

    private var sampleRateHz = 44100
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    @Volatile
    private var captureActive = false

    @Volatile
    private var visualizerEnabled = true

    @Volatile
    private var barCount = DEFAULT_SPECTRUM_BAR_COUNT

    @Volatile
    private var sensitivity = 1.2f

    @Volatile
    private var smoothing = 0.68f

    private val _spectrumFlow = MutableStateFlow(SpectrumSnapshot.silent(DEFAULT_SPECTRUM_BAR_COUNT))
    val spectrumFlow: StateFlow<SpectrumSnapshot> = _spectrumFlow.asStateFlow()

    fun setCaptureActive(active: Boolean) {
        if (captureActive == active) return
        captureActive = active
        if (!active) {
            resetVisuals()
        }
    }

    fun updateVisualizerSettings(settings: MusicAudioSettings) {
        val norm = settings.normalized()
        visualizerEnabled = norm.visualizerEnabled
        sensitivity = norm.visualizerSensitivity
        smoothing = norm.visualizerSmoothing
        if (barCount != norm.visualizerBarCount) {
            barCount = norm.visualizerBarCount
            smoothedBands = FloatArray(barCount)
            peakCaps = FloatArray(barCount)
            _spectrumFlow.value = SpectrumSnapshot.silent(barCount)
        }
        if (!visualizerEnabled) {
            resetVisuals()
        }
    }

    fun resetVisuals() {
        ringBuffer.fill(0f)
        ringWritePos = 0
        samplesSinceLastEmit = 0
        smoothedBands = FloatArray(barCount)
        peakCaps = FloatArray(barCount)
        _spectrumFlow.value = SpectrumSnapshot.silent(barCount)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRateHz = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        return inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val remaining = inputBuffer.remaining()
        val shouldAnalyze = captureActive && visualizerEnabled

        if (shouldAnalyze) {
            val readView = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            ingestSamples(readView, remaining)
        }

        // Pure pass-through copy so audio playback is never altered or delayed.
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        resetVisuals()
    }

    override fun onReset() {
        resetVisuals()
    }

    private fun ingestSamples(buffer: ByteBuffer, byteCount: Int) {
        val channels = channelCount.coerceAtLeast(1)
        val hopThreshold = (sampleRateHz / 45).coerceIn(256, 2048) // ~45 FFT updates/sec

        if (encoding == C.ENCODING_PCM_16BIT) {
            val frames = byteCount / (channels * 2)
            for (f in 0 until frames) {
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += buffer.short.toFloat() / 32768f
                }
                val mono = sum / channels
                ringBuffer[ringWritePos] = mono
                ringWritePos = (ringWritePos + 1) % fftSize
                samplesSinceLastEmit++
            }
        } else {
            val frames = byteCount / (channels * 4)
            for (f in 0 until frames) {
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += buffer.float
                }
                val mono = (sum / channels).coerceIn(-1f, 1f)
                ringBuffer[ringWritePos] = mono
                ringWritePos = (ringWritePos + 1) % fftSize
                samplesSinceLastEmit++
            }
        }

        val nowMs = System.currentTimeMillis()
        if (samplesSinceLastEmit >= hopThreshold && (nowMs - lastEmitTimeMs) >= 16L) {
            samplesSinceLastEmit = 0
            lastEmitTimeMs = nowMs
            computeAndEmit(nowMs)
        }
    }

    private fun computeAndEmit(nowMs: Long) {
        // Linearize circular buffer from oldest sample to newest.
        val tailCount = fftSize - ringWritePos
        System.arraycopy(ringBuffer, ringWritePos, frameBuffer, 0, tailCount)
        if (ringWritePos > 0) {
            System.arraycopy(ringBuffer, 0, frameBuffer, tailCount, ringWritePos)
        }

        val currentBars = barCount
        if (smoothedBands.size != currentBars) {
            smoothedBands = FloatArray(currentBars)
            peakCaps = FloatArray(currentBars)
        }

        val rawBands = FloatArray(currentBars)
        fft.computeLogBands(
            samples = frameBuffer,
            sampleRateHz = sampleRateHz,
            barCount = currentBars,
            sensitivity = sensitivity,
            outBands = rawBands
        )

        // Asymmetric ballistics: fast attack on transients, smooth decay on release.
        val decayCoeff = smoothing.coerceIn(0.15f, 0.92f)
        val attackCoeff = (1f - decayCoeff * 0.65f).coerceIn(0.28f, 0.9f)
        val outBands = FloatArray(currentBars)
        val outPeaks = FloatArray(currentBars)

        for (i in 0 until currentBars) {
            val target = rawBands[i]
            val prev = smoothedBands[i]
            val next = if (target > prev) {
                prev + (target - prev) * attackCoeff
            } else {
                prev * decayCoeff + target * (1f - decayCoeff)
            }.coerceIn(0f, 1f)
            smoothedBands[i] = next
            outBands[i] = next

            val peak = max(next, (peakCaps[i] - 0.018f).coerceAtLeast(0f))
            peakCaps[i] = peak
            outPeaks[i] = peak
        }

        // Downsample time-domain waveform (64 points) directly from latest PCM samples.
        val waveLen = waveformBuffer.size
        val step = max(1, fftSize / waveLen)
        val outWave = FloatArray(waveLen)
        for (i in 0 until waveLen) {
            val idx = min(fftSize - 1, i * step)
            outWave[i] = frameBuffer[idx].coerceIn(-1f, 1f)
        }

        // Compute coarse Bass / Mid / Treble energy indices for reactive glow & ring scaling.
        val bassEnd = max(1, currentBars / 4)
        val midEnd = max(bassEnd + 1, (currentBars * 3) / 4)
        var bassSum = 0f
        var midSum = 0f
        var trebleSum = 0f
        for (i in 0 until bassEnd) bassSum += outBands[i]
        for (i in bassEnd until midEnd) midSum += outBands[i]
        for (i in midEnd until currentBars) trebleSum += outBands[i]

        _spectrumFlow.value = SpectrumSnapshot(
            bands = outBands,
            peaks = outPeaks,
            waveform = outWave,
            bassEnergy = (bassSum / bassEnd).coerceIn(0f, 1f),
            midEnergy = (midSum / max(1, midEnd - bassEnd)).coerceIn(0f, 1f),
            trebleEnergy = (trebleSum / max(1, currentBars - midEnd)).coerceIn(0f, 1f),
            timestampMs = nowMs
        )
    }
}
