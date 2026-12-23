package com.example.player.music

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared singleton audio engine bridging [MusicDspAudioProcessor], [FftSpectrumAudioProcessor],
 * [com.example.player.SafiPlaybackService], and the Music Player UI.
 */
class MusicAudioEngine(
    initialSettings: MusicAudioSettings = MusicAudioSettings()
) {
    val dspProcessor = MusicDspAudioProcessor(initialSettings)
    val fftProcessor = FftSpectrumAudioProcessor(fftSize = 1024)

    private val _settings = MutableStateFlow(initialSettings.normalized())
    val settings: StateFlow<MusicAudioSettings> = _settings.asStateFlow()

    val spectrum: StateFlow<SpectrumSnapshot> = fftProcessor.spectrumFlow

    init {
        dspProcessor.updateSettings(initialSettings)
        fftProcessor.updateVisualizerSettings(initialSettings)
    }

    fun applySettings(newSettings: MusicAudioSettings) {
        val norm = newSettings.normalized()
        _settings.value = norm
        dspProcessor.updateSettings(norm)
        fftProcessor.updateVisualizerSettings(norm)
    }

    fun setSpectrumCaptureActive(active: Boolean) {
        fftProcessor.setCaptureActive(active)
    }
}
