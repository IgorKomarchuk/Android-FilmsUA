package com.film.tube;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.widget.SearchView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.film.tube.models.Category;
import com.film.tube.models.Video;
import com.google.android.gms.tasks.Tasks;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.tabs.TabLayout;
import com.google.firebase.firestore.FirebaseFirestore;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class CinemaNavigationTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private final MovieLibrary library = new MovieLibrary(app);

    private static List<Video> catalog() {
        String[] names = {"Північний вітер", "Висота", "Тихий берег", "За обрієм", "Далекий шлях",
                "Колір неба", "Ранкове світло", "На схід", "Відлуння", "Стежка додому", "Зоряний пил"};
        String[] genres = {"Пригоди", "Драма", "Фантастика"};
        List<Video> list = new ArrayList<>();
        for (int i=0;i<names.length;i++) {
            Video movie = new Video();
            movie.vid = "local-fixture-" + i;
            movie.title = names[i];
            movie.url = "http://127.0.0.1:1/preview-" + i + ".mp4";
            movie.category_name = genres[i % genres.length];
            movie.duration = "1:" + (20+i) + ":00";
            movie.description = "Мандрівниця вирушає в гори, щоб побачити місце зі старої листівки. "
                    + "Що ближче вона до вершини, то більше дізнається про історію своєї родини.";
            list.add(movie);
        }
        return list;
    }

    private void capture(String name) throws Exception {
        String prefix = InstrumentationRegistry.getArguments().getString("capture");
        if (prefix == null || !prefix.matches("[a-z]+")) return;
        instrumentation.waitForIdleSync();
        SystemClock.sleep(600);
        Bitmap frame = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(frame);
        try (FileOutputStream output = app.openFileOutput(prefix + "-" + name + ".png", Context.MODE_PRIVATE)) {
            frame.compress(Bitmap.CompressFormat.PNG,100,output);
        } finally {
            frame.recycle();
        }
    }

    private void bind(MainActivity activity, List<Video> movies) {
        List<Category> genres = new ArrayList<>();
        for (int i=0;i<4;i++) {
            Category c = new Category();
            c.category_name = i==0 ? activity.getString(R.string.film_genres_all) : movies.get(i-1).category_name;
            c.setCid(Integer.toString(i));
            genres.add(c);
        }
        activity.renderCategories(genres);
        activity.renderCatalog(movies,true);
    }

    // Await the end of all three asynchronous Firestore fallback reads on the empty offline profile.
    // Otherwise an old response can replace the fixture just after rotation.
    private void awaitOfflineCatalog(ActivityScenario<MainActivity> scenario) {
        java.util.concurrent.atomic.AtomicBoolean settled = new java.util.concurrent.atomic.AtomicBoolean();
        long limit = SystemClock.elapsedRealtime() + 40000;
        while (!settled.get() && SystemClock.elapsedRealtime() < limit) {
            scenario.onActivity(a -> settled.set(a.findViewById(R.id.catalog_status).getVisibility() == View.VISIBLE));
            if (!settled.get()) SystemClock.sleep(100);
        }
        assertTrue("Offline profile did not reach its empty state", settled.get());
    }

    @Test public void browseSaveSearchFilterAndRestoreHistory() throws Exception {
        // Interacts only with a clean test profile. No example titles enter the shipped APK.
        assumeTrue(library.recent().isEmpty() && library.saved().isEmpty());
        List<Video> data = catalog();
        Video lead = data.get(0);
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        Tasks.await(db.disableNetwork(), 20, TimeUnit.SECONDS);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            instrumentation.waitForIdleSync();
            awaitOfflineCatalog(scenario);
            scenario.onActivity(a -> bind(a,data));
            instrumentation.waitForIdleSync();
            capture("home");
            scenario.onActivity(a -> {
                assertTrue(a.findViewById(R.id.home_panel).isShown());
                View save = a.findViewById(R.id.hero_save);
                assertNotNull(save);
                save.performClick();
                assertTrue(library.contains(lead));
                ((BottomNavigationView)a.findViewById(R.id.film_nav)).setSelectedItemId(R.id.nav_library);
                assertEquals(1,((RecyclerView)a.findViewById(R.id.library_grid)).getAdapter().getItemCount());
                a.getOnBackPressedDispatcher().onBackPressed();
                assertTrue(a.findViewById(R.id.home_panel).isShown());
            });
            library.toggle(data.get(2));
            library.toggle(data.get(3));
            library.recordOpened(data.get(1));
            scenario.onActivity(a -> {
                BottomNavigationView nav = a.findViewById(R.id.film_nav);
                nav.setSelectedItemId(R.id.nav_library);
                assertEquals(3, ((RecyclerView)a.findViewById(R.id.library_grid)).getAdapter().getItemCount());
            });
            capture("library");
            scenario.onActivity(a -> {
                TabLayout tabs = a.findViewById(R.id.library_tabs);
                tabs.selectTab(tabs.getTabAt(1));
                assertTrue(a.findViewById(R.id.library_clear).isShown());
                assertEquals(1, ((RecyclerView)a.findViewById(R.id.library_grid)).getAdapter().getItemCount());
            });
            scenario.recreate();
            awaitOfflineCatalog(scenario);
            scenario.onActivity(a -> {
                assertEquals(R.id.nav_library, ((BottomNavigationView)a.findViewById(R.id.film_nav)).getSelectedItemId());
                assertEquals(1, ((TabLayout)a.findViewById(R.id.library_tabs)).getSelectedTabPosition());
                a.searchPanel.setCatalog(data);
                a.showSearch();
            });
            instrumentation.waitForIdleSync();
            scenario.onActivity(a -> {
                SearchView input = a.findViewById(R.id.search_view);
                input.clearFocus();
                assertTrue(input.isShown());
                assertEquals(data.size(),((RecyclerView)a.findViewById(R.id.search_results)).getAdapter().getItemCount());
                ViewGroup genres = a.findViewById(R.id.search_genres);
                assertEquals(4, genres.getChildCount());
                genres.getChildAt(1).performClick();
                int count = ((RecyclerView)a.findViewById(R.id.search_results)).getAdapter().getItemCount();
                assertTrue(count > 0 && count < data.size());
            });
            capture("search");
            scenario.onActivity(a -> {
                SearchView input = a.findViewById(R.id.search_view);
                input.setQuery("  ВІТЕР ", false);
                assertEquals(1, ((RecyclerView)a.findViewById(R.id.search_results)).getAdapter().getItemCount());
                input.setQuery("",false);
                assertEquals(data.size(),((RecyclerView)a.findViewById(R.id.search_results)).getAdapter().getItemCount());
                a.getOnBackPressedDispatcher().onBackPressed();
                assertTrue(a.findViewById(R.id.home_panel).isShown());
            });
        } finally {
            for (Video movie : data) {
                if (library.contains(movie)) library.toggle(movie);
                library.removeRecent(movie);
            }
            Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS);
        }
    }

    @Test public void detailPreview() throws Exception {
        List<Video> data = catalog();
        Intent intent = new Intent(app, ActivityVideoDetail.class).putExtra("video_obj",data.get(0));
        try (ActivityScenario<ActivityVideoDetail> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> a.displayRecommendations(data.subList(1,5)));
            capture("detail");
            scenario.onActivity(a -> assertTrue(a.findViewById(R.id.btn_play).isEnabled()));
        }
    }
}
