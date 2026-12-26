package com.film.tube;

import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.savedstate.SavedStateRegistry;

import com.film.tube.models.Video;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.util.List;

final class LibraryPanel {
    private static final String STATE_KEY = "film.library.tab";
    private static final int HISTORY_TAB = 1;

    private final MainActivity activity;
    private final MovieLibrary library;
    private final AdapterVideo.OnItemClickListener openMovie;
    private final TabLayout tabs;
    private final RecyclerView grid;
    private final GridLayoutManager layout;
    private final View clear;
    private final View empty;
    private boolean renderedHistory;

    LibraryPanel(MainActivity activity, View panel, MovieLibrary library,
                 AdapterVideo.OnItemClickListener openMovie) {
        this.activity = activity;
        this.library = library;
        this.openMovie = openMovie;
        tabs = panel.findViewById(R.id.library_tabs);
        grid = panel.findViewById(R.id.library_grid);
        layout = new GridLayoutManager(activity, FilmUi.columns(activity));
        grid.setLayoutManager(layout);
        empty = panel.findViewById(R.id.library_empty);
        clear = panel.findViewById(R.id.library_clear);
        clear.setOnClickListener(v -> confirmClear());
        panel.findViewById(R.id.library_search).setOnClickListener(v -> activity.showSearch());
        ViewCompat.setAccessibilityHeading(panel.findViewById(R.id.library_heading), true);

        SavedStateRegistry state = activity.getSavedStateRegistry();
        Bundle restored = state.consumeRestoredStateForKey(STATE_KEY);
        if (restored != null && restored.getBoolean("history")) {
            tabs.selectTab(tabs.getTabAt(HISTORY_TAB));
        }
        state.registerSavedStateProvider(STATE_KEY, () -> {
            Bundle saved = new Bundle();
            saved.putBoolean("history", isHistory());
            return saved;
        });
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { refresh(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) { grid.scrollToPosition(0); }
        });
        refresh();
    }

    boolean isHistory() {
        return tabs.getSelectedTabPosition() == HISTORY_TAB;
    }

    void showHistory() {
        if (isHistory()) refresh();
        else tabs.selectTab(tabs.getTabAt(HISTORY_TAB));
    }

    void refresh() {
        boolean history = isHistory();
        List<Video> movies = history ? library.recent() : library.saved();
        clear.setVisibility(history && !movies.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setVisibility(movies.isEmpty() ? View.VISIBLE : View.GONE);
        grid.setVisibility(movies.isEmpty() ? View.GONE : View.VISIBLE);

        // Returning from details should not jump back to the first row.
        Parcelable position = renderedHistory == history && grid.getAdapter() != null
                ? layout.onSaveInstanceState() : null;
        renderedHistory = history;
        if (movies.isEmpty()) {
            grid.setAdapter(null);
            ImageView icon = empty.findViewById(R.id.library_empty_icon);
            TextView title = empty.findViewById(R.id.library_empty_title);
            TextView body = empty.findViewById(R.id.library_empty_body);
            icon.setImageResource(history ? R.drawable.film_history : R.drawable.film_bookmark);
            title.setText(history ? R.string.library_empty_history_title : R.string.library_empty_saved_title);
            body.setText(history ? R.string.library_empty_history_message : R.string.library_empty_saved_message);
            empty.scrollTo(0, 0);
            return;
        }

        AdapterVideo adapter = new AdapterVideo(movies, openMovie);
        if (history) adapter.setOnItemLongClickListener(this::confirmRemove);
        grid.setAdapter(adapter);
        if (position != null) layout.onRestoreInstanceState(position);
        else grid.scrollToPosition(0);
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.library_clear_title)
                .setMessage(R.string.library_clear_message)
                .setNegativeButton(R.string.library_cancel, null)
                .setPositiveButton(R.string.library_clear, (dialog, which) -> {
                    library.clearHistory();
                    refresh();
                })
                .show();
    }

    private void confirmRemove(Video movie) {
        new MaterialAlertDialogBuilder(activity)
                .setMessage(activity.getString(R.string.library_remove_question, movie.getDisplayTitle()))
                .setNegativeButton(R.string.library_cancel, null)
                .setPositiveButton(R.string.library_remove, (dialog, which) -> {
                    library.removeRecent(movie);
                    refresh();
                })
                .show();
    }
}
