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

enum class VisualizerCategory(
    val labelEn: String,
    val labelAr: String
) {
    CLASSIC("Classic", "كلاسيكي"),
    CIRCULAR("Circular", "دائري"),
    THREE_D("3D", "ثلاثي الأبعاد"),
    FUTURISTIC("Futuristic & Tech", "مستقبلي وتقني"),
    ENERGY_PARTICLES("Particles & Light", "جسيمات وضوء"),
    ARTISTIC("Artistic", "فني")
}

enum class VisualizerStyle(
    val labelEn: String,
    val labelAr: String,
    val category: VisualizerCategory,
    val descEn: String,
    val descAr: String
) {
    // --- Classic & Wave ---
    CLASSIC_EQUALIZER(
        "Classic Equalizer", "معادل كلاسيكي", VisualizerCategory.CLASSIC,
        "Segmented retro EQ bars with peak caps", "أعمدة معادل مقطّعة مع مؤشرات ذروة"
    ),
    GRADIENT_SPECTRUM(
        "Gradient Spectrum", "طيف متدرج", VisualizerCategory.CLASSIC,
        "Smooth multi-color bars with floor reflection", "أشرطة متدرجة الألوان مع انعكاس سفلي"
    ),
    NEON_SPECTRUM(
        "Neon Spectrum", "طيف نيون", VisualizerCategory.CLASSIC,
        "Glowing neon gradient bars pulsing with audio", "أشرطة نيون متدرجة تتوهج مع قوة الصوت"
    ),
    WAVEFORM(
        "Waveform", "موجة صوتية", VisualizerCategory.CLASSIC,
        "Real-time PCM audio waveform trace", "موجة صوتية فورية من الإشارة الحقيقية"
    ),
    OSCILLOSCOPE_PRO(
        "Oscilloscope Pro", "راسم إشارة احترافي", VisualizerCategory.CLASSIC,
        "Precision phosphor grid with glowing dual trace", "شبكة قياس ضوئية مع موجة مزدوجة دقيقة"
    ),
    DIGITAL_OSCILLOSCOPE(
        "Digital Oscilloscope", "راسم إشارة رقمي", VisualizerCategory.CLASSIC,
        "Stepped multi-channel digital traces & ticks", "موجات إلكترونية رقمية متعددة القنوات"
    ),
    RAINBOW_RIBBON(
        "Rainbow Ribbon", "شريط قوس قزح", VisualizerCategory.CLASSIC,
        "Luminous multicolor ribbon flowing to frequencies", "شريط ضوئي ملون يتموج مع الموسيقى"
    ),
    INFINITY_WAVE(
        "Infinity Wave", "موجة اللانهاية", VisualizerCategory.CLASSIC,
        "Figure-8 loop undulating with bass and treble", "موجة بشكل رمز اللانهاية تتفاعل مع الترددات"
    ),
    FREQUENCY_WAVES(
        "Frequency Waves", "موجات ترددية", VisualizerCategory.CLASSIC,
        "Layered bass, mid & treble filled curves", "موجات متداخلة للجهير والوسط والترددات العالية"
    ),
    MIRROR_SPECTRUM(
        "Mirror Spectrum", "طيف مرآة", VisualizerCategory.CLASSIC,
        "Vertically mirrored symmetric frequency bars", "طيف صوتي متناظر أعلى وأسفل المحور"
    ),
    DUAL_SPECTRUM(
        "Dual Spectrum", "طيف مزدوج", VisualizerCategory.CLASSIC,
        "Two opposing mirrored spectrums from center", "طيفان متقابلان ينطلقان من المنتصف"
    ),
    SMOOTH_WAVE(
        "Smooth Wave", "موجة انسيابية", VisualizerCategory.CLASSIC,
        "Silky harmonic waves blended with FFT envelope", "موجات ناعمة متدرجة ومتناسقة مع الطيف"
    ),
    MINIMAL_SPECTRUM(
        "Minimal Spectrum", "طيف بسيط", VisualizerCategory.CLASSIC,
        "Clean slim rods with floating peak dots", "أعمدة نحيفة أنيقة مع نقاط ذروة عائمة"
    ),

    // --- Circular & Geometric ---
    CIRCULAR_SPECTRUM(
        "Circular Spectrum", "طيف دائري", VisualizerCategory.CIRCULAR,
        "Radial spectrum spikes orbiting a bass halo", "أشرطة دائرية تدور حول هالة جهير نابضة"
    ),
    RADIAL_BARS(
        "Radial Bars", "أعمدة شعاعية", VisualizerCategory.CIRCULAR,
        "360-degree luminous rays from a glowing core", "أشعة ضوئية ممتدة من مركز مضيء"
    ),
    CIRCULAR_WAVE(
        "Circular Wave", "موجة دائرية", VisualizerCategory.CIRCULAR,
        "Concentric closed wave rings reactive to audio", "موجات دائرية مغلقة تتفاعل مع الصوت"
    ),
    PULSE_SPECTRUM(
        "Pulse Spectrum", "طيف نبضي", VisualizerCategory.CIRCULAR,
        "Beat-synced bass orb with expanding shock rings", "نبضات مركزية متزامنة مع الإيقاع"
    ),
    GALAXY_RING(
        "Galaxy Ring", "حلقة المجرة", VisualizerCategory.CIRCULAR,
        "Pulsing orbital ring encircled by star dust", "حلقة مجرية نابضة تحيط بها نقاط ضوئية"
    ),
    SONIC_RADAR(
        "Sonic Radar", "رادار صوتي", VisualizerCategory.CIRCULAR,
        "Concentric radar pulses with frequency blips", "دوائر رادارية تنتشر من المركز مع نبضات"
    ),
    HOLOGRAPHIC_RADAR(
        "Holographic Radar", "رادار هولوغرافي", VisualizerCategory.CIRCULAR,
        "Segmented radar ring with sweeping scan arc", "رادار دائري بحلقات ومسح ضوئي متفاعل"
    ),
    SONIC_RINGS_3D(
        "3D Sonic Rings", "حلقات صوتية ثلاثية", VisualizerCategory.CIRCULAR,
        "Tilted perspective rings expanding with bass", "حلقات متداخلة بمنظور ثلاثي الأبعاد"
    ),
    AUDIO_MANDALA(
        "Audio Mandala", "ماندالا صوتية", VisualizerCategory.CIRCULAR,
        "Symmetric geometric petals blooming to FFT", "زخرفة هندسية دائرية تتفتح مع الترددات"
    ),
    VINYL_PULSE(
        "Vinyl Pulse", "نبض الفينيل", VisualizerCategory.CIRCULAR,
        "Spinning vinyl disc with glowing outer meters", "قرص دائري مع مؤشرات صوتية محيطة"
    ),
    WATER_RIPPLE(
        "Water Ripple", "تموجات مائية", VisualizerCategory.CIRCULAR,
        "Smooth expanding liquid ripples driven by sound", "تموجات مائية دائرية تتسع مع الإيقاع"
    ),
    GEOMETRY_BEATS(
        "Geometry Beats", "إيقاعات هندسية", VisualizerCategory.CIRCULAR,
        "Nested polygons rotating & scaling to beats", "أشكال هندسية متداخلة تتغير مع الموسيقى"
    ),
    REACTOR_CORE(
        "Reactor Core", "قلب المفاعل", VisualizerCategory.CIRCULAR,
        "Pulsing sci-fi energy core with power segments", "مفاعل طاقة دائري نابض بحلقات ضوئية"
    ),
    RADIAL_TIMER_RING(
        "Radial Timer Ring", "حلقة الطيف والعداد", VisualizerCategory.CIRCULAR,
        "Glowing cyan-to-purple ring, dots, bars & timer", "حلقة نيون متدرجة مع عداد زمني وأعمدة ونقاط متفاعلة"
    ),

    // --- 3D ---
    EQUALIZER_3D(
        "3D Equalizer", "معادل ثلاثي الأبعاد", VisualizerCategory.THREE_D,
        "Isometric shaded 3D bars with depth caps", "أشرطة بتأثير عمق ثلاثي الأبعاد"
    ),
    MOUNTAIN_SPECTRUM(
        "Mountain Spectrum", "طيف جبلي", VisualizerCategory.THREE_D,
        "Layered glowing mountain ridges from FFT bands", "قمم جبلية صوتية متدرجة حسب الترددات"
    ),
    TUNNEL_SPECTRUM(
        "Tunnel Spectrum", "طيف نفق", VisualizerCategory.THREE_D,
        "Concentric rounded tunnel pulsing with energy", "نفق طيفي متداخل ينبض مع الترددات"
    ),
    HOLOGRAM_SPECTRUM(
        "Hologram Spectrum", "طيف هولوغرافي", VisualizerCategory.THREE_D,
        "Translucent scanline holographic projection", "إسقاط هولوغرافي مضيء بخطوط مسح"
    ),
    AUDIO_LANDSCAPE_3D(
        "3D Audio Landscape", "تضاريس صوتية ثلاثية", VisualizerCategory.THREE_D,
        "Perspective wireframe terrain sculpted by FFT", "جبال شبكية ثلاثية الأبعاد تتشكل بالصوت"
    ),
    FLOATING_3D_BARS(
        "Floating 3D Bars", "أشرطة ثلاثية عائمة", VisualizerCategory.THREE_D,
        "Elevated 3D prisms hovering over shadows", "أشرطة عائمة بمنظور وعمق ثلاثي الأبعاد"
    ),
    CUBES_3D(
        "3D Cubes", "مكعبات ثلاثية الأبعاد", VisualizerCategory.THREE_D,
        "Stacked glowing isometric cubes per band", "مكعبات مضيئة ترتفع وتنخفض حسب الترددات"
    ),
    LASER_GRID(
        "Laser Grid", "شبكة الليزر", VisualizerCategory.THREE_D,
        "Perspective receding laser horizon & peaks", "شبكة ليزر ثلاثية الأبعاد مع قمم ترددية"
    ),
    CYBER_TUNNEL(
        "Cyber Tunnel", "نفق رقمي", VisualizerCategory.THREE_D,
        "Deep octagonal cyber corridor pulsing to bass", "نفق رقمي عميق تتفاعل إضاءته مع الموسيقى"
    ),
    INFINITY_TUNNEL(
        "Infinity Tunnel", "نفق اللانهاية", VisualizerCategory.THREE_D,
        "Endless glowing light portals echoing rhythm", "نفق ضوئي لانهائي يتفاعل مع الإيقاع"
    ),

    // --- Futuristic & Tech ---
    LED_MATRIX(
        "LED Matrix", "مصفوفة LED", VisualizerCategory.FUTURISTIC,
        "Dot-matrix LED columns with peak-hold indicator", "مصفوفة نقاط LED مضيئة مع حفظ الذروة"
    ),
    DIGITAL_MATRIX(
        "Digital Matrix", "مصفوفة رقمية", VisualizerCategory.FUTURISTIC,
        "Cascading digital code columns reacting to FFT", "أعمدة رقمية متساقطة تتفاعل مع الترددات"
    ),
    CRYSTAL_SPECTRUM(
        "Crystal Spectrum", "طيف كريستالي", VisualizerCategory.FUTURISTIC,
        "Faceted glass crystals refracting audio energy", "بلورات زجاجية مضيئة تتفاعل مع الصوت"
    ),
    SPECTRUM_HUD(
        "HUD Analyzer", "واجهة تحليل HUD", VisualizerCategory.FUTURISTIC,
        "Precision telemetry arcs & dB frequency ladder", "مؤشرات قياس مستقبلية للترددات والطاقة"
    ),

    // --- Energy, Light & Particles ---
    PARTICLE_SPECTRUM(
        "Particle Spectrum", "طيف جسيمات", VisualizerCategory.ENERGY_PARTICLES,
        "Glowing frequency particles & peak sparks", "جسيمات ضوئية تتفاعل مع أعمدة الترددات"
    ),
    FIRE_SPECTRUM(
        "Fire Spectrum", "طيف ناري", VisualizerCategory.ENERGY_PARTICLES,
        "Tapered amber-crimson flames per band", "ألسنة نار متدرجة لكل نطاق ترددي"
    ),
    INFERNO_FLAME(
        "Inferno Flame", "لهب الجحيم", VisualizerCategory.ENERGY_PARTICLES,
        "Roaring layered flame wall & rising embers", "ألسنة لهب قوية متوهجة تتفاعل مع الصوت"
    ),
    PLASMA_ENERGY(
        "Plasma Energy", "طاقة بلازما", VisualizerCategory.ENERGY_PARTICLES,
        "Electric plasma filaments radiating from core", "خيوط طاقة متوهجة تتحرك حسب الترددات"
    ),
    PLASMA_WAVES(
        "Plasma Waves", "موجات البلازما", VisualizerCategory.ENERGY_PARTICLES,
        "Vibrant layered plasma curves with bloom", "موجات طاقة ملونة متداخلة ومتحركة"
    ),
    ELECTRIC_STORM(
        "Electric Storm", "عاصفة كهربائية", VisualizerCategory.ENERGY_PARTICLES,
        "Branching lightning arcs driven by sharp peaks", "خطوط كهربائية متفرعة ونابضة مع الإيقاع"
    ),
    PARTICLE_GALAXY(
        "Particle Galaxy", "مجرة الجسيمات", VisualizerCategory.ENERGY_PARTICLES,
        "Spiral particle cloud expanding to music", "جسيمات ضوئية مجرية تتجمع وتتفرق"
    ),
    PARTICLE_EXPLOSION(
        "Particle Explosion", "انفجار الجسيمات", VisualizerCategory.ENERGY_PARTICLES,
        "Radial spark burst flying out on bass hits", "انفجار جسيمات ضوئية مع ضربات الجهير"
    ),
    LIGHT_TRAILS(
        "Light Trails", "خيوط ضوئية", VisualizerCategory.ENERGY_PARTICLES,
        "Sweeping glowing comet ribbons across spectrum", "خيوط ضوئية متدفقة تتراقص مع الترددات"
    ),
    DUAL_LASER(
        "Dual Laser", "ليزر مزدوج", VisualizerCategory.ENERGY_PARTICLES,
        "Two opposing laser fans crossing on energy", "شعاعان ضوئيان متقابلان يتفاعلان مع الصوت"
    ),
    MAGNETIC_FIELD(
        "Magnetic Field", "مجال مغناطيسي", VisualizerCategory.ENERGY_PARTICLES,
        "Warping dipole magnetic flux field lines", "خطوط مجال مغناطيسي متغيرة مع الإيقاع"
    ),

    // --- Artistic, Liquid & Galactic ---
    AURORA_RIBBON(
        "Aurora Ribbon", "شريط الشفق", VisualizerCategory.ARTISTIC,
        "Flowing northern-lights ribbons by band energy", "أشرطة شفق قطبي متدرجة الألوان"
    ),
    AURORA_FLOW(
        "Aurora Flow", "تدفق الشفق", VisualizerCategory.ARTISTIC,
        "Vertical drifting aurora curtains across night", "أضواء شفق قطبي متحركة بانسيابية"
    ),
    LIQUID_FLOW(
        "Liquid Flow", "تدفق سائل", VisualizerCategory.ARTISTIC,
        "Organic viscous fluid curves morphing smoothly", "موجات سائلة متدفقة ومتغيرة مع الموسيقى"
    ),
    LIQUID_SPECTRUM(
        "Liquid Spectrum", "طيف سائل", VisualizerCategory.ARTISTIC,
        "Overlapping translucent liquid audio waves", "موجات سائلة متداخلة تتغير مع الصوت"
    ),
    LIQUID_METAL(
        "Liquid Metal", "معدن سائل", VisualizerCategory.ARTISTIC,
        "Chrome silver mercury wave with highlights", "موجات معدنية فضية لامعة متحركة"
    ),
    GALAXY_VORTEX(
        "Galaxy Vortex", "دوامة المجرة", VisualizerCategory.ARTISTIC,
        "Spinning multi-arm spiral galaxy vortex", "مجرة حلزونية تدور وتتفاعل مع الموسيقى"
    ),
    SOUND_GALAXY(
        "Sound Galaxy", "مجرة الصوت", VisualizerCategory.ARTISTIC,
        "Starfield nebula points linked by frequencies", "نقاط ونجوم تشكل مجرة صوتية متفاعلة"
    ),
    DNA_SPECTRUM(
        "DNA Spectrum", "طيف الحمض النووي", VisualizerCategory.ARTISTIC,
        "Double-helix strands with frequency base pairs", "حلزون مزدوج يتحرك حسب الترددات"
    ),
    KINETIC_SHAPES(
        "Kinetic Shapes", "أشكال حركية", VisualizerCategory.ARTISTIC,
        "Orbiting geometric shapes dancing to beats", "أشكال هندسية حركية تتفاعل مع الإيقاع"
    ),
    KINETIC_TYPOGRAPHY(
        "Kinetic Typography", "خطوط حركية", VisualizerCategory.ARTISTIC,
        "Abstract bold VIDOX glyphs pulsing to rhythm", "حروف وأشكال مجردة تتحرك مع الإيقاع"
    )
}

enum class VisualizerSelectionMode(
    val labelEn: String,
    val labelAr: String
) {
    MANUAL("Manual Selection", "اختيار يدوي"),
    RANDOM_AUTO("Random Auto", "اختيار تلقائي عشوائي")
}

/**
 * Picks a random [VisualizerStyle] independently for each call while avoiding
 * repeating [previous] whenever more than one style is available.
 * Affects only visual style selection — never bar motion or FFT magnitudes.
 */
fun pickNextRandomVisualizerStyle(
    previous: VisualizerStyle?,
    available: List<VisualizerStyle> = VisualizerStyle.entries,
    random: kotlin.random.Random = kotlin.random.Random.Default
): VisualizerStyle {
    if (available.isEmpty()) return VisualizerStyle.CLASSIC_EQUALIZER
    if (available.size == 1) return available.first()
    val candidates = if (previous != null) available.filter { it != previous } else available
    val pool = if (candidates.isNotEmpty()) candidates else available
    return pool[random.nextInt(pool.size)]
}

/**
 * Optional visual rendering modifiers controlling glow, reflection, bass reactivity,
 * dynamic hue shifting, background ambiance, and lightweight performance mode.
 */
@Immutable
data class VisualizerRenderConfig(
    val dynamicColorEnabled: Boolean = false,
    val bassReaction: Float = 1.0f,
    val glowIntensity: Float = 0.65f,
    val reflectionEnabled: Boolean = true,
    val reflectionIntensity: Float = 0.35f,
    val backgroundEffectsEnabled: Boolean = false,
    val performanceMode: Boolean = false
)

val SLEEP_TIMER_PRESET_MINUTES: List<Int> = listOf(15, 30, 45, 60, 90, 120)

enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_TRACK,
    END_OF_PLAYLIST
}

@Immutable
data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val targetElapsedMs: Long = 0L,
    val totalDurationMs: Long = 0L,
    val remainingMs: Long = 0L,
    val armedTrackId: String? = null,
    val statusNoticeEn: String? = null,
    val statusNoticeAr: String? = null
) {
    val isActive: Boolean
        get() = mode != SleepTimerMode.OFF

    fun formatRemaining(): String {
        val totalSeconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format("%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }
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
    val visualizerStyle: VisualizerStyle = VisualizerStyle.CLASSIC_EQUALIZER,
    val visualizerSelectionMode: VisualizerSelectionMode = VisualizerSelectionMode.MANUAL,
    val visualizerPalette: VisualizerPalette = VisualizerPalette.VIDOX_NEON,
    val visualizerBarCount: Int = DEFAULT_SPECTRUM_BAR_COUNT,
    val visualizerSensitivity: Float = 1.2f,
    val visualizerSmoothing: Float = 0.68f,
    val dynamicColorEnabled: Boolean = false,
    val bassReaction: Float = 1.0f,
    val glowIntensity: Float = 0.65f,
    val reflectionEnabled: Boolean = true,
    val reflectionIntensity: Float = 0.35f,
    val backgroundEffectsEnabled: Boolean = false,
    val performanceMode: Boolean = false
) {
    fun renderConfig(): VisualizerRenderConfig = VisualizerRenderConfig(
        dynamicColorEnabled = dynamicColorEnabled,
        bassReaction = bassReaction,
        glowIntensity = if (performanceMode) 0f else glowIntensity,
        reflectionEnabled = reflectionEnabled && !performanceMode,
        reflectionIntensity = if (performanceMode) 0f else reflectionIntensity,
        backgroundEffectsEnabled = backgroundEffectsEnabled && !performanceMode,
        performanceMode = performanceMode
    )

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
            visualizerSmoothing = visualizerSmoothing.coerceIn(0.15f, 0.92f),
            bassReaction = bassReaction.coerceIn(0.4f, 2.0f),
            glowIntensity = glowIntensity.coerceIn(0f, 1.5f),
            reflectionIntensity = reflectionIntensity.coerceIn(0f, 1.0f)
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
