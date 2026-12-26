package com.film.tube;

import java.lang.ref.WeakReference;

/** One transition per click, only while the original activity is focused. */
final class AdNavigation<T> {
    private WeakReference<T> owner = new WeakReference<>(null);
    private Runnable pending;
    private boolean completed;

    boolean begin(T activity, Runnable navigate) {
        if (owner.get() != null) return false;
        owner = new WeakReference<>(activity);
        pending = navigate;
        completed = false;
        return true;
    }

    void complete(T focused) {
        completed = true;
        if (focused != null) focus(focused);
    }

    void focus(T activity) {
        if (owner.get() != activity) {
            clear();
        } else if (completed && pending != null) {
            Runnable action = pending;
            pending = null;
            action.run();
        }
    }

    void pause(T activity) {
        // A fullscreen can pause the host before the ad closes.
        if (pending == null) destroy(activity);
    }

    void destroy(T activity) {
        if (owner.get() == activity) clear();
    }

    private void clear() {
        owner.clear();
        pending = null;
        completed = false;
    }
}
