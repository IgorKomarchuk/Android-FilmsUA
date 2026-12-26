package com.film.tube;

import com.film.tube.models.Video;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class MovieLibraryTest {
    private final Map<String, String> files = new HashMap<>();
    private final MovieLibrary.Storage storage = new MovieLibrary.Storage() {
        @Override public String read(String key) { return files.get(key); }
        @Override public void write(String key, String value) { files.put(key, value); }
    };
    private final MovieLibrary library = new MovieLibrary(storage);

    private static Video movie(String id, String title) {
        Video video = new Video();
        video.vid = id;
        video.title = title;
        return video;
    }

    @Test public void toggleUsesDocumentIdentityAcrossTitlesAndInstances() {
        MovieLibrary other = new MovieLibrary(storage);
        Video first = movie("one", "Фильм");
        Video second = movie("two", "Фильм");
        assertTrue(library.toggle(first));
        assertTrue(other.contains(movie("one", "Новое название")));
        assertFalse(other.contains(second));
        assertTrue(other.toggle(second));
        assertEquals("two", library.saved().get(0).vid);
        assertFalse(library.toggle(movie("one", "Новое название")));
        assertEquals(1, other.saved().size());
        assertEquals("two", other.saved().get(0).vid);
        assertTrue(library.recent().isEmpty());
    }

    @Test public void mostRecentOpenWinsAndKeepsJustFiftyDistinctMovies() {
        for (int i = 0; i < 51; i++) {
            library.recordOpened(movie("doc-" + i, "Кино"));
        }
        library.recordOpened(movie("doc-1", "Оновлена назва"));
        List<Video> history = new MovieLibrary(storage).recent();
        assertEquals(50, history.size());
        assertEquals("doc-1", history.get(0).vid);
        assertEquals("Оновлена назва", history.get(0).getDisplayTitle());
        assertEquals("doc-50", history.get(1).vid);
        assertEquals("doc-2", history.get(49).vid);
    }

    @Test public void individualAndBulkHistoryDeletionPreserveBookmarks() {
        Video a = movie("a", "A");
        Video b = movie("b", "B");
        library.toggle(a);
        library.recordOpened(a);
        library.recordOpened(b);
        library.removeRecent(movie("a", "Updated"));
        assertEquals(1, library.recent().size());
        assertEquals("b", library.recent().get(0).vid);
        library.clearHistory();
        assertTrue(library.recent().isEmpty());
        assertTrue(library.contains(a));
    }

    @Test public void projectsLegacyFieldsAndCanonicalYoutubeIdWithoutTracking() {
        Video v = movie(null, "Ignored newer title");
        v.video_title = "Прем’єра";
        v.video_url = "https://youtu.be/abcd1234_X-?si=private";
        v.setVideo_id("00000000000");
        v.video_duration = "1:24:00";
        v.video_description = "Про подорож";
        v.category_name = "Драма";
        v.setCat_id("57");
        v.date_time = "2026";
        v.video_thumbnail = "https://cdn.example/poster.jpg";
        library.toggle(v);
        v.video_title = "Edited elsewhere";
        Video saved = library.saved().get(0);
        assertEquals("Прем’єра", saved.getDisplayTitle());
        assertEquals("1:24:00", saved.getDisplayDuration());
        assertEquals("Про подорож", saved.getDisplayDescription());
        assertEquals("Драма", saved.category_name);
        assertEquals("57", saved.getCat_id());
        assertEquals("2026", saved.getDisplayDate());
        assertEquals("abcd1234_X-", saved.source().youtubeId);
        assertEquals("https://cdn.example/poster.jpg", saved.getDisplayThumbnail());
        assertFalse(files.toString().contains("private"));
        Video alternate = movie("  ", "Renamed");
        alternate.url = "https://www.youtube.com/watch?v=abcd1234_X-";
        assertFalse(library.toggle(alternate));
        assertTrue(library.saved().isEmpty());
    }

    @Test public void legacyDirectAndTitleOnlyEntriesSurviveRoundTripWithoutId() {
        Video direct = movie(null, "Фільм");
        direct.url = "https://example.org/movies/1.mp4";
        Video noSource = movie(null, "Фільм");
        noSource.date = "2022";
        library.recordOpened(direct);
        library.recordOpened(noSource);
        library.recordOpened(direct);
        List<Video> history = library.recent();
        assertEquals(2, history.size());
        assertEquals(MovieSource.Kind.DIRECT, history.get(0).source().kind);
        assertEquals(direct.url, history.get(0).getDisplayUrl());
        library.removeRecent(history.get(1));
        assertEquals(1, library.recent().size());
    }

    @Test public void signedAndCredentialedLinksCannotLeakOrPlayAsStaleYoutube() {
        Video v = movie("signed", "Movie");
        v.url = "https://cdn.example/movie.mp4?token=private";
        v.thumbnail = "https://private:password@cdn.example/poster.jpg";
        v.description = "See https://example.org/?key=private";
        v.setVideo_id("00000000000");
        library.recordOpened(v);
        library.toggle(v);
        assertFalse(files.toString().contains("private"));
        assertFalse(files.toString().contains("password"));
        assertNull(library.saved().get(0).getDisplayThumbnail());
        assertEquals(MovieSource.Kind.UNAVAILABLE, library.recent().get(0).source().kind);
        assertTrue(library.contains(v));
    }

    @Test public void handlesBadRowsAndInvalidInputWithoutErasingHealthyBookmarks() {
        assertFalse(library.toggle(null));
        assertFalse(library.toggle(movie(null, " ")));
        library.recordOpened(null);
        assertTrue(library.recent().isEmpty());
        library.toggle(movie("ok", "Film"));
        files.replaceAll((key, value) -> "[null,17,{},false," + value.substring(1));
        assertEquals(1, library.saved().size());
        assertTrue(library.contains(movie("ok", "Film")));
        library.saved().get(0).title = "Modified";
        assertEquals("Film", library.saved().get(0).getDisplayTitle());
        files.replaceAll((key, value) -> "not json");
        assertTrue(library.saved().isEmpty());
    }
}
