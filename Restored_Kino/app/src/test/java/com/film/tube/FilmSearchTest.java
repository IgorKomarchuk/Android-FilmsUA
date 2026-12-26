package com.film.tube;

import com.film.tube.models.Video;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class FilmSearchTest {
    @Test public void punctuationAndReorderedWordsStillMatchAllTerms() {
        Video m = new Video(); m.vid="t"; m.title="Брат или Брак 2 (2018, Казахстан)";
        assertTrue(new SearchPlan("БРАК — брат 2").matches(m));
        assertTrue(new SearchPlan("«брат»").matches(m));
        assertFalse(new SearchPlan("брат космос").matches(m));
        assertFalse(new SearchPlan("!!!").matches(m));
    }
    @Test public void matchesBothSchemasByPrefixAndLaterWord() {
        Video legacy=new Video();legacy.video_title="Оз: Великий и Ужасный"; legacy.vid="a";
        Video current=new Video();current.title="СЁМГА  на   Льду";current.vid="b";
        assertEquals("семга на льду",SearchPlan.normalize(current.title));
        assertTrue(new SearchPlan("  ОЗ  ").matches(legacy));
        assertTrue(new SearchPlan("великий").matches(legacy));
        assertTrue(new SearchPlan(" СЕМГА ").matches(current));
        assertFalse(new SearchPlan(" ").matches(current));
        SearchPlan p=new SearchPlan("брат");
        assertTrue(p.prefixes.contains("Брат"));
        assertTrue(p.prefixes.contains("брат"));
        assertEquals("брат",p.term);
    }
    @Test public void stableDocumentIdentityAndExactMatchBeforePartial() {
        Video a=new Video();a.video_title="Брат 2";a.vid="a";
        Video b=new Video();b.title="Брат";b.vid="b";
        Video c=new Video();c.title="Брат";c.vid="a";
        assertEquals(Arrays.asList(b,a),new SearchPlan("брат").rank(Arrays.asList(a,b,a,c)));
    }
    @Test public void normalizedAndLegacyFieldsSupportFiftySearches() {
        for(int i=0;i<50;i++){
            Video f=new Video();if(i%2==0) f.title="Кино "+i; else f.video_title="Кино "+i;
            assertTrue(new SearchPlan("  КИНО  "+i).matches(f));
        }
    }
    @Test public void oldResponsesAndShortQueriesCannotRestoreStaleResults(){
        SearchPlan.Session s=new SearchPlan.Session();
        int first=s.next();int next=s.next();assertFalse(s.current(first));assertTrue(s.current(next));
        s.next();assertFalse(s.current(next));
    }
}
