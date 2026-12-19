package com.example.ads

import com.example.BuildConfig

enum class AdFormat {
    BANNER,
    INTERSTITIAL,
    REWARDED,
    NATIVE
}

/**
 * Centralized, immutable configuration for Google AdMob in VIDOX.
 *
 * All production IDs are intentionally empty by default and [enabled] defaults to `false`
 * so the application operates cleanly without any AdMob account or live ads until activated
 * after publishing on Google Play.
 */
data class AdMobConfig(
    val enabled: Boolean = false,
    val testMode: Boolean = true,
    val appId: String = TEST_APP_ID,
    val bannerAdUnitId: String = "",
    val interstitialAdUnitId: String = "",
    val rewardedAdUnitId: String = "",
    val nativeAdUnitId: String = "",
    val minInterstitialIntervalMs: Long = DEFAULT_INTERSTITIAL_COOLDOWN_MS,
    val maxTestDevices: List<String> = emptyList()
) {
    val hasValidAppId: Boolean
        get() = isValidAppIdFormat(appId)

    val hasProductionAppId: Boolean
        get() = hasValidAppId && appId != TEST_APP_ID

    /**
     * Resolves the effective ad unit ID for the given [format].
     *
     * - Returns `null` when ads are disabled (`enabled == false`) so zero requests are sent.
     * - In `testMode == true`, ALWAYS returns Google's official test ad unit ID for safety.
     * - In `testMode == false`, returns the configured production ID ONLY if it matches the
     *   official AdMob unit ID format and is NOT one of Google's sample test IDs.
     */
    fun resolveAdUnitId(format: AdFormat): String? {
        if (!enabled) return null

        if (testMode) {
            return when (format) {
                AdFormat.BANNER -> TEST_BANNER_UNIT_ID
                AdFormat.INTERSTITIAL -> TEST_INTERSTITIAL_UNIT_ID
                AdFormat.REWARDED -> TEST_REWARDED_UNIT_ID
                AdFormat.NATIVE -> TEST_NATIVE_UNIT_ID
            }
        }

        if (!hasProductionAppId) return null

        val candidate = when (format) {
            AdFormat.BANNER -> bannerAdUnitId
            AdFormat.INTERSTITIAL -> interstitialAdUnitId
            AdFormat.REWARDED -> rewardedAdUnitId
            AdFormat.NATIVE -> nativeAdUnitId
        }.trim()

        if (!isValidAdUnitIdFormat(candidate)) return null
        if (candidate in ALL_TEST_UNIT_IDS) return null
        return candidate
    }

    fun isFormatEnabled(format: AdFormat): Boolean = resolveAdUnitId(format) != null

    companion object {
        // Official Google Mobile Ads SDK sample/test IDs for Android development & testing
        const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
        const val TEST_BANNER_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
        const val TEST_INTERSTITIAL_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
        const val TEST_REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"
        const val TEST_NATIVE_UNIT_ID = "ca-app-pub-3940256099942544/2247696110"

        const val DEFAULT_INTERSTITIAL_COOLDOWN_MS = 2L * 60L * 1000L

        private val ALL_TEST_UNIT_IDS = setOf(
            TEST_BANNER_UNIT_ID,
            TEST_INTERSTITIAL_UNIT_ID,
            TEST_REWARDED_UNIT_ID,
            TEST_NATIVE_UNIT_ID
        )

        private val APP_ID_REGEX = Regex("^ca-app-pub-\\d{16}~\\d{10}$")
        private val AD_UNIT_ID_REGEX = Regex("^ca-app-pub-\\d{16}/\\d{10}$")

        fun isValidAppIdFormat(value: String): Boolean = APP_ID_REGEX.matches(value.trim())

        fun isValidAdUnitIdFormat(value: String): Boolean = AD_UNIT_ID_REGEX.matches(value.trim())

        /**
         * Builds configuration from Gradle-injected [BuildConfig] fields.
         * Defaults to disabled + Google test App ID when no production config is supplied.
         */
        fun fromBuildConfig(): AdMobConfig {
            return AdMobConfig(
                enabled = BuildConfig.ADMOB_ENABLED,
                testMode = BuildConfig.ADMOB_TEST_MODE,
                appId = BuildConfig.ADMOB_APP_ID,
                bannerAdUnitId = BuildConfig.ADMOB_BANNER_AD_UNIT_ID,
                interstitialAdUnitId = BuildConfig.ADMOB_INTERSTITIAL_AD_UNIT_ID,
                rewardedAdUnitId = BuildConfig.ADMOB_REWARDED_AD_UNIT_ID,
                nativeAdUnitId = BuildConfig.ADMOB_NATIVE_AD_UNIT_ID
            )
        }
    }
}
