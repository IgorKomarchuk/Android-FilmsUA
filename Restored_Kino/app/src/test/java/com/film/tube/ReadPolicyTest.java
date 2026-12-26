package com.film.tube;

import static org.junit.Assert.*;
import org.junit.Test;

public class ReadPolicyTest {
    @Test public void clockCorrectionDoesNotPinExpiredRecords() {
        assertFalse(ReadPolicy.fresh(-1,0,1000));
        assertTrue(ReadPolicy.fresh(1000,1999,1000));
        assertFalse(ReadPolicy.fresh(1000,2000,1000));
        assertFalse(ReadPolicy.fresh(1000,999,1000));
        assertFalse(ReadPolicy.fresh(1000,1000,0));
    }
    @Test public void cooldownIsSharedAndBounded() {
        ReadPolicy policy=new ReadPolicy(0);
        assertFalse(policy.paused(1000));
        policy.quotaExceeded(1000);
        assertTrue(policy.paused(1000));
        assertTrue(new ReadPolicy(policy.blockedUntil()).paused(2000));
        assertFalse(policy.paused(1000+ReadPolicy.QUOTA_PAUSE));
        assertFalse(policy.paused(1));
        assertFalse(new ReadPolicy(Long.MAX_VALUE).paused(5000));
    }
    @Test public void temporaryFailuresPauseFallbackWithoutClaimingQuotaOrMaskingRealQuota() {
        ReadPolicy policy=new ReadPolicy(0);
        assertFalse(policy.cacheOnly(2000));
        policy.temporaryFailure(2000);
        assertTrue(policy.cacheOnly(2200));
        assertFalse(policy.paused(2200));
        assertFalse(policy.cacheOnly(2000+ReadPolicy.NETWORK_PAUSE));
        policy.quotaExceeded(2100);
        policy.temporaryFailure(2600);
        assertTrue(policy.cacheOnly(2000+ReadPolicy.NETWORK_PAUSE));
        assertTrue(policy.paused(2000+ReadPolicy.NETWORK_PAUSE));
    }
    @Test public void invalidFullPageStillGivesAccessToNextPage() {
        PagePlan page=new PagePlan(true);
        page.advance(18,0);
        assertTrue(page.shouldOfferMore(false));
        assertFalse(page.shouldOfferMore(true));
        page.advance(0,0);
        page.advance(0,0);
        page.advance(0,0);
        assertFalse(page.shouldOfferMore(false));
    }

    @Test public void permissionAndValidationErrorsNeverServeStaleAccess() {
        assertFalse(ReadPolicy.canUseCache("PERMISSION_DENIED"));
        assertFalse(ReadPolicy.canUseCache("UNAUTHENTICATED"));
        assertFalse(ReadPolicy.canUseCache("INVALID_ARGUMENT"));
        assertTrue(ReadPolicy.canUseCache("RESOURCE_EXHAUSTED"));
        assertTrue(ReadPolicy.canUseCache("UNAVAILABLE"));
        assertTrue(ReadPolicy.canUseCache("DEADLINE_EXCEEDED"));
    }
    @Test public void persistentKeysCannotContainQueriesIdsOrUnboundedCursors() {
        assertTrue(ReadPolicy.persist("home:0"));
        assertTrue(ReadPolicy.persist("config"));
        assertTrue(ReadPolicy.persist("categories"));
        assertFalse(ReadPolicy.persist("search:secret"));
        assertFalse(ReadPolicy.persist("home:0:cursor"));
        assertFalse(ReadPolicy.persist("library:private"));
    }
    @Test public void noImplicitReadOfAnEntireSecondPage() {
        PagePlan plan=new PagePlan(true);
        assertEquals(18,plan.limit());
        assertFalse(plan.advance(18,18));
        assertTrue(plan.hasMore());
        assertEquals(0,plan.order());
        assertTrue(plan.advance(0,18));
        assertEquals(1,plan.order());
        assertFalse(plan.advance(6,24));
        assertFalse(plan.hasMore());
    }
    @Test public void legacyFallbackOnlyUsesRemainingBudget() {
        PagePlan p=new PagePlan(true);
        assertTrue(p.advance(10,10));
        assertEquals(1,p.order());
        assertEquals(8,p.limit());
        assertFalse(p.advance(8,17));
        assertTrue(p.hasMore());
        assertEquals(18,p.limit());
    }
    @Test public void undatedLastResortAndGenreHaveNoAutomaticFanout() {
        PagePlan p=new PagePlan(true);
        assertTrue(p.advance(0,0));
        assertTrue(p.advance(0,0));
        assertEquals(2,p.order());
        assertFalse(p.advance(0,0));
        assertFalse(p.hasMore());
        PagePlan g=new PagePlan(false);
        assertFalse(g.advance(0,0));
        assertFalse(g.hasMore());
    }
}
