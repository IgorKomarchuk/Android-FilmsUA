package com.film.tube;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** A user-initiated embedded player. The detail activity stays underneath on the task stack. */
public final class YoutubePlayerActivity extends AppCompatActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private FrameLayout stage, full;
    private View error, loading;
    private TextView reason;
    private WebView web;
    private WebMessagePort channel;
    private WebChromeClient.CustomViewCallback fullCallback;
    private String movieId, videoId, origin;
    private boolean resumed, ready;
    private final Runnable deadline = () -> {
        if (!ready && web != null) fail(0);
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        videoId = getIntent().getStringExtra("youtube_id");
        movieId = getIntent().getStringExtra("movie_id");
        if (videoId == null || !videoId.matches("[a-zA-Z0-9_-]{11}")) { finish(); return; }
        origin = "https://" + getPackageName();
        setContentView(R.layout.activity_youtube_player);
        FilmUi.applyInsets(this, findViewById(R.id.yt_root));
        stage = findViewById(R.id.yt_stage);
        full = findViewById(R.id.yt_full);
        error = findViewById(R.id.yt_error);
        loading = findViewById(R.id.yt_loading);
        reason = findViewById(R.id.yt_reason);
        ((TextView)findViewById(R.id.yt_title)).setText(getIntent().getStringExtra("title"));
        findViewById(R.id.yt_back).setOnClickListener(v -> finish());
        findViewById(R.id.yt_retry).setOnClickListener(v -> load());
        findViewById(R.id.yt_close).setOnClickListener(v -> finish());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (fullCallback != null) exitFull(); else finish();
            }
        });
        load();
    }

    private String page() throws IOException {
        try (InputStream in = getResources().openRawResource(R.raw.film_youtube);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8).replace("__VIDEO__", videoId);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void load() {
        release();
        ready = false;
        error.setVisibility(View.GONE);
        loading.setVisibility(View.VISIBLE);
        try {
            WebView player = new WebView(this);
            web = player;
            player.setBackgroundColor(0xff000000);
            WebSettings settings = player.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            settings.setMediaPlaybackRequiresUserGesture(false);
            player.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                    if (!req.isForMainFrame()) return false;
                    // Keep automatic redirects out of the app. Respect explicit YouTube links.
                    Uri link = req.getUrl();
                    if (web == v && req.hasGesture() && "https".equals(link.getScheme())) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW,link)); }
                        catch (android.content.ActivityNotFoundException | SecurityException ignored) { }
                    }
                    return true;
                }
                @Override public void onPageFinished(WebView v, String url) {
                    if (web != v || channel != null || !(origin + "/").equals(url)) return;
                    // Only the app-owned top-level HTML gets this port. Iframes have no native bridge.
                    WebMessagePort[] pair = v.createWebMessageChannel();
                    final WebMessagePort owned = pair[0];
                    channel = owned;
                    channel.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
                        @Override public void onMessage(WebMessagePort port, WebMessage message) {
                            if (web == v && channel == owned && !isFinishing()) event(message.getData());
                        }
                    });
                    v.postWebMessage(new WebMessage("film-port", new WebMessagePort[]{pair[1]}),Uri.parse(origin));
                }
                @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                    if (v == web) fail(0);
                    return true;
                }
            });
            player.setWebChromeClient(new WebChromeClient() {
                @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                    if (fullCallback != null || web != player) { cb.onCustomViewHidden(); return; }
                    fullCallback = cb;
                    full.addView(view,new FrameLayout.LayoutParams(-1,-1));
                    full.setVisibility(View.VISIBLE);
                }
                @Override public void onHideCustomView() { if (web == player) exitFull(); }
            });
            stage.addView(player,new FrameLayout.LayoutParams(-1,-1));
            main.postDelayed(deadline,25000);
            player.loadDataWithBaseURL(origin + "/",page(),"text/html","UTF-8",null);
        } catch (IOException | RuntimeException unavailable) { fail(0); }
    }

    private void event(String value) {
        if (value == null) return;
        if (value.startsWith("error:")) {
            int code;
            try { code = Integer.parseInt(value.substring(6)); }
            catch (NumberFormatException invalid) { code = 0; }
            fail(code);
            return;
        }
        if ("ended".equals(value)) {
            AnalyticsUtil.logPlayback("playback_completed", movieId, "youtube");
            finish();
            return;
        }
        if (!"ready".equals(value) && !"manual".equals(value) && !"playing".equals(value)) return;
        ready = true;
        loading.setVisibility(View.GONE);
        main.removeCallbacks(deadline);
        if (!resumed) pausePlayer();
        else if ("playing".equals(value)) AnalyticsUtil.logPlayback("playback_started", movieId, "youtube");
    }

    private void fail(int code) {
        release();
        loading.setVisibility(View.GONE);
        reason.setText(code == 101 || code == 150 ? R.string.yt_denied :
                code == 100 ? R.string.yt_removed : code == 153 ? R.string.yt_identity : R.string.yt_network);
        error.setVisibility(View.VISIBLE);
        AnalyticsUtil.logPlayback("play_error", movieId, "youtube");
    }

    private void exitFull() {
        if (fullCallback == null) return;
        WebChromeClient.CustomViewCallback cb = fullCallback;
        fullCallback = null;
        full.removeAllViews();
        full.setVisibility(View.GONE);
        cb.onCustomViewHidden();
    }
    private void pausePlayer() {
        if (web != null) web.evaluateJavascript("window.pauseFilm && pauseFilm()",null);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (web != null) {
            web.onResume();
            web.evaluateJavascript("if(typeof paused !== 'undefined') paused=false",null);
            if (!ready) { main.removeCallbacks(deadline); main.postDelayed(deadline,25000); }
        }
    }
    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(deadline);
        if (web != null) { pausePlayer(); web.onPause(); }
        super.onPause();
    }
    private void release() {
        main.removeCallbacks(deadline);
        exitFull();
        if (channel != null) { channel.close(); channel = null; }
        WebView old = web;
        web = null;
        if (old != null) { stage.removeView(old); old.destroy(); }
    }
    @Override protected void onDestroy() {
        release();
        super.onDestroy();
    }
}
