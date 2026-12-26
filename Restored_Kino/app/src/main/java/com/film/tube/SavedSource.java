package com.film.tube;

import com.film.tube.models.Video;
import java.nio.charset.StandardCharsets;

/** Revalidate library links; the catalogue may have changed since the item was saved. */
final class SavedSource {
    private SavedSource() {}

    static boolean needsRefresh(boolean fromLibrary, Video video) {
        String id = video.vid;
        return fromLibrary && id != null && !id.trim().isEmpty() && !"null".equalsIgnoreCase(id)
                && !id.contains("/") && !".".equals(id) && !"..".equals(id)
                && !(id.startsWith("__") && id.endsWith("__"))
                && id.getBytes(StandardCharsets.UTF_8).length <= 1500;
    }

    static MovieSource choose(Video saved, Video latest, boolean confirmed) {
        if (latest != null) return latest.source();
        return confirmed ? MovieSource.resolve(null,null,null) : saved.source();
    }
}
