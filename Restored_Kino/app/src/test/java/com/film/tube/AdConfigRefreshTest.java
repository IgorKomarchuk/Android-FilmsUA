package com.film.tube;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdConfigRefreshTest {
    @Test public void initialLoadIsExplicitAndCannotOverlap() {
        AdConfigRefresh policy = new AdConfigRefresh();
        assertFalse(policy.canRetry(10, false));
        policy.started();
        assertFalse(policy.canRetry(1_000_000, false));
    }
    @Test public void missingConfigRetriesOnlyWhenQuotaAndCooldownAllow() {
        AdConfigRefresh policy = new AdConfigRefresh();
        policy.started();
        policy.completed(100L, false);
        assertFalse(policy.canRetry(60_099L, false));
        assertFalse(policy.canRetry(100_000L, true));
        assertTrue(policy.canRetry(100_000L, false));
        policy.started();
        assertFalse(policy.canRetry(100_000L, false));
        policy.completed(100_001L, false);
        assertFalse(policy.canRetry(100_002L, false));
    }
    @Test public void successIncludingRemoteOffPreventsFurtherRetry() {
        AdConfigRefresh policy = new AdConfigRefresh();
        policy.started();
        policy.completed(50, true);
        assertFalse(policy.canRetry(Long.MAX_VALUE, false));
    }
    @Test public void parallelStartupRequiresValidConfigAndCurrentConsentInEitherOrder() {
        AdConfigRefresh first = new AdConfigRefresh();
        first.started();
        first.consentUpdated(false);
        assertFalse(first.claimInitialization(true, true));
        first.completed(1, true);
        assertFalse(first.claimInitialization(false, true));
        assertFalse(first.claimInitialization(true, false));
        assertTrue(first.claimInitialization(true, true));
        assertFalse(first.claimInitialization(true, true));

        AdConfigRefresh second = new AdConfigRefresh();
        second.started();
        second.completed(2, true);
        assertFalse(second.claimInitialization(true, true));
        second.consentUpdated(false);
        assertTrue(second.claimInitialization(true, true));
    }

    @Test public void requiredFormWaitsForFocusedResumeAndCannotRepeatOnConfigRetry() {
        AdConfigRefresh p = new AdConfigRefresh();
        p.started();
        assertTrue(p.consentUpdated(true));
        assertFalse(p.consentUpdated(true));
        assertFalse(p.beginForm(true));
        p.formLoaded();
        assertFalse(p.beginForm(false));
        assertTrue(p.beginForm(true));
        assertFalse(p.beginForm(true));
        p.completed(1, false);
        p.formDismissed(true);
        assertFalse(p.claimInitialization(true, true));
        assertTrue(p.canRetry(60_001, false));
        p.started();
        assertFalse(p.beginForm(true));
        p.completed(60_002, true);
        assertTrue(p.claimInitialization(true, true));
    }

    @Test public void consentErrorsCannotBeBypassedByCachedEligibilityOrLateSuccess() {
        for (int step = 0; step < 3; step++) {
            AdConfigRefresh p = new AdConfigRefresh();
            p.started();
            p.completed(1, true);
            if (step > 0) assertTrue(p.consentUpdated(true));
            if (step > 1) {
                p.formLoaded();
                assertTrue(p.beginForm(true));
                assertFalse(p.claimInitialization(true, true));
                p.formDismissed(false);
            } else p.consentFailed();
            assertFalse(p.consentUpdated(false));
            p.formLoaded();
            assertFalse(p.beginForm(true));
            p.formDismissed(true);
            assertFalse(p.claimInitialization(true, true));
        }
    }
    @Test public void boundedNetworkRetryWaitsForFreshDecision() {
        AdConfigRefresh config = new AdConfigRefresh();
        config.completed(1,true);
        assertFalse(config.retryNetworkUpdate());
        config.consentFailed();
        assertTrue(config.retryNetworkUpdate());
        assertFalse(config.claimInitialization(true,true));
        config.consentFailed();
        assertFalse(config.retryNetworkUpdate());
        assertFalse(config.claimInitialization(true,true));
    }

}
