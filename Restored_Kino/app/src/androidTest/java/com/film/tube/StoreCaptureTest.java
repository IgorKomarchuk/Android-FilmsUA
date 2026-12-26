package com.film.tube;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.appcompat.widget.SearchView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Run only on an isolated emulator, with the matching app locale and adb reverse tcp:8765 tcp:8765. */
@RunWith(AndroidJUnit4.class)
public class StoreCaptureTest {
    private static final String LOCAL = "http://127.0.0.1:8765/";
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private final String language = InstrumentationRegistry.getArguments().getString("capture");

    @Test public void captureStoreScreens() throws Exception {
        assumeTrue("uk".equals(language) || "ru".equals(language));
        MovieLibrary library = new MovieLibrary(app);
        assertTrue("Use a clean emulator profile", library.saved().isEmpty() && library.recent().isEmpty());
        List<Video> movies = catalog();
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        Tasks.await(db.disableNetwork(), 20, TimeUnit.SECONDS);
        try {
            try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class)) {
                // Firestore tries three sort orders. Binding any earlier lets the last callback erase our data.
                await(main, "Empty offline catalog", a -> a.findViewById(R.id.catalog_status).isShown());
                main.onActivity(a -> {
                    assertEquals("Check app locale", local("Усі", "Все"), a.getString(R.string.film_genres_all));
                    bind(a, movies);
                });
                capture(main, "home", R.id.hero_image);
                main.onActivity(a -> {
                    assertTrue(a.findViewById(R.id.category_recycler_view).isShown());
                    a.showSearch();
                });
                instrumentation.waitForIdleSync();
                main.onActivity(a -> {
                    SearchView input = a.findViewById(R.id.search_view);
                    input.clearFocus();
                    ViewGroup chips = a.findViewById(R.id.search_genres);
                    assertTrue(chips.getChildAt(1).performClick());
                    assertTrue(chips.getChildAt(1).isSelected());
                    assertGrid(a, R.id.search_results, 6);
                });
                capture(main, "search", R.id.search_results);

                for (int index : new int[]{8, 7, 3, 0, 1, 2}) assertTrue(library.toggle(movies.get(index)));
                for (int index : new int[]{9, 2, 4, 8, 6, 5}) library.recordOpened(movies.get(index));
                main.onActivity(a -> {
                    ((BottomNavigationView) a.findViewById(R.id.film_nav)).setSelectedItemId(R.id.nav_library);
                    assertGrid(a, R.id.library_grid, 6);
                });
                capture(main, "library", R.id.library_grid);
                main.onActivity(a -> {
                    TabLayout tabs = a.findViewById(R.id.library_tabs);
                    tabs.selectTab(tabs.getTabAt(1));
                    assertTrue(a.findViewById(R.id.library_clear).isShown());
                    assertGrid(a, R.id.library_grid, 6);
                });
                capture(main, "history", R.id.library_clear);
            }

            Intent intent = new Intent(app, ActivityVideoDetail.class).putExtra("video_obj", movies.get(0));
            try (ActivityScenario<ActivityVideoDetail> detail = ActivityScenario.launch(intent)) {
                detail.onActivity(a -> {
                    a.displayRecommendations(Arrays.asList(movies.get(4), movies.get(5), movies.get(7), movies.get(3)));
                    assertTrue(a.findViewById(R.id.detail_bookmark).isSelected());
                    assertTrue(a.findViewById(R.id.btn_play).isEnabled());
                });
                capture(detail, "detail", R.id.recommended_recycler_view);
            }
        } finally {
            for (Video movie : movies) {
                if (library.contains(movie)) library.toggle(movie);
                library.removeRecent(movie);
            }
            Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS);
        }
    }

    private void assertGrid(MainActivity activity, int id, int count) {
        RecyclerView grid = activity.findViewById(id);
        assertTrue(grid.isShown());
        assertEquals(count, grid.getAdapter().getItemCount());
    }

    private <A extends Activity> void await(ActivityScenario<A> scenario, String reason, Predicate<A> ready) {
        long deadline = SystemClock.elapsedRealtime() + 85000;
        AtomicBoolean result = new AtomicBoolean();
        do {
            scenario.onActivity(a -> result.set(ready.test(a)));
            if (result.get()) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Timed out waiting for " + reason);
    }

    // Glide uses a FilmArtwork placeholder for loading and errors. Only a decoded JPEG is acceptable.
    private int loadedPosters(View view) {
        if (!view.isShown() || !view.getGlobalVisibleRect(new Rect())) return 0;
        int id = view.getId();
        if (id == R.id.hero_image || id == R.id.video_thumbnail || id == R.id.detail_artwork) {
            return ((ImageView) view).getDrawable() instanceof BitmapDrawable ? 1 : -1;
        }
        int count = 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                int child = loadedPosters(group.getChildAt(i));
                if (child < 0) return -1;
                count += child;
            }
        }
        return count;
    }

    private <A extends Activity> void capture(ActivityScenario<A> scenario, String name, int marker) throws Exception {
        Predicate<A> ready = activity -> {
            View root = activity.getWindow().getDecorView();
            View content = activity.findViewById(marker);
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
            return root.isAttachedToWindow() && root.isShown()
                    && root.getWidth() == 1080 && root.getHeight() == 1920
                    && content != null && content.getGlobalVisibleRect(new Rect())
                    && insets != null && !insets.isVisible(WindowInsetsCompat.Type.ime())
                    && loadedPosters(root) >= 2;
        };
        String reason = name + " full-resolution activity window, hidden keyboard and decoded posters";
        await(scenario, reason, ready);
        // Let RecyclerView moves, tab transitions and the Android keyboard animation finish.
        SystemClock.sleep(650);
        instrumentation.waitForIdleSync();
        await(scenario, reason, ready);
        // Copy the rendered app surface itself. Exclude system dialogs and notifications.
        Bitmap frame = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger status = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            assertTrue(ready.test(activity));
            PixelCopy.request(activity.getWindow(), frame, result -> {
                status.set(result);
                done.countDown();
            }, new Handler(Looper.getMainLooper()));
        });
        assertTrue("Window capture timeout", done.await(30, TimeUnit.SECONDS));
        assertEquals("Window capture failed", PixelCopy.SUCCESS, status.get());
        try (FileOutputStream out = app.openFileOutput(language + "-" + name + ".jpg", Context.MODE_PRIVATE)) {
            assertTrue(frame.compress(Bitmap.CompressFormat.JPEG, 98, out));
        } finally {
            frame.recycle();
        }
    }

    private void bind(MainActivity activity, List<Video> movies) {
        List<Category> categories = new ArrayList<>();
        for (String label : Arrays.asList(activity.getString(R.string.film_genres_all),
                movies.get(0).category_name, movies.get(1).category_name, movies.get(2).category_name)) {
            Category category = new Category();
            category.setCid(Integer.toString(categories.size()));
            category.category_name = label;
            categories.add(category);
        }
        activity.renderCategories(categories);
        activity.renderCatalog(movies, true);
    }

    private String local(String uk, String ru) {
        return "uk".equals(language) ? uk : ru;
    }

    private List<Video> catalog() {
        String adventure = local("Пригоди", "Приключения");
        String sciFi = "Фантастика";
        String drama = "Драма";
        String[][] films = {
            {local("Північний вітер", "Северный ветер"), adventure, "1:42:00",
                local("За старою листівкою Марта шукає гірську станцію, де колись працювала її мама.",
                      "По старой открытке Марта ищет горную станцию, где когда-то работала её мама.")},
            {local("Кільця Еліри", "Кольца Элиры"), sciFi, "1:54:00",
                local("З кілець далекої планети надходить сигнал рідною мовою пілота.",
                      "Из колец далёкой планеты приходит сигнал на родном языке пилота.")},
            {local("Джаз на даху", "Джаз на крыше"), drama, "1:31:00",
                local("Двоє музикантів грають останній концерт над нічним містом.",
                      "Двое музыкантов играют последний концерт над ночным городом.")},
            {local("Вогні маяка", "Огни маяка"), adventure, "1:36:00",
                local("Щоночі старий маяк вказує шлях до невідомого острова.",
                      "Каждую ночь старый маяк указывает путь к неизвестному острову.")},
            {local("Шепіт дюн", "Шёпот дюн"), adventure, "1:43:00",
                local("Картографка шукає місто, яке зникає після кожної бурі.",
                      "Картограф ищет город, который исчезает после каждой бури.")},
            {local("Біле вітрило", "Белый парус"), adventure, "1:29:00",
                local("Брат і сестра вперше самі виходять у море.",
                      "Брат и сестра впервые сами выходят в море.")},
            {local("Сніг на гілках", "Снег на ветвях"), adventure, "1:47:00",
                local("На краю зимового лісу друзі знаходять сліди експедиції.",
                      "На краю зимнего леса друзья находят следы экспедиции.")},
            {local("Вище за хмари", "Выше облаков"), adventure, "1:22:00",
                local("За один день екіпаж повітряної кулі має перетнути гори.",
                      "За один день экипаж воздушного шара должен пересечь горы.")},
            {local("Вікна світанку", "Окна рассвета"), drama, "1:38:00",
                local("Фотограф повертається до міста свого дитинства.",
                      "Фотограф возвращается в город своего детства.")},
            {local("Орбіта Ліри", "Орбита Лиры"), sciFi, "1:55:00",
                local("На орбітальній станції минає остання ніч перед поверненням.",
                      "На орбитальной станции проходит последняя ночь перед возвращением.")}
        };
        List<Video> result = new ArrayList<>();
        for (String[] film : films) {
            int index = result.size();
            Video movie = new Video();
            movie.vid = "store-fixture-" + index;
            movie.title = film[0];
            movie.category_name = film[1];
            movie.duration = film[2];
            movie.description = film[3];
            movie.thumbnail = LOCAL + index + ".jpg";
            movie.url = LOCAL + index + ".mp4";
            result.add(movie);
        }
        return result;
    }
}
