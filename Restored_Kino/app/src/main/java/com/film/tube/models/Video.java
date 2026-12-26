package com.film.tube.models;

import com.film.tube.MovieSource;
import java.io.Serializable;

public class Video implements Serializable {

    // Common fields
    public String vid;
    private String cat_id;
    private String video_id;
    public String size;
    public String category_name;

    public static java.util.List<Object> categoryKeys(String... aliases) {
        java.util.Set<Object> keys = new java.util.LinkedHashSet<>();
        for (String key : aliases) {
            if (key == null || key.trim().isEmpty() || "0".equals(key)) continue;
            keys.add(key);
            try {
                keys.add(Long.parseLong(key));
            } catch (NumberFormatException ignored) {
                // Firestore document keys need not be numeric.
            }
        }
        return new java.util.ArrayList<>(keys);
    }

    public static void appendDistinct(java.util.List<Video> page, java.util.List<Video> incoming, int limit) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Video item : page) seen.add(item.vid);
        for (Video item : incoming) {
            if (page.size() >= limit) break;
            if (seen.add(item.vid)) page.add(item);
        }
    }

    public String getCat_id() {
        return cat_id;
    }

    public void setCat_id(Object cat_id) {
        this.cat_id = clean(cat_id);
    }

    public String getVideo_id() {
        return video_id;
    }

    public void setVideo_id(Object video_id) {
        this.video_id = clean(video_id);
    }

    // Dual fields for backward/forward compatibility
    public String video_title;
    public String title;
    
    public String video_url;
    public String url;
    
    public String video_thumbnail;
    public String thumbnail;
    
    public String video_duration;
    public String duration;
    
    public String video_description;
    public String description;
    
    public String video_type;
    public String type;
    
    public long total_views;
    public long views;
    
    public String date_time;
    public String date;

    /** Explicit decoding keeps old string counts and numeric IDs from breaking an entire page. */
    public static Video fromDocument(String documentId, java.util.Map<String, Object> data) {
        if (data == null) return null;
        Video v = new Video();
        v.vid = documentId;
        v.video_title = text(data.get("video_title"));
        v.title = text(data.get("title"));
        if (v.getDisplayTitle() == null) return null;
        v.setCat_id(data.get("cat_id"));
        v.setVideo_id(data.get("video_id"));
        v.category_name = text(data.get("category_name"));
        v.video_url = text(data.get("video_url"));
        v.url = text(data.get("url"));
        v.video_type = text(data.get("video_type"));
        v.type = text(data.get("type"));
        v.video_thumbnail = text(data.get("video_thumbnail"));
        v.thumbnail = text(data.get("thumbnail"));
        v.video_description = text(data.get("video_description"));
        v.description = text(data.get("description"));
        v.video_duration = clean(data.get("video_duration"));
        v.duration = clean(data.get("duration"));
        v.date_time = clean(data.get("date_time"));
        v.date = clean(data.get("date"));
        v.views = count(data.get("views"));
        v.total_views = count(data.get("total_views"));
        return v;
    }

    private static long count(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) {
            try { return Long.parseLong((String) value); }
            catch (NumberFormatException ignored) { return 0; }
        }
        return 0;
    }

    private static String text(Object value) {
        return value instanceof String ? clean(value) : null;
    }

    private static String clean(Object value) {
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() || text.equalsIgnoreCase("null") ? null : text;
    }

    private static String first(String oldValue, String newValue) {
        String preferred = clean(oldValue);
        return preferred != null ? preferred : clean(newValue);
    }

    public String getDisplayTitle() { return first(video_title, title); }
    public String getDisplayUrl() { return first(video_url, url); }
    public String getDisplayDuration() { return first(video_duration, duration); }
    public String getDisplayDescription() { return first(video_description, description); }
    public String getDisplayType() { return first(video_type, type); }
    public String getDisplayDate() { return first(date_time, date); }
    public long getDisplayViews() { return total_views != 0 ? total_views : views; }

    public MovieSource source() {
        return MovieSource.resolve(getDisplayUrl(), getDisplayType(), video_id);
    }

    public String getDisplayThumbnail() {
        String thumb = first(video_thumbnail, thumbnail);
        if (thumb != null && (thumb.startsWith("https://") || thumb.startsWith("http://"))) return thumb;
        String id = source().youtubeId;
        return id == null ? null : "https://img.youtube.com/vi/" + id + "/hqdefault.jpg";
    }
}
