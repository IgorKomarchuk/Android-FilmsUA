package com.film.tube;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.film.tube.models.Video;

final class FilmUi {
    private FilmUi() {}

    static void applyInsets(Activity activity, View root) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        int l=root.getPaddingLeft(), t=root.getPaddingTop(), r=root.getPaddingRight(), b=root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(l + safe.left,t + safe.top,r + safe.right,b + safe.bottom);
            View nav = root.findViewById(R.id.film_nav);
            if (nav != null) nav.setVisibility(insets.isVisible(WindowInsetsCompat.Type.ime()) ? View.GONE : View.VISIBLE);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }

    static int columns(Context context) {
        return HomeContent.columns(context.getResources().getConfiguration().screenWidthDp);
    }

    static void loadArtwork(ImageView image, Video movie) {
        FilmArtwork fallback = new FilmArtwork(movie.getDisplayTitle());
        String source = movie.getDisplayThumbnail();
        Glide.with(image).load(source).centerCrop().placeholder(fallback).fallback(fallback)
                .error(fallback).dontAnimate().into(image);
    }

    static void bindCard(View root, Video movie, View.OnClickListener listener) {
        ImageView image = root.findViewById(R.id.video_thumbnail);
        String url = movie.getDisplayThumbnail();
        boolean landscape = url != null && (url.contains("img.youtube.com/") || url.contains("ytimg.com/"));
        ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) image.getLayoutParams();
        String ratio = landscape ? "16:9" : "2:3";
        if (!ratio.equals(lp.dimensionRatio)) {
            lp.dimensionRatio = ratio;
            image.setLayoutParams(lp);
        }
        loadArtwork(image, movie);
        TextView title = root.findViewById(R.id.video_title);
        TextView genre = root.findViewById(R.id.category_name);
        title.setText(movie.getDisplayTitle());
        String metadata = movie.category_name;
        if (metadata == null || metadata.trim().isEmpty()) metadata = movie.getDisplayDuration();
        genre.setText(metadata);
        genre.setVisibility(metadata == null ? View.GONE : View.VISIBLE);
        root.setContentDescription(metadata == null ? movie.getDisplayTitle() : movie.getDisplayTitle()+", "+metadata);
        root.setOnClickListener(listener);
    }
}
