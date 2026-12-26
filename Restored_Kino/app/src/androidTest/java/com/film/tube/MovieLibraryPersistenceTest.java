package com.film.tube;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.film.tube.models.Video;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MovieLibraryPersistenceTest {
    @Test public void separateOwnersSeeWritesAndRecreatedOwnerReadsTheSameLibrary() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "test_library_" + UUID.randomUUID();
        // Redirect the real preference store so this test never touches personal collections.
        Context isolated = new ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                assertEquals("film_tube_library", name);
                assertEquals(Context.MODE_PRIVATE, mode);
                return super.getSharedPreferences(file, mode);
            }
        };
        try {
            MovieLibrary main = new MovieLibrary(isolated);
            MovieLibrary details = new MovieLibrary(isolated);
            Video v = new Video();
            v.vid = "doc-123";
            v.title = "Мандрівка";
            v.url = "https://cdn.example/movie.mp4?token=private";
            assertTrue(details.toggle(v));
            details.recordOpened(v);
            assertTrue(main.contains(v));
            assertEquals(1, main.recent().size());
            SharedPreferences preferences = app.getSharedPreferences(file, Context.MODE_PRIVATE);
            assertTrue(preferences.edit().commit()); // Wait for any pending apply() writes.
            assertFalse(preferences.getAll().isEmpty());
            assertFalse(preferences.getAll().toString().contains("private"));
            MovieLibrary recreated = new MovieLibrary(isolated);
            assertEquals("Мандрівка", recreated.saved().get(0).getDisplayTitle());
            assertEquals("doc-123", recreated.recent().get(0).vid);
            recreated.clearHistory();
            assertTrue(main.recent().isEmpty());
            assertTrue(details.contains(v));
            assertFalse(main.toggle(v));
            assertFalse(details.contains(v));
        } finally {
            app.deleteSharedPreferences(file);
        }
    }
}
