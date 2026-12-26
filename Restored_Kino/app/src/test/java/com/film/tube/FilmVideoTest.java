package com.film.tube;

import com.film.tube.models.Video;
import org.junit.Test;
import static org.junit.Assert.*;

public class FilmVideoTest {
    @Test public void blankOldKeysDoNotHideModernData() {
        Video v = new Video();
        v.video_title="  "; v.title="Брат"; v.video_url="null"; v.url="https://youtu.be/abcd1234XYZ";
        assertEquals("Брат", v.getDisplayTitle());
        assertEquals(v.url, v.getDisplayUrl());
    }
    @Test public void thumbnailAndPlayShouldUseTheEditedYoutubeLink() {
        Video v = new Video();
        v.setVideo_id("00000000000");
        v.video_url="https://www.youtube.com/watch?feature=share&v=abcd1234XYZ";
        assertEquals("https://img.youtube.com/vi/abcd1234XYZ/hqdefault.jpg", v.getDisplayThumbnail());
    }
    @Test public void nullIsNeverAStringId() {
        Video v = new Video();
        v.setVideo_id(null); v.setCat_id(null);
        assertNull(v.getVideo_id());
        assertNull(v.getCat_id());
    }
}
