package dev.ehssan.libro

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One small banner at the bottom of the shelf screen — never inside the reader.
 * Uses Google's TEST ad unit; put your real ad unit id in BANNER_ID (and your app id in the manifest) before publishing.
 */
object Ads {
    /** Google's public test banner unit. Replace with your own ad unit id from AdMob. */
    const val BANNER_ID = "ca-app-pub-3940256099942544/9214589741"

    /** Turn ads off completely (e.g. for a build without ads). */
    const val ENABLED = true

    private val started = AtomicBoolean(false)

    /** Asks for consent where the law requires it (EU/UK), then starts the SDK and calls [ready]. */
    fun start(a: Activity, ready: () -> Unit) {
        if (!ENABLED) return
        val ci = UserMessagingPlatform.getConsentInformation(a)
        fun go() {
            if (ci.canRequestAds() && started.compareAndSet(false, true)) {
                MobileAds.initialize(a.applicationContext) { }
            }
            if (ci.canRequestAds()) ready()
        }
        ci.requestConsentInfoUpdate(a, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(a) { go() }
        }, { go() })
        if (ci.canRequestAds()) go()
    }

    fun privacyOptionsRequired(a: Activity) =
        UserMessagingPlatform.getConsentInformation(a).privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyOptions(a: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(a) { }
    }

    /** Builds an adaptive banner inside [holder]; [loaded] is called with its height in px once an ad is there. */
    fun banner(a: Activity, holder: FrameLayout, loaded: (Int) -> Unit) {
        val dm = a.resources.displayMetrics
        val wdp = (dm.widthPixels / dm.density).toInt()
        val v = AdView(a)
        v.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, wdp))
        v.adUnitId = BANNER_ID
        v.adListener = object : AdListener() {
            override fun onAdLoaded() {
                holder.visibility = View.VISIBLE
                loaded(v.adSize?.getHeightInPixels(a) ?: 0)
            }

            override fun onAdFailedToLoad(e: LoadAdError) {
                holder.visibility = View.GONE
                loaded(0)
            }
        }
        holder.addView(v, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
        v.loadAd(AdRequest.Builder().build())
    }
}
