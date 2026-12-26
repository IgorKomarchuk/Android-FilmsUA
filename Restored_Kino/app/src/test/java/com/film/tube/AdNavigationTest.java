package com.film.tube;

import org.junit.Test;

import static org.junit.Assert.*;

public class AdNavigationTest {
    private final AdNavigation<Object> navigation = new AdNavigation<>();
    private final Object host = new Object();
    private int opens;

    @Test public void noAdOrOpenFailureContinuesOnceDespiteDoubleTapAndDuplicateCallback() {
        assertTrue(navigation.begin(host, () -> opens++));
        navigation.complete(host);
        assertEquals(1, opens);
        assertFalse(navigation.begin(host, () -> opens++));
        navigation.complete(host);
        assertEquals(1, opens);
        navigation.pause(host);
        assertTrue(navigation.begin(host, () -> opens++));
        navigation.complete(host);
        assertEquals(2, opens);
    }

    @Test public void closeOrTimeoutInBackgroundWaitsForOriginalHostFocus() {
        assertTrue(navigation.begin(host, () -> opens++));
        navigation.pause(host);
        assertFalse(navigation.begin(host, () -> opens++));
        navigation.complete(null);
        assertEquals(0, opens);
        navigation.focus(host);
        navigation.focus(host);
        assertEquals(1, opens);
    }

    @Test public void focusBeforeCloseDoesNotNavigateOverFullscreen() {
        navigation.begin(host, () -> opens++);
        navigation.pause(host);
        navigation.focus(host);
        assertEquals(0, opens);
        navigation.complete(host);
        assertEquals(1, opens);
    }

    @Test public void destroyOrSwitchCancelsStaleNavigation() {
        Object replacement = new Object();
        navigation.begin(host, () -> opens++);
        navigation.destroy(host);
        navigation.complete(host);
        assertEquals(0, opens);
        assertTrue(navigation.begin(host, () -> opens++));
        navigation.focus(replacement);
        navigation.complete(host);
        assertEquals(0, opens);
        assertTrue(navigation.begin(replacement, () -> opens++));
        navigation.destroy(host);
        navigation.complete(replacement);
        assertEquals(1, opens);
    }
}
