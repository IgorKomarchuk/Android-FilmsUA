package com.film.tube;

/** One banner request per slot, with bounded retry after no fill or a lost callback. */
final class BannerRetry {
    private static final long[] DELAY = {30_000L, 90_000L, 180_000L};
    private int failures;
    private boolean pending, loaded, closed;
    boolean begin() {
        if (pending || loaded || closed) return false;
        pending = true;
        return true;
    }
    boolean loaded() {
        if (!pending || closed) return false;
        pending = false;
        loaded = true;
        failures = 0;
        return true;
    }
    long fail() {
        if (closed || (!pending && !loaded)) return -1;
        pending = loaded = false;
        if (failures == DELAY.length) { closed = true; return -1; }
        return DELAY[failures++];
    }
    boolean pending() { return pending && !closed; }
    void close() { pending = loaded = false; closed = true; }
}
