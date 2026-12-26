package com.film.tube;

import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

/** An internal player for direct streams. External YouTube pages never enter Media3. */
public final class DirectPlayerActivity extends AppCompatActivity {
    private PlayerView view;
    private View failure;
    private ExoPlayer player;
    private MovieSource source;
    private String movieId;
    private long resumePosition;
    private boolean autoPlay = true;
    private boolean firstFrame;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_direct_player);
        view = findViewById(R.id.direct_player);
        failure = findViewById(R.id.player_error);
        movieId = getIntent().getStringExtra("movie_id");
        source = MovieSource.resolve(getIntent().getStringExtra("url"), "direct", null);
        findViewById(R.id.player_back).setOnClickListener(v -> finish());
        findViewById(R.id.player_retry).setOnClickListener(v -> {
            release();
            autoPlay = true;
            prepare();
        });
        if (state != null) {
            resumePosition = state.getLong("position");
            autoPlay = state.getBoolean("auto_play", true);
            firstFrame = state.getBoolean("first_frame");
        }
    }

    @Override protected void onStart() {
        super.onStart();
        prepare();
    }

    private void prepare() {
        if (source.kind != MovieSource.Kind.DIRECT) {
            showError();
            return;
        }
        failure.setVisibility(View.GONE);
        view.setVisibility(View.VISIBLE);
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        view.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override public void onRenderedFirstFrame() {
                if (!firstFrame) {
                    firstFrame = true;
                    AnalyticsUtil.logPlayback("playback_started", movieId, "direct");
                }
            }

            @Override public void onIsPlayingChanged(boolean playing) {
                if (playing) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }

            @Override public void onPlayerError(PlaybackException error) {
                showError();
            }
        });
        try {
            player.setMediaItem(MediaItem.fromUri(source.url), resumePosition);
            player.setPlayWhenReady(autoPlay);
            player.prepare();
        } catch (IllegalStateException | IllegalArgumentException unsupportedSource) {
            // Missing source modules can fail before onPlayerError is called.
            release();
            showError();
        }
    }

    private void showError() {
        AnalyticsUtil.logPlayback("play_error", movieId, "direct");
        view.setVisibility(View.GONE);
        failure.setVisibility(View.VISIBLE);
    }

    private void rememberPosition() {
        if (player == null) return;
        resumePosition = Math.max(0, player.getCurrentPosition());
        autoPlay = player.getPlayWhenReady();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        rememberPosition();
        state.putLong("position", resumePosition);
        state.putBoolean("auto_play", autoPlay);
        state.putBoolean("first_frame", firstFrame);
        super.onSaveInstanceState(state);
    }

    private void release() {
        if (player == null) return;
        rememberPosition();
        view.setPlayer(null);
        player.release();
        player = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onStop() {
        release();
        super.onStop();
    }
}
