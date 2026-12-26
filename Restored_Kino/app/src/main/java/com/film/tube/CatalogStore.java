package com.film.tube;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Single flight. File and HTTP work stay off the UI thread. Only validated complete versions reach a screen. */
final class CatalogStore {
    private static final String MANIFEST = "manifest.json";
    private static final String ASSETS = "catalog/v1/";
    private static final long RETRY_MS = 120_000L;
    private final Context app;
    private final File directory;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Listener> waiting = new ArrayList<>();
    private volatile CatalogSnapshot active;
    private boolean loading, booted;
    private long retryAt;

    private static final class Listener {
        final boolean force;
        final Consumer<CatalogSnapshot> callback;
        CatalogSnapshot shown;
        boolean delivered;
        Listener(boolean force, Consumer<CatalogSnapshot> callback) {
            this.force = force;
            this.callback = callback;
        }
        void show(CatalogSnapshot snapshot) {
            if (delivered && shown == snapshot) return;
            delivered = true;
            shown = snapshot;
            callback.accept(snapshot);
        }
    }

    static CatalogStore get(Context context) {
        return ((MyApplication) context.getApplicationContext()).catalogStore();
    }

    CatalogStore(MyApplication context) {
        app = context;
        directory = new File(app.getNoBackupFilesDir(), "catalog-v1");
    }
    CatalogSnapshot current() { return active; }

    void load(boolean force, Consumer<CatalogSnapshot> callback) {
        main.post(() -> begin(new Listener(force, callback)));
    }

    private void begin(Listener listener) {
        if (!listener.force && active != null) listener.show(active);
        if (!loading && booted && !listener.force &&
                ((active != null && active.isFresh()) || SystemClock.elapsedRealtime() < retryAt)) {
            listener.show(active);
            return;
        }
        waiting.add(listener);
        if (loading) return;
        loading = true;
        boolean first = !booted;
        booted = true;
        // Never race local verification with the much more expensive Firestore fallback.
        // The network stage has its own deadline. A slow device can still use the APK seed.
        io.execute(() -> {
            CatalogSnapshot available = active;
            boolean success = false;
            try {
                PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(
                        Base64.decode(CatalogTrust.KEY, Base64.DEFAULT)));
                if (first) {
                    available = local(key);
                    if (available != null) {
                        CatalogSnapshot initial = available;
                        main.post(() -> {
                            active = initial;
                            for (Listener l : new ArrayList<>(waiting)) if (!l.force) l.show(initial);
                        });
                    }
                }
                if (listener.force || available == null || !available.isFresh())
                    available = download(key, available);
                success = true;
            } catch (IOException | GeneralSecurityException | RuntimeException unavailable) {
                // Keep the last good snapshot, including when a shard is missing or the signature fails.
            }
            CatalogSnapshot result = available;
            boolean ok = success;
            main.post(() -> {
                active = result;
                retryAt = ok ? 0 : SystemClock.elapsedRealtime() + RETRY_MS;
                List<Listener> callbacks = new ArrayList<>(waiting);
                waiting.clear();
                loading = false;
                for (Listener l : callbacks) l.show(result);
            });
        });
    }

    private CatalogSnapshot local(PublicKey key) {
        try {
            byte[] raw = disk(MANIFEST, CatalogFiles.MANIFEST_LIMIT);
            CatalogSnapshot cached = CatalogFiles.open(raw, disk(signatureName(raw), 512), key,
                    0, System.currentTimeMillis(), false, this::disk);
            cached.checked(new File(directory, MANIFEST).lastModified());
            return cached;
        } catch (IOException | RuntimeException missing) {
            try {
                byte[] raw = asset(MANIFEST, CatalogFiles.MANIFEST_LIMIT);
                return CatalogFiles.open(raw, asset(signatureName(raw), 512), key,
                        0, System.currentTimeMillis(), true, this::asset);
            } catch (IOException | RuntimeException noSeed) {
                return null;
            }
        }
    }

    private static String signatureName(byte[] raw) { return CatalogFiles.hash(raw) + ".sig"; }

    private CatalogSnapshot download(PublicKey key, CatalogSnapshot existing) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + 35_000L;
        OkHttpClient client = new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).connectTimeout(4,TimeUnit.SECONDS)
                .callTimeout(7,TimeUnit.SECONDS).readTimeout(5,TimeUnit.SECONDS).build();
        CatalogFiles.Source network = (name, max) -> {
            if (SystemClock.elapsedRealtime() > deadline) throw new IOException("Catalog timeout");
            Request req = new Request.Builder().url(CatalogTrust.BASE + name).get().build();
            try (Response response = client.newCall(req).execute()) {
                ResponseBody body = response.body();
                if (response.code() != 200 || body == null || body.contentLength() > max)
                    throw new IOException("Catalog unavailable");
                return read(body.byteStream(), max);
            }
        };
        byte[] raw = network.read(MANIFEST, CatalogFiles.MANIFEST_LIMIT);
        String name = signatureName(raw);
        if (existing != null && !existing.isSeed()) {
            try {
                if (Arrays.equals(raw, disk(MANIFEST, CatalogFiles.MANIFEST_LIMIT))) {
                    long now = System.currentTimeMillis();
                    existing.checked(now);
                    // Record successful revalidation across process restarts without rewriting shards.
                    File localManifest = new File(directory, MANIFEST);
                    if (!localManifest.setLastModified(now)) save(MANIFEST, raw);
                    return existing;
                }
            } catch (IOException absent) { /* repair disk */ }
        }
        byte[] sig = network.read(name, 512);
        long floor = existing == null || existing.isSeed() ? 0 : existing.generatedAt;
        Set<String> keep = new HashSet<>(Arrays.asList(name, MANIFEST));
        Map<String, byte[]> changed = new LinkedHashMap<>();
        CatalogSnapshot next = CatalogFiles.open(raw, sig, key, floor, System.currentTimeMillis(), false,
                (file, size) -> {
                    keep.add(file);
                    return CatalogFiles.reuse(file, size, (path, limit) -> {
                        try { return disk(path, limit); }
                        catch (IOException absent) { return asset(path, limit); }
                    }, (path, limit) -> {
                        byte[] bytes = network.read(path, limit);
                        changed.put(path, bytes);
                        return bytes;
                    });
                });
        if (existing != null && !existing.isSeed() && next.generatedAt == existing.generatedAt
                && !next.version.equals(existing.version)) throw new IOException("Ambiguous revision");
        next.checked(System.currentTimeMillis());
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("No cache directory");
            for (Map.Entry<String, byte[]> entry : changed.entrySet()) save(entry.getKey(), entry.getValue());
            save(name, sig);
            save(MANIFEST, raw); // The only commit point. Never replace a good catalog with a partial version.
            File[] files = directory.listFiles();
            if (files != null) for (File f : files) {
                if (!keep.contains(f.getName()) && f.getName().matches("[a-f0-9]{64}[.](json|sig)"))
                    new AtomicFile(f).delete();
            }
        } catch (IOException | RuntimeException diskFull) {
            // A validated network response remains usable in memory even when local storage is full.
        }
        return next;
    }

    private void save(String name, byte[] data) throws IOException {
        AtomicFile file = new AtomicFile(new File(directory, name));
        FileOutputStream out = file.startWrite();
        try {
            out.write(data);
            file.finishWrite(out);
        } catch (IOException | RuntimeException failure) {
            file.failWrite(out);
            throw failure;
        }
    }

    private byte[] disk(String name, int max) throws IOException {
        return read(new AtomicFile(new File(directory, name)).openRead(), max);
    }
    private byte[] asset(String name, int max) throws IOException {
        return read(app.getAssets().open(ASSETS + name), max);
    }
    private static byte[] read(InputStream open, int max) throws IOException {
        try (InputStream in = open; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) {
                if (out.size() + n > max) throw new IOException("Catalog too large");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }
}
