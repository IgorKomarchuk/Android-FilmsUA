package com.film.tube;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.film.tube.models.Video;
import com.bumptech.glide.Glide;
import com.google.android.material.appbar.CollapsingToolbarLayout;
import com.google.android.material.button.MaterialButton;

import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import java.util.ArrayList;
import java.util.List;

public class ActivityVideoDetail extends AppCompatActivity {

    private Video video;
    private AdapterRecommended adapterRecommended;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_video_detail);

        video = (Video) getIntent().getSerializableExtra("video_obj");
        
        AnalyticsUtil.logScreenView("Movie Detail: " + (video != null ? video.getDisplayTitle() : "Unknown"));
        if (video != null) {
            AnalyticsUtil.logMovieSelected(video.getVideo_id(), video.getDisplayTitle(), video.category_name);
        }

        final Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        CollapsingToolbarLayout collapsingToolbar = findViewById(R.id.collapsing_toolbar);
        collapsingToolbar.setTitle(video.getDisplayTitle());

        ImageView thumbnail = findViewById(R.id.video_thumbnail);
        TextView title = findViewById(R.id.video_title);
        TextView category = findViewById(R.id.category_name);
        TextView description = findViewById(R.id.video_description);
        MaterialButton btnPlay = findViewById(R.id.btn_play);

        title.setText(video.getDisplayTitle());
        category.setText(video.category_name);
        description.setText(video.getDisplayDescription());

        Glide.with(this)
                .load(video.getDisplayThumbnail())
                .into(thumbnail);

        btnPlay.setOnClickListener(v -> {
            Yodo1Ads.showInterstitialIfReady(ActivityVideoDetail.this, "video_play");
            startVideoPlayer();
        });

        setupRecommendedVideos();
        loadBannerAd();
    }

    private void setupRecommendedVideos() {
        RecyclerView recommendedRecycler = findViewById(R.id.recommended_recycler_view);
        // Using Horizontal layout for modern elegant UI
        recommendedRecycler.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        
        adapterRecommended = new AdapterRecommended(this, v -> {
            Yodo1Ads.showInterstitialIfReady(ActivityVideoDetail.this, "recommended_movie_open");
            Intent intent = new Intent(ActivityVideoDetail.this, ActivityVideoDetail.class);
            intent.putExtra("video_obj", v);
            startActivity(intent);
        });
        recommendedRecycler.setAdapter(adapterRecommended);

        fetchRecommendedVideos();
    }

    private void fetchRecommendedVideos() {
        if (video.getCat_id() == null) return;
        
        FirebaseFirestore.getInstance().collection("movies")
                .whereEqualTo("cat_id", video.getCat_id())
                .limit(15) // fetch up to 15
                .get()
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful() && task.getResult() != null) {
                        List<Video> videos = new ArrayList<>();
                        for (QueryDocumentSnapshot document : task.getResult()) {
                            Video v = document.toObject(Video.class);
                            // exclude the currently playing video
                            if (v.getVideo_id() != null && !v.getVideo_id().equals(video.getVideo_id())) {
                                videos.add(v);
                            }
                            if (videos.size() == 10) break; // keep max 10
                        }
                        adapterRecommended.setVideos(videos);
                    }
                });
    }

    private void loadBannerAd() {
        FrameLayout bannerContainer = findViewById(R.id.banner_container);
        Yodo1Ads.addBanner(this, bannerContainer);
    }

    private void startVideoPlayer() {
        if (video != null) {
            AnalyticsUtil.logVideoPlay(video.getVideo_id(), video.getDisplayTitle());
        }
        String type = video.getDisplayType();
        if (type != null && type.equals("youtube")) {
            // Запуск YouTube
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + video.getVideo_id()));
            startActivity(intent);
        } else {
            // Запуск прямого видео (MP4 / MKV)
            Toast.makeText(this, "Запуск видео: " + video.getDisplayUrl(), Toast.LENGTH_SHORT).show();
            // В дальнейшем здесь будет интеграция ExoPlayer
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

}
