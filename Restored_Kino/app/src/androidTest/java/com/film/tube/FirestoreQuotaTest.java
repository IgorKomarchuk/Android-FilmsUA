package com.film.tube;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.MemoryLruGcSettings;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Opt in with -e quotaEmulator true and adb reverse tcp:8787 tcp:8787. */
@RunWith(AndroidJUnit4.class)
public class FirestoreQuotaTest {
    private static final long TTL = TimeUnit.MINUTES.toMillis(5);

    @Test public void boundedPagesReuseCacheUntilRefreshAndSearchStaysInMemory() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("quotaEmulator")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String run = "quota_" + UUID.randomUUID();
        FirebaseOptions options = new FirebaseOptions.Builder()
                .setApplicationId("1:123456789:android:0000000000000000000000")
                .setProjectId("demo-filmtube")
                .setApiKey("demo-only")
                .build();
        FirebaseApp reader = FirebaseApp.initializeApp(context, options, run + "_reader");
        FirebaseApp writer = FirebaseApp.initializeApp(context, options, run + "_writer");
        try {
            FirebaseFirestore db = localClient(reader);
            FirebaseFirestore seed = localClient(writer);
            // A separate client keeps writes out of the reader's native cache.
            String movies = run + "_movies";
            String categories = run + "_categories";
            String settings = run + "_settings";
            WriteBatch batch = seed.batch();
            for (int i = 1; i <= 55; i++) {
                Map<String, Object> data = new HashMap<>();
                data.put("date_time", i);
                data.put("cat_id", "c" + (i % 3));
                data.put("title", "Movie " + i);
                batch.set(seed.collection(movies).document("m" + i), data);
            }
            for (int i = 0; i < 3; i++) {
                batch.set(seed.collection(categories).document("c" + i), Collections.singletonMap("name", "Group " + i));
            }
            batch.set(seed.collection(settings).document("config"), Collections.singletonMap("name", "Initial"));
            await(batch.commit());

            FirestoreReads reads = new FirestoreReads(context, run);
            CollectionReference catalog = db.collection(movies);
            Query page = catalog.orderBy("date_time", Query.Direction.DESCENDING).limit(18);
            QuerySnapshot first = firstPage(reads, page);
            assertFalse(first.getMetadata().isFromCache());
            assertEquals(18, first.size());
            assertEquals("m55", first.getDocuments().get(0).getId());
            DocumentSnapshot cursor = first.getDocuments().get(17);
            assertEquals("m38", cursor.getId());
            assertEquals(18, await(catalog.get(Source.CACHE)).size());

            QuerySnapshot next = await(reads.query("home:0:m38", page.startAfter(cursor), TTL));
            assertEquals(18, next.size());
            assertEquals("m37", next.getDocuments().get(0).getId());
            assertEquals("m20", next.getDocuments().get(17).getId());
            assertEquals(36, await(catalog.get(Source.CACHE)).size());

            Query groups = db.collection(categories).limit(10);
            assertEquals(3, await(reads.query("categories", groups, TTL)).size());
            DocumentReference config = db.collection(settings).document("config");
            DocumentSnapshot original = await(reads.document("config", config, TTL));
            assertFalse(original.getMetadata().isFromCache());
            assertEquals("Initial", original.getString("name"));
            Query search = catalog.whereEqualTo("title", "Movie 20").limit(3);
            assertEquals(1, await(reads.query("search:movie20", search, TTL)).size());

            await(seed.batch()
                    .update(seed.collection(movies).document("m55"), "title", "Updated")
                    .update(seed.collection(movies).document("m20"), "title", "Updated search")
                    .update(seed.collection(settings).document("config"), "name", "Renamed")
                    .commit());

            // A second server read inside the TTL would expose the new values.
            assertEquals("Movie 55", await(reads.query("home:0", page, TTL))
                    .getDocuments().get(0).getString("title"));
            assertEquals("Initial", await(reads.document("config", config, TTL)).getString("name"));
            assertEquals(1, await(reads.query("search:movie20", search, TTL)).size());

            FirestoreReads restored = new FirestoreReads(context, run);
            QuerySnapshot cached = await(restored.query("home:0", page, TTL));
            assertTrue(cached.getMetadata().isFromCache());
            assertEquals(18, cached.size());
            assertEquals("Movie 55", cached.getDocuments().get(0).getString("title"));
            QuerySnapshot cachedGroups = await(restored.query("categories", groups, TTL));
            assertTrue(cachedGroups.getMetadata().isFromCache());
            assertEquals(3, cachedGroups.size());
            DocumentSnapshot cachedConfig = await(restored.document("config", config, TTL));
            assertTrue(cachedConfig.getMetadata().isFromCache());
            assertEquals("Initial", cachedConfig.getString("name"));

            QuerySnapshot newSearch = await(restored.query("search:movie20", search, TTL));
            assertFalse(newSearch.getMetadata().isFromCache());
            assertTrue(newSearch.isEmpty());
            QuerySnapshot updated = await(restored.query("home:0", page, 0));
            assertFalse(updated.getMetadata().isFromCache());
            assertEquals("Updated", updated.getDocuments().get(0).getString("title"));
            DocumentSnapshot renamed = await(restored.document("config", config, 0));
            assertFalse(renamed.getMetadata().isFromCache());
            assertEquals("Renamed", renamed.getString("name"));
        } finally {
            writer.delete();
            reader.delete();
            context.deleteSharedPreferences(run);
        }
    }

    private static QuerySnapshot firstPage(FirestoreReads reads, Query page) throws Exception {
        AtomicReference<Task<QuerySnapshot>> first = new AtomicReference<>();
        AtomicReference<Task<QuerySnapshot>> concurrent = new AtomicReference<>();
        // Issue both requests before the main thread can dispatch completion listeners.
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            first.set(reads.query("home:0", page, TTL));
            concurrent.set(reads.query("home:0", page, TTL));
        });
        assertSame(first.get(), concurrent.get());
        return await(first.get());
    }

    private static FirebaseFirestore localClient(FirebaseApp app) {
        assertEquals("demo-filmtube", app.getOptions().getProjectId());
        FirebaseFirestore db = FirebaseFirestore.getInstance(app);
        // Memory LRU retains snapshots after get() detaches its listener, without disk persistence.
        db.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder()
                        .setGcSettings(MemoryLruGcSettings.newBuilder().build()).build())
                .build());
        db.useEmulator("127.0.0.1", 8787);
        assertEquals("127.0.0.1:8787", db.getFirestoreSettings().getHost());
        assertFalse(db.getFirestoreSettings().isSslEnabled());
        return db;
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 15, TimeUnit.SECONDS);
    }
}
