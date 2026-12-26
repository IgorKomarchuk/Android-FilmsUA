package com.film.tube;

import android.app.Activity;
import androidx.appcompat.app.AlertDialog;
import com.google.android.ump.UserMessagingPlatform;

/** Local counters for this process. No device identifiers, keys or user information. */
final class AdDiagnostics {
    static boolean configured;
    static int consentError, initError, bannerError;
    static boolean consentPending, initializing;
    static int requests, loads, opens;
    static boolean retryPending;
    static void show(Activity activity) {
        if (FirebaseStartup.preview(activity)) {
            dialog(activity,activity.getString(R.string.ads_preview));
            return;
        }
        boolean canRequest = UserMessagingPlatform.getConsentInformation(activity).canRequestAds();
        boolean active = Yodo1Ads.getSettings().bannerEnabled();
        String state;
        if (!configured) state = activity.getString(R.string.ads_no_config);
        else if (!active) state = activity.getString(R.string.ads_off);
        else if (consentError != 0) state = activity.getString(R.string.ads_ump_error,consentError);
        else if (consentPending || !canRequest) state = activity.getString(R.string.ads_ump_wait);
        else if (initError != 0) state = activity.getString(R.string.ads_sdk_error,initError);
        else if (!Yodo1Ads.isInitialized()) state = activity.getString(R.string.ads_sdk_wait);
        else if (bannerError != 0) state = activity.getString(R.string.ads_banner_error,bannerError);
        else if (loads > 0) state = activity.getString(R.string.ads_loaded);
        else state = activity.getString(R.string.ads_wait);
        if (retryPending && canRequest && active) state += "\n"+activity.getString(R.string.ads_retry);
        dialog(activity,state+"\n\n"+activity.getString(R.string.ads_numbers,requests,loads,opens));
    }
    private static void dialog(Activity a,String message) {
        new AlertDialog.Builder(a).setTitle(R.string.ads_info).setMessage(message)
                .setPositiveButton(android.R.string.ok,null).show();
    }
    private AdDiagnostics() {}
}
