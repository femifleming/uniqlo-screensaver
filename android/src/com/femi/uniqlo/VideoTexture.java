package com.femi.uniqlo;

import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.util.Log;
import android.view.Surface;

/**
 * The ONE video decoder (this OMAP4 can only run one H.264 decoder at a time) feeding a GL external texture.
 *
 * All MediaPlayer calls happen on MediaThread. Callers on any thread just queue requests.
 *  - the old player is DETACHED from the surface (setSurface(null)) before it is released: otherwise the new
 *    player can find the surface "already connected" and play with no picture
 *  - a preloaded clip is "primed": played to its first frame and held there (a never-started player draws nothing)
 *  - a clip that shows no frame within 3 s is reloaded once
 */
public final class VideoTexture {
    public final int texId;
    public final SurfaceTexture surfaceTexture;
    private final Surface surface;
    private final float[] stMatrix = new float[16];
    private volatile boolean available = false;

    // touched only on the media thread
    private MediaPlayer player;
    private boolean prepared = false, priming = false, retried = false;

    // shared state
    private volatile int gen = 0;                  // bumps with every load/stop; stale callbacks are ignored
    private volatile boolean looping = false, startWhenReady = true, active = false;
    private volatile int videoW = 960, videoH = 540;
    private volatile Runnable onComplete;
    private volatile String currentPath;
    public volatile int frames = 0, errors = 0;    // for the clip loaded last

    public VideoTexture() {
        texId = GL.texture(GL.EXTERNAL_OES);
        surfaceTexture = new SurfaceTexture(texId);
        surfaceTexture.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
            public void onFrameAvailable(SurfaceTexture st) {
                available = true; frames++;
                UQRenderer.kick();
                final int g = gen;
                MediaThread.post(new Runnable() { public void run() { if (g == gen) holdIfPriming(); } });
            }
        });
        surface = new Surface(surfaceTexture);
    }

    /** GL thread: latch the newest frame; true if one was bound. */
    public boolean updateFrame() {
        if (available) {
            available = false;
            surfaceTexture.updateTexImage();
            surfaceTexture.getTransformMatrix(stMatrix);
            return true;
        }
        return false;
    }

    public float[] matrix() { return stMatrix; }
    public int width() { return videoW; }
    public int height() { return videoH; }
    public boolean hasFrame() { return active; }
    public String currentPath() { return currentPath; }

    public void play(String path, boolean loop, Runnable onEnd) { load(path, loop, true, onEnd); }

    /** Load a clip; start it when ready if autostart, else prime it to its first frame and hold. */
    public void load(final String path, final boolean loop, final boolean autostart, final Runnable onEnd) {
        final int g = ++gen;
        looping = loop; startWhenReady = autostart; onComplete = onEnd;
        currentPath = path; frames = 0; errors = 0; active = true;
        MediaThread.post(new Runnable() { public void run() { if (g == gen) open(g, path, false); } });
    }

    public void start() {
        startWhenReady = true;
        final int g = gen;
        MediaThread.post(new Runnable() { public void run() {
            if (g != gen || player == null) return;
            priming = false;
            if (prepared) try { if (!player.isPlaying()) player.start(); } catch (Exception ignored) {}
        } });
    }

    /** Pause (never on a prepared-but-unstarted player: that is an error state on KitKat). */
    public void pause() {
        startWhenReady = false;
        final int g = gen;
        MediaThread.post(new Runnable() { public void run() {
            if (g == gen && player != null) try { if (player.isPlaying()) player.pause(); } catch (Exception ignored) {}
        } });
    }

    public void seekToStart() {
        final int g = gen;
        MediaThread.post(new Runnable() { public void run() {
            if (g == gen && player != null) try { player.seekTo(0); } catch (Exception ignored) {}
        } });
    }

    public void stop() {
        final int g = ++gen;
        active = false; onComplete = null; currentPath = null;
        MediaThread.post(new Runnable() { public void run() { if (g == gen) closePlayer(); } });
    }

    public void release() {
        stop();
        MediaThread.post(new Runnable() { public void run() { surface.release(); } });
    }

    // ---------------- media thread ----------------

    private void closePlayer() {
        MediaPlayer p = player;
        player = null; prepared = false; priming = false;
        if (p == null) return;
        try {
            p.setOnCompletionListener(null); p.setOnErrorListener(null);
            p.setOnPreparedListener(null); p.setOnVideoSizeChangedListener(null);
        } catch (Exception ignored) {}
        try { p.setSurface(null); } catch (Exception ignored) {}   // detach first: frees the surface for the next player
        try { p.reset(); } catch (Exception ignored) {}
        try { p.release(); } catch (Exception ignored) {}
    }

    private void holdIfPriming() {
        if (priming && player != null) {
            priming = false;
            if (!startWhenReady) try { if (player.isPlaying()) player.pause(); } catch (Exception ignored) {}
        }
    }

    private void open(final int g, final String path, boolean isRetry) {
        closePlayer();
        retried = isRetry;
        try {
            final MediaPlayer p = new MediaPlayer();
            player = p;
            p.setSurface(surface);
            p.setDataSource(path);
            p.setLooping(looping);
            p.setVolume(0, 0);   // films' own sound is never used; music is separate
            p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                public void onVideoSizeChanged(MediaPlayer m, int w, int h) { if (w > 0 && h > 0) { videoW = w; videoH = h; } }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    if (g != gen) return true;
                    Log.e(MainActivity.TAG, "video error " + what + "/" + extra + " on " + path);
                    if (!retried) { open(g, path, true); return true; }       // one retry
                    errors++;
                    finish(g);                                                // a broken film must not stall its channel
                    return true;
                }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) { if (g == gen && !looping) finish(g); }
            });
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) {
                    if (g != gen) return;
                    prepared = true;
                    priming = !startWhenReady;   // run to the first frame, then hold
                    m.start();
                }
            });
            p.prepareAsync();
            // no picture within 3 s (e.g. surface not attachable): reload once
            final int f0 = frames;
            MediaThread.onMain(new Runnable() { public void run() {
                new android.os.Handler().postDelayed(new Runnable() { public void run() {
                    if (g == gen && frames == f0 && errors == 0) {
                        MediaThread.post(new Runnable() { public void run() {
                            if (g == gen && !retried) { Log.w(MainActivity.TAG, "no frames, reloading " + path); open(g, path, true); }
                        } });
                    }
                } }, 3000);
            } });
        } catch (Exception e) {
            Log.e(MainActivity.TAG, "video open " + path, e);
            errors++;
            finish(g);
        }
    }

    private void finish(int g) {
        final Runnable end = onComplete;
        if (g == gen && end != null) MediaThread.onMain(end);
    }
}
