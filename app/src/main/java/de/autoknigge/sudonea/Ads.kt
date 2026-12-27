package de.autoknigge.sudonea

import android.app.Activity
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView
import android.graphics.Color as AColor
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/** Einwilligungsabfrage (Google UMP), Banner am Fuß der App. */
class AdsController(private val activity: Activity) {
    var ready by mutableStateOf(false)
        private set
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    /** Native Anzeige für das Gewonnen-Fenster, vorab geladen. */
    var nativeAd by mutableStateOf<NativeAd?>(null)
        private set
    private var nativeLoading = false

    /** Native Anzeige für das Hauptmenü. */
    var homeAd by mutableStateOf<NativeAd?>(null)
        private set
    private var homeLoading = false
    private val startedAt = System.currentTimeMillis()
    private var startShown = false

    private var started = false
    private var initialized = false

    fun start() {
        if (started) return
        started = true
        val info = UserMessagingPlatform.getConsentInformation(activity)
        if (info.canRequestAds()) init()
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    privacyOptionsRequired = info.privacyOptionsRequirementStatus ==
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    if (info.canRequestAds()) init()
                }
            },
            { if (info.canRequestAds()) init() }
        )
        privacyOptionsRequired = info.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            if (UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) init()
        }
    }

    private fun init() {
        if (initialized) return
        initialized = true
        MobileAds.initialize(activity) { }
        ready = true
        loadStart()
        loadNative()
    }

    /** Startanzeige: nur beim Kaltstart, nur wenn sie rasch geladen ist und die App noch vorn liegt. */
    private fun loadStart() {
        AppOpenAd.load(activity, BuildConfig.ADMOB_START_ID, AdRequest.Builder().build(),
            object : AppOpenAd.AppOpenAdLoadCallback() {
                override fun onAdLoaded(ad: AppOpenAd) {
                    val frisch = System.currentTimeMillis() - startedAt < 8_000
                    val vorn = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
                        ?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true
                    if (!startShown && frisch && vorn && !activity.isFinishing) {
                        startShown = true
                        ad.show(activity)
                    }
                }
            })
    }

    /** Lädt eine Native-Anzeige für das nächste Gewonnen-Fenster. */
    fun loadNative() {
        if (!ready || nativeLoading || nativeAd != null) return
        nativeLoading = true
        AdLoader.Builder(activity, BuildConfig.ADMOB_NATIVE_ID)
            .forNativeAd { ad ->
                nativeLoading = false
                if (activity.isDestroyed) { ad.destroy(); return@forNativeAd }
                nativeAd = ad
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) { nativeLoading = false }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().build())
            .build().loadAd(AdRequest.Builder().build())
    }

    /** Lädt die Native-Anzeige für das Hauptmenü (nur wenn Werbung erlaubt ist). */
    fun loadHomeNative() {
        if (!ready || homeLoading || homeAd != null) return
        homeLoading = true
        AdLoader.Builder(activity, BuildConfig.ADMOB_NATIVE_HOME_ID)
            .forNativeAd { ad ->
                homeLoading = false
                if (activity.isDestroyed) { ad.destroy(); return@forNativeAd }
                homeAd = ad
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) { homeLoading = false }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().build())
            .build().loadAd(AdRequest.Builder().build())
    }

    fun releaseHomeNative() {
        homeAd?.destroy()
        homeAd = null
    }

    /** Nach dem Anzeigen die verbrauchte Anzeige freigeben und die nächste laden. */
    fun nativeVerbraucht() {
        nativeAd?.destroy()
        nativeAd = null
        loadNative()
    }
}

/** Banner am Fuß. Der Platz ist fest reserviert, das Layout springt also nicht. */
@Composable
fun BannerBar(ads: AdsController) {
    val ctx = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    Box(Modifier.fillMaxWidth().height(60.dp)) {
        if (ads.ready) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = {
                    AdView(it).apply {
                        adUnitId = BuildConfig.ADMOB_BANNER_ID
                        setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp))
                        var retries = 0
                        val h = Handler(Looper.getMainLooper())
                        adListener = object : AdListener() {
                            override fun onAdLoaded() {
                                retries = 0
                            }

                            override fun onAdFailedToLoad(error: LoadAdError) {
                                if (retries >= 3) return
                                val wait = 30_000L shl retries
                                retries++
                                h.postDelayed({ loadAd(AdRequest.Builder().build()) }, wait)
                            }
                        }
                        loadAd(AdRequest.Builder().build())
                    }
                }
            )
        }
    }
}


/** Native Anzeige als Karte, deutlich als "Anzeige" gekennzeichnet. Nichts, solange keine geladen ist. */
@Composable
fun NativeCard(ads: AdsController, shown: NativeAd? = ads.nativeAd) {
    val ad = shown ?: return
    val ink = Palettes.cur.ink.toArgb()
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { c ->
            val dp = c.resources.displayMetrics.density
            val root = NativeAdView(c)
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt()) }
            val label = TextView(c).apply { text = "Anzeige"; textSize = 11f; setTextColor(ink) }
            col.addView(label)
            val kopf = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val icon = ImageView(c)
            kopf.addView(icon, LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt()).apply { rightMargin = (8 * dp).toInt() })
            val head = TextView(c).apply { textSize = 15f; setTextColor(ink); setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 2 }
            kopf.addView(head, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            col.addView(kopf)
            val media = MediaView(c)
            col.addView(media, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (130 * dp).toInt()).apply { topMargin = (6 * dp).toInt() })
            val body = TextView(c).apply { textSize = 12f; setTextColor(ink); maxLines = 2 }
            col.addView(body)
            val cta = Button(c).apply { isAllCaps = false; textSize = 13f }
            col.addView(cta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            root.addView(col)
            root.headlineView = head; root.bodyView = body; root.callToActionView = cta
            root.iconView = icon; root.mediaView = media
            root.tag = arrayOf(head, body, cta, icon, media)
            root
        },
        update = { v ->
            val root = v as NativeAdView
            @Suppress("UNCHECKED_CAST")
            val t = root.tag as Array<View>
            (t[0] as TextView).text = ad.headline
            (t[1] as TextView).apply { text = ad.body ?: ""; visibility = if (ad.body == null) View.GONE else View.VISIBLE }
            (t[2] as Button).apply { text = ad.callToAction ?: ""; visibility = if (ad.callToAction == null) View.GONE else View.VISIBLE }
            (t[3] as ImageView).apply {
                val i = ad.icon
                if (i != null) { setImageDrawable(i.drawable); visibility = View.VISIBLE } else visibility = View.GONE
            }
            ad.mediaContent?.let { (t[4] as MediaView).mediaContent = it }
            root.setNativeAd(ad)
        }
    )
}
