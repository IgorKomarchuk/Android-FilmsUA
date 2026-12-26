package com.film.tube;

import com.film.tube.models.Video;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class SearchPlan {
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern PUNCT = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    final String term;
    private final String[] words;
    final Set<String> prefixes = new LinkedHashSet<>();

    SearchPlan(String input) {
        String original = compact(input);
        term = normalize(original);
        String plain = PUNCT.matcher(term).replaceAll(" ").trim();
        words = plain.isEmpty() ? new String[0] : plain.split(" ");
        if (term.isEmpty()) return;
        String lower = original.toLowerCase(Locale.ROOT);
        prefixes.add(lower);
        prefixes.add(Character.toUpperCase(lower.charAt(0)) + lower.substring(1));
        prefixes.add(original);
    }

    static final int LIMIT = 8;

    static final class Lookup {
        final String field, value;
        final boolean array;

        Lookup(String field, String value) {
            this.field = field;
            this.value = value;
            array = field.equals("search_terms");
        }

        // FirestoreReads keeps search: keys in memory only. Legacy prefix queries are case-sensitive.
        String key() { return "search:" + field + ":" + value; }
    }

    List<Lookup> initial(boolean submitted) {
        if (!submitted || term.isEmpty()) return Collections.emptyList();
        List<Lookup> requests = new ArrayList<>();
        requests.add(new Lookup("search_title", term));
        requests.add(new Lookup("search_terms", term.split(" ", 2)[0]));
        return requests;
    }

    List<Lookup> legacy(int matches, boolean hasExactTitle) {
        if (matches >= LIMIT && hasExactTitle) return Collections.emptyList();
        List<Lookup> requests = new ArrayList<>();
        for (String variant : prefixes) {
            requests.add(new Lookup("title", variant));
            requests.add(new Lookup("video_title", variant));
        }
        return requests;
    }

    private static String compact(String s) {
        return s == null ? "" : SPACES.matcher(Normalizer.normalize(s, Normalizer.Form.NFC)).replaceAll(" ").trim();
    }

    static String normalize(String s) {
        return compact(s).toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    boolean matches(Video movie) {
        if (term.isEmpty()) return false;
        String title = normalize(movie.getDisplayTitle());
        if (title.contains(term)) return true;
        if (words.length == 0) return false;
        for (String word : words) if (!title.contains(word)) return false;
        return true;
    }

    private int score(Video movie) {
        String title = normalize(movie.getDisplayTitle());
        return title.equals(term) ? 0 : title.startsWith(term) ? 1 : 2;
    }

    List<Video> rank(List<Video> input) {
        LinkedHashMap<String,Video> unique = new LinkedHashMap<>();
        for (Video movie : input) {
            if (matches(movie) && !unique.containsKey(movie.vid)) unique.put(movie.vid, movie);
        }
        List<Video> result = new ArrayList<>(unique.values());
        Collections.sort(result, Comparator.comparingInt(this::score));
        return result;
    }

    static final class Session {
        private int generation;
        int next() { return ++generation; }
        boolean current(int token) { return token == generation; }
    }
}
