package com.film.tube;

import android.app.Activity;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.film.tube.models.AdSettings;
import com.yodo1.mas.Yodo1Mas;
import com.yodo1.mas.Yodo1MasSdkConfiguration;
import com.yodo1.mas.appopenad.Yodo1MasAppOpenAd;
import com.yodo1.mas.banner.Yodo1MasBannerAdSize;
import com.yodo1.mas.banner.Yodo1MasBannerAdView;
import com.yodo1.mas.error.Yodo1MasError;
import com.yodo1.mas.interstitial.Yodo1MasInterstitialAd;

import java.util.ArrayList;
import java.util.List;

public final class Yodo1Ads {
    private static final String TAG = "Yodo1Ads";
    private static boolean initialized;
    private static boolean initializing;
    private static AdSettings settings = AdSettings.defaults();
    private static int interstitialClickCounter;
    private static int interstitialShownThisSession;
    private static long lastInterstitialShownAt;
    private static long lastAppOpenShownAt;
    private static final List<Runnable> pendingActions = new ArrayList<>();

    private Yodo1Ads() {}

    public static void applySettings(AdSettings remoteSettings) {
        settings = remoteSettings != null ? remoteSettings : AdSettings.defaults();
        Log.d(TAG, "Ad settings applied: ads=" + settings.adsEnabled()
                + " banner=" + settings.bannerEnabled()
                + " native=" + settings.nativeEnabled()
                + " interstitial=" + settings.interstitialEnabled()
                + " everyClicks=" + settings.interstitialEveryClicks()
                + " cooldownSec=" + settings.interstitialMinSeconds());
    }

    public static AdSettings getSettings() {
        return settings;
    }

    public static void initialize(Activity activity, boolean canRequestPersonalizedAds) {
        if (!settings.adsEnabled()) {
            Log.d(TAG, "Ads disabled by remote settings; skipping MAS init");
            return;
        }
        if (initialized || initializing) return;
        initializing = true;

        Log.d(TAG, "Starting Yodo1 MAS init, personalized=" + canRequestPersonalizedAds);

        Yodo1MasInterstitialAd.getInstance().autoDelayIfLoadFail = true;
        Yodo1MasAppOpenAd.getInstance().autoDelayIfLoadFail = true;

        Yodo1Mas.getInstance().setCOPPA(false);
        Yodo1Mas.getInstance().setGDPR(true);
        Yodo1Mas.getInstance().setCCPA(false);

        Yodo1Mas.getInstance().initMas(activity, Constant.YODO1_APP_KEY, new Yodo1Mas.InitListener() {
            @Override
            public void onMasInitSuccessful() {
                onInitialized(activity);
            }

            @Override
            public void onMasInitSuccessful(Yodo1MasSdkConfiguration configuration) {
                onInitialized(activity);
            }

            @Override
            public void onMasInitFailed(@NonNull Yodo1MasError error) {
                Log.e(TAG, "Yodo1 MAS init FAILED: code=" + error.getCode()
                        + " msg=" + error.getMessage());
                initializing = false;
                pendingActions.clear();
            }
        });
    }

    private static void onInitialized(Activity activity) {
        Log.d(TAG, "Yodo1 MAS initialized successfully");
        initialized = true;
        initializing = false;
        if (settings.interstitialEnabled()) {
            Yodo1MasInterstitialAd.getInstance().loadAd(activity);
        }
        if (settings.appOpenEnabled()) {
            Yodo1MasAppOpenAd.getInstance().loadAd(activity);
        }

        for (Runnable action : pendingActions) {
            action.run();
        }
        pendingActions.clear();
    }

    public static void showInterstitialIfReady(Activity activity) {
        showInterstitialIfReady(activity, "movie_open");
    }

    public static void showInterstitialIfReady(Activity activity, String placement) {
        if (!initialized || !settings.interstitialEnabled()) return;

        interstitialClickCounter++;
        if (interstitialClickCounter < settings.interstitialEveryClicks()) {
            Log.d(TAG, "Interstitial skipped by click interval: " + interstitialClickCounter);
            return;
        }

        long now = System.currentTimeMillis();
        long cooldownMs = settings.interstitialMinSeconds() * 1000L;
        if (now - lastInterstitialShownAt < cooldownMs) {
            Log.d(TAG, "Interstitial skipped by cooldown");
            return;
        }

        if (interstitialShownThisSession >= settings.maxInterstitialPerSession()) {
            Log.d(TAG, "Interstitial skipped by session cap");
            return;
        }

        interstitialClickCounter = 0;
        if (Yodo1MasInterstitialAd.getInstance().isLoaded()) {
            Yodo1MasInterstitialAd.getInstance().showAd(activity, placement);
            interstitialShownThisSession++;
            lastInterstitialShownAt = now;
            Log.d(TAG, "Interstitial shown: " + placement);
        }
        Yodo1MasInterstitialAd.getInstance().loadAd(activity);
    }

    public static void showAppOpenIfReady(Activity activity) {
        if (!initialized || !settings.appOpenEnabled() || activity == null) return;

        long now = System.currentTimeMillis();
        long cooldownMs = settings.appOpenMinSeconds() * 1000L;
        if (now - lastAppOpenShownAt < cooldownMs) {
            Log.d(TAG, "App open skipped by cooldown");
            return;
        }

        if (Yodo1MasAppOpenAd.getInstance().isLoaded()) {
            Yodo1MasAppOpenAd.getInstance().showAd(activity);
            lastAppOpenShownAt = now;
            Log.d(TAG, "App open ad shown");
        } else {
            Yodo1MasAppOpenAd.getInstance().loadAd(activity);
        }
    }

    public static void addBanner(Activity activity, FrameLayout container) {
        if (container == null) return;
        if (!settings.bannerEnabled()) {
            container.removeAllViews();
            Log.d(TAG, "Banner skipped by remote settings");
            return;
        }

        if (!initialized) {
            Log.d(TAG, "SDK not ready yet, queueing banner load");
            pendingActions.add(() -> addBannerInternal(activity, container));
            return;
        }
        addBannerInternal(activity, container);
    }

    private static void addBannerInternal(Activity activity, FrameLayout container) {
        if (!settings.bannerEnabled()) return;
        container.removeAllViews();

        Yodo1MasBannerAdView banner = new Yodo1MasBannerAdView(activity);
        banner.setAdSize(Yodo1MasBannerAdSize.Banner);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        container.addView(banner, params);
        banner.loadAd();
        Log.d(TAG, "Banner ad loadAd() called");
    }

    public static boolean canLoadNative() {
        return initialized && settings.nativeEnabled();
    }

    public static int nativeMainSectionInterval() {
        return settings.nativeMainSectionInterval();
    }

    public static int nativeRecommendedIndex() {
        return settings.nativeRecommendedIndex();
    }

    public static boolean isInitialized() {
        return initialized;
    }
}