package com.film.tube;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Video;

import java.util.ArrayList;
import java.util.List;

public class AdapterRecommended extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_VIDEO = 0;
    private static final int TYPE_AD = 1;
    private static final Object NATIVE_AD_MARKER = new Object();

    private final List<Object> items;
    private final Context context;
    private final OnItemClickListener listener;

    public interface OnItemClickListener {
        void onItemClick(Video video);
    }

    public AdapterRecommended(Context context, OnItemClickListener listener) {
        this.context = context;
        this.items = new ArrayList<>();
        this.listener = listener;
    }

    public void setVideos(List<Video> videos) {
        List<Object> next = new ArrayList<>(videos);
        if (!next.isEmpty() && Yodo1Ads.canLoadNative()) {
            next.add(Math.min(Yodo1Ads.nativeRecommendedIndex(), next.size()), NATIVE_AD_MARKER);
        }
        AdapterRows.replace(this, items, next, AdapterRows::sameMovie, (before, after) -> before == after);
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position) == NATIVE_AD_MARKER ? TYPE_AD : TYPE_VIDEO;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_AD) {
            return new NativeAdHolder(parent, R.layout.item_recommended_ad, "recommended_native");
        }
        View view = LayoutInflater.from(context).inflate(R.layout.item_video, parent, false);
        return new VideoViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (getItemViewType(position) == TYPE_VIDEO) {
            Video video = (Video) items.get(position);
            FilmUi.bindCard(holder.itemView, video, v -> listener.onItemClick(video));
        } else {
            ((NativeAdHolder) holder).bind();
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static class VideoViewHolder extends RecyclerView.ViewHolder {
        VideoViewHolder(@NonNull View itemView) {
            super(itemView);
        }
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof NativeAdHolder) ((NativeAdHolder) holder).recycle();
        super.onViewRecycled(holder);
    }
}
