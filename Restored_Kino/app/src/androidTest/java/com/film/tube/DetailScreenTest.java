package com.film.tube;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.film.tube.models.Video;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DetailScreenTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private ActivityScenario<ActivityVideoDetail> launch(Video video) {
        Intent intent = new Intent(app, ActivityVideoDetail.class).putExtra("video_obj", video);
        return ActivityScenario.launch(intent);
    }

    private Video movie() {
        Video video = new Video();
        video.vid = "test-detail-01";
        video.title = "Фильм";
        video.url = "http://127.0.0.1:1/movie.mp4";
        return video;
    }

    @Test public void noHeadingsOrDanglingSeparatorsWithoutContent() {
        Video video = movie();
        video.description = "   ";
        video.category_name = " ";
        video.video_duration = "00:00";
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(video)) {
            scenario.onActivity(a -> {
                assertFalse(a.findViewById(R.id.detail_metadata).isShown());
                assertFalse(a.findViewById(R.id.detail_about).isShown());
                assertFalse(a.findViewById(R.id.detail_recommendations).isShown());
                assertTrue(a.findViewById(R.id.btn_play).isEnabled());
                assertEquals(a.getString(R.string.watch_video), ((TextView) a.findViewById(R.id.btn_play)).getText().toString());
                assertEquals(a.getString(R.string.detail_direct), ((TextView) a.findViewById(R.id.detail_source)).getText().toString());
            });
        }
    }

    @Test public void videoShowsSingleDurationAndShortDescription() {
        Video video = movie();
        video.duration = "1:28:11";
        video.description = "Анотація";
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(video)) {
            scenario.onActivity(a -> {
                assertEquals("1:28:11", ((TextView) a.findViewById(R.id.detail_metadata)).getText().toString());
                assertTrue(a.findViewById(R.id.detail_description).isShown());
                assertFalse(a.findViewById(R.id.detail_more).isShown());
            });
        }
    }

    @Test public void longSynopsisCanExpandSurviveRecreationAndCollapse() {
        Video video = movie();
        video.video_description = "1\n2\n3\n4\n5\n6\n7\n8";
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(video)) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                TextView description = a.findViewById(R.id.detail_description);
                View more = a.findViewById(R.id.detail_more);
                assertTrue(more.isShown());
                assertTrue(description.getMaxLines() < 8);
                assertTrue(more.performClick());
                assertTrue(description.getMaxLines() >= 8);
            });
            scenario.recreate();
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                TextView description = a.findViewById(R.id.detail_description);
                assertTrue(description.getMaxLines() >= 8);
                assertTrue(a.findViewById(R.id.detail_more).performClick());
                assertTrue(description.getMaxLines() < 8);
            });
        }
    }

    @Test public void recommendationsFollowTheAvailableMovies() {
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(movie())) {
            scenario.onActivity(a -> {
                Video next = movie();
                next.vid = "test-detail-02";
                next.title = "Другой фильм";
                next.url = "http://127.0.0.1:1/next.mp4";
                a.displayRecommendations(Collections.singletonList(next));
                RecyclerView list = a.findViewById(R.id.recommended_recycler_view);
                assertTrue(list.isShown());
                assertTrue(list.getLayoutManager().canScrollHorizontally());
                assertTrue(list.getAdapter().getItemCount() > 0);
                a.displayRecommendations(Collections.emptyList());
                assertFalse(a.findViewById(R.id.detail_recommendations).isShown());
            });
        }
    }

    @Test public void bookmarkPersistsAndItsLabelMatchesTheAvailableAction() {
        Video video = movie();
        MovieLibrary library = new MovieLibrary(app);
        boolean saved = library.contains(video);
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(video)) {
            scenario.onActivity(a -> {
                View bookmark = a.findViewById(R.id.detail_bookmark);
                assertEquals(saved, bookmark.isSelected());
                assertTrue(bookmark.performClick());
                assertEquals(!saved, library.contains(video));
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                View bookmark = a.findViewById(R.id.detail_bookmark);
                assertEquals(!saved, bookmark.isSelected());
                assertEquals(a.getString(saved ? R.string.detail_save : R.string.detail_unsave),
                        bookmark.getContentDescription().toString());
                assertTrue(bookmark.performClick());
                assertEquals(saved, library.contains(video));
            });
        } finally {
            if (library.contains(video) != saved) library.toggle(video);
        }
    }

    @Test public void youtubeSourceIsAnnouncedBeforeOpeningAndViewingDoesNotCreateHistory() {
        Video video = movie();
        video.vid = "test-youtube-" + System.nanoTime();
        video.url = "https://youtu.be/abcd1234_X-";
        video.thumbnail = "http://127.0.0.1:1/poster.jpg";
        MovieLibrary library = new MovieLibrary(app);
        try (ActivityScenario<ActivityVideoDetail> scenario = launch(video)) {
            scenario.onActivity(a -> {
                TextView play = a.findViewById(R.id.btn_play);
                assertTrue(play.isEnabled());
                assertEquals(a.getString(R.string.watch_video), play.getText().toString());
                TextView source = a.findViewById(R.id.detail_source);
                assertEquals(a.getString(R.string.detail_youtube), source.getText().toString());
                for (Video entry : library.recent()) assertNotEquals(video.vid, entry.vid);
            });
        }
    }

    @Test public void malformedLibraryPathIsUnavailableWithoutStartingALookup() {
        Video video = movie();
        video.vid = "wrong/path";
        video.url = null;
        Intent intent = new Intent(app, ActivityVideoDetail.class)
                .putExtra("video_obj", video).putExtra("from_library", true);
        try (ActivityScenario<ActivityVideoDetail> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> {
                TextView play = a.findViewById(R.id.btn_play);
                assertFalse(play.isEnabled());
                assertEquals(a.getString(R.string.detail_unavailable), play.getText().toString());
                assertFalse(a.findViewById(R.id.detail_source).isShown());
            });
        }
    }
}
