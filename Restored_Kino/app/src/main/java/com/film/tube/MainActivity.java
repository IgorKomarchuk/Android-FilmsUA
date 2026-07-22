package com.film.tube;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Category;
import com.film.tube.models.Section;
import com.film.tube.models.Video;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private AdapterMainSection mainAdapter;
    private List<Section> sectionList = new ArrayList<>();
    private List<Video> allVideos = new ArrayList<>();

    private RecyclerView categoryRecyclerView;
    private AdapterCategory categoryAdapter;
    private List<Category> categoryList = new ArrayList<>();

    private ProgressBar progressBar;
    private FirebaseFirestore db;
    private com.film.tube.models.AppConfig appConfig;
    
    private ConsentInformation consentInformation;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        AnalyticsUtil.init(this);
        AnalyticsUtil.logScreenView("Main Screen");

        db = FirebaseFirestore.getInstance();

        progressBar = findViewById(R.id.progress_bar);
        recyclerView = findViewById(R.id.recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        mainAdapter = new AdapterMainSection(this, sectionList, video -> {
            Yodo1Ads.showInterstitialIfReady(MainActivity.this, "home_movie_open");
            
            Intent intent = new Intent(MainActivity.this, ActivityVideoDetail.class);
            intent.putExtra("video_obj", video);
            startActivity(intent);
        });
        recyclerView.setAdapter(mainAdapter);

        categoryRecyclerView = findViewById(R.id.category_recycler_view);
        categoryRecyclerView.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        categoryAdapter = new AdapterCategory(categoryList, category -> {
            String catQueryId = category.getCid() != null && !category.getCid().equals("0") ? category.getCid() : "0"; 
            loadVideos(catQueryId);
        });
        categoryRecyclerView.setAdapter(categoryAdapter);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.app_name);
        }

        loadAppConfig();
    }

    private void loadAppConfig() {
        progressBar.setVisibility(View.VISIBLE);
        db.collection("settings").document("config").get().addOnCompleteListener(task -> {
            progressBar.setVisibility(View.GONE);
            if (task.isSuccessful() && task.getResult() != null && task.getResult().exists()) {
                appConfig = task.getResult().toObject(com.film.tube.models.AppConfig.class);
                Yodo1Ads.applySettings(appConfig != null ? appConfig.ads : null);
            }
            requestConsentAndInitialize();
        });
    }

    private void requestConsentAndInitialize() {
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consentInformation = UserMessagingPlatform.getConsentInformation(this);
        consentInformation.requestConsentInfoUpdate(this, params,
                () -> {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(this, formError -> {
                        initializeServices(consentInformation.canRequestAds());
                        loadCategories();
                        loadVideos(null);
                        loadBannerAd();
                    });
                },
                requestConsentError -> {
                    initializeServices(false);
                    loadCategories();
                    loadVideos(null);
                    loadBannerAd();
                });
    }

    private void initializeServices(boolean canRequestAds) {
        Yodo1Ads.initialize(this, canRequestAds);
    }

    private void loadBannerAd() {
        android.widget.FrameLayout bannerContainer = findViewById(R.id.banner_container);
        Yodo1Ads.addBanner(this, bannerContainer);
    }

    private void loadCategories() {
        db.collection("categories").get().addOnCompleteListener(task -> {
            if (task.isSuccessful()) {
                categoryList.clear();
                Category allCategory = new Category();
                allCategory.category_name = "Все";
                allCategory.setCid("0");
                categoryList.add(allCategory);

                for (QueryDocumentSnapshot document : task.getResult()) {
                    Category category = document.toObject(Category.class);
                    if(category.getCid() == null || category.getCid().equals("0")) category.setCid(document.getId());
                    categoryList.add(category);
                }
                categoryAdapter.notifyDataSetChanged();
            }
        });
    }

    private void loadVideos(String categoryId) {
        progressBar.setVisibility(View.VISIBLE);
        Query query = db.collection("movies").orderBy("date_time", Query.Direction.DESCENDING).limit(200);
        
        if (categoryId != null && !categoryId.equals("0")) {
            List<Object> catIds = new ArrayList<>();
            catIds.add(categoryId);
            try {
                catIds.add(Long.parseLong(categoryId));
            } catch (NumberFormatException ignored) {}
            query = db.collection("movies").whereIn("cat_id", catIds).limit(50);
        }

        query.get().addOnCompleteListener(task -> {
            progressBar.setVisibility(View.GONE);
            if (task.isSuccessful()) {
                allVideos.clear();
                for (QueryDocumentSnapshot document : task.getResult()) {
                    Video video = document.toObject(Video.class);
                    if (video.vid == null) video.vid = document.getId();
                    allVideos.add(video);
                }
                groupVideosIntoSections();
            } else {
                Toast.makeText(this, R.string.failed_to_load, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void groupVideosIntoSections() {
        sectionList.clear();
        
        // Add "New Release" section FIRST so the user immediately sees what they just added!
        if (!allVideos.isEmpty()) {
            List<Video> newVideos = new ArrayList<>();
            // Take up to the 15 newest videos since allVideos is already sorted by date_time descending
            for(int i = 0; i < Math.min(15, allVideos.size()); i++) {
                newVideos.add(allVideos.get(i));
            }
            sectionList.add(new Section("Новинки", newVideos));
        }

        // TreeMap keeps the categories alphabetically sorted instead of appearing randomly
        Map<String, List<Video>> grouped = new java.util.TreeMap<>();

        for (Video v : allVideos) {
            String catName = v.category_name != null ? v.category_name : "Other";
            if (!grouped.containsKey(catName)) grouped.put(catName, new ArrayList<>());
            grouped.get(catName).add(v);
        }

        int count = 0;
        for (Map.Entry<String, List<Video>> entry : grouped.entrySet()) {
            sectionList.add(new Section(entry.getKey(), entry.getValue()));
            count++;
            if (Yodo1Ads.getSettings().nativeEnabled() && count % Yodo1Ads.nativeMainSectionInterval() == 0) {
                sectionList.add(new Section(true));
            }
        }
        mainAdapter.notifyDataSetChanged();
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            startActivity(intentWithSearch());
            return true;
        } else if (item.getItemId() == R.id.action_privacy) {
            Intent intent = new Intent(this, ActivityPrivacyPolicy.class);
            intent.putExtra("html_content", appConfig != null ? appConfig.privacy_policy : null);
            startActivity(intent);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private Intent intentWithSearch() {
        return new Intent(MainActivity.this, ActivitySearch.class);
    }
}

