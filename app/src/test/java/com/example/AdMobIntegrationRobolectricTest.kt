package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AdFormat
import com.example.ads.AdMobConfig
import com.example.ads.AdMobManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdMobIntegrationRobolectricTest {

    @Test
    fun defaultBuildConfig_isDormantWithGoogleSampleAppId() {
        val config = AdMobConfig.fromBuildConfig()
        assertFalse("AdMob must default to disabled before Play launch", config.enabled)
        assertTrue("AdMob must default to test mode during development", config.testMode)
        assertEquals(AdMobConfig.TEST_APP_ID, config.appId)
        assertTrue(config.hasValidAppId)
        assertFalse(config.hasProductionAppId)

        AdFormat.entries.forEach { format ->
            assertNull("Expected null unit ID for $format when disabled", config.resolveAdUnitId(format))
            assertFalse("Expected $format disabled by default", config.isFormatEnabled(format))
        }
    }

    @Test
    fun testMode_alwaysResolvesOfficialGoogleTestUnitIds() {
        val config = AdMobConfig(
            enabled = true,
            testMode = true,
            appId = AdMobConfig.TEST_APP_ID,
            bannerAdUnitId = "ca-app-pub-1234567890123456/1111111111",
            interstitialAdUnitId = "ca-app-pub-1234567890123456/2222222222",
            rewardedAdUnitId = "ca-app-pub-1234567890123456/3333333333",
            nativeAdUnitId = "ca-app-pub-1234567890123456/4444444444"
        )
        assertEquals(AdMobConfig.TEST_BANNER_UNIT_ID, config.resolveAdUnitId(AdFormat.BANNER))
        assertEquals(AdMobConfig.TEST_INTERSTITIAL_UNIT_ID, config.resolveAdUnitId(AdFormat.INTERSTITIAL))
        assertEquals(AdMobConfig.TEST_REWARDED_UNIT_ID, config.resolveAdUnitId(AdFormat.REWARDED))
        assertEquals(AdMobConfig.TEST_NATIVE_UNIT_ID, config.resolveAdUnitId(AdFormat.NATIVE))
    }

    @Test
    fun productionMode_rejectsMissingInvalidOrTestIdsAndAcceptsValidProductionIds() {
        // Missing production App ID & unit IDs -> safely null (never falls back to test IDs in prod!)
        val unconfiguredProd = AdMobConfig(
            enabled = true,
            testMode = false,
            appId = AdMobConfig.TEST_APP_ID,
            bannerAdUnitId = AdMobConfig.TEST_BANNER_UNIT_ID
        )
        AdFormat.entries.forEach { format ->
            assertNull("Must not serve ads without real production App ID", unconfiguredProd.resolveAdUnitId(format))
        }

        // Real production App ID, but test unit IDs & malformed IDs passed -> rejected
        val invalidUnitsProd = AdMobConfig(
            enabled = true,
            testMode = false,
            appId = "ca-app-pub-9876543210987654~1234567890",
            bannerAdUnitId = AdMobConfig.TEST_BANNER_UNIT_ID,
            interstitialAdUnitId = "invalid-id",
            rewardedAdUnitId = "",
            nativeAdUnitId = "ca-app-pub-9876543210987654/5555555555"
        )
        assertNull(invalidUnitsProd.resolveAdUnitId(AdFormat.BANNER))
        assertNull(invalidUnitsProd.resolveAdUnitId(AdFormat.INTERSTITIAL))
        assertNull(invalidUnitsProd.resolveAdUnitId(AdFormat.REWARDED))
        assertEquals("ca-app-pub-9876543210987654/5555555555", invalidUnitsProd.resolveAdUnitId(AdFormat.NATIVE))
    }

    @Test
    fun adMobManager_whenDisabled_neverBlocksAppFlowsOrThrows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AdMobManager(context, AdMobConfig.fromBuildConfig())

        var initDone = false
        manager.initialize { initDone = true }
        assertTrue(initDone)
        assertFalse(manager.state.value.isInitialized)
        assertFalse(manager.state.value.isEnabled)

        assertNull(manager.createBannerAdView(context))

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        var interstitialCompleted = false
        manager.showInterstitial(activity) { interstitialCompleted = true }
        assertTrue("Interstitial callback must always run immediately when disabled", interstitialCompleted)

        var rewardDismissed = false
        var rewardEarned = false
        manager.showRewarded(
            activity = activity,
            onUserEarnedReward = { rewardEarned = true },
            onDismissed = { earned ->
                rewardDismissed = true
                assertFalse(earned)
            }
        )
        assertTrue(rewardDismissed)
        assertFalse(rewardEarned)

        var nativeFailedMsg: String? = null
        manager.loadNativeAd(
            onLoaded = { throw AssertionError("Native ad should not load when disabled") },
            onFailed = { msg -> nativeFailedMsg = msg }
        )
        assertNotNull(nativeFailedMsg)
    }

    @Test
    fun androidManifest_declaresAdMobAppIdAndOptimizationFlags() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        val meta = appInfo.metaData
        assertNotNull(meta)
        assertEquals(AdMobConfig.TEST_APP_ID, meta.getString("com.google.android.gms.ads.APPLICATION_ID"))
        assertTrue(meta.getBoolean("com.google.android.gms.ads.flag.OPTIMIZE_INITIALIZATION", false))
        assertTrue(meta.getBoolean("com.google.android.gms.ads.flag.OPTIMIZE_AD_LOADING", false))
        assertTrue(meta.getBoolean("com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT", false))
    }
}
