package com.film.tube;

import com.film.tube.models.AdSettings;
import org.junit.Test;

import static com.film.tube.AdSession.Format.APP_OPEN;
import static com.film.tube.AdSession.Format.INTERSTITIAL;
import static org.junit.Assert.*;

public class AdReadinessTest {
    private final AdSession session = new AdSession();

    private void init() {
        session.setConsent(true);
        assertTrue(session.beginInitialization(true, 0L));
        assertTrue(session.finishInitialization(true, 0L));
    }

    @Test public void loadedSdkCanBeatCallbackAndLateCallbackCannotDuplicateOpening() {
        init();
        for (AdSession.Format format : AdSession.Format.values()) {
            assertTrue(session.beginLoad(format, false));
            assertNull(session.beginReadyShow(format, false));
            assertFalse(session.beginLoad(format, false));
            AdSession.Show first = session.beginReadyShow(format, true);
            assertNotNull(first);
            session.finishLoad(format);
            assertNull(session.beginReadyShow(format, true));
            assertTrue(session.recordShow(first, 1000));
            assertFalse(session.recordShow(first, 1001));
            assertTrue(session.finishShow(first, 1010));
        }
    }

    @Test public void missingAdRetainsOpportunityAndHonorsRealShowCap() {
        init();
        AdSettings options = AdSettings.defaults();
        options.max_interstitial_per_session = 1;
        session.setSettings(options);
        assertFalse(session.shouldTryInterstitial(1));
        assertFalse(session.shouldTryInterstitial(2));
        assertTrue(session.shouldTryInterstitial(3));
        assertNull(session.beginReadyShow(INTERSTITIAL, false));
        assertTrue(session.shouldTryInterstitial(4));
        AdSession.Show first=session.beginReadyShow(INTERSTITIAL,true);
        assertTrue(session.recordShow(first,5));
        assertTrue(session.finishShow(first,10));
        for(int n=0;n<10;n++) assertFalse(session.shouldTryInterstitial(110000+n));
        assertFalse(session.beginLoad(INTERSTITIAL,false));
        assertTrue(session.beginLoad(APP_OPEN,false));
    }

    @Test public void loadedFlagNeverOverridesConsentSettingsOrVisibleFullscreen() {
        init();
        assertTrue(session.beginLoad(INTERSTITIAL, false));
        session.setConsent(false);
        assertNull(session.beginReadyShow(INTERSTITIAL,true));
        session.setConsent(true);
        AdSettings off=AdSettings.defaults();
        off.interstitial_enabled=false;
        session.setSettings(off);
        assertNull(session.beginReadyShow(INTERSTITIAL,true));
        session.setSettings(AdSettings.defaults());
        AdSession.Show other=session.beginReadyShow(APP_OPEN,true);
        assertNotNull(other);
        assertNull(session.beginReadyShow(INTERSTITIAL,true));
        assertTrue(session.finishShow(other,100));
        assertFalse(session.shouldTryInterstitial(1000));
    }

    @Test public void initRetriesAreBoundedAndCannotRunAfterConsentWithdrawal() {
        session.setConsent(true);
        assertTrue(session.beginInitialization(true, 0L));
        assertFalse(session.finishInitialization(false, 0L));
        assertTrue(session.canRetryInitialization());
        session.setConsent(false);
        assertFalse(session.canRetryInitialization());
        session.setConsent(true);
        assertFalse(session.beginInitialization(true, 29_999L));
        assertTrue(session.beginInitialization(true, 30_000L));
        assertFalse(session.finishInitialization(false, 30_000L));
        assertFalse(session.canRetryInitialization());
        assertFalse(session.beginInitialization(true, 329_999L));
        assertTrue(session.beginInitialization(true, 330_000L));
        assertTrue(session.finishInitialization(true, 0L));
        assertFalse(session.canRetryInitialization());
    }
}
