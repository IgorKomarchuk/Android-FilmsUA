package com.film.tube;

import org.junit.Test;
import java.util.Map;
import java.util.HashMap;
import com.film.tube.models.Video;
import static org.junit.Assert.*;

public class FilmMappingTest {
    @Test public void modernAndLegacyPagesCanCoexistWithoutDuplicates() {
        java.util.List<Video> page = new java.util.ArrayList<>();
        Video first = new Video(); first.vid="new"; first.date_time="2026-12-01"; page.add(first);
        java.util.List<Video> legacy = new java.util.ArrayList<>();
        legacy.add(first);
        for(int i=0;i<200;i++){
            Video item = new Video(); item.vid="old-"+i; item.date="2025-02-02"; legacy.add(item);
        }
        Video.appendDistinct(page,legacy,200);
        assertEquals(200,page.size());
        assertEquals("new",page.get(0).vid);
        assertEquals("old-198",page.get(199).vid);
    }
    @Test public void bothCategoryIdentifiersMatchAndZeroIsReserved() {
        assertEquals(java.util.Arrays.asList("7",7L,"abc"),Video.categoryKeys("7","abc"));
        assertEquals(java.util.Arrays.asList("abc"),Video.categoryKeys("abc","abc","0"));
    }
    @Test public void categoryQueriesIncludeNumericAndTextKeys(){
        assertEquals(java.util.Arrays.asList("42",42L), Video.categoryKeys("42"));
        assertEquals(java.util.Collections.singletonList("new"), Video.categoryKeys("new"));
    }
    @Test public void legacyMixedValuesAreTolerated() {
        Map<String,Object> row = new HashMap<>();
        row.put("video_title", "  ");
        row.put("title","Брат");
        row.put("cat_id",42L);
        row.put("video_url","https://youtu.be/abcd1234XYZ");
        row.put("video_duration",100L);
        row.put("views","200");
        row.put("video_id",99L);
        Video v = Video.fromDocument("doc-1",row);
        assertEquals("doc-1", v.vid);
        assertEquals("Брат", v.getDisplayTitle());
        assertEquals("42", v.getCat_id());
        assertEquals("abcd1234XYZ", v.source().youtubeId);
        assertEquals("100",v.getDisplayDuration());
        assertEquals(200,v.getDisplayViews());
    }
    @Test public void brokenAndMissingRecordsDoNotCrashACatalog() {
        assertNull(Video.fromDocument("doc",null));
        Map<String,Object> row = new HashMap<>();
        row.put("video_title",true);
        row.put("video_url","javascript:alert(1)");
        assertNull(Video.fromDocument("doc",row));
    }
}
