package com.film.tube;

import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.film.tube.models.Section;
import com.film.tube.models.Video;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class AdapterMainSection extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int FEATURED = 0, SHELF = 1, AD = 2;
    interface Actions {
        void open(Video movie, boolean local);
        void expand(Section section);
    }
    private final MovieLibrary library;
    private final Actions actions;
    private final Map<String,Parcelable> scroll = new HashMap<>();
    private final List<Object> rows = new ArrayList<>();
    private Section recent;

    AdapterMainSection(MovieLibrary library, Actions actions) {
        this.library = library;
        this.actions = actions;
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
    }

    void update(Video movie, Section history, List<Section> sections) {
        Section previousRecent = recent;
        recent = history;
        List<Object> next = new ArrayList<>(sections.size() + 1);
        if (movie != null) next.add(movie);
        next.addAll(sections);
        AdapterRows.replace(this, rows, next, (before, after) -> {
            if (!(before instanceof Section) || !(after instanceof Section)) {
                return AdapterRows.sameMovie(before, after);
            }
            Section oldSection = (Section) before;
            Section newSection = (Section) after;
            if (oldSection.isAd || newSection.isAd) return oldSection == newSection;
            return (oldSection == previousRecent) == (newSection == recent)
                    && oldSection.title.equals(newSection.title);
        }, (before, after) -> {
            // Saved state lives outside the video. Rebind the hero on return from details.
            if (before instanceof Video) return false;
            Section section = (Section) before;
            if (section.isAd || section == previousRecent) return section == after;
            return section.videos.equals(((Section) after).videos);
        });
    }

    @Override public int getItemCount() { return rows.size(); }
    @Override public int getItemViewType(int position) {
        Object row = rows.get(position);
        if (row instanceof Video) return FEATURED;
        return ((Section) row).isAd ? AD : SHELF;
    }

    @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        if (type == AD) return new NativeAdHolder(parent, R.layout.item_native_ad, "main_section_native");
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (type == FEATURED) return new Feature(inflater.inflate(R.layout.item_featured, parent, false));
        return new Shelf(inflater.inflate(R.layout.item_category_section, parent, false));
    }

    @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof Feature) ((Feature) holder).bind((Video) rows.get(position));
        else if (holder instanceof Shelf) ((Shelf) holder).bind((Section) rows.get(position));
        else ((NativeAdHolder) holder).bind();
    }

    @Override public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof NativeAdHolder) ((NativeAdHolder) holder).recycle();
        if (holder instanceof Shelf) ((Shelf) holder).remember();
        super.onViewRecycled(holder);
    }

    private final class Feature extends RecyclerView.ViewHolder {
        final ImageButton save;
        final TextView title, meta;
        final ImageView image;
        Feature(View item) {
            super(item);
            title = item.findViewById(R.id.hero_title);
            meta = item.findViewById(R.id.hero_meta);
            image = item.findViewById(R.id.hero_image);
            save = item.findViewById(R.id.hero_save);
            ViewCompat.setAccessibilityHeading(title, true);
        }
        void bind(Video movie) {
            FilmUi.loadArtwork(image, movie);
            title.setText(movie.getDisplayTitle());
            String line = movie.category_name;
            if (line == null || line.trim().isEmpty()) line = itemView.getContext().getString(R.string.film_feature);
            if (movie.getDisplayDuration() != null) line += "  ·  " + movie.getDisplayDuration();
            meta.setText(line);
            itemView.findViewById(R.id.hero_open).setOnClickListener(v -> actions.open(movie, false));
            image.setOnClickListener(v -> actions.open(movie, false));
            state(library.contains(movie));
            save.setOnClickListener(v -> state(library.toggle(movie)));
        }
        void state(boolean saved) {
            save.setImageResource(saved ? R.drawable.film_bookmark_filled : R.drawable.film_bookmark);
            save.setColorFilter(itemView.getContext().getColor(saved ? R.color.film_accent : R.color.film_text));
            save.setSelected(saved);
            save.setContentDescription(save.getContext().getString(saved ? R.string.film_unsave : R.string.film_save));
        }
    }

    private final class Shelf extends RecyclerView.ViewHolder {
        final TextView title, all;
        final RecyclerView list;
        final LinearLayoutManager manager;
        String key;
        Shelf(View item) {
            super(item);
            title = item.findViewById(R.id.section_title);
            all = item.findViewById(R.id.section_all);
            list = item.findViewById(R.id.horizontal_recycler_view);
            manager = new LinearLayoutManager(item.getContext(), LinearLayoutManager.HORIZONTAL, false);
            list.setLayoutManager(manager);
            ViewCompat.setAccessibilityHeading(title, true);
        }
        void remember() {
            if (key != null && list.getChildCount() > 0) scroll.put(key, manager.onSaveInstanceState());
            key = null;
        }
        void bind(Section section) {
            remember();
            key = section.title;
            title.setText(section.title);
            all.setVisibility(section.videos.size() > 2 ? View.VISIBLE : View.INVISIBLE);
            all.setContentDescription(all.getContext().getString(R.string.film_show_all, section.title));
            all.setOnClickListener(v -> actions.expand(section));
            boolean fromHistory = section == recent;
            list.setAdapter(new AdapterVideo(section.videos, movie -> actions.open(movie, fromHistory)));
            if (scroll.containsKey(key)) manager.onRestoreInstanceState(scroll.get(key));
            else manager.scrollToPositionWithOffset(0,0);
        }
    }
}
