package com.film.tube;
import org.junit.Test;
import static org.junit.Assert.*;

public class BannerRetryTest {
    @Test public void noOverlapOrRetryStorm(){
        BannerRetry slot=new BannerRetry();
        for(long delay:new long[]{30000,90000,180000,-1}){
            assertTrue(slot.begin());
            assertFalse(slot.begin());
            assertEquals(delay,slot.fail());
            assertEquals(-1,slot.fail());
            assertFalse(slot.loaded());
        }
        assertFalse(slot.begin());
    }
    @Test public void successfulLoadStopsTimerAndResetsFailures(){
        BannerRetry slot=new BannerRetry();
        slot.begin();slot.fail();slot.begin();
        assertTrue(slot.loaded());
        assertFalse(slot.pending());
        assertFalse(slot.begin());
        assertEquals(30000,slot.fail());
    }
    @Test public void destructionCancelsPendingCallbacks(){
        BannerRetry slot=new BannerRetry();slot.begin();slot.close();
        assertFalse(slot.loaded());assertFalse(slot.begin());
        assertEquals(-1,slot.fail());
    }
}