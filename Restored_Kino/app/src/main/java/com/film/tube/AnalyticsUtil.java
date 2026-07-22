package com.film.tube;

import android.content.Context;
import android.os.Bundle;
import com.google.firebase.analytics.FirebaseAnalytics;

public class AnalyticsUtil {

    private static FirebaseAnalytics mFirebaseAnalytics;

    public static void init(Context context) {
        mFirebaseAnalytics = FirebaseAnalytics.getInstance(context);
    }

    // Log Screen Views
    public static void logScreenView(String screenName) {
        if (mFirebaseAnalytics == null) return;
        Bundle bundle = new Bundle();
        bundle.putString(FirebaseAnalytics.Param.SCREEN_NAME, screenName);
        bundle.putString(FirebaseAnalytics.Param.SCREEN_CLASS, screenName);
        mFirebaseAnalytics.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle);
    }

    // Log Video Events
    public static void logMovieSelected(String movieId, String title, String category) {
        if (mFirebaseAnalytics == null) return;
        Bundle bundle = new Bundle();
        bundle.putString(FirebaseAnalytics.Param.ITEM_ID, movieId);
        bundle.putString(FirebaseAnalytics.Param.ITEM_NAME, title);
        bundle.putString(FirebaseAnalytics.Param.ITEM_CATEGORY, category);
        mFirebaseAnalytics.logEvent(FirebaseAnalytics.Event.SELECT_CONTENT, bundle);
    }

    public static void logVideoPlay(String movieId, String title) {
        if (mFirebaseAnalytics == null) return;
        Bundle bundle = new Bundle();
        bundle.putString("movie_id", movieId);
        bundle.putString("movie_title", title);
        mFirebaseAnalytics.logEvent("watch_movie", bundle);
    }

    // Log Search
    public static void logSearch(String query) {
        if (mFirebaseAnalytics == null) return;
        Bundle bundle = new Bundle();
        bundle.putString(FirebaseAnalytics.Param.SEARCH_TERM, query);
        mFirebaseAnalytics.logEvent(FirebaseAnalytics.Event.SEARCH, bundle);
    }

    // --- AD REVENUE TRACKING ---
    public static void logAdRevenue(String adPlatform, String adSource, String adFormat, double revenue, String currency) {
        if (mFirebaseAnalytics == null) return;

        Bundle params = new Bundle();
        params.putString(FirebaseAnalytics.Param.AD_PLATFORM, adPlatform);
        params.putString(FirebaseAnalytics.Param.AD_SOURCE, adSource);
        params.putString(FirebaseAnalytics.Param.AD_FORMAT, adFormat);
        params.putDouble(FirebaseAnalytics.Param.VALUE, revenue);
        params.putString(FirebaseAnalytics.Param.CURRENCY, currency != null ? currency : "USD");
        mFirebaseAnalytics.logEvent(FirebaseAnalytics.Event.AD_IMPRESSION, params);
    }

    // Generic Event
    public static void logEvent(String eventName, Bundle bundle) {
        if (mFirebaseAnalytics == null) return;
        mFirebaseAnalytics.logEvent(eventName, bundle);
    }
}
