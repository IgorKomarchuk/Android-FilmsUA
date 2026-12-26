package com.film.tube;

import com.film.tube.models.Video;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class SearchResultsTest {
    private final Video first = movie("first", "Осенний день", "Драма");
    private final Video second = movie("second", "День", "Комедия");
    private final Video third = movie("third", "День второй", "  ДРАМА ");
    private final Video untagged = movie("fourth", "Лёд", null);
    private final List<Video> catalog = Arrays.asList(first, second, third, untagged);

    private static Video movie(String id, String title, String genre) {
        Video movie = new Video();
        movie.vid = id;
        movie.title = title;
        movie.category_name = genre;
        return movie;
    }

    @Test public void clearingQueryRecoversOriginalOrderAndDropsRemoteSuggestions() {
        Video previous = movie("old", "Вчера", "Фантастика");
        SearchResults r = new SearchResults(new SearchPlan("   "), catalog, Collections.emptyList(),
                Collections.singletonList(previous), null);
        assertEquals(catalog, r.items);
        assertEquals(Arrays.asList("Драма", "Комедия"), r.genres);
    }

    @Test public void typingAndRestoredTextNeverFetchEvenAfterManyCharacters() {
        String text = "ЛЁД второй";
        for (int i = 0; i <= text.length(); i++) {
            SearchPlan input = new SearchPlan(text.substring(0, i));
            assertTrue(input.initial(false).isEmpty());
            assertEquals(i == 0 ? 0 : 2, input.initial(true).size());
        }
        assertTrue(new SearchPlan("  \u00a0 ").initial(true).isEmpty());
    }

    @Test public void oneLetterFiltersLocallyButDoesNotQueryUntilSubmitted() {
        SearchPlan letter = new SearchPlan(" Л ");
        assertEquals(catalog, new SearchResults(new SearchPlan(" Ё "), catalog, Collections.emptyList(),
                Collections.emptyList(), null).items);
        assertEquals(Collections.singletonList(untagged),
                new SearchResults(letter, catalog, Collections.emptyList(), Collections.emptyList(), null).items);
        assertTrue(letter.initial(false).isEmpty());
        assertFalse(letter.initial(true).isEmpty());
        assertFalse(new SearchPlan("ЛЁ").initial(true).isEmpty());
        assertTrue(new SearchPlan("  ").initial(true).isEmpty());
    }

    @Test public void submittedSearchChecksModernIndexesBeforeSpendingReadsOnLegacyFields() {
        SearchPlan plan = new SearchPlan("  ЛЁД   Второй ");
        List<SearchPlan.Lookup> initial = plan.initial(true);
        assertEquals(2, initial.size());
        assertEquals("search:search_title:лед второй", initial.get(0).key());
        assertFalse(initial.get(0).array);
        assertEquals("search:search_terms:лед", initial.get(1).key());
        assertTrue(initial.get(1).array);
        assertEquals(initial.get(1).key(), new SearchPlan("лед три").initial(true).get(1).key());

        List<SearchPlan.Lookup> fallback = plan.legacy(7, true);
        assertEquals(6, fallback.size());
        List<String> keys = new ArrayList<>();
        for (SearchPlan.Lookup lookup : fallback) keys.add(lookup.key());
        assertTrue(keys.containsAll(Arrays.asList("search:title:ЛЁД Второй", "search:video_title:ЛЁД Второй",
                "search:title:Лёд второй", "search:video_title:Лёд второй",
                "search:title:лёд второй", "search:video_title:лёд второй")));
        assertTrue((initial.size() + fallback.size()) * SearchPlan.LIMIT <= 64);
        assertTrue(plan.legacy(8, true).isEmpty());
        assertEquals(4, new SearchPlan("Лёд").legacy(0, false).size());
        assertEquals(2, new SearchPlan("1917").legacy(0, false).size());
    }

    @Test public void cachedTitlesAreSearchableButCannotOverwriteTheCatalogOrShowWhenCleared() {
        Video cached = movie("extra", "День в городе", "Драма");
        Video stale = movie("second", "Неактуальное название", "Драма");
        List<Video> cache = Arrays.asList(stale, cached);
        SearchResults preview = new SearchResults(new SearchPlan("День"), catalog, cache,
                Collections.emptyList(), null);
        assertEquals(Arrays.asList(second, third, cached, first), preview.items);
        assertEquals(catalog, new SearchResults(new SearchPlan(""), catalog, cache,
                Collections.emptyList(), null).items);
        Video updated = movie("extra", "Лето", "Драма");
        assertEquals(Arrays.asList(second, third, first), new SearchResults(new SearchPlan("День"), catalog,
                cache, Collections.singletonList(updated), null).items);
    }

    @Test public void legacyThresholdIncludesCachedHitsButIgnoresDuplicatesAndGenreChanges() {
        SearchPlan plan = new SearchPlan("день");
        List<Video> cached = new ArrayList<>(catalog);
        for (int i = 0; i < 4; i++) cached.add(movie("local" + i, "День " + i, "Драма"));
        SearchResults few = new SearchResults(plan, catalog, cached, catalog, "Комедия");
        assertEquals(7, few.matchCount);
        assertFalse(plan.legacy(few.matchCount, few.hasExactTitle).isEmpty());
        cached.add(movie("last", "День в горах", "Драма"));
        SearchResults enough = new SearchResults(plan, catalog, cached, catalog, "Комедия");
        assertEquals(1, enough.items.size());
        assertEquals(8, enough.matchCount);
        assertTrue(plan.legacy(enough.matchCount, enough.hasExactTitle).isEmpty());
    }

    @Test public void eightNonExactHitsCannotHideAnExactLegacyTitle() {
        SearchPlan plan = new SearchPlan(" День ");
        List<Video> partial = new ArrayList<>(Arrays.asList(first, third));
        for (int i = 0; i < 6; i++) partial.add(movie("d" + i, "День " + i, "Драма"));
        List<Video> empty = Collections.emptyList();
        for (boolean offlinePreview : new boolean[]{true, false}) {
            SearchResults results = new SearchResults(plan, empty, offlinePreview ? partial : empty,
                    offlinePreview ? empty : partial, null);
            assertEquals(8, results.matchCount);
            assertFalse(plan.legacy(results.matchCount, results.hasExactTitle).isEmpty());
        }
        Video legacy = movie("legacy", null, "Детектив");
        legacy.video_title = "ДЕНЬ";
        SearchResults withExact = new SearchResults(plan, empty, partial,
                Collections.singletonList(legacy), null);
        assertSame(legacy, withExact.items.get(0));
        assertTrue(plan.legacy(withExact.matchCount, withExact.hasExactTitle).isEmpty());
    }

    @Test public void remoteAndLocalHitsAreRankedTogetherAndKeepOnlyOneCopyPerId() {
        Video remote = movie("second", null, "Детектив");
        remote.video_title = "ДЕНЬ";
        Video renamed = movie("third", "Вечер", "Драма");
        SearchResults r = new SearchResults(new SearchPlan("день"), catalog, Collections.emptyList(),
                Arrays.asList(remote, remote, renamed), null);
        assertEquals(Arrays.asList(remote, first), r.items);
        assertEquals(Arrays.asList("Детектив", "Драма"), r.genres);
    }

    @Test public void genreFilterKeepsAlternativeGenresAndDoesNotBreakTitleRanking() {
        SearchResults r = new SearchResults(new SearchPlan("день"), catalog, Collections.emptyList(),
                Collections.emptyList(), "драма");
        assertEquals(Arrays.asList(third, first), r.items);
        assertEquals(Arrays.asList("Комедия", "ДРАМА"), r.genres);
        assertEquals(3, r.matchCount);
    }

    @Test public void selectedGenreStaysClearableWhileWaitingForTheCatalog() {
        SearchResults r = new SearchResults(new SearchPlan("день"), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), "Комедия");
        assertTrue(r.items.isEmpty());
        assertEquals(Collections.singletonList("Комедия"), r.genres);
    }
}
