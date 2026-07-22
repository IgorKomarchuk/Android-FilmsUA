package com.film.tube.models;

import java.util.List;

public class Section {
    public String title;
    public List<Video> videos;
    public boolean isAd;

    public Section(String title, List<Video> videos) {
        this.title = title;
        this.videos = videos;
        this.isAd = false;
    }

    public Section(boolean isAd) {
        this.isAd = isAd;
    }
}
