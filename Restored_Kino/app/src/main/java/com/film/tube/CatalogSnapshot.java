package com.film.tube;

import com.film.tube.models.Category;
import com.film.tube.models.Video;
import java.util.*;

/** One complete version of the public catalog, or a clearly limited APK starter set. */
final class CatalogSnapshot {
    final com.film.tube.models.AdSettings ads;
    final String version;
    final long generatedAt;
    final List<Category> categories;
    final List<Video> movies;
    private final Map<String, Video> byId = new HashMap<>();
    private final Map<String, List<Video>> genres = new HashMap<>();
    private final boolean seed;
    private volatile long checkedAt;

    CatalogSnapshot(String version, long generatedAt, List<Category> categories, List<Video> rows, boolean seed) {
        this(version,generatedAt,categories,rows,seed,null);
    }

    CatalogSnapshot(String version, long generatedAt, List<Category> categories, List<Video> rows,
                    boolean seed, com.film.tube.models.AdSettings ads) {
        this.ads = ads;
        this.version = version;
        this.generatedAt = generatedAt;
        this.seed = seed;
        this.categories = Collections.unmodifiableList(new ArrayList<>(categories));
        List<Video> ordered = new ArrayList<>(rows);
        ordered.sort(Comparator.comparing(Video::getDisplayDate).reversed().thenComparing(movie -> movie.vid));
        movies = Collections.unmodifiableList(ordered);
        for (Video movie : ordered) {
            byId.put(movie.vid, movie);
            genres.computeIfAbsent(movie.getCat_id(), key -> new ArrayList<>()).add(movie);
        }
        for (Category c : categories) c.video_count = genre(c.getCid()).size();
    }

    void checked(long now) { checkedAt = now; }
    boolean isFresh() {
        long age = System.currentTimeMillis() - checkedAt;
        return !seed && checkedAt > 0 && age >= 0 && age < 15 * 60_000L;
    }
    boolean isSeed() { return seed; }
    Video find(String id) { return byId.get(id); }
    List<Video> genre(String id) {
        List<Video> rows = genres.get(id);
        return rows == null ? Collections.emptyList() : Collections.unmodifiableList(rows);
    }
}
