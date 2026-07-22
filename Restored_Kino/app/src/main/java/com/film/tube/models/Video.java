package com.film.tube.models;

import com.film.tube.Constant;
import java.io.Serializable;

public class Video implements Serializable {

    // Common fields
    public String vid;
    private String cat_id;
    private String video_id;
    public String size;
    public String category_name;

    public String getCat_id() {
        return cat_id;
    }

    public void setCat_id(Object cat_id) {
        this.cat_id = String.valueOf(cat_id);
    }

    public String getVideo_id() {
        return video_id;
    }

    public void setVideo_id(Object video_id) {
        this.video_id = String.valueOf(video_id);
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

    // Getters that gracefully fall back
    public String getDisplayTitle() {
        return video_title != null ? video_title : title;
    }

    public String getDisplayUrl() {
        return video_url != null ? video_url : url;
    }

    public String getDisplayThumbnail() {
        String thumb = video_thumbnail != null && !video_thumbnail.isEmpty() ? video_thumbnail : thumbnail;
        
        // If it's an old relative path, it is broken since the server changed.
        // We clear it so it falls back to YouTube extraction.
        if (thumb != null && !thumb.isEmpty() && !thumb.startsWith("http")) {
            thumb = ""; 
        }
        
        // Fallback for YouTube thumbnails if thumbnail field is missing
        if (thumb == null || thumb.isEmpty() || thumb.equals("null")) {
            String id = getVideo_id();
            String urlToUse = getDisplayUrl();
            
            // If video_id is already a 11-char YouTube ID, use it
            if (id != null && id.length() == 11) {
                return "https://img.youtube.com/vi/" + id + "/hqdefault.jpg";
            }
            
            // Otherwise try to extract from the URL
            if (urlToUse != null && (urlToUse.contains("youtube.com") || urlToUse.contains("youtu.be"))) {
                String videoId = extractYoutubeId(urlToUse);
                if (videoId != null) {
                    return "https://img.youtube.com/vi/" + videoId + "/hqdefault.jpg";
                }
            }
        }
        
        return thumb;
    }

    private String extractYoutubeId(String url) {
        String videoId = null;
        if (url != null && url.trim().length() > 0) {
            String pattern = "(?<=watch\\?v=|/videos/|/embed/|youtu.be/|/v/|/shorts/|/e/|watch\\?v%3D|watch\\?feature=player_embedded&v=|%2Fvideos%2F|embed%2F|youtu.be%2F|%2Fv%2F)[^#&?\\n]*";
            java.util.regex.Pattern compiledPattern = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher matcher = compiledPattern.matcher(url);
            if (matcher.find()) {
                videoId = matcher.group();
            }
        }
        return (videoId != null && videoId.length() == 11) ? videoId : null;
    }

    public String getDisplayDuration() {
        return video_duration != null ? video_duration : duration;
    }

    public String getDisplayDescription() {
        return video_description != null ? video_description : description;
    }

    public String getDisplayType() {
        return video_type != null ? video_type : type;
    }

    public long getDisplayViews() {
        return total_views != 0 ? total_views : views;
    }

    public String getDisplayDate() {
        return date_time != null ? date_time : date;
    }
}
