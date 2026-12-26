package com.film.tube;

import android.content.Context;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/** Keep Analytics and Play Services out of the first frame. No advertising or analytics in QA. */
final class FirebaseStartup {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean scheduled = new AtomicBoolean();
    private static volatile boolean ready;
    private FirebaseStartup() {}
    static boolean preview(Context context) {
        return context.getPackageName().endsWith(".preview");
    }
    static void afterFrame(Context context) {
        Context app = context.getApplicationContext();
        if (preview(app) || !scheduled.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                ensure(app);
                AnalyticsUtil.init(app);
            } catch (RuntimeException unavailable) {
                scheduled.set(false);
            }
        });
    }
    private static synchronized void ensure(Context app) {
        if (!ready) ready = FirebaseApp.initializeApp(app) != null;
    }
    static FirebaseFirestore firestore(Context context) {
        Context app = context.getApplicationContext();
        ensure(app);
        return FirebaseFirestore.getInstance();
    }
}