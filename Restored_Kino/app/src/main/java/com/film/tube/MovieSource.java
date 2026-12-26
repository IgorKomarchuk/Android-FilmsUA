package com.film.tube;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Resolves a public catalogue source. Never send a YouTube page to a media decoder. */
public final class MovieSource {
    public enum Kind { YOUTUBE, DIRECT, UNAVAILABLE }
    enum Outcome { EXTERNAL_OPENED, PLAYER_OPENED, FAILED }
    interface Launcher { boolean open(String url); }

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final MovieSource MISSING = new MovieSource(Kind.UNAVAILABLE, null, null);
    public final Kind kind;
    public final String url;
    public final String youtubeId;

    private MovieSource(Kind kind, String url, String youtubeId) {
        this.kind = kind;
        this.url = url;
        this.youtubeId = youtubeId;
    }

    private static MovieSource youtube(String id) {
        if (id == null || !ID.matcher(id).matches()) return MISSING;
        return new MovieSource(Kind.YOUTUBE, "https://www.youtube.com/watch?v=" + id, id);
    }

    public static MovieSource resolve(String raw, String type, String id) {
        String value = raw == null ? "" : raw.trim();
        boolean isYouTube = "youtube".equalsIgnoreCase(type);
        if (value.isEmpty() || value.equalsIgnoreCase("null")) {
            return (isYouTube || type == null || type.trim().isEmpty()) ? youtube(id) : MISSING;
        }
        if (isYouTube && ID.matcher(value).matches()) return youtube(value);
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            return MISSING;
        }
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() > 65535) return MISSING;

        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath();
        if (path == null) return MISSING;
        if (host.startsWith("www.")) host = host.substring(4);
        if (host.equals("youtu.be")) {
            return path.startsWith("/") ? youtube(path.substring(1).replaceFirst("/$", "")) : MISSING;
        }
        if (host.equals("youtube.com") || host.equals("m.youtube.com") || host.equals("music.youtube.com")
                || host.equals("youtube-nocookie.com")) {
            if (path.equals("/watch") && uri.getRawQuery() != null) {
                String videoId = null;
                for (String item : uri.getRawQuery().split("&")) {
                    if (!item.startsWith("v=")) continue;
                    if (videoId != null) return MISSING;
                    videoId = item.substring(2);
                }
                return youtube(videoId);
            }
            String[] parts = path.split("/");
            if (parts.length == 3 && (parts[1].equals("shorts") || parts[1].equals("embed")
                    || parts[1].equals("v") || parts[1].equals("live"))) return youtube(parts[2]);
            return MISSING;
        }
        if (isYouTube || host.contains("youtube.com.") || host.contains("youtu.be.")
                || host.contains("youtube-nocookie.com.") || host.endsWith(".youtube.com") || host.endsWith(".youtu.be")
                || host.endsWith(".youtube-nocookie.com")) return MISSING;
        return new MovieSource(Kind.DIRECT, value, null);
    }

    Outcome dispatch(Launcher external, Launcher player) {
        if (kind == Kind.YOUTUBE && external.open(url)) return Outcome.EXTERNAL_OPENED;
        if (kind == Kind.DIRECT && player.open(url)) return Outcome.PLAYER_OPENED;
        return Outcome.FAILED;
    }
}
