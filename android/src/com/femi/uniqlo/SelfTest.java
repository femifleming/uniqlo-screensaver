package com.femi.uniqlo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plays EVERY video through the real decoder + GL path and records whether it actually renders frames;
 * also opens every audio file. Results: /sdcard/uqmedia/selftest.txt
 * (adb shell am start -n com.femi.uniqlo/.MainActivity --ez selftest true --ez kiosk false)
 */
public final class SelfTest {
    private static final long TIMEOUT_MS = 6000;
    private static final int NEED_FRAMES = 4;

    private final Engine engine;
    private final VideoTexture video;
    private final File media;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<File> videos = new ArrayList<File>();
    private final List<File> sounds = new ArrayList<File>();
    private final StringBuilder report = new StringBuilder();
    private int index = 0, ok = 0, failed = 0;
    private long started;
    private String last = "";
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap bmp;

    public static String only = null;     // test hook: only paths containing this
    public static long gapMs = 0;         // test hook: pause between clips (decoder release time)

    public SelfTest(Engine engine, VideoTexture video, File media) {
        this.engine = engine; this.video = video; this.media = media;
        collect(new File(media, "uniqlock"), ".mp4", videos);
        collect(new File(media, "calendar"), ".mp4", videos);
        collect(new File(media, "wakeup"), ".mp4", videos);
        collect(new File(media, "uniqlock/sound"), ".mp3", sounds);
        collect(new File(media, "bgm"), ".mp3", sounds);
        collect(new File(media, "weather"), ".mp3", sounds);
    }

    private static void collect(File dir, String ext, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        for (File f : fs) {
            if (f.isDirectory()) { if (!f.getName().equals("sound")) collect(f, ext, out); }
            else if (f.getName().endsWith(ext) && (only == null || f.getAbsolutePath().contains(only))) out.add(f);
        }
    }

    public void start() {
        engine.kind = 1;
        engine.filmRect = new float[]{0, 0, engine.width(), engine.height()};
        engine.blackDur = 0; engine.blackTo = 0;
        Log.i(MainActivity.TAG, "selftest: " + videos.size() + " videos, " + sounds.size() + " sounds");
        handler.post(next);
    }

    private final Runnable next = new Runnable() {
        public void run() {
            if (index >= videos.size()) { finishVideos(); return; }
            File f = videos.get(index);
            started = System.currentTimeMillis();
            video.load(f.getAbsolutePath(), false, true, null);
            handler.postDelayed(poll, 100);
        }
    };

    private final Runnable poll = new Runnable() {
        public void run() {
            File f = videos.get(index);
            long t = System.currentTimeMillis() - started;
            String rel = f.getAbsolutePath().substring(media.getAbsolutePath().length() + 1);
            if (video.errors > 0) {
                record(false, "FAIL decode-error " + rel);
            } else if (video.frames >= NEED_FRAMES) {
                record(true, "OK   " + rel + " " + video.width() + "x" + video.height() + " frames=" + video.frames + " t=" + t + "ms");
            } else if (t > TIMEOUT_MS) {
                record(false, "FAIL no-frames(" + video.frames + ") " + rel);
            } else {
                if (t % 1000 < 100) drawProgress();
                handler.postDelayed(this, 100);
                return;
            }
            index++;
            drawProgress();
            if (gapMs > 0) { video.stop(); handler.postDelayed(next, gapMs); } else handler.post(next);
        }
    };

    private void record(boolean good, String line) {
        if (good) ok++; else failed++;
        last = line;
        report.append(line).append('\n');
        if (!good) Log.w(MainActivity.TAG, "selftest " + line);
    }

    private void finishVideos() {
        video.stop();
        int sOk = 0, sFail = 0;
        for (File f : sounds) {
            MediaPlayer m = new MediaPlayer();
            String rel = f.getAbsolutePath().substring(media.getAbsolutePath().length() + 1);
            try {
                m.setDataSource(f.getAbsolutePath());
                m.prepare();
                int d = m.getDuration();
                if (d > 0) { sOk++; report.append("OK   ").append(rel).append(" ").append(d).append("ms\n"); }
                else { sFail++; report.append("FAIL no-duration ").append(rel).append('\n'); }
            } catch (Exception e) {
                sFail++; report.append("FAIL ").append(rel).append(" ").append(e).append('\n');
            } finally { m.release(); }
        }
        String summary = "DONE videos ok=" + ok + " fail=" + failed + " / " + videos.size()
                + "  sounds ok=" + sOk + " fail=" + sFail + " / " + sounds.size();
        report.insert(0, summary + "\n");
        last = summary;
        Log.i(MainActivity.TAG, "selftest " + summary);
        try {
            FileWriter w = new FileWriter(new File(media, "selftest.txt"));
            w.write(report.toString());
            w.close();
        } catch (Exception e) { Log.e(MainActivity.TAG, "selftest write", e); }
        drawProgress();
    }

    private void drawProgress() {
        int W = engine.width(), H = engine.height();
        if (bmp == null) bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        synchronized (engine.gfx) {
            c.drawColor(0, PorterDuff.Mode.CLEAR);
            p.setColor(0xB0000000);
            c.drawRect(0, 0, W, H * 0.16f, p);
            p.setColor(Color.WHITE);
            p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            p.setTextSize(H * 0.04f);
            c.drawText("VIDEO SELF-TEST  " + Math.min(index + 1, videos.size()) + " / " + videos.size()
                    + "   ok " + ok + "   fail " + failed, H * 0.03f, H * 0.06f, p);
            p.setTextSize(H * 0.025f);
            c.drawText(last, H * 0.03f, H * 0.12f, p);
            engine.overlayBmp = bmp;
            engine.overlayVer++;
            UQRenderer.kick();
        }
    }
}
