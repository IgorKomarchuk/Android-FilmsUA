package com.film.tube;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;

public class MyApplication extends Application implements DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {
    private CatalogStore catalogStore;

    synchronized CatalogStore catalogStore() {
        if (catalogStore == null) catalogStore = new CatalogStore(this);
        return catalogStore;
    }

    private Activity resumedHost;
    private boolean pendingAppOpen;
    private final ViewTreeObserver.OnWindowFocusChangeListener focusListener = focused -> {
        if (!focused || resumedHost == null) return;
        boolean offerAppOpen = pendingAppOpen;
        pendingAppOpen = false;
        Yodo1Ads.onHostFocused(resumedHost, offerAppOpen);
    };

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
        ProcessLifecycleOwner.get().getLifecycle().addObserver(this);
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        Yodo1Ads.onBackground();
    }

    private static boolean isAdHost(Activity activity) {
        return activity instanceof MainActivity
                || activity instanceof ActivityVideoDetail;
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        clearHost();
        // Consume once, including a return directly to the player, privacy or an SDK activity.
        boolean returning = Yodo1Ads.consumeAppOpen();
        if (!isAdHost(activity) || activity.isFinishing() || activity.isDestroyed()) return;

        resumedHost = activity;
        pendingAppOpen = returning;
        activity.getWindow().getDecorView().getViewTreeObserver()
                .addOnWindowFocusChangeListener(focusListener);
        if (activity.hasWindowFocus()) focusListener.onWindowFocusChanged(true);
    }

    private void clearHost() {
        if (resumedHost == null) return;
        ViewTreeObserver observer = resumedHost.getWindow().getDecorView().getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(focusListener);
        Yodo1Ads.onHostPaused();
        resumedHost = null;
        pendingAppOpen = false;
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (resumedHost == activity) clearHost();
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (resumedHost == activity) clearHost();
        if (isAdHost(activity)) Yodo1Ads.onHostDestroyed(activity);
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}
    @Override
    public void onActivityStarted(@NonNull Activity activity) {}
    @Override
    public void onActivityStopped(@NonNull Activity activity) {}
    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
}
