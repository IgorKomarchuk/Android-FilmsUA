package com.film.tube;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** One read-through cache for this installation. Keys describe exact queries, including cursor and limit. */
final class FirestoreReads {
    private static FirestoreReads instance;
    private static final String PAUSE = "quota_until";
    private final SharedPreferences stamps;
    private final ReadPolicy policy;
    private final Cache<QuerySnapshot> queries = new Cache<>();
    private final Cache<DocumentSnapshot> documents = new Cache<>();

    static synchronized FirestoreReads get(Context context) {
        if (instance == null) instance = new FirestoreReads(context, "film_reads_v1");
        return instance;
    }

    FirestoreReads(Context context, String namespace) {
        stamps = context.getApplicationContext().getSharedPreferences(namespace, Context.MODE_PRIVATE);
        policy = new ReadPolicy(stamps.getLong(PAUSE, 0));
    }

    synchronized boolean paused() { return policy.paused(System.currentTimeMillis()); }

    Task<QuerySnapshot> query(String key, Query query, long ttl) {
        return read(queries, key, query::get, ttl, new Data<QuerySnapshot>() {
            public boolean local(QuerySnapshot result) { return result.getMetadata().isFromCache(); }
            public int count(QuerySnapshot result) { return result.size(); }
        });
    }

    Task<DocumentSnapshot> document(String key, DocumentReference ref, long ttl) {
        return read(documents, key, ref::get, ttl, new Data<DocumentSnapshot>() {
            public boolean local(DocumentSnapshot result) { return result.getMetadata().isFromCache(); }
            public int count(DocumentSnapshot result) { return result.exists() ? 1 : 0; }
        });
    }

    private interface Fetch<T> { Task<T> load(Source source); }
    private interface Data<T> { boolean local(T value); int count(T value); }

    private static final class Entry<T> {
        final T data;
        final long time;
        Entry(T data, long time) { this.data = data; this.time = time; }
    }
    private static final class Cache<T> {
        final Map<String,Task<T>> inFlight = new HashMap<>();
        final Map<String,Entry<T>> recent = new LinkedHashMap<String,Entry<T>>(32,0.75f,true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String,FirestoreReads.Entry<T>> first) {
                return size() > 32;
            }
        };
    }

    private synchronized <T> Task<T> read(Cache<T> cache, String key, Fetch<T> fetch, long ttl, Data<T> meta) {
        Task<T> pending = cache.inFlight.get(key);
        if (pending != null) return pending;
        long now = System.currentTimeMillis();
        Entry<T> entry = cache.recent.get(key);
        if (entry != null && ReadPolicy.fresh(entry.time, now, ttl)) return Tasks.forResult(entry.data);
        TaskCompletionSource<T> out = new TaskCompletionSource<>();
        cache.inFlight.put(key, out.getTask());
        if (policy.cacheOnly(System.currentTimeMillis())) {
            fetch.load(Source.CACHE).addOnCompleteListener(t -> complete(cache,key,out,t));
        } else if (ReadPolicy.persist(key) && ReadPolicy.fresh(stamps.getLong(key,0),now,ttl)) {
            // Persist freshness only for fixed queries. Firestore owns the actual offline data.
            // A partial or evicted cache must be refetched, even before the timestamp expires.
            fetch.load(Source.CACHE).addOnCompleteListener(t -> {
                if (t.isSuccessful() && meta.count(t.getResult()) == stamps.getInt(key+":count",-1)) {
                    complete(cache,key,out,t);
                } else network(cache,key,fetch,meta,out);
            });
        } else network(cache,key,fetch,meta,out);
        return out.getTask();
    }

    private synchronized <T> void network(Cache<T> cache, String key, Fetch<T> fetch,
                                           Data<T> meta, TaskCompletionSource<T> out) {
        if (policy.cacheOnly(System.currentTimeMillis())) {
            fetch.load(Source.CACHE).addOnCompleteListener(t -> complete(cache,key,out,t));
            return;
        }
        fetch.load(Source.SERVER).addOnCompleteListener(t -> {
            if (t.isSuccessful()) {
                T value = t.getResult();
                if (!meta.local(value)) {
                    synchronized (this) {
                        long now = System.currentTimeMillis();
                        cache.recent.put(key,new Entry<>(value,now));
                        if (ReadPolicy.persist(key)) {
                            stamps.edit().putLong(key,now).putInt(key+":count",meta.count(value)).apply();
                        }
                    }
                }
                complete(cache,key,out,t);
                return;
            }
            Exception e = t.getException();
            String code = e instanceof FirebaseFirestoreException
                    ? ((FirebaseFirestoreException)e).getCode().name() : "";
            if ("RESOURCE_EXHAUSTED".equals(code)) {
                synchronized (this) {
                    policy.quotaExceeded(System.currentTimeMillis());
                    stamps.edit().putLong(PAUSE,policy.blockedUntil()).apply();
                }
            } else if (ReadPolicy.canUseCache(code)) {
                synchronized (this) { policy.temporaryFailure(System.currentTimeMillis()); }
            }
            if (ReadPolicy.canUseCache(code)) {
                fetch.load(Source.CACHE).addOnCompleteListener(c -> complete(cache,key,out,c));
            } else {
                synchronized (this) {
                    cache.recent.remove(key);
                    if (ReadPolicy.persist(key)) stamps.edit().remove(key).remove(key+":count").apply();
                }
                complete(cache,key,out,t);
            }
        });
    }

    private <T> void complete(Cache<T> cache, String key, TaskCompletionSource<T> out, Task<T> result) {
        synchronized (this) { cache.inFlight.remove(key); }
        if (result.isSuccessful()) out.setResult(result.getResult());
        else out.setException(result.getException() != null ? result.getException()
                : new IllegalStateException("Read cancelled"));
    }
}
