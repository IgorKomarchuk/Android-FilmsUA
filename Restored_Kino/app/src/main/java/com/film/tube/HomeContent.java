package com.film.tube;

import com.film.tube.models.Video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A single snapshot of the rows on the home screen. Empty keys represent unclassified films. */
final class HomeContent {
    final Video featured;
    final List<Video> latest = new ArrayList<>();
    final Map<String,List<Video>> genres = new LinkedHashMap<>();

    HomeContent(List<Video> movies, boolean ordered) {
        Video hero = null;
        for (Video movie : movies) {
            if (hero == null && movie.source().kind != MovieSource.Kind.UNAVAILABLE) hero = movie;
            String genre = movie.category_name == null ? "" : movie.category_name.trim();
            genres.computeIfAbsent(genre, key -> new ArrayList<>()).add(movie);
        }
        featured = hero;
        if (ordered) {
            for (Video movie : movies) {
                if (movie != hero) latest.add(movie);
                if (latest.size() == 15) break;
            }
        }
    }

    static int artSeed(String title) {
        int hash = title == null ? 0 : title.hashCode();
        return (hash ^ (hash >>> 16)) & Integer.MAX_VALUE;
    }

    static int columns(int widthDp) {
        return Math.min(6, Math.max(2, widthDp / 162));
    }
}
