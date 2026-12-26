package com.film.tube;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Layout;
import android.text.Html;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Video;
import com.google.android.material.button.MaterialButton;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;


import java.util.ArrayList;
import java.util.List;

public class ActivityVideoDetail extends AppCompatActivity {
    private static final int PREVIEW_LINES = 4;
    private static final String EXPANDED = "synopsis_expanded";

    private Video video;
    private MovieSource source;
    private MovieLibrary library;
    private AdapterRecommended recommendations;
    private CatalogSnapshot snapshot;
    private boolean descriptionWatcherInstalled;
    private boolean opening;
    private boolean expanded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_video_detail);
        FilmUi.applyInsets(this, findViewById(R.id.detail_root));
        Object extra = getIntent().getSerializableExtra("video_obj");
        if (!(extra instanceof Video) || ((Video) extra).getDisplayTitle() == null) {
            Toast.makeText(this, R.string.source_unavailable, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        video = (Video) extra;
        source = video.source();
        library = new MovieLibrary(this);
        expanded = state != null && state.getBoolean(EXPANDED);
        getWindow().getDecorView().postDelayed(() -> FirebaseStartup.afterFrame(this), 800);
        AnalyticsUtil.logScreenView("Movie Detail");
        AnalyticsUtil.logMovieSelected(video.vid, video.getDisplayTitle(), video.category_name);

        findViewById(R.id.detail_back).setOnClickListener(v -> finish());
        findViewById(R.id.detail_bookmark).setOnClickListener(v -> showBookmark(library.toggle(video)));
        TextView title = findViewById(R.id.detail_title);
        ViewCompat.setAccessibilityHeading(title, true);
        title.setText(video.getDisplayTitle());
        FilmUi.loadArtwork(findViewById(R.id.detail_artwork), video);
        showMetadata();
        showDescription();
        Yodo1Ads.addBanner(this, findViewById(R.id.banner_container));

        setupRecommendationList();
        boolean recovering = state != null && CatalogStore.get(this).current() == null;
        boolean restore = SavedSource.needsRefresh(
                recovering || getIntent().getBooleanExtra("from_library", false), video);
        showPlayback(restore);
        if (!refreshSnapshot() || !snapshot.isFresh()) {
            // Also covers process recreation directly into a detail screen before the disk read.
            CatalogStore.get(this).load(false, available -> {
                if (isFinishing() || isDestroyed() || refreshSnapshot()) return;
                if (restore) restoreSource();
                else loadRecommendations();
            });
        }
    }

    private void showBookmark(boolean saved) {
        ImageButton button = findViewById(R.id.detail_bookmark);
        button.setSelected(saved);
        button.setImageResource(saved ? R.drawable.film_bookmark_filled : R.drawable.film_bookmark);
        button.setImageTintList(ColorStateList.valueOf(getColor(saved ? R.color.film_accent : R.color.film_text)));
        button.setContentDescription(getString(saved ? R.string.detail_unsave : R.string.detail_save));
    }

    private void showMetadata() {
        List<String> values = new ArrayList<>();
        String category = video.category_name == null ? "" : video.category_name.trim();
        if (!category.isEmpty() && !"null".equalsIgnoreCase(category)) values.add(category);
        String duration = video.getDisplayDuration();
        if (duration != null && !duration.matches("[0:]+")) values.add(duration);
        if (values.isEmpty()) return;
        TextView metadata = findViewById(R.id.detail_metadata);
        metadata.setText(TextUtils.join("   ·   ", values));
        metadata.setVisibility(View.VISIBLE);
    }

    private void showDescription() {
        String text = video.getDisplayDescription();
        if (text != null) {
            text = Html.fromHtml(text, Html.FROM_HTML_MODE_COMPACT).toString()
                    .replace('\u00a0',' ').replaceAll("\\n{3,}", "\n\n").trim();
        }
        if (TextUtils.isEmpty(text)) {
            findViewById(R.id.detail_about).setVisibility(View.GONE);
            return;
        }
        findViewById(R.id.detail_about).setVisibility(View.VISIBLE);
        TextView description = findViewById(R.id.detail_description);
        MaterialButton more = findViewById(R.id.detail_more);
        description.setText(text);
        setExpanded(description, more, expanded);
        more.setOnClickListener(v -> setExpanded(description, more, !expanded));
        // Use rendered lines so short text never has an inactive expansion control.
        if (descriptionWatcherInstalled) return;
        descriptionWatcherInstalled = true;
        description.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            Layout layout = description.getLayout();
            if (layout == null || layout.getLineCount() == 0) return;
            int last = layout.getLineCount() - 1;
            boolean clipped = layout.getEllipsisCount(last) > 0
                    || layout.getLineEnd(last) < description.length();
            more.setVisibility(clipped || layout.getLineCount() > PREVIEW_LINES ? View.VISIBLE : View.GONE);
        });
    }

    private void setExpanded(TextView description, MaterialButton more, boolean value) {
        expanded = value;
        description.setMaxLines(value ? Integer.MAX_VALUE : PREVIEW_LINES);
        description.setEllipsize(value ? null : TextUtils.TruncateAt.END);
        more.setText(value ? R.string.detail_collapse : R.string.detail_expand);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(EXPANDED, expanded);
        super.onSaveInstanceState(outState);
    }

    private void showPlayback(boolean loading) {
        MaterialButton play = findViewById(R.id.btn_play);
        TextView hint = findViewById(R.id.detail_source);
        boolean available = !loading && source.kind != MovieSource.Kind.UNAVAILABLE;
        boolean youtube = source.kind == MovieSource.Kind.YOUTUBE;
        play.setOnClickListener(v -> startVideoPlayer());
        play.setEnabled(available);
        play.setIconResource(available ? R.drawable.film_play : 0);
        play.setBackgroundTintList(ColorStateList.valueOf(getColor(available ? R.color.film_accent : R.color.film_raised)));
        play.setTextColor(getColor(available ? R.color.film_bg : R.color.film_muted));
        hint.setVisibility(available ? View.VISIBLE : View.GONE);
        if (available) {
            play.setText(R.string.watch_video);
            hint.setText(youtube ? R.string.detail_youtube : R.string.detail_direct);
        } else {
            play.setText(loading ? R.string.detail_loading : R.string.detail_unavailable);
        }
    }

    private boolean refreshSnapshot() {
        CatalogSnapshot current = CatalogStore.get(this).current();
        if (current == null) return snapshot != null;
        if (snapshot == current) return true;
        snapshot = current;
        // Only a source present in this snapshot is playable. Keep saved metadata for unavailable titles.
        Video updated = video.vid == null ? null : snapshot.find(video.vid);
        source = SavedSource.choose(video, updated, true);
        if (updated != null) bindUpdated(updated);
        showPlayback(false);

        List<Video> related = new ArrayList<>();
        if (video.getCat_id() != null) {
            for (Video other : snapshot.genre(video.getCat_id())) {
                if (other.vid.equals(video.vid)) continue;
                addRelated(related, other);
                if (related.size() == 10) break;
            }
        }
        displayRecommendations(related);
        return true;
    }

    private void bindUpdated(Video updated) {
        video = updated;
        ((TextView)findViewById(R.id.detail_title)).setText(video.getDisplayTitle());
        FilmUi.loadArtwork(findViewById(R.id.detail_artwork), video);
        findViewById(R.id.detail_metadata).setVisibility(View.GONE);
        findViewById(R.id.detail_about).setVisibility(View.GONE);
        findViewById(R.id.detail_more).setVisibility(View.GONE);
        showMetadata();
        showDescription();
    }

    // Recheck only library entries, never writing signed links into preferences.
    private void restoreSource() {
        // Always revalidate a saved link when online. Share simultaneous lookups, not stale links.
        FirestoreReads.get(this).document("library:" + video.vid,
                FirebaseStartup.firestore(this).collection("movies").document(video.vid), 0)
                .addOnCompleteListener(task -> {
                    if (snapshot != null || isFinishing() || isDestroyed() || refreshSnapshot()) return;
                    DocumentSnapshot doc = task.isSuccessful() ? task.getResult() : null;
                    Video updated = doc != null && doc.exists()
                            ? Video.fromDocument(doc.getId(), doc.getData()) : null;
                    source = SavedSource.choose(video, updated, doc != null && !doc.getMetadata().isFromCache());
                    if (updated != null) bindUpdated(updated);
                    showPlayback(false);
                    loadRecommendations();
                });
    }

    private void setupRecommendationList() {
        RecyclerView recycler = findViewById(R.id.recommended_recycler_view);
        recycler.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        recommendations = new AdapterRecommended(this, movie -> {
            Intent intent = new Intent(this, ActivityVideoDetail.class);
            intent.putExtra("video_obj", movie);
            Yodo1Ads.showInterstitialThen(this, "recommended_movie_open", () -> startActivity(intent));
        });
        recycler.setAdapter(recommendations);
    }

    private void loadRecommendations() {
        List<Object> keys = Video.categoryKeys(video.getCat_id());
        if (keys.isEmpty()) return;
        Query nearby = FirebaseStartup.firestore(this).collection("movies")
                .whereIn("cat_id", keys);
        nearby.limit(16).get(Source.CACHE).addOnCompleteListener(local -> {
            if (snapshot != null || isFinishing() || isDestroyed() || refreshSnapshot()) return;
            List<Video> candidates = related(local.isSuccessful() ? local.getResult() : null);
            if (!candidates.isEmpty()) {
                displayRecommendations(candidates);
                return;
            }
            FirestoreReads.get(this).query("recommend:" + video.getCat_id(), nearby.limit(6), ReadPolicy.HOUR)
                    .addOnCompleteListener(task -> {
                        if (snapshot != null || isFinishing() || isDestroyed() || refreshSnapshot() || !task.isSuccessful()) return;
                        displayRecommendations(related(task.getResult()));
                    });
        });
    }

    private List<Video> related(QuerySnapshot snapshot) {
        List<Video> list = new ArrayList<>();
        if (snapshot == null) return list;
        for (QueryDocumentSnapshot doc : snapshot) {
            if (doc.getId().equals(video.vid)) continue;
            Video other = Video.fromDocument(doc.getId(), doc.getData());
            if (other == null) continue;
            addRelated(list, other);
            if (list.size() == 10) break;
        }
        return list;
    }


    private void addRelated(List<Video> list, Video other) {
        MovieSource candidate = other.source();
        if (candidate.kind != MovieSource.Kind.UNAVAILABLE && !candidate.url.equals(source.url)) {
            list.add(other);
        }
    }

    void displayRecommendations(List<Video> videos) {
        recommendations.setVideos(videos);
        findViewById(R.id.detail_recommendations).setVisibility(videos.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override protected void onResume() {
        super.onResume();
        opening = false;
        if (library != null) {
            refreshSnapshot();
            showBookmark(library.contains(video));
        }
    }

    private void startVideoPlayer() {
        refreshSnapshot();
        if (opening || source.kind == MovieSource.Kind.UNAVAILABLE) return;
        opening = true;
        String type = source.kind == MovieSource.Kind.YOUTUBE ? "youtube" : "direct";
        AnalyticsUtil.logPlayback("play_click", video.vid, type);
        Intent player = source.kind == MovieSource.Kind.YOUTUBE
                ? new Intent(this, YoutubePlayerActivity.class)
                    .putExtra("youtube_id", source.youtubeId).putExtra("title", video.getDisplayTitle())
                : new Intent(this, DirectPlayerActivity.class).putExtra("url", source.url);
        if (launch(player.putExtra("movie_id", video.vid))) {
            library.recordOpened(video);
        } else {
            opening = false;
            AnalyticsUtil.logPlayback("play_error", video.vid, type);
            Toast.makeText(this, R.string.playback_failed, Toast.LENGTH_LONG).show();
        }
    }

    private boolean launch(Intent intent) {
        try {
            startActivity(intent);
            Yodo1Ads.suppressNextAppOpen();
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }
}
