package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class AdReward(
    val amount: Int,
    val type: String
)

data class AdMobState(
    val isEnabled: Boolean = false,
    val isTestMode: Boolean = true,
    val isInitialized: Boolean = false,
    val isInterstitialReady: Boolean = false,
    val isInterstitialLoading: Boolean = false,
    val isRewardedReady: Boolean = false,
    val isRewardedLoading: Boolean = false,
    val isNativeReady: Boolean = false,
    val isNativeLoading: Boolean = false,
    val lastError: String? = null
)

/**
 * Centralized, reusable manager for Google AdMob in VIDOX.
 *
 * Prepared for Banner, Interstitial, Rewarded, and Native ad formats.
 * - Completely dormant and zero-network when [config.enabled] is `false`.
 * - Never blocks core app functionality if ads fail to load, are unavailable, or are disabled.
 * - Uses official Google test ad unit IDs in test mode and validates production IDs strictly.
 */
class AdMobManager(
    context: Context,
    val config: AdMobConfig = AdMobConfig.fromBuildConfig(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val appContext: Context = context.applicationContext
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initializationStarted = AtomicBoolean(false)

    private val _state = MutableStateFlow(
        AdMobState(
            isEnabled = config.enabled,
            isTestMode = config.testMode
        )
    )
    val state: StateFlow<AdMobState> = _state.asStateFlow()

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var cachedNativeAd: NativeAd? = null

    @Volatile
    private var lastInterstitialShownAtMs: Long = 0L

    /**
     * Initializes the Google Mobile Ads SDK off the main thread when enabled and validly configured.
     * Safe to call multiple times; strictly a no-op when AdMob is disabled or unconfigured.
     */
    fun initialize(onReady: (() -> Unit)? = null) {
        if (!config.enabled) {
            onReady?.invoke()
            return
        }
        if (!config.hasValidAppId || (!config.testMode && !config.hasProductionAppId)) {
            updateError("AdMob App ID is not configured for production.")
            onReady?.invoke()
            return
        }
        if (_state.value.isInitialized) {
            onReady?.invoke()
            return
        }
        if (!initializationStarted.compareAndSet(false, true)) {
            return
        }

        ioScope.launch {
            runCatching {
                if (config.maxTestDevices.isNotEmpty()) {
                    val reqConfig = RequestConfiguration.Builder()
                        .setTestDeviceIds(config.maxTestDevices)
                        .build()
                    MobileAds.setRequestConfiguration(reqConfig)
                }
                MobileAds.initialize(appContext) {
                    _state.update { it.copy(isInitialized = true, lastError = null) }
                    onReady?.invoke()
                }
            }.onFailure { err ->
                initializationStarted.set(false)
                Log.w(TAG, "AdMob initialization skipped: ${err.localizedMessage}")
                updateError(err.localizedMessage ?: "AdMob initialization failed")
                onReady?.invoke()
            }
        }
    }

    fun isFormatEnabled(format: AdFormat): Boolean = config.isFormatEnabled(format)

    // -------------------------------------------------------------------------
    // Banner Ads
    // -------------------------------------------------------------------------

    fun createBannerAdView(
        context: Context,
        adSize: AdSize = AdSize.BANNER,
        onAdLoaded: (() -> Unit)? = null,
        onAdFailedToLoad: ((String) -> Unit)? = null
    ): AdView? {
        val unitId = config.resolveAdUnitId(AdFormat.BANNER) ?: return null
        return runCatching {
            AdView(context).apply {
                setAdSize(adSize)
                adUnitId = unitId
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        onAdLoaded?.invoke()
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        val msg = "Banner failed (${loadAdError.code}): ${loadAdError.message}"
                        Log.w(TAG, msg)
                        updateError(msg)
                        onAdFailedToLoad?.invoke(msg)
                    }
                }
                loadAd(buildAdRequest())
            }
        }.getOrElse { err ->
            val msg = err.localizedMessage ?: "Failed to create banner AdView"
            Log.w(TAG, msg)
            updateError(msg)
            onAdFailedToLoad?.invoke(msg)
            null
        }
    }

    fun computeAdaptiveBannerSize(context: Context, widthDp: Int): AdSize {
        val safeWidth = widthDp.coerceAtLeast(320)
        return runCatching {
            AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, safeWidth)
        }.getOrDefault(AdSize.BANNER)
    }

    // -------------------------------------------------------------------------
    // Interstitial Ads
    // -------------------------------------------------------------------------

    fun loadInterstitial(onLoaded: (() -> Unit)? = null, onFailed: ((String) -> Unit)? = null) {
        val unitId = config.resolveAdUnitId(AdFormat.INTERSTITIAL) ?: run {
            onFailed?.invoke("Interstitial ads are disabled or unconfigured")
            return
        }
        if (_state.value.isInterstitialLoading || interstitialAd != null) {
            if (interstitialAd != null) onLoaded?.invoke()
            return
        }

        _state.update { it.copy(isInterstitialLoading = true) }
        runCatching {
            InterstitialAd.load(
                appContext,
                unitId,
                buildAdRequest(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                        _state.update {
                            it.copy(
                                isInterstitialReady = true,
                                isInterstitialLoading = false,
                                lastError = null
                            )
                        }
                        onLoaded?.invoke()
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        interstitialAd = null
                        val msg = "Interstitial failed (${loadAdError.code}): ${loadAdError.message}"
                        Log.w(TAG, msg)
                        _state.update {
                            it.copy(
                                isInterstitialReady = false,
                                isInterstitialLoading = false,
                                lastError = msg
                            )
                        }
                        onFailed?.invoke(msg)
                    }
                }
            )
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Interstitial load error"
            _state.update {
                it.copy(
                    isInterstitialReady = false,
                    isInterstitialLoading = false,
                    lastError = msg
                )
            }
            onFailed?.invoke(msg)
        }
    }

    /**
     * Attempts to show a loaded interstitial if cooldown has elapsed.
     * Always invokes [onComplete] so user workflows are never blocked.
     */
    fun showInterstitial(activity: Activity, onComplete: () -> Unit) {
        val ad = interstitialAd
        if (!config.enabled || ad == null || isInterstitialOnCooldown()) {
            onComplete()
            return
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                lastInterstitialShownAtMs = clockMs()
                interstitialAd = null
                _state.update { it.copy(isInterstitialReady = false) }
            }

            override fun onAdDismissedFullScreenContent() {
                onComplete()
                loadInterstitial()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                interstitialAd = null
                val msg = "Interstitial show failed (${adError.code}): ${adError.message}"
                Log.w(TAG, msg)
                _state.update { it.copy(isInterstitialReady = false, lastError = msg) }
                onComplete()
                loadInterstitial()
            }
        }

        runCatching {
            ad.show(activity)
        }.onFailure { err ->
            interstitialAd = null
            updateError(err.localizedMessage ?: "Interstitial show exception")
            onComplete()
        }
    }

    internal fun isInterstitialOnCooldown(): Boolean {
        val lastShown = lastInterstitialShownAtMs
        if (lastShown == 0L) return false
        return (clockMs() - lastShown) < config.minInterstitialIntervalMs
    }

    // -------------------------------------------------------------------------
    // Rewarded Ads
    // -------------------------------------------------------------------------

    fun loadRewarded(onLoaded: (() -> Unit)? = null, onFailed: ((String) -> Unit)? = null) {
        val unitId = config.resolveAdUnitId(AdFormat.REWARDED) ?: run {
            onFailed?.invoke("Rewarded ads are disabled or unconfigured")
            return
        }
        if (_state.value.isRewardedLoading || rewardedAd != null) {
            if (rewardedAd != null) onLoaded?.invoke()
            return
        }

        _state.update { it.copy(isRewardedLoading = true) }
        runCatching {
            RewardedAd.load(
                appContext,
                unitId,
                buildAdRequest(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                        _state.update {
                            it.copy(
                                isRewardedReady = true,
                                isRewardedLoading = false,
                                lastError = null
                            )
                        }
                        onLoaded?.invoke()
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        rewardedAd = null
                        val msg = "Rewarded failed (${loadAdError.code}): ${loadAdError.message}"
                        Log.w(TAG, msg)
                        _state.update {
                            it.copy(
                                isRewardedReady = false,
                                isRewardedLoading = false,
                                lastError = msg
                            )
                        }
                        onFailed?.invoke(msg)
                    }
                }
            )
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Rewarded load error"
            _state.update {
                it.copy(
                    isRewardedReady = false,
                    isRewardedLoading = false,
                    lastError = msg
                )
            }
            onFailed?.invoke(msg)
        }
    }

    /**
     * Shows a loaded rewarded ad when available.
     * Never blocks core features: calls [onDismissed] immediately if unavailable or disabled.
     */
    fun showRewarded(
        activity: Activity,
        onUserEarnedReward: (AdReward) -> Unit,
        onDismissed: (rewardEarned: Boolean) -> Unit
    ) {
        val ad = rewardedAd
        if (!config.enabled || ad == null) {
            onDismissed(false)
            return
        }

        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                rewardedAd = null
                _state.update { it.copy(isRewardedReady = false) }
            }

            override fun onAdDismissedFullScreenContent() {
                onDismissed(earned)
                loadRewarded()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                rewardedAd = null
                val msg = "Rewarded show failed (${adError.code}): ${adError.message}"
                Log.w(TAG, msg)
                _state.update { it.copy(isRewardedReady = false, lastError = msg) }
                onDismissed(false)
                loadRewarded()
            }
        }

        runCatching {
            ad.show(activity) { rewardItem ->
                earned = true
                onUserEarnedReward(AdReward(amount = rewardItem.amount, type = rewardItem.type))
            }
        }.onFailure { err ->
            rewardedAd = null
            updateError(err.localizedMessage ?: "Rewarded show exception")
            onDismissed(false)
        }
    }

    // -------------------------------------------------------------------------
    // Native Ads
    // -------------------------------------------------------------------------

    fun loadNativeAd(
        onLoaded: (NativeAd) -> Unit,
        onFailed: ((String) -> Unit)? = null
    ) {
        val unitId = config.resolveAdUnitId(AdFormat.NATIVE) ?: run {
            onFailed?.invoke("Native ads are disabled or unconfigured")
            return
        }
        if (_state.value.isNativeLoading) return

        _state.update { it.copy(isNativeLoading = true) }
        runCatching {
            val loader = AdLoader.Builder(appContext, unitId)
                .forNativeAd { nativeAd ->
                    cachedNativeAd?.destroy()
                    cachedNativeAd = nativeAd
                    _state.update {
                        it.copy(
                            isNativeReady = true,
                            isNativeLoading = false,
                            lastError = null
                        )
                    }
                    onLoaded(nativeAd)
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        val msg = "Native ad failed (${loadAdError.code}): ${loadAdError.message}"
                        Log.w(TAG, msg)
                        _state.update {
                            it.copy(
                                isNativeReady = false,
                                isNativeLoading = false,
                                lastError = msg
                            )
                        }
                        onFailed?.invoke(msg)
                    }
                })
                .withNativeAdOptions(
                    NativeAdOptions.Builder()
                        .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                        .build()
                )
                .build()
            loader.loadAd(buildAdRequest())
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Native ad load error"
            _state.update {
                it.copy(
                    isNativeReady = false,
                    isNativeLoading = false,
                    lastError = msg
                )
            }
            onFailed?.invoke(msg)
        }
    }

    fun destroyNativeAd() {
        runCatching { cachedNativeAd?.destroy() }
        cachedNativeAd = null
        _state.update { it.copy(isNativeReady = false) }
    }

    fun clearAll() {
        interstitialAd = null
        rewardedAd = null
        destroyNativeAd()
        _state.update {
            it.copy(
                isInterstitialReady = false,
                isInterstitialLoading = false,
                isRewardedReady = false,
                isRewardedLoading = false
            )
        }
    }

    private fun buildAdRequest(): AdRequest = AdRequest.Builder().build()

    private fun updateError(message: String) {
        _state.update { it.copy(lastError = message) }
    }

    companion object {
        private const val TAG = "VidoxAdMob"
    }
}
