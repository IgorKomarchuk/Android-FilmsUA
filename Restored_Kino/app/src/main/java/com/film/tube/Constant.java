package com.film.tube;

public class Constant {

    // Legacy REST API — kept for backward compatibility (not active, app uses Firestore)
    public static final String BASE_URL = "https://example.com/api/";
    // Actual domain where images are hosted
    public static final String IMG_BASE_URL = "https://ma-films.web.app/";

    // AdMob Keys (required for manifest initialization of Google Mobile Ads SDK inside Yodo1)
    public static final String ADMOB_APP_ID = "ca-app-pub-5784311004955543~9224849945";
    
    // Yodo1 MAS
    public static final String YODO1_APP_KEY = "dSKIiFtL9d";

    // OneSignal & Firebase
    public static final String ONESIGNAL_APP_ID = "9c1b8bc0-8e42-4d90-a893-62488a408368";
    public static final String YOUTUBE_API_KEY = "AIzaSyDp3T-wzKOGCFUIOmQRx_EGAg7tjtuNJtk";

}
