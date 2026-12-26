package com.film.tube;

/** One page per user action. Both supported date schemas share the same read budget. */
final class PagePlan {
    static final int SIZE = 18;
    private final boolean home;
    private int order;
    private int budget = SIZE;
    private boolean more = true;

    PagePlan(boolean home) { this.home = home; }
    int limit() { return budget; }
    int order() { return order; }
    boolean hasMore() { return more; }
    boolean shouldOfferMore(boolean failed) { return more && !failed; }

    /** Returns true only when the next schema can fill this same page. */
    boolean advance(int documents, int totalVisible) {
        if (documents >= budget) {
            budget = SIZE;
            return false;
        }
        budget -= documents;
        if (home && (order == 0 || (order == 1 && totalVisible == 0))) {
            order++;
            return true;
        }
        more = false;
        return false;
    }
}
