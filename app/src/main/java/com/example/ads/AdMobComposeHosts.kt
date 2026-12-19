package com.example.ads

import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.VidoxTokens
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView

/**
 * Reusable Compose host for adaptive AdMob Banner ads.
 * Renders nothing (0.dp) when AdMob is disabled, unconfigured, or fails to load.
 */
@Composable
fun VidoxBannerAdSlot(
    adMobManager: AdMobManager,
    modifier: Modifier = Modifier
) {
    if (!adMobManager.isFormatEnabled(AdFormat.BANNER)) return

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLoaded by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthDp = maxWidth.value.toInt().coerceAtLeast(320)
        val adView: AdView? = remember(widthDp, adMobManager) {
            val size = adMobManager.computeAdaptiveBannerSize(context, widthDp)
            adMobManager.createBannerAdView(
                context = context,
                adSize = size,
                onAdLoaded = { isLoaded = true },
                onAdFailedToLoad = { isLoaded = false }
            )
        }

        DisposableEffect(adView, lifecycleOwner) {
            if (adView == null) return@DisposableEffect onDispose {}
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> adView.resume()
                    Lifecycle.Event.ON_PAUSE -> adView.pause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                runCatching { adView.destroy() }
            }
        }

        if (adView != null && isLoaded) {
            AndroidView(
                factory = { adView },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admob_banner_slot")
            )
        }
    }
}

/**
 * Reusable Compose host for AdMob Native Advanced ads (ready for future placement).
 * Styled with active Material 3 color tokens and renders nothing when disabled or unloaded.
 */
@Composable
fun VidoxNativeAdSlot(
    adMobManager: AdMobManager,
    modifier: Modifier = Modifier
) {
    if (!adMobManager.isFormatEnabled(AdFormat.NATIVE)) return

    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }
    val colorScheme = MaterialTheme.colorScheme

    LaunchedEffect(adMobManager) {
        adMobManager.loadNativeAd(
            onLoaded = { ad -> nativeAd = ad },
            onFailed = { nativeAd = null }
        )
    }

    DisposableEffect(adMobManager) {
        onDispose {
            adMobManager.destroyNativeAd()
            nativeAd = null
        }
    }

    val loaded = nativeAd ?: return
    val textPrimary = colorScheme.onSurface.toArgb()
    val textSecondary = colorScheme.onSurfaceVariant.toArgb()
    val ctaBg = colorScheme.primary.toArgb()
    val ctaFg = colorScheme.onPrimary.toArgb()
    val badgeBg = colorScheme.primaryContainer.toArgb()
    val badgeFg = colorScheme.onPrimaryContainer.toArgb()

    Surface(
        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
        color = colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .testTag("admob_native_slot")
    ) {
        AndroidView(
            factory = { ctx ->
                NativeAdView(ctx).apply {
                    val container = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val pad = (12 * ctx.resources.displayMetrics.density).toInt()
                        setPadding(pad, pad, pad, pad)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val iconSize = (44 * ctx.resources.displayMetrics.density).toInt()
                    val iconView = ImageView(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                            marginEnd = (12 * ctx.resources.displayMetrics.density).toInt()
                        }
                    }
                    val textColumn = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val badgeView = TextView(ctx).apply {
                        text = "Ad"
                        textSize = 10f
                        setTextColor(badgeFg)
                        setBackgroundColor(badgeBg)
                        val hPad = (6 * ctx.resources.displayMetrics.density).toInt()
                        val vPad = (1 * ctx.resources.displayMetrics.density).toInt()
                        setPadding(hPad, vPad, hPad, vPad)
                    }
                    val headlineView = TextView(ctx).apply {
                        textSize = 14f
                        setTextColor(textPrimary)
                        maxLines = 1
                    }
                    val bodyView = TextView(ctx).apply {
                        textSize = 12f
                        setTextColor(textSecondary)
                        maxLines = 2
                    }
                    textColumn.addView(badgeView)
                    textColumn.addView(headlineView)
                    textColumn.addView(bodyView)

                    val ctaView = Button(ctx).apply {
                        textSize = 12f
                        setTextColor(ctaFg)
                        setBackgroundColor(ctaBg)
                        isAllCaps = false
                    }

                    container.addView(iconView)
                    container.addView(textColumn)
                    container.addView(ctaView)
                    addView(container)

                    this.iconView = iconView
                    this.headlineView = headlineView
                    this.bodyView = bodyView
                    this.callToActionView = ctaView
                }
            },
            update = { view ->
                (view.headlineView as? TextView)?.text = loaded.headline.orEmpty()
                (view.bodyView as? TextView)?.text = loaded.body.orEmpty()
                (view.callToActionView as? Button)?.text = loaded.callToAction.orEmpty()
                val iconDrawable = loaded.icon?.drawable
                val iconImg = view.iconView as? ImageView
                if (iconDrawable != null && iconImg != null) {
                    iconImg.setImageDrawable(iconDrawable)
                    iconImg.visibility = android.view.View.VISIBLE
                } else {
                    iconImg?.visibility = android.view.View.GONE
                }
                view.setNativeAd(loaded)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(0.dp)
        )
    }
}
