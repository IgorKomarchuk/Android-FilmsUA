package com.film.tube;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Video;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;

import java.util.ArrayList;
import java.util.List;

public class ActivitySearch extends AppCompatActivity {

    private RecyclerView recyclerView;
    private AdapterVideo adapter;
    private List<Video> videoList = new ArrayList<>();
    private ProgressBar progressBar;
    private TextView txtNoResult;
    private FirebaseFirestore db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);
        
        AnalyticsUtil.logScreenView("Search Screen");

        db = FirebaseFirestore.getInstance();

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        recyclerView = findViewById(R.id.recycler_view);
        progressBar = findViewById(R.id.progress_bar);
        txtNoResult = findViewById(R.id.txt_no_result);
        SearchView searchView = findViewById(R.id.search_view);

        recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        adapter = new AdapterVideo(videoList, video -> {
            Yodo1Ads.showInterstitialIfReady(ActivitySearch.this, "search_movie_open");
            Intent intent = new Intent(ActivitySearch.this, ActivityVideoDetail.class);
            intent.putExtra("video_obj", video);
            startActivity(intent);
        });
        recyclerView.setAdapter(adapter);

        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                if (query.length() >= 3) {
                    performSearch(query);
                }
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                if (newText.length() >= 3) {
                    performSearch(newText);
                }
                return true;
            }
        });

        android.widget.FrameLayout bannerContainer = findViewById(R.id.banner_container);
        Yodo1Ads.addBanner(this, bannerContainer);
    }

    private void performSearch(String query) {
        AnalyticsUtil.logSearch(query);
        progressBar.setVisibility(View.VISIBLE);
        txtNoResult.setVisibility(View.GONE);

        // Firestore doesn't support LIKE. Prefix search:
        db.collection("movies")
                .orderBy("title")
                .startAt(query)
                .endAt(query + "\uf8ff")
                .limit(40)
                .get()
                .addOnCompleteListener(task -> {
                    progressBar.setVisibility(View.GONE);
                    if (task.isSuccessful()) {
                        videoList.clear();
                        for (QueryDocumentSnapshot document : task.getResult()) {
                            Video video = document.toObject(Video.class);
                            if (video.vid == null) video.vid = document.getId();
                            videoList.add(video);
                        }
                        adapter.notifyDataSetChanged();
                        if (videoList.isEmpty()) {
                            txtNoResult.setVisibility(View.VISIBLE);
                        }
                    } else {
                        Toast.makeText(ActivitySearch.this, R.string.failed_to_load, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }
}

