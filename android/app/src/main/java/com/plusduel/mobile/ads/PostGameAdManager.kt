package com.plusduel.mobile.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages a deferred AdMob interstitial ad shown ONLY after a match or session finishes
 * when the player used at least one hint. Never interrupts active or between-round gameplay.
 */
class PostGameAdManager {

    private var interstitialAd: InterstitialAd? = null
    private var isLoading: Boolean = false
    private var isShowing: Boolean = false

    val isAdReady: Boolean
        get() = interstitialAd != null

    /**
     * Preloads an interstitial ad on the main thread if one is not already loaded or loading.
     */
    fun preload(context: Context) {
        if (interstitialAd != null || isLoading || isShowing) return
        val appContext = context.applicationContext
        isLoading = true

        runCatching {
            InterstitialAd.load(
                appContext,
                AdMobConfig.INTERSTITIAL_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        isLoading = false
                        interstitialAd = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        isLoading = false
                        interstitialAd = null
                    }
                }
            )
        }.onFailure {
            isLoading = false
            interstitialAd = null
        }
    }

    /**
     * Shows the preloaded interstitial if available, pausing audio while open and resuming
     * cleanly on dismiss or failure. If offline or not yet loaded, invokes [onFinished] immediately.
     */
    fun showIfReady(
        activity: Activity?,
        onPauseAudio: () -> Unit,
        onResumeAudio: () -> Unit,
        onFinished: () -> Unit = {}
    ) {
        if (activity == null || activity.isFinishing || activity.isDestroyed || isShowing) {
            onFinished()
            return
        }

        val ad = interstitialAd
        if (ad == null) {
            preload(activity)
            onFinished()
            return
        }

        interstitialAd = null
        isShowing = true
        val completed = AtomicBoolean(false)

        fun finishFlow(resumeAudio: Boolean) {
            if (completed.compareAndSet(false, true)) {
                isShowing = false
                ad.fullScreenContentCallback = null
                if (resumeAudio) {
                    onResumeAudio()
                }
                preload(activity)
                onFinished()
            }
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                onPauseAudio()
            }

            override fun onAdDismissedFullScreenContent() {
                finishFlow(resumeAudio = true)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                finishFlow(resumeAudio = true)
            }
        }

        onPauseAudio()
        runCatching {
            ad.show(activity)
        }.onFailure {
            finishFlow(resumeAudio = true)
        }
    }

    fun clear() {
        interstitialAd?.fullScreenContentCallback = null
        interstitialAd = null
        isLoading = false
        isShowing = false
    }
}
