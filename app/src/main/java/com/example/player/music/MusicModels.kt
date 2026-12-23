package com.example.player.music

import androidx.compose.runtime.Immutable

/**
 * Standard 10-band ISO equalizer center frequencies (Hz).
 */
val EQ_BAND_FREQUENCIES_HZ: IntArray = intArrayOf(
    31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000
)

val EQ_BAND_LABELS: List<String> = listOf(
    "31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K"
)

const val EQ_MIN_GAIN_DB = -12f
const val EQ_MAX_GAIN_DB = 12f
const val DEFAULT_SPECTRUM_BAR_COUNT = 32
const val MIN_SPECTRUM_BAR_COUNT = 16
const val MAX_SPECTRUM_BAR_COUNT = 64

enum class MusicTrackSource {
    MEDIA_STORE,
    DEVICE_INTENT,
    SAF_FOLDER,
    SAF_FILE,
    DOWNLOADED
}

enum class MusicLibraryGroup {
    SONGS,
    ARTISTS,
    ALBUMS,
    FOLDERS
}

enum class MusicLibrarySort {
    DATE_DESC,
    TITLE_ASC,
    ARTIST_ASC,
    DURATION_DESC,
    SIZE_DESC
}

@Immutable
data class MusicTrack(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val folderName: String = "",
    val durationMs: Long = 0L,
    val mimeType: String? = null,
    val formatLabel: String = "AUDIO",
    val source: MusicTrackSource = MusicTrackSource.MEDIA_STORE,
    val sizeBytes: Long = 0L,
    val dateAddedMs: Long = 0L,
    val hasEmbeddedArt: Boolean = false
)

@Immutable
data class MusicPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class MusicRepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): MusicRepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

enum class EqualizerPreset(
    val labelEn: String,
    val labelAr: String,
    val bandGainsDb: List<Float>,
    val bassBoost: Float = 0f,
    val treble: Float = 0f
) {
    FLAT(
        labelEn = "Flat",
        labelAr = "متوازن",
        bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        bassBoost = 0f,
        treble = 0f
    ),
    ROCK(
        labelEn = "Rock",
        labelAr = "روك",
        bandGainsDb = listOf(4.5f, 3.5f, 2f, -1f, -2f, 0.5f, 2.5f, 4f, 4.5f, 3.5f),
        bassBoost = 0.28f,
        treble = 0.2f
    ),
    POP(
        labelEn = "Pop",
        labelAr = "بوب",
        bandGainsDb = listOf(-1f, 1.5f, 3.5f, 4f, 2.5f, 0f, -1f, 1f, 2.5f, 3f),
        bassBoost = 0.18f,
        treble = 0.12f
    ),
    JAZZ(
        labelEn = "Jazz",
        labelAr = "جاز",
        bandGainsDb = listOf(3f, 2.5f, 1f, 1.5f, -1f, -1f, 0f, 1.5f, 3f, 3.5f),
        bassBoost = 0.15f,
        treble = 0.15f
    ),
    CLASSICAL(
        labelEn = "Classical",
        labelAr = "كلاسيكي",
        bandGainsDb = listOf(3.5f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3.5f, 4f),
        bassBoost = 0.1f,
        treble = 0.2f
    ),
    BASS(
        labelEn = "Bass",
        labelAr = "جهير قوي",
        bandGainsDb = listOf(7f, 6.5f, 5f, 2.5f, 0f, -1f, -1f, 0f, 1f, 1.5f),
        bassBoost = 0.65f,
        treble = 0f
    ),
    CUSTOM(
        labelEn = "Custom",
        labelAr = "مخصص",
        bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        bassBoost = 0f,
        treble = 0f
    )
}

enum class VisualizerStyle(
    val labelEn: String,
    val labelAr: String
) {
    CLASSIC_EQUALIZER("Classic Equalizer", "معادل كلاسيكي"),
    GRADIENT_SPECTRUM("Gradient Spectrum", "طيف متدرج"),
    CIRCULAR_SPECTRUM("Circular Spectrum", "طيف دائري"),
    WAVEFORM("Waveform", "موجة صوتية"),
    RADIAL_BARS("Radial Bars", "أعمدة شعاعية"),
    FREQUENCY_WAVES("Frequency Waves", "موجات ترددية"),
    MIRROR_SPECTRUM("Mirror Spectrum", "طيف مرآة"),
    MINIMAL_SPECTRUM("Minimal Spectrum", "طيف بسيط")
}

enum class VisualizerPalette(
    val labelEn: String,
    val labelAr: String,
    val startColorHex: Long,
    val midColorHex: Long,
    val endColorHex: Long,
    val accentHex: Long
) {
    VIDOX_NEON(
        labelEn = "Vidox Spectrum",
        labelAr = "طيف فيدوكس",
        startColorHex = 0xFF00E676, // Green
        midColorHex = 0xFF00E5FF,   // Teal / Cyan
        endColorHex = 0xFF7C4DFF,   // Blue-Violet
        accentHex = 0xFFE040FB      // Purple highlight
    ),
    OCEAN(
        labelEn = "Ocean",
        labelAr = "محيطي",
        startColorHex = 0xFF00B4D8,
        midColorHex = 0xFF0077B6,
        endColorHex = 0xFF48CAE4,
        accentHex = 0xFF90E0EF
    ),
    SUNSET(
        labelEn = "Sunset",
        labelAr = "غروب",
        startColorHex = 0xFFFF5F6D,
        midColorHex = 0xFFFF9966,
        endColorHex = 0xFFFFC371,
        accentHex = 0xFFFFE082
    ),
    AURORA(
        labelEn = "Aurora",
        labelAr = "شفق",
        startColorHex = 0xFF00F5A0,
        midColorHex = 0xFF00D9F5,
        endColorHex = 0xFF7B61FF,
        accentHex = 0xFFB2FF59
    )
}

@Immutable
data class MusicAudioSettings(
    val eqEnabled: Boolean = true,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandGainsDb: List<Float> = List(EQ_BAND_FREQUENCIES_HZ.size) { 0f },
    val bassBoost: Float = 0f,
    val treble: Float = 0f,
    val balance: Float = 0f,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val limiterEnabled: Boolean = true,
    val visualizerEnabled: Boolean = true,
    val visualizerStyle: VisualizerStyle = VisualizerStyle.GRADIENT_SPECTRUM,
    val visualizerPalette: VisualizerPalette = VisualizerPalette.VIDOX_NEON,
    val visualizerBarCount: Int = DEFAULT_SPECTRUM_BAR_COUNT,
    val visualizerSensitivity: Float = 1.2f,
    val visualizerSmoothing: Float = 0.68f
) {
    fun normalized(): MusicAudioSettings {
        val safeBands = if (bandGainsDb.size == EQ_BAND_FREQUENCIES_HZ.size) {
            bandGainsDb.map { it.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB) }
        } else {
            List(EQ_BAND_FREQUENCIES_HZ.size) { idx ->
                bandGainsDb.getOrElse(idx) { 0f }.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB)
            }
        }
        return copy(
            bandGainsDb = safeBands,
            bassBoost = bassBoost.coerceIn(0f, 1f),
            treble = treble.coerceIn(-1f, 1f),
            balance = balance.coerceIn(-1f, 1f),
            volume = volume.coerceIn(0f, 1f),
            speed = speed.coerceIn(0.5f, 2.0f),
            pitch = pitch.coerceIn(0.5f, 2.0f),
            visualizerBarCount = visualizerBarCount.coerceIn(MIN_SPECTRUM_BAR_COUNT, MAX_SPECTRUM_BAR_COUNT),
            visualizerSensitivity = visualizerSensitivity.coerceIn(0.5f, 2.5f),
            visualizerSmoothing = visualizerSmoothing.coerceIn(0.15f, 0.92f)
        )
    }

    fun withPreset(target: EqualizerPreset): MusicAudioSettings {
        if (target == EqualizerPreset.CUSTOM) return copy(preset = target)
        return copy(
            preset = target,
            bandGainsDb = target.bandGainsDb,
            bassBoost = target.bassBoost,
            treble = target.treble
        ).normalized()
    }
}

/**
 * Immutable snapshot of real FFT spectrum magnitudes and time-domain waveform
 * extracted directly from decoded PCM audio frames.
 */
@Immutable
data class SpectrumSnapshot(
    val bands: FloatArray = FloatArray(DEFAULT_SPECTRUM_BAR_COUNT),
    val peaks: FloatArray = FloatArray(DEFAULT_SPECTRUM_BAR_COUNT),
    val waveform: FloatArray = FloatArray(64),
    val bassEnergy: Float = 0f,
    val midEnergy: Float = 0f,
    val trebleEnergy: Float = 0f,
    val timestampMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpectrumSnapshot) return false
        return timestampMs == other.timestampMs &&
            bassEnergy == other.bassEnergy &&
            midEnergy == other.midEnergy &&
            trebleEnergy == other.trebleEnergy &&
            bands.contentEquals(other.bands) &&
            peaks.contentEquals(other.peaks) &&
            waveform.contentEquals(other.waveform)
    }

    override fun hashCode(): Int {
        var result = bands.contentHashCode()
        result = 31 * result + peaks.contentHashCode()
        result = 31 * result + waveform.contentHashCode()
        result = 31 * result + bassEnergy.hashCode()
        result = 31 * result + midEnergy.hashCode()
        result = 31 * result + trebleEnergy.hashCode()
        result = 31 * result + timestampMs.hashCode()
        return result
    }

    companion object {
        fun silent(barCount: Int = DEFAULT_SPECTRUM_BAR_COUNT): SpectrumSnapshot =
            SpectrumSnapshot(
                bands = FloatArray(barCount),
                peaks = FloatArray(barCount),
                waveform = FloatArray(64)
            )
    }
}
