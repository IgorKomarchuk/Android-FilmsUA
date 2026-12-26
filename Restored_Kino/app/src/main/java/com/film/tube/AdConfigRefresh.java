package com.film.tube;

/** A failed config read can recover on the next resume or refresh, never from a polling loop. */
final class AdConfigRefresh {
    private long retryAt = -1L;
    private enum Consent { UPDATING, LOADING, READY, SHOWING, RESOLVED, FAILED }
    private Consent consent = Consent.UPDATING;
    private boolean configValid;
    private boolean initialized;

    void started() {
        configValid = false;
        retryAt = -1L;
    }
    void completed(long now, boolean valid) {
        configValid = valid;
        retryAt = valid ? -1L : now + 60_000L;
    }
    boolean canRetry(long now, boolean quotaPaused) {
        return retryAt >= 0 && now >= retryAt && !quotaPaused;
    }

    // Only the initial UMP update can start a form load. Config retries never repeat it.
    boolean consentUpdated(boolean required) {
        if (consent != Consent.UPDATING) return false;
        consent = required ? Consent.LOADING : Consent.RESOLVED;
        return required;
    }

    void consentFailed() {
        if (consent == Consent.UPDATING || consent == Consent.LOADING) consent = Consent.FAILED;
    }

    private boolean networkRetried;
    boolean retryNetworkUpdate() {
        if (networkRetried || initialized || consent != Consent.FAILED) return false;
        networkRetried = true;
        consent = Consent.UPDATING;
        return true;
    }

    void formLoaded() {
        if (consent == Consent.LOADING) consent = Consent.READY;
    }

    boolean beginForm(boolean focused) {
        if (!focused || consent != Consent.READY) return false;
        consent = Consent.SHOWING;
        return true;
    }

    void formDismissed(boolean success) {
        if (consent == Consent.SHOWING) consent = success ? Consent.RESOLVED : Consent.FAILED;
    }

    boolean authorized() { return initialized && consent == Consent.RESOLVED; }

    boolean claimInitialization(boolean enabled, boolean canRequestAds) {
        if (initialized || !configValid || !enabled || !canRequestAds || consent != Consent.RESOLVED) return false;
        initialized = true;
        return true;
    }
}
