package com.film.tube;

import com.film.tube.models.Video;
import org.junit.Test;
import static org.junit.Assert.*;

public class FilmSourceTest {
    private static final String ID = "abcd1234_X-";
    @Test public void canonicalizesLegacyLinksEvenWithoutAType() {
        for(String url:new String[]{"https://youtu.be/"+ID+"?si=abc", "https://youtube.com/shorts/"+ID,
                "https://www.youtube-nocookie.com/embed/"+ID,"https://m.youtube.com/watch?feature=share&v="+ID,
                "https://music.youtube.com/live/"+ID+"#fragment", "https://youtube.com/v/"+ID}) {
            MovieSource source=MovieSource.resolve(url,null,"other123456");
            assertEquals(url,MovieSource.Kind.YOUTUBE,source.kind);
            assertEquals("https://www.youtube.com/watch?v="+ID,source.url);
        }
        assertEquals(ID,MovieSource.resolve(null,"YouTube",ID).youtubeId);
    }
    @Test public void invalidSourcesNeverDispatch() {
        for(String url:new String[]{"", "file:///tmp/movie.mp4", "intent://movie", "javascript:alert(1)",
                "https://user:pwd@host/movie.mp4","https://youtube.com/watch?v=bad",
                "https://www.youtube.com/playlist?list=abc","https://youtu.be/abcdefghijkXX",
                "https://youtube.com.evil.test/watch?v="+ID}) {
            assertEquals(url, MovieSource.Kind.UNAVAILABLE,MovieSource.resolve(url,"youtube","not-an-id").kind);
        }
    }
    @Test public void rejectsAmbiguousYoutubeLinks() {
        assertEquals(MovieSource.Kind.UNAVAILABLE, MovieSource.resolve(
                "https://youtube.com/watch?v="+ID+"&v=abcd1234XYZ", null, null).kind);
        assertEquals(MovieSource.Kind.UNAVAILABLE, MovieSource.resolve(
                "https://youtube.com.evil.test/watch?v="+ID, null, null).kind);
    }
    @Test public void directLinksStayIntact() {
        for(String url:new String[]{"https://cdn.example/stream?sig=123%2Babc","https://cdn.example/movie.m3u8",
                "https://cdn.example/movie.mp4?a=b","http://cdn.example/test.mkv"}) {
            MovieSource s=MovieSource.resolve(url, "direct",ID);
            assertEquals(MovieSource.Kind.DIRECT,s.kind);
            assertEquals(url,s.url);
        }
    }
    @Test public void noHandlerIsAnErrorAndNeverCountsAsPlayback() {
        MovieSource source=MovieSource.resolve(null,"youtube",ID);
        assertEquals(MovieSource.Outcome.FAILED, source.dispatch(url->false,url->true));
        assertEquals(MovieSource.Outcome.EXTERNAL_OPENED, source.dispatch(url->true,url->false));
        assertEquals(MovieSource.Outcome.PLAYER_OPENED,MovieSource.resolve("https://cdn.example/v.mp4",null,null)
                .dispatch(url->false,url->true));
        assertEquals(MovieSource.Outcome.FAILED,MovieSource.resolve(null,null,null)
                .dispatch(url->{throw new AssertionError();},url->{throw new AssertionError();}));
    }
}
