package com.film.tube;

import com.film.tube.models.AdSettings;

import java.util.EnumSet;

/** Process state shared by lifecycle and MAS callbacks on the main thread. */
final class AdSession {
    enum Format { APP_OPEN, INTERSTITIAL }

    // MAS 4.18.x can crash inside refreshView() after the asynchronous load callback.
    // Only re-enable after validating a fixed SDK with recycled rows on device.
    private static final boolean NATIVE_VIEW_SAFE = false;

    private AdSettings settings = AdSettings.defaults();
    private boolean canRequestAds;
    private boolean initializing;
    private boolean initialized;
    private int initializationFailures;
    private long nextInitAt;
    static final long FIRST_RETRY_MS = 30_000L;
    private static final long NEXT_FOCUS_RETRY_MS = 300_000L;
    private final EnumSet<Format> loading = EnumSet.noneOf(Format.class);
    private static final long FAILED_OPEN_BACKOFF_MS = 15_000L;
    private static final long FULLSCREEN_GAP_MS = 30_000L;

    /** Each listener captures its own attempt, including callbacks queued on the main thread. */
    static final class Show {
        final Format format;
        private boolean opened;

        private Show(Format format) {
            this.format = format;
        }
    }

    private Show showing;
    private long nextFullscreenAt;
    private boolean returningFromPlayer;
    private boolean returning;
    private boolean suppressAppOpen;

    private int interstitialClickCounter;
    private int interstitialShownThisSession;
    private long lastInterstitialShownAt = -1;
    private long lastAppOpenShownAt = -1;

    boolean shouldTryInterstitial(long now) {
        if (!canUse(Format.INTERSTITIAL)) return false;
        int threshold = settings.interstitialEveryClicks();
        if (interstitialClickCounter < threshold) interstitialClickCounter++;
        if (interstitialClickCounter < threshold || now < nextFullscreenAt) return false;
        if (lastInterstitialShownAt >= 0 && now - lastInterstitialShownAt < settings.interstitialMinSeconds() * 1000L) return false;
        return interstitialShownThisSession < settings.maxInterstitialPerSession();
    }

    boolean appOpenDue(long now) {
        return now >= nextFullscreenAt && canUse(Format.APP_OPEN) && (lastAppOpenShownAt < 0
                || now - lastAppOpenShownAt >= settings.appOpenMinSeconds() * 1000L);
    }

    boolean pending(Show attempt) {
        return attempt != null && showing == attempt && !attempt.opened;
    }

    boolean recordShow(Show attempt, long now) {
        if (!pending(attempt)) return false;
        attempt.opened = true;
        if (attempt.format == Format.INTERSTITIAL) {
            interstitialClickCounter = 0;
            interstitialShownThisSession++;
            lastInterstitialShownAt = now;
        } else {
            lastAppOpenShownAt = now;
        }
        return true;
    }

    AdSettings settings() {
        return settings;
    }

    void setSettings(AdSettings remote) {
        settings = remote != null ? remote : AdSettings.defaults();
        if (!settings.appOpenEnabled()) returning = false;
    }

    void setConsent(boolean allowed) {
        canRequestAds = allowed;
        if (!allowed) returning = false;
    }

    boolean requestsAllowed() {
        return canRequestAds && settings.adsEnabled();
    }

    boolean beginInitialization(boolean hostReady, long now) {
        if (now < nextInitAt || !hostReady || !requestsAllowed() || initialized || initializing) return false;
        initializing = true;
        return true;
    }

    boolean finishInitialization(boolean success, long now) {
        if (!initializing) return false;
        initializing = false;
        initialized = success;
        initializationFailures = success ? 0 : initializationFailures + 1;
        // A focus change must not bypass the backoff. Only the first retry is automatic.
        nextInitAt = success ? 0L : now + (initializationFailures == 1 ? FIRST_RETRY_MS : NEXT_FOCUS_RETRY_MS);
        return ready();
    }

    boolean canRetryInitialization() {
        return initializationFailures == 1 && requestsAllowed() && !initialized && !initializing;
    }

    boolean ready() {
        return initialized && requestsAllowed();
    }

    boolean canLoadBanner() {
        return ready() && settings.bannerEnabled();
    }

    boolean canLoadNative() {
        return NATIVE_VIEW_SAFE && ready() && settings.nativeEnabled();
    }

    boolean canUse(Format format) {
        return ready() && showing == null && (format == Format.APP_OPEN
                ? settings.appOpenEnabled() : settings.interstitialEnabled());
    }

    boolean beginLoad(Format format, boolean alreadyLoaded) {
        if (format == Format.INTERSTITIAL && interstitialShownThisSession >= settings.maxInterstitialPerSession()) return false;
        return !alreadyLoaded && canUse(format) && loading.add(format);
    }

    void finishLoad(Format format) {
        loading.remove(format);
    }

    // MAS may report ready before its posted onLoaded callback reaches the main thread.
    // This is only called after the live consent, focus, frequency and cooldown checks.
    Show beginReadyShow(Format format, boolean sdkLoaded) {
        if (!sdkLoaded || !canUse(format)) return null;
        if (format == Format.INTERSTITIAL && interstitialShownThisSession >= settings.maxInterstitialPerSession()) return null;
        loading.remove(format);
        return beginShow(format);
    }

    Show beginShow(Format format) {
        if (!canUse(format) || loading.contains(format)) return null;
        showing = new Show(format);
        return showing;
    }

    boolean finishShow(Show attempt, long now) {
        if (attempt == null || showing != attempt) return false;
        showing = null;
        long delay = attempt.opened ? FULLSCREEN_GAP_MS : FAILED_OPEN_BACKOFF_MS;
        nextFullscreenAt = Math.max(nextFullscreenAt, now + delay);
        return true;
    }

    void onBackground() {
        returning = canUse(Format.APP_OPEN);
    }

    void suppressNextAppOpen() {
        suppressAppOpen = true;
        returningFromPlayer = true;
    }

    void onHostFocused(long now) {
        // A player or SDK activity may have already consumed the one-shot app-open flag.
        if (!returningFromPlayer) return;
        returningFromPlayer = false;
        nextFullscreenAt = Math.max(nextFullscreenAt, now + FULLSCREEN_GAP_MS);
    }

    boolean consumeAppOpen() {
        boolean eligible = returning && !suppressAppOpen && canUse(Format.APP_OPEN);
        returning = false;
        suppressAppOpen = false;
        return eligible;
    }
}
