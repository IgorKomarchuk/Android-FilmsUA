package com.film.tube;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Section;
import com.film.tube.models.Video;
import com.yodo1.mas.nativeads.Yodo1MasNativeAdView;

import java.util.List;

public class AdapterMainSection extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_SECTION = 0;
    private static final int TYPE_AD = 1;

    private final List<Section> sections;
    private final Context context;
    private final OnItemClickListener listener;

    public interface OnItemClickListener {
        void onItemClick(Video video);
    }

    public AdapterMainSection(Context context, List<Section> sections, OnItemClickListener listener) {
        this.context = context;
        this.sections = sections;
        this.listener = listener;
    }

    @Override
    public int getItemViewType(int position) {
        return sections.get(position).isAd ? TYPE_AD : TYPE_SECTION;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_AD) {
            View view = LayoutInflater.from(context).inflate(R.layout.item_native_ad, parent, false);
            return new AdViewHolder(view);
        }
        View view = LayoutInflater.from(context).inflate(R.layout.item_category_section, parent, false);
        return new SectionViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Section section = sections.get(position);
        if (holder instanceof SectionViewHolder) {
            SectionViewHolder vh = (SectionViewHolder) holder;
            vh.title.setText(section.title);

            AdapterVideo horizontalAdapter = new AdapterVideo(section.videos, video -> listener.onItemClick(video));
            vh.recyclerView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false));
            vh.recyclerView.setAdapter(horizontalAdapter);
        } else if (holder instanceof AdViewHolder) {
            if (Yodo1Ads.canLoadNative()) {
                ((AdViewHolder) holder).nativeAdView.loadAd();
            }
        }
    }

    @Override
    public int getItemCount() {
        return sections.size();
    }

    public static class SectionViewHolder extends RecyclerView.ViewHolder {
        TextView title;
        RecyclerView recyclerView;

        public SectionViewHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.section_title);
            recyclerView = itemView.findViewById(R.id.horizontal_recycler_view);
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
