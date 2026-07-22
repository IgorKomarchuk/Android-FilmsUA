package com.film.tube;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.film.tube.models.Video;
import com.yodo1.mas.nativeads.Yodo1MasNativeAdView;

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
        items.clear();
        items.addAll(videos);
        if (Yodo1Ads.getSettings().nativeEnabled()) {
            insertAd(Yodo1Ads.nativeRecommendedIndex());
        }
        notifyDataSetChanged();
    }

    private void insertAd(int positionOffset) {
        if (items.isEmpty()) return;
        int index = Math.min(positionOffset, items.size());
        items.add(index, NATIVE_AD_MARKER);
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position) == NATIVE_AD_MARKER ? TYPE_AD : TYPE_VIDEO;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_AD) {
            View view = LayoutInflater.from(context).inflate(R.layout.item_recommended_ad, parent, false);
            return new AdViewHolder(view);
        }
        View view = LayoutInflater.from(context).inflate(R.layout.item_video, parent, false);
        return new VideoViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (getItemViewType(position) == TYPE_VIDEO) {
            Video video = (Video) items.get(position);
            VideoViewHolder vh = (VideoViewHolder) holder;

            vh.title.setText(video.getDisplayTitle());
            vh.category.setText(video.category_name != null ? video.category_name : "");

            Glide.with(context)
                    .load(video.getDisplayThumbnail())
                    .placeholder(R.drawable.placeholder)
                    .centerCrop()
                    .into(vh.thumbnail);

            vh.itemView.setOnClickListener(v -> listener.onItemClick(video));
        } else {
            if (Yodo1Ads.canLoadNative()) {
                ((AdViewHolder) holder).nativeAdView.loadAd();
            }
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class VideoViewHolder extends RecyclerView.ViewHolder {
        ImageView thumbnail;
        TextView title, category;

        public VideoViewHolder(@NonNull View itemView) {
            super(itemView);
            thumbnail = itemView.findViewById(R.id.video_thumbnail);
            title = itemView.findViewById(R.id.video_title);
            category = itemView.findViewById(R.id.category_name);
        }
    }

    public static class AdViewHolder extends RecyclerView.ViewHolder {
        Yodo1MasNativeAdView nativeAdView;

        public AdViewHolder(@NonNull View itemView) {
            super(itemView);
            nativeAdView = itemView.findViewById(R.id.native_ad_view);
        }
    }
}
