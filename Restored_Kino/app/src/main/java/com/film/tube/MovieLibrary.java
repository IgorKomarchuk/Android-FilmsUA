package com.film.tube;

import android.content.Context;
import android.content.SharedPreferences;

import com.film.tube.models.Video;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class MovieLibrary {
    private static final String SAVED = "saved_v1";
    private static final String RECENT = "recent_v1";
    private static final int HISTORY_LIMIT = 50;
    private static final Gson GSON = new Gson();
    private static final Object WRITE_LOCK = new Object();
    private static final Pattern LINK = Pattern.compile("(?i)https?://\\S+");

    interface Storage {
        String read(String key);
        void write(String key, String value);
    }

    private final Storage storage;

    public MovieLibrary(Context context) {
        SharedPreferences preferences = context.getSharedPreferences("film_tube_library", Context.MODE_PRIVATE);
        storage = new Storage() {
            @Override public String read(String key) { return preferences.getString(key, null); }
            @Override public void write(String key, String value) {
                preferences.edit().putString(key, value).apply();
            }
        };
    }

    MovieLibrary(Storage storage) {
        this.storage = storage;
    }

    public boolean toggle(Video video) {
        Video item = snapshot(video);
        if (item == null) return false;
        synchronized (WRITE_LOCK) {
            List<Video> list = saved();
            boolean removed = remove(list, item);
            if (!removed) list.add(0, item);
            storage.write(SAVED, GSON.toJson(list));
            return !removed;
        }
    }

    public boolean contains(Video video) {
        Video item = snapshot(video);
        if (item == null) return false;
        String id = identity(item);
        for (Video saved : saved()) {
            if (id.equals(identity(saved))) return true;
        }
        return false;
    }

    public List<Video> saved() { return read(SAVED); }
    public List<Video> recent() { return read(RECENT); }

    public void clearHistory() {
        synchronized (WRITE_LOCK) {
            storage.write(RECENT, null);
        }
    }

    public void removeRecent(Video video) {
        Video item = snapshot(video);
        if (item == null) return;
        synchronized (WRITE_LOCK) {
            List<Video> list = recent();
            if (remove(list, item)) storage.write(RECENT, GSON.toJson(list));
        }
    }

    public void recordOpened(Video video) {
        Video item = snapshot(video);
        if (item == null) return;
        synchronized (WRITE_LOCK) {
            List<Video> list = recent();
            remove(list, item);
            list.add(0, item);
            if (list.size() > HISTORY_LIMIT) list.subList(HISTORY_LIMIT, list.size()).clear();
            storage.write(RECENT, GSON.toJson(list));
        }
    }

    private static boolean remove(List<Video> list, Video item) {
        String id = identity(item);
        return list.removeIf(existing -> id.equals(identity(existing)));
    }

    private static String identity(Video item) {
        if (item.vid != null) return "doc/" + item.vid;
        if (item.url != null) return "source/" + item.url;
        return "title/" + item.title + '\n' + item.date + '\n' + item.duration;
    }

    // Always read the latest preference. Another activity may have just applied a change.
    private List<Video> read(String key) {
        List<Video> list = new ArrayList<>();
        JsonArray rows;
        try {
            rows = GSON.fromJson(storage.read(key), JsonArray.class);
        } catch (JsonParseException | ClassCastException malformed) {
            return list;
        }
        if (rows == null) return list;
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) continue;
            try {
                Video item = snapshot(GSON.fromJson(row, Video.class));
                if (item != null) list.add(item);
            } catch (JsonParseException malformed) {
                // A broken field in one row should not hide other movies.
            }
        }
        return list;
    }

    // Persist only public display metadata. Never carry an old video_id over a newer URL.
    private static Video snapshot(Video video) {
        if (video == null || video.getDisplayTitle() == null) return null;
        Video item = new Video();
        if (video.vid != null && !video.vid.trim().isEmpty() && !"null".equalsIgnoreCase(video.vid.trim())) {
            item.vid = video.vid.trim();
        }
        item.title = video.getDisplayTitle();
        item.category_name = video.category_name;
        item.setCat_id(video.getCat_id());
        item.duration = video.getDisplayDuration();
        item.date = video.getDisplayDate();
        item.views = video.getDisplayViews();
        String description = video.getDisplayDescription();
        if (description != null) item.description = LINK.matcher(description).replaceAll("").trim();
        item.thumbnail = publicUrl(video.getDisplayThumbnail());
        MovieSource source = video.source();
        if (source.kind == MovieSource.Kind.YOUTUBE) {
            item.url = source.url;
            item.type = "youtube";
        } else if (source.kind == MovieSource.Kind.DIRECT) {
            item.url = publicUrl(source.url);
        }
        return item;
    }

    private static String publicUrl(String value) {
        if (value == null) return null;
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || uri.getPath().contains("=")) return null;
            return value;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
