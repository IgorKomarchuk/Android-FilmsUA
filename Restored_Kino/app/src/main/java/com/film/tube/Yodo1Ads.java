package com.film.tube;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.film.tube.models.AdSettings;
import com.google.android.ump.UserMessagingPlatform;
import com.yodo1.mas.Yodo1Mas;
import com.yodo1.mas.ad.Yodo1MasAdValue;
import com.yodo1.mas.Yodo1MasSdkConfiguration;
import com.yodo1.mas.appopenad.Yodo1MasAppOpenAd;
import com.yodo1.mas.appopenad.Yodo1MasAppOpenAdListener;
import com.yodo1.mas.appopenad.Yodo1MasAppOpenAdRevenueListener;
import com.yodo1.mas.banner.Yodo1MasBannerAdListener;
import com.yodo1.mas.banner.Yodo1MasBannerAdSize;
import com.yodo1.mas.banner.Yodo1MasBannerAdRevenueListener;
import com.yodo1.mas.banner.Yodo1MasBannerAdView;
import com.yodo1.mas.error.Yodo1MasError;
import com.yodo1.mas.interstitial.Yodo1MasInterstitialAd;
import com.yodo1.mas.interstitial.Yodo1MasInterstitialAdListener;
import com.yodo1.mas.interstitial.Yodo1MasInterstitialAdRevenueListener;
import com.yodo1.mas.nativeads.Yodo1MasNativeAdRevenueListener;
import com.yodo1.mas.nativeads.Yodo1MasNativeAdView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import static com.film.tube.AdSession.Format.APP_OPEN;
import static com.film.tube.AdSession.Format.INTERSTITIAL;

public final class Yodo1Ads {
    private static final String TAG = "Yodo1Ads";
    private static final AdSession session = new AdSession();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static final Set<FrameLayout> banners = Collections.newSetFromMap(new WeakHashMap<>());
    private static final AdNavigation<Activity> navigation = new AdNavigation<>();
    private static AdSession.Show waitingForHost;
    private static Runnable showTimeout;
    private static final Runnable retryInit = () -> {
        if (session.canRetryInitialization()) refreshHost();
    };

    private Yodo1Ads() {}

    public static void applySettings(AdSettings remoteSettings) {
        session.setSettings(remoteSettings);
        if (!session.canLoadBanner()) releaseBanners();
    }

    public static AdSettings getSettings() {
        return session.settings();
    }

    public static void initialize(Activity activity, boolean canRequestAds) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        session.setConsent(canRequestAds);
        if (!canRequestAds) {
            releaseBanners();
            return;
        }
        refreshHost();
    }

    static void onBackground() {
        session.onBackground();
    }

    public static void suppressNextAppOpen() {
        session.suppressNextAppOpen();
    }

    static boolean consumeAppOpen() {
        return session.consumeAppOpen();
    }

    static void onHostFocused(Activity activity, boolean returning) {
        host = new WeakReference<>(activity);
        session.onHostFocused(SystemClock.elapsedRealtime());
        if (waitingForHost != null) finishFullscreen(waitingForHost);
        navigation.focus(activity);
        if (returning) showAppOpenIfReady(activity);
        refreshHost();
    }

    static void onHostPaused() {
        navigation.pause(host.get());
        host.clear();
    }

    static void onHostDestroyed(Activity activity) {
        navigation.destroy(activity);
        releaseBanner(activity.findViewById(R.id.banner_container));
    }

    private static boolean focused(Activity activity) {
        return activity != null && host.get() == activity && !activity.isFinishing()
                && !activity.isDestroyed() && activity.hasWindowFocus();
    }

    private static boolean eligibleHost(Activity activity) {
        if (!focused(activity)) return false;
        if (!UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) {
            session.setConsent(false);
            releaseBanners();
            return false;
        }
        return true;
    }

    // Resolve the currently focused screen after consent or initialization. Never queue a view or activity.
    private static void refreshHost() {
        Activity activity = host.get();
        if (!session.requestsAllowed()) return;
        boolean eligible = eligibleHost(activity);
        if (session.beginInitialization(eligible, SystemClock.elapsedRealtime())) {
            main.removeCallbacks(retryInit);
            try {
                AdDiagnostics.initError = 0;
                AnalyticsUtil.logDelivery("sdk","request",null);
                startMas(activity);
            } catch (RuntimeException error) {
                AdDiagnostics.initError = -1;
                initializationFailed();
                Log.w(TAG, "MAS initialization failed", error);
            }
            return;
        }
        if (!eligible || !session.ready()) return;
        addBanner(activity, activity.findViewById(R.id.banner_container));
        preload(activity);
    }

    private static void startMas(Activity activity) {
        Yodo1MasInterstitialAd.getInstance().autoDelayIfLoadFail = true;
        Yodo1MasAppOpenAd.getInstance().autoDelayIfLoadFail = true;
        setupAppOpenRevenueListener();
        setupInterstitialListener(null, "interstitial");
        setupAppOpenListener(null);

        Yodo1Mas mas = Yodo1Mas.getInstance();
        // UMP eligibility alone is insufficient for personalization. Do not write consent choices.
        mas.setPersonalizedState(false);
        mas.initMas(activity, Constant.YODO1_APP_KEY, new Yodo1Mas.InitListener() {
            @Override
            public void onMasInitSuccessful() {
                main.post(Yodo1Ads::onInitialized);
            }

            @Override
            public void onMasInitSuccessful(Yodo1MasSdkConfiguration configuration) {
                main.post(Yodo1Ads::onInitialized);
            }

            @Override
            public void onMasInitFailed(@NonNull Yodo1MasError error) {
                main.post(() -> {
                    AdDiagnostics.initError = error.getCode() == 0 ? -1 : error.getCode();
                    initializationFailed();
                });
                Log.w(TAG, "MAS init failed, code=" + error.getCode());
            }
        });
    }

    private static void initializationFailed() {
        AnalyticsUtil.logDelivery("sdk","load_failed",null);
        session.finishInitialization(false, SystemClock.elapsedRealtime());
        main.removeCallbacks(retryInit);
        if (session.canRetryInitialization()) main.postDelayed(retryInit, AdSession.FIRST_RETRY_MS);
    }

    private static void onInitialized() {
        if (session.finishInitialization(true, SystemClock.elapsedRealtime())) {
            AdDiagnostics.initError = 0;
            AnalyticsUtil.logDelivery("sdk","loaded",null);
            refreshHost();
        }
    }

    private static void preload(Activity activity) {
        if (session.canUse(INTERSTITIAL)) {
            try {
                Yodo1MasInterstitialAd ad = Yodo1MasInterstitialAd.getInstance();
                if (session.beginLoad(INTERSTITIAL, ad.isLoaded())) {
                    AnalyticsUtil.logDelivery("interstitial", "request", null);
                    ad.loadAd(activity);
                }
            } catch (RuntimeException error) {
                session.finishLoad(INTERSTITIAL);
                AnalyticsUtil.logDelivery("interstitial", "load_failed", null);
                Log.w(TAG, "Interstitial preload failed", error);
            }
        }
        if (session.canUse(APP_OPEN)) {
            try {
                Yodo1MasAppOpenAd ad = Yodo1MasAppOpenAd.getInstance();
                if (session.beginLoad(APP_OPEN, ad.isLoaded())) {
                    AnalyticsUtil.logDelivery("app_open", "request", null);
                    ad.loadAd(activity);
                }
            } catch (RuntimeException error) {
                session.finishLoad(APP_OPEN);
                AnalyticsUtil.logDelivery("app_open", "load_failed", null);
                Log.w(TAG, "App open preload failed", error);
            }
        }
    }

    public static void showInterstitialThen(Activity activity, String placement, Runnable navigate) {
        if (!focused(activity) || !navigation.begin(activity, navigate)) return;
        boolean showing = false;
        try {
            showing = tryInterstitial(activity, placement);
        } catch (RuntimeException error) {
            Log.w(TAG, "Interstitial unavailable", error);
        }
        if (!showing) continueNavigation();
    }

    private static boolean tryInterstitial(Activity activity, String placement) {
        long now = SystemClock.elapsedRealtime();
        if (!session.ready() || !eligibleHost(activity) || !session.shouldTryInterstitial(now)) return false;
        String currentPlacement = safeValue(placement, "interstitial");
        AnalyticsUtil.logDelivery("interstitial", "eligible", currentPlacement);
        Yodo1MasInterstitialAd ad = Yodo1MasInterstitialAd.getInstance();
        AdSession.Show attempt = session.beginReadyShow(INTERSTITIAL, ad.isLoaded());
        if (attempt == null) {
            AnalyticsUtil.logDelivery("interstitial", "not_ready", currentPlacement);
            return false;
        }
        try {
            setupInterstitialListener(attempt, currentPlacement);
            watchFullscreen(attempt, "interstitial", currentPlacement);
            AnalyticsUtil.logDelivery("interstitial", "show_attempt", currentPlacement);
            ad.showAd(activity, currentPlacement);
        } catch (RuntimeException error) {
            Log.w(TAG, "Interstitial show failed", error);
            failedToOpen(attempt, "interstitial", currentPlacement);
        }
        return true;
    }

    private static void continueNavigation() {
        Activity activity = host.get();
        navigation.complete(focused(activity) ? activity : null);
    }

    private static void watchFullscreen(AdSession.Show attempt, String format, String placement) {
        // Some adapters omit the terminal callback. Never navigate behind their window.
        showTimeout = () -> {
            if (session.pending(attempt)) AnalyticsUtil.logDelivery(format, "open_timeout", placement);
            if (focused(host.get())) finishFullscreen(attempt);
            else waitingForHost = attempt;
        };
        main.postDelayed(showTimeout, 10_000L);
    }

    private static void failedToOpen(AdSession.Show attempt, String format, String placement) {
        if (!session.pending(attempt)) return;
        AnalyticsUtil.logDelivery(format, "open_failed", placement);
        finishFullscreen(attempt);
    }

    private static void finishFullscreen(AdSession.Show attempt) {
        if (!session.finishShow(attempt, SystemClock.elapsedRealtime())) return;
        if (showTimeout != null) main.removeCallbacks(showTimeout);
        showTimeout = null;
        waitingForHost = null;
        if (attempt.format == INTERSTITIAL) continueNavigation();
        else refreshHost();
    }

    private static void showAppOpenIfReady(Activity activity) {
        long now = SystemClock.elapsedRealtime();
        if (!session.appOpenDue(now) || !eligibleHost(activity)) return;
        AdSession.Show attempt = null;
        try {
            Yodo1MasAppOpenAd ad = Yodo1MasAppOpenAd.getInstance();
            AnalyticsUtil.logDelivery("app_open", "eligible", "app_open");
            attempt = session.beginReadyShow(APP_OPEN, ad.isLoaded());
            if (attempt == null) {
                AnalyticsUtil.logDelivery("app_open", "not_ready", "app_open");
                return;
            }
            setupAppOpenListener(attempt);
            watchFullscreen(attempt, "app_open", "app_open");
            AnalyticsUtil.logDelivery("app_open", "show_attempt", "app_open");
            ad.showAd(activity);
        } catch (RuntimeException error) {
            failedToOpen(attempt, "app_open", "app_open");
            Log.w(TAG, "App open unavailable", error);
        }
    }

    private static final WeakHashMap<FrameLayout, BannerRetry> bannerRetry = new WeakHashMap<>();

    public static void addBanner(Activity activity, FrameLayout container) {
        if (container == null) return;
        if (!session.canLoadBanner()) {
            releaseBanner(container);
            return;
        }
        if (!eligibleHost(activity) || !banners.add(container)) return;
        BannerRetry slot = new BannerRetry();
        bannerRetry.put(container,slot);
        requestBanner(activity,container,slot);
    }

    private static void requestBanner(Activity activity, FrameLayout container, BannerRetry slot) {
        if (bannerRetry.get(container) != slot || !slot.begin()) return;
        String placement = activity instanceof ActivityVideoDetail ? "detail_banner" : "catalog_banner";
        try {
            Yodo1MasBannerAdView banner = new Yodo1MasBannerAdView(activity);
            banner.setAdSize(Yodo1MasBannerAdSize.Banner);
            banner.setAdPlacement(placement);
            banner.setAdListener(new Yodo1MasBannerAdListener() {
                @Override public void onBannerAdLoaded(Yodo1MasBannerAdView view) {
                    main.post(() -> {
                        if (view != banner || view.getParent() != container || bannerRetry.get(container) != slot || !slot.loaded()) return;
                        AdDiagnostics.loads++;
                        AdDiagnostics.bannerError = 0;
                        AnalyticsUtil.logDelivery("banner","loaded",placement);
                    });
                }
                @Override public void onBannerAdFailedToLoad(Yodo1MasBannerAdView view, Yodo1MasError error) {
                    main.post(() -> bannerFailed(container,slot,banner,placement,"load_failed",error == null ? -1 : error.getCode()));
                }
                @Override public void onBannerAdOpened(Yodo1MasBannerAdView view) {
                    main.post(() -> {
                        if (view == banner && view.getParent() == container && bannerRetry.get(container) == slot) {
                            AdDiagnostics.opens++;
                            AnalyticsUtil.logDelivery("banner","opened",placement);
                        }
                    });
                }
                @Override public void onBannerAdFailedToOpen(Yodo1MasBannerAdView view, Yodo1MasError error) {
                    main.post(() -> bannerFailed(container,slot,banner,placement,"open_failed",error == null ? -1 : error.getCode()));
                }
                @Override public void onBannerAdClosed(Yodo1MasBannerAdView view) {}
            });
            banner.setAdRevenueListener(new Yodo1MasBannerAdRevenueListener() {
                @Override public void onBannerAdPayRevenue(Yodo1MasBannerAdView view, Yodo1MasAdValue adValue) {
                    logAdRevenue(adValue, "banner", placement);
                }
            });
            container.addView(banner,new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER));
            AdDiagnostics.requests++;
            AdDiagnostics.retryPending = false;
            AnalyticsUtil.logDelivery("banner","request",placement);
            banner.loadAd();
            // A lost callback must not keep this container marked as loaded indefinitely.
            WeakReference<FrameLayout> ref = new WeakReference<>(container);
            WeakReference<Yodo1MasBannerAdView> ad = new WeakReference<>(banner);
            main.postAtTime(() -> {
                FrameLayout frame = ref.get();
                if (frame != null && slot.pending() && ad.get() != null)
                    bannerFailed(frame,slot,ad.get(),placement,"timeout",-2);
            },slot,SystemClock.uptimeMillis()+60000);
        } catch (RuntimeException unavailable) {
            bannerFailed(container,slot,null,placement,"load_failed",-1);
        }
    }

    private static void bannerFailed(FrameLayout container,BannerRetry slot,Yodo1MasBannerAdView view,
                                     String placement,String stage,int code) {
        if (bannerRetry.get(container) != slot || (view != null && view.getParent() != container)) return;
        main.removeCallbacksAndMessages(slot);
        long delay = slot.fail();
        AdDiagnostics.bannerError = code == 0 ? -1 : code;
        AdDiagnostics.retryPending = delay >= 0;
        AnalyticsUtil.logDelivery("banner",stage,placement);
        detachBanners(container);
        if (delay < 0) return;
        WeakReference<FrameLayout> ref = new WeakReference<>(container);
        main.postAtTime(() -> {
            FrameLayout frame = ref.get();
            if (frame == null || bannerRetry.get(frame) != slot) return;
            Activity activity = host.get();
            if (activity == null || activity.findViewById(R.id.banner_container) != frame
                    || !session.canLoadBanner() || !eligibleHost(activity) || !frame.isShown()) {
                releaseBanner(frame);
                return;
            }
            requestBanner(activity,frame,slot);
        },slot,SystemClock.uptimeMillis()+delay);
    }

    private static void releaseBanner(FrameLayout container) {
        if (container == null || !banners.remove(container)) return;
        BannerRetry slot = bannerRetry.remove(container);
        if (slot != null) {
            slot.close();
            main.removeCallbacksAndMessages(slot);
        }
        detachBanners(container);
    }

    private static void detachBanners(FrameLayout container) {

        for (int i = container.getChildCount() - 1; i >= 0; i--) {
            View child = container.getChildAt(i);
            if (child instanceof Yodo1MasBannerAdView) {
                try {
                    ((Yodo1MasBannerAdView) child).destroy();
                } catch (RuntimeException error) {
                    Log.w(TAG, "Banner cleanup failed", error);
                } finally {
                    container.removeView(child);
                }
            }
        }
    }

    private static void releaseBanners() {
        for (FrameLayout container : new ArrayList<>(banners)) releaseBanner(container);
    }

    private static void setupInterstitialListener(AdSession.Show attempt, String placement) {
        Yodo1MasInterstitialAd.getInstance().setAdRevenueListener(new Yodo1MasInterstitialAdRevenueListener() {
            @Override
            public void onInterstitialAdPayRevenue(Yodo1MasInterstitialAd ad, Yodo1MasAdValue adValue) {
                logAdRevenue(adValue, "interstitial", placement);
            }
        });


        Yodo1MasInterstitialAd.getInstance().setAdListener(new Yodo1MasInterstitialAdListener() {
            @Override public void onInterstitialAdLoaded(Yodo1MasInterstitialAd ad) {
                AnalyticsUtil.logDelivery("interstitial", "loaded", null);
                main.post(() -> session.finishLoad(INTERSTITIAL));
            }
            @Override public void onInterstitialAdFailedToLoad(Yodo1MasInterstitialAd ad, Yodo1MasError error) {
                AnalyticsUtil.logDelivery("interstitial", "load_failed", null);
                main.post(() -> session.finishLoad(INTERSTITIAL));
            }
            @Override public void onInterstitialAdOpened(Yodo1MasInterstitialAd ad) {
                main.post(() -> {
                    if (session.recordShow(attempt, SystemClock.elapsedRealtime())) {
                        AnalyticsUtil.logDelivery("interstitial", "opened", placement);
                    }
                });
            }
            @Override public void onInterstitialAdFailedToOpen(Yodo1MasInterstitialAd ad, Yodo1MasError error) {
                main.post(() -> failedToOpen(attempt, "interstitial", placement));
            }
            @Override public void onInterstitialAdClosed(Yodo1MasInterstitialAd ad) {
                main.post(() -> finishFullscreen(attempt));
            }
        });
    }

    private static void setupAppOpenListener(AdSession.Show attempt) {
        Yodo1MasAppOpenAd.getInstance().setAdListener(new Yodo1MasAppOpenAdListener() {
            @Override public void onAppOpenAdLoaded(Yodo1MasAppOpenAd ad) {
                AnalyticsUtil.logDelivery("app_open", "loaded", null);
                main.post(() -> session.finishLoad(APP_OPEN));
            }
            @Override public void onAppOpenAdFailedToLoad(Yodo1MasAppOpenAd ad, Yodo1MasError error) {
                AnalyticsUtil.logDelivery("app_open", "load_failed", null);
                main.post(() -> session.finishLoad(APP_OPEN));
            }
            @Override public void onAppOpenAdOpened(Yodo1MasAppOpenAd ad) {
                main.post(() -> {
                    if (session.recordShow(attempt, SystemClock.elapsedRealtime())) {
                        AnalyticsUtil.logDelivery("app_open", "opened", "app_open");
                    }
                });
            }
            @Override public void onAppOpenAdFailedToOpen(Yodo1MasAppOpenAd ad, Yodo1MasError error) {
                main.post(() -> failedToOpen(attempt, "app_open", "app_open"));
            }
            @Override public void onAppOpenAdClosed(Yodo1MasAppOpenAd ad) {
                main.post(() -> finishFullscreen(attempt));
            }
        });
    }

    private static void setupAppOpenRevenueListener() {
        Yodo1MasAppOpenAd.getInstance().setAdRevenueListener(new Yodo1MasAppOpenAdRevenueListener() {
            @Override
            public void onAppOpenAdPayRevenue(Yodo1MasAppOpenAd ad, Yodo1MasAdValue adValue) {
                logAdRevenue(adValue, "app_open", "app_open");
            }
        });
    }

    public static void trackNativeRevenue(Yodo1MasNativeAdView nativeAdView, String placement) {
        if (nativeAdView == null) return;
        final String safePlacement = safeValue(placement, "native");
        nativeAdView.setAdRevenueListener(new Yodo1MasNativeAdRevenueListener() {
            @Override
            public void onNativedAdPayRevenue(Yodo1MasNativeAdView view, Yodo1MasAdValue adValue) {
                logAdRevenue(adValue, "native", safePlacement);
            }
        });
    }

    private static void logAdRevenue(Yodo1MasAdValue adValue, String adFormat, String placement) {
        if (adValue == null) return;
        AnalyticsUtil.logAdRevenue(adValue.getNetworkName(), placement, adFormat,
                adValue.getRevenue(), adValue.getCurrency(), adValue.getRevenuePrecision());
    }

    private static String safeValue(String value, String fallback) {
        return value != null && !value.trim().isEmpty() ? value : fallback;
    }

    public static boolean canLoadNative() {
        return session.canLoadNative() && eligibleHost(host.get());
    }

    public static int nativeMainSectionInterval() {
        return getSettings().nativeMainSectionInterval();
    }

    public static int nativeRecommendedIndex() {
        return getSettings().nativeRecommendedIndex();
    }

    public static boolean isInitialized() {
        return session.ready();
    }
}
