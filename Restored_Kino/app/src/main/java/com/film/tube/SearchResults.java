package com.film.tube;

import com.film.tube.models.Video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The active genre narrows the visible movies, never the list of available genres. */
final class SearchResults {
    final List<Video> items = new ArrayList<>();
    final List<String> genres;
    final int matchCount;
    final boolean hasExactTitle;

    SearchResults(SearchPlan plan, List<Video> catalog, List<Video> cached, List<Video> remote, String genre) {
        // A newer copy may have a different title. Resolve IDs before matching titles.
        List<Video> matches = new ArrayList<>();
        if (!plan.term.isEmpty()) Video.appendDistinct(matches, remote, remote.size());
        Video.appendDistinct(matches, catalog, matches.size() + catalog.size());
        if (!plan.term.isEmpty()) {
            Video.appendDistinct(matches, cached, matches.size() + cached.size());
            matches = plan.rank(matches);
        }

        matchCount = matches.size();
        // rank() puts exact titles first. A genre change must not affect the fallback decision.
        hasExactTitle = !plan.term.isEmpty() && !matches.isEmpty()
                && plan.term.equals(SearchPlan.normalize(matches.get(0).getDisplayTitle()));
        Map<String, String> labels = new LinkedHashMap<>();
        String selected = SearchPlan.normalize(genre);
        for (Video movie : matches) {
            String key = SearchPlan.normalize(movie.category_name);
            if (!key.isEmpty()) labels.putIfAbsent(key, movie.category_name.trim());
            if (selected.isEmpty() || selected.equals(key)) items.add(movie);
        }
        // A restored filter must still be removable while the initial page is loading.
        if (!selected.isEmpty()) labels.putIfAbsent(selected, genre);
        genres = new ArrayList<>(labels.values());
    }
}
