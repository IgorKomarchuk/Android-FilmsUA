package com.film.tube;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;

import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.film.tube.models.Video;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PlaybackSmokeTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void badSourceDoesNotCrashOrOfferPlay() {
        Video video = new Video();
        video.title = "Test";
        video.video_type = "youtube";
        video.setVideo_id("not-an-id");
        Intent intent = new Intent(app, ActivityVideoDetail.class).putExtra("video_obj", video);
        try (ActivityScenario<ActivityVideoDetail> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> assertFalse(a.findViewById(R.id.btn_play).isEnabled()));
        }
    }

    @Test public void missingOptionalDecoderShowsFallback() {
        Intent intent = new Intent(app, DirectPlayerActivity.class)
                .putExtra("url", "http://127.0.0.1:1/test.ism/Manifest");
        try (ActivityScenario<DirectPlayerActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> assertEquals(View.VISIBLE, a.findViewById(R.id.player_error).getVisibility()));
        }
    }

    @Test public void refusesYoutubeInsideDirectPlayer() {
        Intent intent = new Intent(app, DirectPlayerActivity.class)
                .putExtra("url", "https://youtu.be/abcd1234_X-");
        try (ActivityScenario<DirectPlayerActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> assertEquals(View.VISIBLE, a.findViewById(R.id.player_error).getVisibility()));
        }
    }

    @Test public void playsLocalMp4AndReleasesItOnStop() throws Exception {
        byte[] movie;
        try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext()
                    .getAssets().open("pattern.mp4");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[8192];
            int count;
            while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
            movie = output.toByteArray();
        }
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(30000);
            Thread responder = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(15000);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) { /* skip headers */ }
                    OutputStream out = socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: "
                            + movie.length + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                    out.write(movie);
                    out.flush();
                } catch (java.io.IOException e) {
                    if (!server.isClosed()) throw new AssertionError(e);
                }
            });
            responder.start();
            Intent intent = new Intent(app, DirectPlayerActivity.class)
                    .putExtra("url", "http://127.0.0.1:" + server.getLocalPort() + "/test.mp4");
            try (ActivityScenario<DirectPlayerActivity> scenario = ActivityScenario.launch(intent)) {
                AtomicBoolean played = new AtomicBoolean();
                long end = SystemClock.elapsedRealtime() + 30000;
                while (!played.get() && SystemClock.elapsedRealtime() < end) {
                    scenario.onActivity(a -> {
                        PlayerView view = a.findViewById(R.id.direct_player);
                        ExoPlayer p = (ExoPlayer) view.getPlayer();
                        if (p != null && p.getVideoDecoderCounters() != null) {
                            played.set(p.getCurrentPosition() > 100 &&
                                    p.getVideoDecoderCounters().renderedOutputBufferCount > 0);
                        }
                    });
                    SystemClock.sleep(150);
                }
                assertTrue("No decoded video frame or advancing playback position", played.get());
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                scenario.onActivity(a -> assertNull(((PlayerView) a.findViewById(R.id.direct_player)).getPlayer()));
            }
        }
    }
}
