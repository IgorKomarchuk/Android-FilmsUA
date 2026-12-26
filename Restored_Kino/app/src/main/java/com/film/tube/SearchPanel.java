package com.film.tube;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.SearchView;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.savedstate.SavedStateRegistry;

import com.film.tube.models.Video;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class SearchPanel {
    private static final String STATE_KEY = "film.search";
    private static final int CACHE_LIMIT = 500;
    private static final long SEARCH_TTL = 15 * 60_000L;
    private enum State { LOCAL, LOADING, READY, PARTIAL }

    private final MainActivity activity;
    private final View panel, progress, feedback, retry, searchCatalog;
    private final TextView heading, status;
    private final SearchView search;
    private final RecyclerView grid;
    private final AdapterVideo adapter;
    private final HorizontalScrollView genreScroll;
    private final LinearLayout genres;
    private final SearchPlan.Session session = new SearchPlan.Session();
    private List<Video> cached = new ArrayList<>();
    private Task<Void> cacheRead;
    private CollectionReference movies() {
        return FirebaseStartup.firestore(activity).collection("movies");
    }
    private List<Video> catalog = Collections.emptyList();
    private List<Video> remote = Collections.emptyList();
    private List<String> labels = Collections.emptyList();
    private SearchPlan plan = new SearchPlan("");
    private String genre;
    private State state = State.LOCAL;
    private boolean visible;
    // Default to local-only until the catalogue lookup explicitly requests a Firebase fallback.
    private boolean localOnly = true;

    SearchPanel(MainActivity activity, View root, AdapterVideo.OnItemClickListener listener) {
        this.activity = activity;
        panel = root.findViewById(R.id.search_panel);
        progress = panel.findViewById(R.id.search_progress);
        feedback = panel.findViewById(R.id.search_feedback);
        retry = panel.findViewById(R.id.search_retry_button);
        searchCatalog = panel.findViewById(R.id.search_catalog_button);
        heading = panel.findViewById(R.id.search_heading);
        status = panel.findViewById(R.id.search_status);
        genreScroll = panel.findViewById(R.id.search_genre_scroll);
        genres = panel.findViewById(R.id.search_genres);
        search = panel.findViewById(R.id.search_view);
        grid = panel.findViewById(R.id.search_results);
        grid.setLayoutManager(new GridLayoutManager(activity, FilmUi.columns(activity)));
        adapter = new AdapterVideo(Collections.emptyList(), video -> {
            search.clearFocus();
            listener.onItemClick(video);
        });
        adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        grid.setAdapter(adapter);
        ViewCompat.setAccessibilityHeading(heading, true);
        configureSearch();
        restoreQuery(activity.getSavedStateRegistry());

        retry.setOnClickListener(v -> submit());
        searchCatalog.setOnClickListener(v -> submit());
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String text) {
                submit();
                return true;
            }
            @Override public boolean onQueryTextChange(String text) {
                plan = new SearchPlan(text);
                remote = Collections.emptyList();
                genre = null;
                genreScroll.scrollTo(0, 0);
                grid.scrollToPosition(0);
                update(false);
                return true;
            }
        });
    }

    private void configureSearch() {
        TextView input = search.findViewById(androidx.appcompat.R.id.search_src_text);
        input.setTextColor(activity.getColor(R.color.film_text));
        input.setHintTextColor(activity.getColor(R.color.film_muted));
        input.setTextSize(16);
        input.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        ImageView icon = search.findViewById(androidx.appcompat.R.id.search_mag_icon);
        icon.setColorFilter(activity.getColor(R.color.film_accent));
        ImageView clear = search.findViewById(androidx.appcompat.R.id.search_close_btn);
        clear.setMinimumWidth(Math.round(48 * activity.getResources().getDisplayMetrics().density));
        clear.setColorFilter(activity.getColor(R.color.film_text));
    }

    private void restoreQuery(SavedStateRegistry registry) {
        // Restore only the text and filter. A previous submission is not a new search.
        search.setSaveFromParentEnabled(false);
        Bundle saved = registry.consumeRestoredStateForKey(STATE_KEY);
        if (saved != null) {
            String text = saved.getString("query", "");
            search.setQuery(text, false);
            plan = new SearchPlan(text);
            genre = saved.getString("genre");
        }
        registry.registerSavedStateProvider(STATE_KEY, () -> {
            Bundle out = new Bundle();
            out.putString("query", search.getQuery().toString());
            out.putString("genre", genre);
            return out;
        });
    }

    void setLocalOnly(boolean enabled) {
        localOnly = enabled;
        session.next();
        cached.clear();
        cacheRead = null;
        remote = Collections.emptyList();
        state = enabled ? State.READY : State.LOCAL;
        if (!enabled && visible) {
            loadCache();
            render();
        }
    }

    void setCatalog(List<Video> movies) {
        catalog = new ArrayList<>(movies);
        if (visible) render();
    }

    void show(boolean focusKeyboard) {
        panel.setVisibility(View.VISIBLE);
        if (!visible) {
            visible = true;
            AnalyticsUtil.logScreenView("Search Screen");
            loadCache();
            render();
        }
        if (focusKeyboard) {
            com.google.android.material.appbar.AppBarLayout bar = panel.findViewById(R.id.search_bar_container);
            bar.setExpanded(true, false);
        }
        if (focusKeyboard) search.post(() -> {
            if (visible) search.setIconified(false);
        });
    }

    void hide() {
        if (visible) search.clearFocus();
        visible = false;
        panel.setVisibility(View.GONE);
        session.next();
        if (state == State.LOADING) state = State.LOCAL;
    }

    void dispose() {
        hide();
        search.setOnQueryTextListener(null);
        activity.getSavedStateRegistry().unregisterSavedStateProvider(STATE_KEY);
    }

    private void submit() {
        if (!visible || state == State.LOADING) return;
        search.clearFocus();
        update(true);
    }

    private void update(boolean submitted) {
        int request = session.next();
        if (localOnly) {
            state = State.READY;
            if (visible) render();
            return;
        }
        List<SearchPlan.Lookup> lookups = plan.initial(submitted);
        state = lookups.isEmpty() ? State.LOCAL : State.LOADING;
        if (!visible) return;
        loadCache();
        render();
        if (!lookups.isEmpty()) runSearch(request, lookups, false, false);
    }

    private static List<Video> decode(QuerySnapshot snapshot) {
        List<Video> movies = new ArrayList<>();
        for (QueryDocumentSnapshot document : snapshot) {
            Video movie = Video.fromDocument(document.getId(), document.getData());
            if (movie != null) movies.add(movie);
        }
        return movies;
    }

    private void loadCache() {
        if (localOnly || cacheRead != null || plan.term.isEmpty()) return;
        // The snapshot is shared across edits. Only render using the current text and genre.
        cacheRead = movies().limit(CACHE_LIMIT).get(Source.CACHE).continueWith(task -> {
            if (localOnly || activity.isFinishing() || activity.isDestroyed()) return null;
            if (!task.isSuccessful()) {
                cacheRead = null;
                return null;
            }
            Video.appendDistinct(cached, decode(task.getResult()), CACHE_LIMIT);
            if (visible && !plan.term.isEmpty()) render();
            return null;
        });
    }

    private void runSearch(int request, List<SearchPlan.Lookup> lookups, boolean legacy, boolean wasPartial) {
        List<Task<QuerySnapshot>> queries = new ArrayList<>();
        for (SearchPlan.Lookup lookup : lookups) {
            Query query = lookup.array
                    ? movies().whereArrayContains(lookup.field, lookup.value)
                    : movies().orderBy(lookup.field).startAt(lookup.value).endAt(lookup.value + "\uf8ff");
            queries.add(FirestoreReads.get(activity).query(lookup.key(), query.limit(SearchPlan.LIMIT), SEARCH_TTL));
        }
        // A memory hit can beat the first disk read. Wait for both before deciding on fallback.
        List<Task<?>> pending = new ArrayList<>(queries);
        if (!legacy && cacheRead != null) pending.add(cacheRead);
        Tasks.whenAllComplete(pending).addOnCompleteListener(ignored -> {
            if (!session.current(request) || !visible || activity.isFinishing() || activity.isDestroyed()) return;
            List<Video> found = legacy ? new ArrayList<>(remote) : new ArrayList<>();
            boolean partial = wasPartial;
            for (Task<QuerySnapshot> task : queries) {
                if (!task.isSuccessful()) {
                    partial = true;
                    continue;
                }
                QuerySnapshot snapshot = task.getResult();
                if (snapshot.getMetadata().isFromCache()) partial = true;
                found.addAll(decode(snapshot));
            }
            remote = found;

            // Keep newly discovered films available for subsequent edits and partial retries.
            List<Video> recent = new ArrayList<>();
            Video.appendDistinct(recent, found, CACHE_LIMIT);
            Video.appendDistinct(recent, cached, CACHE_LIMIT);
            cached = recent;

            SearchResults matches = currentMatches();
            if (!legacy) {
                List<SearchPlan.Lookup> fallback = plan.legacy(matches.matchCount, matches.hasExactTitle);
                if (!fallback.isEmpty()) {
                    render(matches);
                    runSearch(request, fallback, true, partial);
                    return;
                }
            }
            state = partial ? State.PARTIAL : State.READY;
            render(matches);
            AnalyticsUtil.logSearchResults(plan.term.length(), matches.matchCount, partial);
        });
    }

    private SearchResults currentMatches() {
        return new SearchResults(plan, catalog, cached, remote, genre);
    }

    private void render() {
        render(currentMatches());
    }

    private void render(SearchResults matches) {
        List<Video> results = matches.items;
        adapter.submit(results);
        renderGenres(matches.genres);
        boolean preview = !localOnly && state == State.LOCAL && !plan.term.isEmpty();
        searchCatalog.setVisibility(preview ? View.VISIBLE : View.GONE);
        boolean loading = state == State.LOADING;
        boolean partial = state == State.PARTIAL;
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        retry.setVisibility(partial ? View.VISIBLE : View.GONE);

        int message = 0;
        if (!results.isEmpty()) {
            if (plan.term.isEmpty() && genre == null) heading.setText(R.string.search_catalog);
            else heading.setText(activity.getString(preview ? R.string.search_preview : R.string.search_found, results.size()));
            if (partial) message = R.string.partial_results;
        } else if (loading) {
            heading.setText(R.string.search_loading);
        } else if (partial) {
            heading.setText(R.string.search_unavailable);
            message = R.string.film_search_offline;
        } else if (plan.term.isEmpty() && genre == null) {
            heading.setText(R.string.search_prompt);
            message = R.string.search_start;
        } else if (genre != null) {
            heading.setText(R.string.search_empty);
            message = R.string.search_remove_genre;
        } else if (preview) {
            heading.setText(R.string.search_preview_empty);
        } else {
            heading.setText(R.string.search_empty);
            message = localOnly ? R.string.search_missing_local : R.string.search_check_title;
        }
        if (message != 0) status.setText(message);
        feedback.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    }

    private void renderGenres(List<String> choices) {
        if (!choices.equals(labels)) {
            labels = choices;
            genres.removeAllViews();
            genreScroll.setVisibility(choices.isEmpty() ? View.GONE : View.VISIBLE);
            if (!choices.isEmpty()) {
                addGenre(null);
                for (String label : labels) addGenre(label);
            }
        }
        String selected = SearchPlan.normalize(genre);
        for (int i = 0; i < genres.getChildCount(); i++) {
            View chip = genres.getChildAt(i);
            chip.setSelected(selected.equals(chip.getTag()));
        }
    }

    private void addGenre(String label) {
        View chip = activity.getLayoutInflater().inflate(R.layout.item_category, genres, false);
        TextView title = chip.findViewById(R.id.category_title);
        title.setText(label == null ? activity.getString(R.string.film_genres_all) : label);
        chip.setTag(SearchPlan.normalize(label));
        chip.setOnClickListener(v -> {
            search.clearFocus();
            genre = label;
            grid.scrollToPosition(0);
            render();
        });
        genres.addView(chip);
    }
}
