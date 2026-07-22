package com.film.tube.models;

import java.io.Serializable;

public class AdSettings implements Serializable {
    public Boolean ads_enabled;
    public Boolean app_open_enabled;
    public Boolean banner_enabled;
    public Boolean native_enabled;
    public Boolean interstitial_enabled;
    public Integer interstitial_every_clicks;
    public Integer interstitial_min_seconds;
    public Integer max_interstitial_per_session;
    public Integer native_main_section_interval;
    public Integer native_recommended_index;
    public Integer app_open_min_seconds;

    public AdSettings() {
        // Required for Firestore
    }

    public static AdSettings defaults() {
        AdSettings settings = new AdSettings();
        settings.ads_enabled = true;
        settings.app_open_enabled = true;
        settings.banner_enabled = true;
        settings.native_enabled = true;
        settings.interstitial_enabled = true;
        settings.interstitial_every_clicks = 3;
        settings.interstitial_min_seconds = 90;
        settings.max_interstitial_per_session = 4;
        settings.native_main_section_interval = 2;
        settings.native_recommended_index = 3;
        settings.app_open_min_seconds = 180;
        return settings;
    }

    public boolean adsEnabled() {
        return enabled(ads_enabled, true);
    }

    public boolean appOpenEnabled() {
        return adsEnabled() && enabled(app_open_enabled, true);
    }

    public boolean bannerEnabled() {
        return adsEnabled() && enabled(banner_enabled, true);
    }

    public boolean nativeEnabled() {
        return adsEnabled() && enabled(native_enabled, true);
    }

    public boolean interstitialEnabled() {
        return adsEnabled() && enabled(interstitial_enabled, true);
    }

    public int interstitialEveryClicks() {
        return atLeast(interstitial_every_clicks, 3, 1);
    }

    public int interstitialMinSeconds() {
        return atLeast(interstitial_min_seconds, 90, 30);
    }

    public int maxInterstitialPerSession() {
        return atLeast(max_interstitial_per_session, 4, 1);
    }

    public int nativeMainSectionInterval() {
        return atLeast(native_main_section_interval, 2, 1);
    }

    public int nativeRecommendedIndex() {
        return atLeast(native_recommended_index, 3, 1);
    }

    public int appOpenMinSeconds() {
        return atLeast(app_open_min_seconds, 180, 60);
    }

    private static boolean enabled(Boolean value, boolean fallback) {
        return value != null ? value : fallback;
    }

    private static int atLeast(Integer value, int fallback, int min) {
        int resolved = value != null ? value : fallback;
        return Math.max(min, resolved);
    }
}
