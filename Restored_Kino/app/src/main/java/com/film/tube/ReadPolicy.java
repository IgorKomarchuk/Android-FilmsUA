package com.film.tube;

/** Freshness windows use elapsed wall time so a process restart need not reload the feed. */
final class ReadPolicy {
    static final long MINUTE = 60_000L;
    static final long HOUR = 60 * MINUTE;
    static final long QUOTA_PAUSE = 30 * MINUTE;
    static final long NETWORK_PAUSE = 15_000L;
    private long until;
    private long unavailableAt;
    void temporaryFailure(long now) { unavailableAt = now; }
    boolean cacheOnly(long now) {
        return paused(now) || fresh(unavailableAt, now, NETWORK_PAUSE);
    }

    ReadPolicy(long until) { this.until = until; }
    static boolean fresh(long written, long now, long ttl) {
        return written > 0 && written <= now && now - written < ttl;
    }
    static boolean persist(String key) {
        return key.equals("home:0") || key.equals("config") || key.equals("categories");
    }
    static boolean canUseCache(String code) {
        return "RESOURCE_EXHAUSTED".equals(code) || "UNAVAILABLE".equals(code)
                || "DEADLINE_EXCEEDED".equals(code) || "ABORTED".equals(code);
    }
    void quotaExceeded(long now) { until = now + QUOTA_PAUSE; }
    long blockedUntil() { return until; }
    boolean paused(long now) { return now < until && until - now <= QUOTA_PAUSE; }
}
