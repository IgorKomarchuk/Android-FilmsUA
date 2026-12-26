package com.film.tube;

import com.film.tube.models.Video;
import com.film.tube.models.Section;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class FilmHomeTest {
    private static Video movie(int id, String genre, boolean playable) {
        Video video=new Video();
        video.vid="v"+id;
        video.title="Title "+id;
        video.category_name=genre;
        if (playable) video.url="https://example.invalid/"+id+".mp4";
        return video;
    }

    @Test public void missingPostersRetainStableVisualVariety() {
        java.util.Set<Integer> tones = new java.util.HashSet<>();
        for (String title : Arrays.asList("Північний вітер","Висота","Тихий берег","За обрієм")) {
            int seed = HomeContent.artSeed(title);
            assertTrue(seed >= 0);
            assertEquals(seed,HomeContent.artSeed(title));
            tones.add(seed % 5);
        }
        assertTrue(tones.size() >= 3);
    }

    @Test public void prefersPlayableAndDoesNotRepeatHeroInLatest() {
        List<Video> data=Arrays.asList(movie(1,"A",false),movie(2,"A",true),movie(3,"B",true));
        HomeContent home=new HomeContent(data, true);
        assertSame(data.get(1),home.featured);
        assertEquals(Arrays.asList(data.get(0),data.get(2)),home.latest);
        assertEquals(2,home.genres.size());
        assertEquals(2,home.genres.get("A").size());
    }

    @Test public void noFakePremieresAndNoDataLoss() {
        Video missing=movie(1,null,false);
        HomeContent home=new HomeContent(Collections.singletonList(missing),false);
        assertNull(home.featured);
        assertTrue(home.latest.isEmpty());
        assertEquals(1,home.genres.get("").size());
        assertTrue(new HomeContent(Collections.emptyList(),true).genres.isEmpty());
    }

    @Test public void limitsFeaturedShelfAndAdaptsGrid() {
        List<Video> many=new ArrayList<>();
        for(int i=0;i<40;i++) many.add(movie(i,"Films",true));
        HomeContent home=new HomeContent(many,true);
        assertEquals(15,home.latest.size());
        assertEquals(40,home.genres.get("Films").size());
        assertEquals(2, HomeContent.columns(375));
        assertTrue(HomeContent.columns(720)>=3);
        assertTrue(HomeContent.columns(1200)<=6);
    }
}
