package com.film.tube;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.LayoutRes;
import androidx.recyclerview.widget.RecyclerView;

import com.yodo1.mas.nativeads.Yodo1MasNativeAdView;

/** A MAS view owns one load. destroy() detaches it, so never reuse that view. */
final class NativeAdHolder extends RecyclerView.ViewHolder {
    private final FrameLayout slot;
    private final int layout;
    private final String placement;
    private Yodo1MasNativeAdView ad;

    NativeAdHolder(ViewGroup parent, @LayoutRes int layout, String placement) {
        super(new FrameLayout(parent.getContext()));
        this.slot = (FrameLayout) itemView;
        this.layout = layout;
        this.placement = placement;
    }

    void bind() {
        if (!Yodo1Ads.canLoadNative()) {
            recycle();
            return;
        }
        if (ad != null) return;
        LayoutInflater.from(slot.getContext()).inflate(layout, slot, true);
        ad = slot.findViewById(R.id.native_ad_view);
        Yodo1Ads.trackNativeRevenue(ad, placement);
        ad.loadAd();
    }

    void recycle() {
        if (ad == null) return;
        ad.destroy();
        ad = null;
        slot.removeAllViews();
    }
}
