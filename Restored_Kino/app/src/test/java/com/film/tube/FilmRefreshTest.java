package com.film.tube;

import com.film.tube.models.Video;
import static org.junit.Assert.*;
import org.junit.Test;

public class FilmRefreshTest {
    @Test public void deletedTitleCannotUseStaleLink() {
        Video saved = new Video();
        saved.vid="abc"; saved.url="https://youtu.be/abcd1234_X-";
        assertTrue(SavedSource.needsRefresh(true, saved));
        assertFalse(SavedSource.needsRefresh(false, saved));
        assertEquals(MovieSource.Kind.UNAVAILABLE, SavedSource.choose(saved,null,true).kind);
        assertEquals(MovieSource.Kind.YOUTUBE, SavedSource.choose(saved,null,false).kind);
        saved.vid="one/two";
        assertFalse(SavedSource.needsRefresh(true, saved));
    }
    @Test public void updatedRecordWinsEvenWhenOriginalLinksAreStillSyntacticallyValid() {
        Video old = new Video(); old.url="https://cdn.example/old.mp4";
        Video updated = new Video(); updated.url="https://cdn.example/new.mp4?sig=now";
        assertEquals(updated.url,SavedSource.choose(old,updated,true).url);
        updated.url="not-a-video";
        assertEquals(MovieSource.Kind.UNAVAILABLE,SavedSource.choose(old,updated,true).kind);
    }
}
