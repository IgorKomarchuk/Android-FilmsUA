package com.film.tube;

import com.film.tube.models.Category;
import com.film.tube.models.Video;
import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;

/** Shared verification path for the APK seed, disk, and the public Pages origin. */
final class CatalogFiles {
    private static final Gson JSON = new Gson();
    static final int MANIFEST_LIMIT = 256 * 1024;
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    interface Source { byte[] read(String file, int limit) throws IOException; }

    private static final class Header {
        int schema, movieCount;
        long generatedAt;
        String version;
        com.film.tube.models.AdSettings ads;
        Genre[] categories;
        Shard[] shards;
    }
    private static final class Genre {
        String cid;
        @SerializedName("category_name") String name;
    }
    private static final class Shard {
        String file, sha256;
        int bytes, count;
    }
    private CatalogFiles() {}

    static String hash(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder out = new StringBuilder(64);
            for (byte b : d) out.append(HEX[(b >> 4) & 15]).append(HEX[b & 15]);
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static void require(boolean condition) throws IOException {
        if (!condition) throw new IOException("Invalid catalog data");
    }

    static byte[] reuse(String file, int bytes, Source disk, Source network) throws IOException {
        byte[] part = null;
        try { part = disk.read(file, bytes); } catch (IOException ignored) { /* cache miss */ }
        if (part != null && part.length == bytes && file.equals(hash(part) + ".json")) return part;
        part = network.read(file, bytes);
        require(part != null && part.length == bytes && file.equals(hash(part) + ".json"));
        return part;
    }

    private static boolean text(String value, int max) {
        return value != null && !value.trim().isEmpty() && value.length() <= max;
    }

    private static boolean allowed(String value) {
        if (!text(value, 4096)) return false;
        URI u = URI.create(value);
        return ("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))
                && u.getHost() != null && u.getUserInfo() == null;
    }

    static CatalogSnapshot open(byte[] raw, byte[] sig, PublicKey key, long minimum, long now,
                                boolean seed, Source source) throws IOException {
        require(raw != null && raw.length > 0 && raw.length <= MANIFEST_LIMIT && sig != null && sig.length <= 512);
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(key);
            verifier.update(raw);
            require(verifier.verify(sig));
            Header m = JSON.fromJson(new String(raw, StandardCharsets.UTF_8), Header.class);
            require(m != null && m.schema == 1 && m.generatedAt > 0 && m.generatedAt >= minimum
                    && m.generatedAt <= now + 24 * 60 * 60_000L && DIGEST.matcher(m.version).matches());
            require(m.movieCount > 0 && m.movieCount <= 15000 && m.shards.length > 0 && m.shards.length <= 16
                    && m.categories.length > 0 && m.categories.length <= 200);
            Map<String, Category> categories = new LinkedHashMap<>();
            for (Genre g : m.categories) {
                require(text(g.cid, 1500) && !"0".equals(g.cid) && text(g.name,180));
                Category c = new Category();
                c.setCid(g.cid);
                c.category_name = g.name;
                require(categories.put(g.cid, c) == null);
            }
            int bytes = 0, total = 0;
            Set<String> files = new HashSet<>();
            for (Shard shard : m.shards) {
                require(DIGEST.matcher(shard.sha256).matches() && (shard.sha256 + ".json").equals(shard.file)
                        && files.add(shard.file) && shard.bytes > 0 && shard.bytes <= 2 * 1024 * 1024
                        && shard.count > 0 && shard.count <= m.movieCount);
                bytes += shard.bytes;
                total += shard.count;
            }
            require(bytes <= 12 * 1024 * 1024 && total == m.movieCount);
            List<Video> rows = new ArrayList<>(total);
            Set<String> ids = new HashSet<>();
            for (Shard shard : m.shards) {
                byte[] payload = source.read(shard.file, shard.bytes);
                require(payload != null && payload.length == shard.bytes && hash(payload).equals(shard.sha256));
                Video[] part = JSON.fromJson(new String(payload, StandardCharsets.UTF_8), Video[].class);
                require(part.length == shard.count);
                for (Video movie : part) {
                    require(text(movie.vid,1500) && !movie.vid.contains("/") && ids.add(movie.vid)
                            && text(movie.getDisplayTitle(),512) && text(movie.getDisplayDate(),64)
                            && allowed(movie.getDisplayUrl()) && movie.source().kind != MovieSource.Kind.UNAVAILABLE
                            && (movie.thumbnail == null || allowed(movie.thumbnail)));
                    Category category = categories.get(movie.getCat_id());
                    require(category != null);
                    movie.category_name = category.category_name;
                    rows.add(movie);
                }
            }
            return new CatalogSnapshot(m.version, m.generatedAt, new ArrayList<>(categories.values()), rows, seed, m.ads);
        } catch (GeneralSecurityException | RuntimeException ex) {
            throw new IOException("Could not verify catalog", ex);
        }
    }
}
