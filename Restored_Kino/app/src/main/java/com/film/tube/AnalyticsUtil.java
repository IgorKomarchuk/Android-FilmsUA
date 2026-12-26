package com.film.tube;

import android.content.Context;
import android.os.Bundle;
import com.google.firebase.analytics.FirebaseAnalytics;

public class AnalyticsUtil {

    private static volatile FirebaseAnalytics mFirebaseAnalytics;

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

    public static void logPlayback(String event, String id, String source) {
        Bundle params = new Bundle();
        if (id != null) params.putString(FirebaseAnalytics.Param.ITEM_ID, id);
        params.putString("source_type", source);
        logEvent(event, params);
    }

    public static void logSearchResults(int length, int results, boolean partial) {
        Bundle params = new Bundle();
        params.putLong("query_length", length);
        params.putLong("result_count", results);
        params.putLong("partial", partial ? 1 : 0);
        logEvent("catalog_search", params);
    }

    // Only the SDK paid callback may emit the standard revenue event.
    static void logAdRevenue(String network, String placement, String format, double revenue,
                             String currency, String precision) {
        if (mFirebaseAnalytics == null) return;
        String unit = currency == null ? "" : currency.trim().toUpperCase(java.util.Locale.ROOT);
        if (!Double.isFinite(revenue) || revenue < 0 || !unit.matches("[A-Z]{3}")) {
            logDelivery(format, "invalid_value", placement);
            return;
        }
        Bundle params = new Bundle();
        params.putString(FirebaseAnalytics.Param.AD_PLATFORM, "Yodo1");
        if (network != null && !network.trim().isEmpty() && !"null".equalsIgnoreCase(network.trim()))
            params.putString(FirebaseAnalytics.Param.AD_SOURCE, network.trim());
        params.putString("ad_placement", placement);
        params.putString(FirebaseAnalytics.Param.AD_FORMAT, format);
        params.putDouble(FirebaseAnalytics.Param.VALUE, revenue);
        params.putString(FirebaseAnalytics.Param.CURRENCY, unit);
        if (precision != null && !precision.trim().isEmpty()) {
            params.putString("revenue_precision", precision);
        }
        mFirebaseAnalytics.logEvent(FirebaseAnalytics.Event.AD_IMPRESSION, params);
    }

    // Aggregate SDK lifecycle events only. Do not send raw exceptions, ad IDs, media URLs or user text.
    static void logDelivery(String format, String stage, String placement) {
        if (mFirebaseAnalytics == null) return;
        Bundle params = new Bundle();
        params.putString("ad_format", format);
        params.putString("delivery_stage", stage);
        if (placement != null) params.putString("ad_placement", placement);
        mFirebaseAnalytics.logEvent("mas_delivery", params);
    }

    // Generic Event
    public static void logEvent(String eventName, Bundle bundle) {
        if (mFirebaseAnalytics == null) return;
        mFirebaseAnalytics.logEvent(eventName, bundle);
    }
}
