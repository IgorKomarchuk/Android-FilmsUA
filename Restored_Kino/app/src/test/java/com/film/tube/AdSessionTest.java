package com.film.tube;

import com.film.tube.models.AdSettings;
import org.junit.Test;

import static com.film.tube.AdSession.Format.APP_OPEN;
import static com.film.tube.AdSession.Format.INTERSTITIAL;
import static org.junit.Assert.*;

public class AdSessionTest {
    private final AdSession ads = new AdSession();

    @Test public void noRequestsUntilUmpAllowsAdsAndHostIsReady() {
        assertFalse(ads.beginInitialization(true, 0L));
        ads.setConsent(false);
        assertFalse(ads.beginInitialization(true, 0L));
        assertFalse(ads.canLoadBanner());
        ads.setConsent(true);
        assertFalse(ads.beginInitialization(false, 0L));
        assertTrue(ads.beginInitialization(true, 0L));
        assertFalse(ads.beginInitialization(true, 0L));
        assertFalse(ads.canLoadBanner());
        assertFalse(ads.beginLoad(APP_OPEN, false));
    }

    @Test public void lateOrDuplicateMasSuccessCannotBypassRevocation() {
        ads.setConsent(true);
        assertTrue(ads.beginInitialization(true, 0L));
        ads.setConsent(false);
        assertFalse(ads.finishInitialization(true, 0L));
        assertFalse(ads.finishInitialization(true, 0L));
        assertFalse(ads.canLoadBanner());
        assertFalse(ads.beginLoad(INTERSTITIAL, false));
        assertNull(ads.beginShow(APP_OPEN));
        ads.setConsent(true);
        assertFalse(ads.beginInitialization(true, 0L));
        assertTrue(ads.canLoadBanner());
    }

    @Test public void failureAllowsRetryAndDoesNotEnableAds() {
        ads.setConsent(true);
        assertTrue(ads.beginInitialization(true, 0L));
        assertFalse(ads.finishInitialization(false, 0L));
        assertFalse(ads.canLoadBanner());
        assertFalse(ads.beginInitialization(true, 29_999L));
        assertTrue(ads.beginInitialization(true, 30_000L));
        assertTrue(ads.finishInitialization(true, 0L));
        assertFalse(ads.finishInitialization(true, 0L));
    }

    @Test public void remoteEnableCannotRestoreUnsafeNativeSlots() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.native_enabled = true;
        ads.setSettings(settings);
        assertFalse(ads.canLoadNative());
        assertTrue(ads.canLoadBanner());
        assertTrue(ads.beginLoad(INTERSTITIAL, false));
        assertTrue(ads.beginLoad(APP_OPEN, false));
    }

    @Test public void settingsCanDisableAdsAfterInitialization() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.app_open_enabled = false;
        ads.setSettings(settings);
        assertFalse(ads.beginLoad(APP_OPEN, false));
        assertNull(ads.beginShow(APP_OPEN));
        assertTrue(ads.canLoadBanner());
        settings.ads_enabled = false;
        ads.setSettings(settings);
        assertFalse(ads.canLoadBanner());
        assertFalse(ads.beginLoad(INTERSTITIAL, false));
        assertNull(ads.beginShow(INTERSTITIAL));
    }

    @Test public void onlyOneLoadPerFormatAndOneFullscreenAcrossFormats() {
        initialize();
        assertFalse(ads.beginLoad(INTERSTITIAL, true));
        assertTrue(ads.beginLoad(INTERSTITIAL, false));
        assertFalse(ads.beginLoad(INTERSTITIAL, false));
        assertTrue(ads.beginLoad(APP_OPEN, false));
        ads.finishLoad(INTERSTITIAL);
        ads.finishLoad(APP_OPEN);
        AdSession.Show attempt = begin(INTERSTITIAL);
        assertNull(ads.beginShow(APP_OPEN));
        assertFalse(ads.beginLoad(INTERSTITIAL, false));
        assertFalse(ads.finishShow(null, 1));
        assertNull(ads.beginShow(INTERSTITIAL));
        assertTrue(ads.finishShow(attempt, 1));
        assertTrue(ads.beginLoad(INTERSTITIAL, false));
    }

    @Test public void appOpenRequiresRealBackgroundAndIsConsumedOnce() {
        initialize();
        assertFalse(ads.consumeAppOpen());
        ads.onBackground();
        assertTrue(ads.consumeAppOpen());
        assertFalse(ads.consumeAppOpen());
        ads.suppressNextAppOpen();
        ads.onBackground();
        assertFalse(ads.consumeAppOpen());
        ads.onBackground();
        assertTrue(ads.consumeAppOpen());
    }

    @Test public void returningFromFullscreenOrBackgroundConsentNeverTriggersAppOpen() {
        initialize();
        AdSession.Show attempt = begin(INTERSTITIAL);
        ads.onBackground();
        ads.finishShow(attempt, 1);
        assertFalse(ads.consumeAppOpen());
        ads.onBackground();
        ads.setConsent(false);
        assertFalse(ads.consumeAppOpen());
        ads.setConsent(true);
        assertFalse(ads.consumeAppOpen());
    }

    @Test public void interstitialRespectsLiveClickIntervalCooldownAndSessionCap() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.interstitial_every_clicks = 2;
        settings.interstitial_min_seconds = 30;
        settings.max_interstitial_per_session = 2;
        ads.setSettings(settings);
        assertFalse(ads.shouldTryInterstitial(1));
        assertTrue(ads.shouldTryInterstitial(2));
        openAndClose(INTERSTITIAL, 2);
        assertFalse(ads.shouldTryInterstitial(3));
        assertFalse(ads.shouldTryInterstitial(30_001));
        assertTrue(ads.shouldTryInterstitial(30_002));
        openAndClose(INTERSTITIAL, 30_002);
        assertFalse(ads.shouldTryInterstitial(60_002));
        assertFalse(ads.shouldTryInterstitial(60_003));
    }

    @Test public void firstAppOpenIsNotDelayedByRecentDeviceBoot() {
        initialize();
        assertTrue(ads.appOpenDue(1));
        openAndClose(APP_OPEN, 1);
        assertFalse(ads.appOpenDue(180_000));
        assertTrue(ads.appOpenDue(180_001));
    }

    @Test public void failedLoadOrShowReleasesOnlyItsOwnFormat() {
        initialize();
        assertTrue(ads.beginLoad(INTERSTITIAL, false));
        assertTrue(ads.beginLoad(APP_OPEN, false));
        ads.finishLoad(INTERSTITIAL);
        assertTrue(ads.beginLoad(INTERSTITIAL, false));
        assertFalse(ads.beginLoad(APP_OPEN, false));
        ads.finishLoad(APP_OPEN);
        assertTrue(ads.finishShow(begin(APP_OPEN), 1));
        assertTrue(ads.beginLoad(APP_OPEN, false));
    }

    @Test public void unavailableInterstitialPreservesThresholdUntilAnOpening() {
        initialize();
        assertFalse(ads.shouldTryInterstitial(1));
        assertFalse(ads.shouldTryInterstitial(2));
        assertTrue(ads.shouldTryInterstitial(3));
        // Nothing was loaded on the third click. Navigation continued immediately.
        assertTrue(ads.shouldTryInterstitial(4));
        openAndClose(INTERSTITIAL, 4);
        // Once confirmed the full click threshold is required, even after the time cap.
        assertFalse(ads.shouldTryInterstitial(90_004));
        assertFalse(ads.shouldTryInterstitial(90_005));
        assertTrue(ads.shouldTryInterstitial(90_006));
    }

    @Test public void failedOpenKeepsEligibilityAfterShortBackoff() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.max_interstitial_per_session = 1;
        ads.setSettings(settings);
        assertFalse(ads.shouldTryInterstitial(1));
        assertFalse(ads.shouldTryInterstitial(2));
        assertTrue(ads.shouldTryInterstitial(3));
        assertTrue(ads.finishShow(begin(INTERSTITIAL), 4));
        assertFalse(ads.shouldTryInterstitial(15_003));
        assertFalse(ads.appOpenDue(15_003));
        assertTrue(ads.shouldTryInterstitial(15_004));
    }

    @Test public void duplicateOpenDoesNotSpendAnotherSessionSlot() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.interstitial_every_clicks = 1;
        settings.max_interstitial_per_session = 2;
        ads.setSettings(settings);
        AdSession.Show attempt = begin(INTERSTITIAL);
        ads.recordShow(attempt, 1);
        ads.recordShow(attempt, 2);
        ads.finishShow(attempt, 3);
        assertTrue(ads.shouldTryInterstitial(90_001));
    }

    @Test public void lateOpenAfterFailureDoesNotStartFullCooldown() {
        initialize();
        AdSession.Show attempt = begin(APP_OPEN);
        assertTrue(ads.finishShow(attempt, 1));
        ads.recordShow(attempt, 10);
        assertTrue(ads.appOpenDue(15_001));
    }

    @Test public void interstitialAndAppOpenCannotRunBackToBack() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.interstitial_every_clicks = 1;
        ads.setSettings(settings);
        AdSession.Show attempt = begin(APP_OPEN);
        ads.recordShow(attempt, 1);
        assertTrue(ads.finishShow(attempt, 40_000));
        assertFalse(ads.shouldTryInterstitial(69_999));
        assertTrue(ads.shouldTryInterstitial(70_000));
        openAndClose(INTERSTITIAL, 200_000);
        assertFalse(ads.appOpenDue(229_999));
        assertTrue(ads.appOpenDue(230_000));
    }

    @Test public void returningFromPlayerProtectsNextHostAcrossNonHostResumes() {
        initialize();
        AdSettings settings = AdSettings.defaults();
        settings.interstitial_every_clicks = 1;
        ads.setSettings(settings);
        ads.suppressNextAppOpen();
        assertFalse(ads.consumeAppOpen()); // Internal player resumes before the host.
        ads.onBackground();
        ads.consumeAppOpen();
        ads.onHostFocused(100_000);
        assertFalse(ads.appOpenDue(100_000));
        assertFalse(ads.shouldTryInterstitial(129_999));
        assertTrue(ads.shouldTryInterstitial(130_000));
        assertTrue(ads.appOpenDue(130_000));
    }

    @Test public void delayedCallbacksCannotFinishAReplacementAttempt() {
        initialize();
        AdSession.Show old = begin(INTERSTITIAL);
        assertTrue(ads.finishShow(old, 1));
        assertFalse(ads.shouldTryInterstitial(15_001));
        assertFalse(ads.shouldTryInterstitial(15_002));
        assertTrue(ads.shouldTryInterstitial(15_003));
        AdSession.Show next = begin(INTERSTITIAL);
        ads.recordShow(old, 16_000);
        assertFalse(ads.finishShow(old, 16_000));
        assertNull(ads.beginShow(APP_OPEN));
        assertTrue(ads.finishShow(next, 16_001));
        assertTrue(ads.shouldTryInterstitial(31_001));
    }

    private AdSession.Show begin(AdSession.Format format) {
        AdSession.Show attempt = ads.beginShow(format);
        assertNotNull(attempt);
        return attempt;
    }

    private void openAndClose(AdSession.Format format, long now) {
        AdSession.Show attempt = begin(format);
        ads.recordShow(attempt, now);
        assertTrue(ads.finishShow(attempt, now));
    }

    private void initialize() {
        ads.setConsent(true);
        assertTrue(ads.beginInitialization(true, 0L));
        assertTrue(ads.finishInitialization(true, 0L));
    }
}
