package com.film.tube.models;

import java.io.Serializable;

public class AppConfig implements Serializable {
    public String package_name;
    public String protocol_type;
    public String app_api_key;
    public String youtube_api_key;
    public String push_provider;
    public String fcm_topic;
    public String fcm_server_key;
    public String onesignal_app_id;
    public String onesignal_rest_key;
    public String privacy_policy;
    public String app_ads_txt;
    public String admin_login;
    public AdSettings ads;

    public AppConfig() {
        // Required for Firestore
    }
}
