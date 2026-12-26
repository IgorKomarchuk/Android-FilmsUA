package com.film.tube;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Video;
import java.util.ArrayList;
import java.util.List;

public class AdapterVideo extends RecyclerView.Adapter<AdapterVideo.ViewHolder> {
    private final List<Video> items;
    private final OnItemClickListener listener;
    private OnItemClickListener longClick;

    public interface OnItemClickListener { void onItemClick(Video video); }

    public AdapterVideo(List<Video> items, OnItemClickListener listener) {
        this.items = new ArrayList<>(items);
        this.listener = listener;
    }

    void submit(List<Video> videos) {
        // A newly decoded video may carry an updated playback URL even if its title matches.
        AdapterRows.replace(this, items, videos, AdapterRows::sameMovie, (before, after) -> before == after);
    }

    public void setOnItemLongClickListener(OnItemClickListener action) {
        longClick = action;
    }

    @NonNull @Override public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_video, parent, false);
        if (parent instanceof RecyclerView && ((RecyclerView) parent).getLayoutManager() instanceof GridLayoutManager) {
            view.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
        }
        return new ViewHolder(view);
    }

    @Override public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Video movie = items.get(position);
        View root = holder.itemView;
        FilmUi.bindCard(root, movie, v -> listener.onItemClick(movie));
        root.setOnLongClickListener(null);
        root.setLongClickable(false);
        ViewCompat.removeAccessibilityAction(root, AccessibilityActionCompat.ACTION_LONG_CLICK.getId());
        if (longClick != null) {
            root.setOnLongClickListener(v -> { longClick.onItemClick(movie); return true; });
            ViewCompat.replaceAccessibilityAction(root, AccessibilityActionCompat.ACTION_LONG_CLICK,
                    root.getContext().getString(R.string.library_remove_recent), (v, args) -> v.performLongClick());
        }
    }

    @Override public int getItemCount() { return items.size(); }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ViewHolder(View item) { super(item); }
    }
}
