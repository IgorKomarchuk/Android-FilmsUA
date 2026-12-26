package com.film.tube;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.QuerySnapshot;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.film.tube.models.Category;
import com.film.tube.models.Section;
import com.film.tube.models.Video;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.ump.ConsentForm;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private final List<Section> sectionList = new ArrayList<>();
    private final List<Video> allVideos = new ArrayList<>();
    private final List<Video> filtered = new ArrayList<>();

    private RecyclerView recyclerView, categoryRecyclerView, grid, expandedGrid;
    private AdapterMainSection mainAdapter;
    private AdapterCategory categoryAdapter;
    private BottomNavigationView navigation;
    private ProgressBar progressBar;
    private FirebaseFirestore database() { return FirebaseStartup.firestore(this); }
    private int configGeneration;
    private boolean configStarted;
    private boolean policyApplied;
    private long policyGeneration;
    private com.film.tube.models.AppConfig appConfig;
    private ConsentInformation consentInformation;
    private final AdConfigRefresh configRefresh = new AdConfigRefresh();
    private ConsentForm pendingConsentForm;
    private boolean resumed;

    private MovieLibrary library;
    private LibraryPanel libraryPanel;
    SearchPanel searchPanel;
    private Section history;
    private HomeContent home;
    private int destination = R.id.nav_home;
    private String genre, openShelf, restoreGenre, restoreShelf;
    private boolean loaded;
    private boolean refreshNeeded;
    private CatalogSnapshot catalog;
    private int catalogRequest;
    private boolean manualRefresh;

    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (destination != R.id.nav_home) navigation.setSelectedItemId(R.id.nav_home);
            else if (openShelf != null) closeShelf();
            else selectCategory(null);
        }
    };

    private void loadCatalog(boolean force) {
        if (force) retryMissingConfig();
        if (manualRefresh) return;
        manualRefresh = force;
        int request = ++catalogRequest;
        if (!loaded) progressBar.setVisibility(View.VISIBLE);
        CatalogStore.get(this).load(force, snapshot -> {
            if (request != catalogRequest || isFinishing() || isDestroyed()) return;
            manualRefresh = false;
            if (snapshot != null) {
                progressBar.setVisibility(View.GONE);
                if (snapshot != catalog) showSnapshot(snapshot);
                acceptPolicy(snapshot);
                findViewById(R.id.catalog_refresh).setVisibility(
                        snapshot.isSeed() || !snapshot.isFresh() ? View.VISIBLE : View.GONE);
                return;
            }
            if (catalog != null) return;
            searchPanel.setLocalOnly(false);
            loadCategories();
            if (force) loadVideos(genre, true);
            else loadVideos(null);
        });
    }

    private void showSnapshot(CatalogSnapshot snapshot) {
        // Cancel any pending Firestore page and invalidate its cursor before publishing the new rows.
        loadGeneration++;
        homePage = genrePage = null;
        homeFooter.visible(false);
        genreFooter.visible(false);
        refreshNeeded = false;
        catalog = snapshot;
        allVideos.clear();
        allVideos.addAll(snapshot.movies);
        if (openShelf != null) {
            restoreShelf = openShelf;
            closeShelf();
        }
        categoryAliases.clear();
        String selected = genre != null ? genre : restoreGenre;
        genre = null;
        List<Category> items = new ArrayList<>();
        items.add(allCategories());
        for (Category category : snapshot.categories) {
            if (selected != null && selected.equals(category.getCid())) genre = selected;
            items.add(category);
        }
        if (genre != null || !snapshot.isSeed()) restoreGenre = null;
        renderCategories(items);
        categoryAdapter.select(genre);
        // Never mix a local version, even the APK starter set, with Firestore search rows.
        searchPanel.setLocalOnly(true);
        renderCatalog(allVideos, true);
        if (!snapshot.isSeed()) restoreShelf = null;
        showSnapshotGenre();
    }

    private void showSnapshotGenre() {
        boolean all = genre == null;
        progressBar.setVisibility(View.GONE);
        findViewById(R.id.catalog_status).setVisibility(View.GONE);
        findViewById(R.id.catalog_refresh).setVisibility(
                catalog.isSeed() || !catalog.isFresh() ? View.VISIBLE : View.GONE);
        grid.setVisibility(all ? View.GONE : View.VISIBLE);
        recyclerView.setVisibility(all ? View.VISIBLE : View.GONE);
        if (all) {
            if (allVideos.isEmpty()) showEmpty(false);
        } else {
            filtered.clear();
            filtered.addAll(catalog.genre(genre));
            genreVideos.submit(filtered);
            if (filtered.isEmpty()) showEmpty(false);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        FilmUi.applyInsets(this, findViewById(R.id.film_root));
        getWindow().getDecorView().postDelayed(() -> FirebaseStartup.afterFrame(this), 800);
        reads = FirestoreReads.get(this);
        library = new MovieLibrary(this);
        progressBar = findViewById(R.id.progress_bar);
        recyclerView = findViewById(R.id.recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        // Rebind the same shelf so it saves its horizontal offset before replacing its cards.
        RecyclerView.ItemAnimator animator = recyclerView.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }
        mainAdapter = new AdapterMainSection(library, new AdapterMainSection.Actions() {
            @Override public void open(Video movie, boolean local) {
                openMovie(movie, "home_movie_open", local);
            }
            @Override public void expand(Section section) {
                if (section == history) {
                    libraryPanel.showHistory();
                    navigation.setSelectedItemId(R.id.nav_library);
                } else showShelf(section);
            }
        });
        homeFooter = new PagingFooter(this::nextPage);
        genreFooter = new PagingFooter(this::nextPage);
        recyclerView.setAdapter(new ConcatAdapter(mainAdapter, homeFooter));
        grid = setupGrid(R.id.genre_grid);
        genreVideos = new AdapterVideo(filtered, movie -> openMovie(movie, "home_movie_open", false));
        genreVideos.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        grid.setAdapter(new ConcatAdapter(genreVideos, genreFooter));
        GridLayoutManager gridLayout = (GridLayoutManager) grid.getLayoutManager();
        gridLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) {
                return position < genreVideos.getItemCount() ? 1 : gridLayout.getSpanCount();
            }
        });
        expandedGrid = setupGrid(R.id.collection_grid);
        findViewById(R.id.collection_back).setOnClickListener(v -> closeShelf());

        categoryRecyclerView = findViewById(R.id.category_recycler_view);
        categoryRecyclerView.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        categoryAdapter = new AdapterCategory(c -> selectCategory(c.getCid()));
        categoryRecyclerView.setAdapter(categoryAdapter);
        categoryAdapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);

        libraryPanel = new LibraryPanel(this, findViewById(R.id.library_panel), library,
                movie -> openMovie(movie, "library_movie_open", true));
        searchPanel = new SearchPanel(this, findViewById(R.id.search_panel),
                movie -> openMovie(movie, "search_movie_open", false));
        navigation = findViewById(R.id.film_nav);
        navigation.setOnItemSelectedListener(item -> {
            switchTab(item.getItemId(), true);
            return true;
        });
        navigation.setOnItemReselectedListener(item -> {
            if (destination == R.id.nav_home) {
                if (openShelf != null) closeShelf();
                if (genre != null) selectCategory(null);
                recyclerView.scrollToPosition(0);
                ((AppBarLayout)findViewById(R.id.home_bar)).setExpanded(true, false);
            } else if (destination == R.id.nav_search) searchPanel.show(true);
        });
        findViewById(R.id.action_search).setOnClickListener(v -> showSearch());
        findViewById(R.id.action_privacy).setOnClickListener(v -> {
            Intent intent = new Intent(this, ActivityPrivacyPolicy.class);
            intent.putExtra("html_content", appConfig != null ? appConfig.privacy_policy : null);
            startActivity(intent);
        });
        findViewById(R.id.home_retry).setOnClickListener(v -> loadCatalog(true));
        findViewById(R.id.catalog_refresh).setOnClickListener(v -> loadCatalog(true));
        getOnBackPressedDispatcher().addCallback(this, back);
        if (state != null) {
            restoreGenre = state.getString("genre");
            restoreShelf = state.getString("shelf");
            destination = state.getInt("tab", R.id.nav_home);
        }
        navigation.getMenu().findItem(destination).setChecked(true);
        switchTab(destination, false);
        loadCatalog(false);
        loadAppConfig();
    }

    private RecyclerView setupGrid(int id) {
        RecyclerView view = findViewById(id);
        view.setLayoutManager(new GridLayoutManager(this, FilmUi.columns(this)));
        return view;
    }

    void showSearch() {
        navigation.setSelectedItemId(R.id.nav_search);
    }

    private void switchTab(int tab, boolean userAction) {
        if (destination == R.id.nav_search && tab != destination) searchPanel.hide();
        destination = tab;
        showPanels();
        if (tab == R.id.nav_search) searchPanel.show(userAction);
        else if (tab == R.id.nav_library) {
            libraryPanel.refresh();
            AnalyticsUtil.logScreenView("Library");
        } else {
            if (loaded) refreshHome();
            AnalyticsUtil.logScreenView("Main Screen");
        }
    }

    private void showPanels() {
        boolean onHome = destination == R.id.nav_home;
        findViewById(R.id.home_panel).setVisibility(onHome && openShelf == null ? View.VISIBLE : View.GONE);
        findViewById(R.id.collection_panel).setVisibility(onHome && openShelf != null ? View.VISIBLE : View.GONE);
        findViewById(R.id.search_panel).setVisibility(destination == R.id.nav_search ? View.VISIBLE : View.GONE);
        findViewById(R.id.library_panel).setVisibility(destination == R.id.nav_library ? View.VISIBLE : View.GONE);
        back.setEnabled(!onHome || genre != null || openShelf != null);
    }

    private void showShelf(Section section) {
        openShelf = section.title;
        ((TextView)findViewById(R.id.collection_title)).setText(section.title);
        expandedGrid.setAdapter(new AdapterVideo(section.videos, movie -> openMovie(movie, "home_movie_open", false)));
        showPanels();
    }

    private void closeShelf() {
        openShelf = null;
        expandedGrid.setAdapter(null);
        showPanels();
    }

    private void selectCategory(String key) {
        restoreGenre = null;
        genre = "0".equals(key) ? null : key;
        categoryAdapter.select(genre);
        showPanels();
        if (catalog != null) {
            showSnapshotGenre();
            if (genre == null) categoryRecyclerView.scrollToPosition(0);
            else grid.scrollToPosition(0);
        } else if (genre == null && loaded && !refreshNeeded && (homePage == null || !homePage.loading)) {
            loadGeneration++;
            progressBar.setVisibility(View.GONE);
            findViewById(R.id.catalog_status).setVisibility(View.GONE);
            grid.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
            categoryRecyclerView.scrollToPosition(0);
        } else {
            filtered.clear();
            genreVideos.submit(filtered);
            loadVideos(genre);
        }
    }

    private void openMovie(Video movie, String placement, boolean local) {
        Intent intent = new Intent(this, ActivityVideoDetail.class);
        intent.putExtra("video_obj", movie);
        intent.putExtra("from_library", local);
        Yodo1Ads.showInterstitialThen(this, placement, () -> startActivity(intent));
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        showPendingConsentForm();
        retryMissingConfig();
        if (destination == R.id.nav_library) libraryPanel.refresh();
        if (destination == R.id.nav_home && loaded) refreshHome();
        CatalogSnapshot latest = CatalogStore.get(this).current();
        if ((latest != null && latest != catalog) || (catalog != null && !catalog.isFresh())) {
            loadCatalog(false);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", destination);
        state.putString("genre", genre != null ? genre : restoreGenre);
        state.putString("shelf", openShelf != null ? openShelf : restoreShelf);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (searchPanel != null) searchPanel.dispose();
        super.onDestroy();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) showPendingConsentForm();
    }

    private void retryMissingConfig() {
        if (configRefresh.canRetry(android.os.SystemClock.elapsedRealtime(), reads.paused())) {
            loadAppConfig(true);
        }
    }

    private void loadAppConfig() {
        // A previous activity may have left process-wide MAS settings enabled.
        com.film.tube.models.AdSettings disabled = new com.film.tube.models.AdSettings();
        AdDiagnostics.configured = false;
        AdDiagnostics.consentPending = true;
        AdDiagnostics.consentError = 0;
        disabled.ads_enabled = false;
        Yodo1Ads.applySettings(disabled);
        if (FirebaseStartup.preview(this)) return;
        // Give the local snapshot and the first frame priority over network SDKs.
        View decor = getWindow().getDecorView();
        decor.postDelayed(() -> {
            if (!isDestroyed() && !isFinishing()) requestConsentAndInitialize();
        }, 1200);
        decor.postDelayed(() -> {
            if (isDestroyed() || isFinishing() || configStarted) return;
            if (!acceptPolicy(catalog)) loadAppConfig(false);
        }, 5000);
    }

    private boolean acceptPolicy(CatalogSnapshot snapshot) {
        if (FirebaseStartup.preview(this) || snapshot == null || snapshot.ads == null
                || snapshot.ads.ads_enabled == null || snapshot.isSeed()) return false;
        long age = System.currentTimeMillis() - snapshot.generatedAt;
        if (age < 0 || age > 24L * ReadPolicy.HOUR) return false;
        if (policyApplied && snapshot.generatedAt <= policyGeneration) return true;
        // Only the signed snapshot can supersede an outstanding legacy read.
        policyGeneration = snapshot.generatedAt;
        policyApplied = configStarted = true;
        configGeneration++;
        if (appConfig == null) appConfig = new com.film.tube.models.AppConfig();
        appConfig.ads = snapshot.ads;
        AdDiagnostics.configured = true;
        configRefresh.completed(android.os.SystemClock.elapsedRealtime(), true);
        if (!snapshot.ads.adsEnabled()) {
            Yodo1Ads.applySettings(snapshot.ads);
        } else if (configRefresh.authorized() && consentInformation != null && consentInformation.canRequestAds()) {
            Yodo1Ads.applySettings(snapshot.ads);
            Yodo1Ads.initialize(this, true);
        } else initializeAds();
        return true;
    }

    private void loadAppConfig(boolean retry) {
        configStarted = true;
        final int generation = ++configGeneration;
        configRefresh.started();
        reads.document("config", database().collection("settings").document("config"), retry ? 0 : 6 * ReadPolicy.HOUR)
                .addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed()) return;
            if (generation != configGeneration) return;
            appConfig = null;
            if (task.isSuccessful() && task.getResult() != null && task.getResult().exists()) {
                try {
                    appConfig = task.getResult().toObject(com.film.tube.models.AppConfig.class);
                } catch (RuntimeException malformedConfig) {
                    appConfig = null;
                }
            }
            AdDiagnostics.configured = appConfig != null && appConfig.ads != null;
            configRefresh.completed(android.os.SystemClock.elapsedRealtime(), appConfig != null && appConfig.ads != null);
            initializeAds();
        });
    }

    private void requestConsentAndInitialize() {
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consentInformation = UserMessagingPlatform.getConsentInformation(this);
        consentInformation.requestConsentInfoUpdate(this, params, () -> {
            if (isFinishing() || isDestroyed()) return;
            AdDiagnostics.consentError = 0;
            boolean required = consentInformation.getConsentStatus() == ConsentInformation.ConsentStatus.REQUIRED;
            AdDiagnostics.consentPending = required;
            if (!configRefresh.consentUpdated(required)) {
                initializeAds();
                return;
            }
            // Loading and showing separately lets us check focus again after the network response.
            UserMessagingPlatform.loadConsentForm(this, form -> {
                if (isFinishing() || isDestroyed()) return;
                pendingConsentForm = form;
                configRefresh.formLoaded();
                showPendingConsentForm();
            }, error -> {
                if (isFinishing() || isDestroyed()) return;
                AdDiagnostics.consentError = error.getErrorCode();
                configRefresh.consentFailed();
            });
        }, error -> {
            if (isFinishing() || isDestroyed()) return;
            // UMP may still permit requests based on consent from a previous session.
            if (consentInformation.canRequestAds()) {
                AdDiagnostics.consentPending = false;
                configRefresh.consentUpdated(false);
                initializeAds();
            } else {
                AdDiagnostics.consentError = error.getErrorCode();
                configRefresh.consentFailed();
                getWindow().getDecorView().postDelayed(() -> {
                    if (!isFinishing() && !isDestroyed() && resumed && hasWindowFocus()
                            && configRefresh.retryNetworkUpdate()) requestConsentAndInitialize();
                }, 45000L);
            }
        });
    }

    private void showPendingConsentForm() {
        if (pendingConsentForm == null || isFinishing() || isDestroyed()) return;
        if (!configRefresh.beginForm(resumed && hasWindowFocus())) return;
        ConsentForm form = pendingConsentForm;
        pendingConsentForm = null;
        form.show(this, error -> {
            if (isFinishing() || isDestroyed()) return;
            AdDiagnostics.consentPending = false;
            AdDiagnostics.consentError = error == null ? 0 : error.getErrorCode();
            configRefresh.formDismissed(error == null);
            initializeAds();
        });
    }

    private void initializeAds() {
        if (isFinishing() || isDestroyed() || consentInformation == null
                || appConfig == null || appConfig.ads == null) return;
        if (!configRefresh.claimInitialization(appConfig.ads.adsEnabled(), consentInformation.canRequestAds())) return;
        Yodo1Ads.applySettings(appConfig.ads);
        Yodo1Ads.initialize(this, true);
    }

    private Category allCategories() {
        Category all = new Category();
        all.category_name = getString(R.string.film_genres_all);
        all.setCid("0");
        return all;
    }

    private void loadCategories() {
        reads.query("categories", database().collection("categories"), 12 * ReadPolicy.HOUR)
                .addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed() || catalog != null || !task.isSuccessful()) return;
            List<Category> items = new ArrayList<>();
            items.add(allCategories());
            for (QueryDocumentSnapshot document : task.getResult()) {
                Category category = new Category();
                Object id = document.get("cid");
                String cid = id == null ? "" : id.toString().trim();
                category.setCid(cid.isEmpty() || "0".equals(cid) ? document.getId() : cid);
                categoryAliases.put(category.getCid(), Video.categoryKeys(category.getCid(), document.getId(),
                        stringField(document, "id")));
                category.category_name = stringField(document, "category_name", "name", "title");
                category.category_image = stringField(document, "category_image", "image");
                if (category.category_name != null) items.add(category);
            }
            renderCategories(items);
        });
    }

    void renderCategories(List<Category> items) {
        categoryAdapter.submit(items);
        categoryRecyclerView.setVisibility(items.size() > 1 ? View.VISIBLE : View.GONE);
        restoreCategoryIfReady();
    }

    private static String stringField(QueryDocumentSnapshot doc, String... fields) {
        for (String field : fields) {
            Object value = doc.get(field);
            if (value instanceof String && !value.toString().trim().isEmpty()) return value.toString();
        }
        return null;
    }

    private final Map<String, List<Object>> categoryAliases = new java.util.HashMap<>();
    private int loadGeneration;
    private PageState homePage, genrePage;
    private PagingFooter homeFooter, genreFooter;
    private AdapterVideo genreVideos;
    private FirestoreReads reads;

    private static final class PageState {
        final String category;
        final PagePlan plan;
        boolean loading;
        boolean incomplete;
        boolean fromDisk;
        DocumentSnapshot cursor;

        PageState(String category) {
            this.category = category;
            plan = new PagePlan(category == null);
        }

        String key() {
            String base = category == null ? "home:" + plan.order() : "genre:" + category;
            if (cursor == null && plan.limit() == PagePlan.SIZE) return base;
            return base + ":" + plan.limit() + ":" + (cursor == null ? "" : cursor.getId());
        }
    }

    private void loadVideos(String categoryId) { loadVideos(categoryId, false); }

    private void loadVideos(String categoryId, boolean refresh) {
        PageState page = new PageState(categoryId);
        if (categoryId == null) {
            homePage = page;
            refreshNeeded = true;
        } else genrePage = page;
        requestPage(page, ++loadGeneration, true, refresh);
    }

    private void nextPage() {
        PageState page = genre == null ? homePage : genrePage;
        if (catalog != null || page == null || page.loading || !page.plan.hasMore()) return;
        requestPage(page, ++loadGeneration, false, false);
    }

    private void requestPage(PageState page, int generation, boolean replace, boolean refresh) {
        boolean all = page.category == null;
        List<Video> destinationList = all ? allVideos : filtered;
        PagingFooter footer = all ? homeFooter : genreFooter;
        page.loading = true;
        footer.visible(false);
        progressBar.setVisibility(View.VISIBLE);
        findViewById(R.id.catalog_refresh).setVisibility(View.GONE);
        findViewById(R.id.catalog_status).setVisibility(View.GONE);
        recyclerView.setVisibility(all ? View.VISIBLE : View.GONE);
        grid.setVisibility(all ? View.GONE : View.VISIBLE);

        Query query = database().collection("movies");
        if (!all) {
            List<Object> keys = categoryAliases.getOrDefault(page.category, Video.categoryKeys(page.category));
            query = query.whereIn("cat_id", keys);
        } else if (page.plan.order() == 0) {
            query = query.orderBy("date_time", Query.Direction.DESCENDING);
        } else if (page.plan.order() == 1) {
            query = query.orderBy("date", Query.Direction.DESCENDING);
        }
        if (page.cursor != null) query = query.startAfter(page.cursor);
        query = query.limit(page.plan.limit());
        final String key = page.key();
        reads.query(key, query, refresh ? 0 : ReadPolicy.HOUR).addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed() || generation != loadGeneration) return;
            progressBar.setVisibility(View.GONE);
            page.loading = false;
            QuerySnapshot snapshot = task.isSuccessful() ? task.getResult() : null;
            boolean cached = snapshot == null || snapshot.getMetadata().isFromCache();
            page.fromDisk |= cached;
            List<Video> incoming = new ArrayList<>();
            if (snapshot != null) {
                for (QueryDocumentSnapshot document : snapshot) {
                    Video movie = Video.fromDocument(document.getId(), document.getData());
                    if (movie != null) incoming.add(movie);
                }
            }
            if (replace && (!cached || !incoming.isEmpty())) destinationList.clear();
            Video.appendDistinct(destinationList, incoming, destinationList.size() + incoming.size());

            // Index ordering omits records with no date field. Only use the *remaining*
            // page budget on the other schema. A failed request never triggers another read.
            boolean continueSchema = false;
            if (snapshot != null) {
                if (!snapshot.isEmpty()) page.cursor = snapshot.getDocuments().get(snapshot.size()-1);
                continueSchema = page.plan.advance(snapshot.size(), destinationList.size());
            }
            if (all) {
                renderCatalog(allVideos, page.plan.order() < 2);
            } else {
                genreVideos.submit(filtered);
                if (replace) grid.scrollToPosition(0);
            }
            if (continueSchema) {
                page.cursor = null;
                requestPage(page, generation, false, refresh);
                return;
            }
            page.incomplete = snapshot == null;
            if (all) {
                refreshNeeded = page.fromDisk || page.incomplete;
                restoreCategoryIfReady();
                if (generation != loadGeneration) return;
            }
            boolean canContinue = page.plan.shouldOfferMore(page.incomplete);
            footer.visible(canContinue);
            if (destinationList.isEmpty() && !canContinue) showEmpty(page.fromDisk || page.incomplete);
            else if (page.fromDisk || page.incomplete)
                findViewById(R.id.catalog_refresh).setVisibility(View.VISIBLE);
        });
    }

    private void restoreCategoryIfReady() {
        if (restoreGenre == null || !categoryAliases.containsKey(restoreGenre) || !loaded) return;
        selectCategory(restoreGenre);
    }

    private void showEmpty(boolean offline) {
        boolean quota = catalog == null && reads.paused();
        ((TextView)findViewById(R.id.home_empty_title)).setText(quota ? R.string.quota_unavailable
                : offline ? R.string.film_offline : R.string.film_nothing);
        ((TextView)findViewById(R.id.home_empty_message)).setText(quota ? R.string.quota_retry_later : offline ? R.string.film_offline_info : R.string.film_nothing_info);
        ((ImageView)findViewById(R.id.home_empty_icon)).setImageResource(offline ? R.drawable.film_signal : R.drawable.film_search);
        findViewById(R.id.catalog_status).setVisibility(View.VISIBLE);
    }

    void renderCatalog(List<Video> movies, boolean ordered) {
        loaded = !movies.isEmpty();
        progressBar.setVisibility(View.GONE);
        findViewById(R.id.catalog_status).setVisibility(View.GONE);
        home = new HomeContent(movies, ordered);
        searchPanel.setCatalog(new ArrayList<>(movies));
        refreshHome();
        if (restoreShelf != null) {
            for (Section section : sectionList) {
                if (restoreShelf.equals(section.title)) {
                    showShelf(section);
                    restoreShelf = null;
                    break;
                }
            }
        }
    }

    private void refreshHome() {
        sectionList.clear();
        history = null;
        if (loaded) {
            List<Video> recent = library.recent();
            if (!recent.isEmpty()) {
                history = new Section(getString(R.string.film_recent), recent);
                sectionList.add(history);
            }
            if (!home.latest.isEmpty()) {
                sectionList.add(new Section(getString(R.string.film_latest), home.latest));
            }
            int count = 0;
            for (Map.Entry<String,List<Video>> group : home.genres.entrySet()) {
                String title = group.getKey().isEmpty() ? getString(R.string.film_other) : group.getKey();
                sectionList.add(new Section(title, group.getValue()));
                count++;
                if (Yodo1Ads.canLoadNative() && count % Yodo1Ads.nativeMainSectionInterval() == 0) {
                    sectionList.add(new Section(true));
                }
            }
        }
        mainAdapter.update(home.featured, history, sectionList);
    }
}
