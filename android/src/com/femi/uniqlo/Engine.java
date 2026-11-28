package com.femi.uniqlo;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.femi.uniqlo.UQData.SeasonRules;
import com.femi.uniqlo.UQData.Season;
import com.femi.uniqlo.UQData.TimeOfDay;

/**
 * The UNIQLOCK clock engine — ported from Uniqlock.swift, adapted to a SINGLE video decoder
 * (this OMAP4 can only decode one H.264 stream at a time). Runs a 1 Hz tick on the main thread
 * and exposes render state the GL renderer reads each frame.
 */
public final class Engine {
    static final int WHITE = 0xFFFFFFFF;

    /** Test hook: shifts the UNIQLOCK clock (ms). Always 0 in normal use. */
    public static volatile long clockOffsetMs = 0;
    /** Test hook: the next dance clip to load (used once). */
    public static volatile String forceClip = null;
    static Calendar now() {
        Calendar c = Calendar.getInstance();
        if (clockOffsetMs != 0) c.setTimeInMillis(System.currentTimeMillis() + clockOffsetMs);
        return c;
    }

    private final File media;
    private final VideoTexture video;
    private final Audio audio;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ClockBitmap faceGen, miniGen;

    // ---- render-facing state ----
    public final Object gfx = new Object();
    // the digits as an alpha stencil for the band they occupy; both faces share it (face1 = primary on
    // secondary, face2 = secondary on primary), plus the glow stencil and the season 4 mini clock
    public Bitmap maskBmp, glowBmp, miniBmp;
    public int maskVer, glowVer, miniVer;
    public int maskTop, maskH, miniTop, miniH;
    public volatile int primaryC = WHITE, secondaryC = WHITE;
    // night glow: the changed digits light up and fade out over 0.9 s (CABasicAnimation glow 1 -> 0)
    public volatile boolean glowOn = false;
    public volatile long glowStart = 0;
    public float glowLevel(long now) {
        if (!glowOn) return 0;
        float t = (now - glowStart) / 900_000_000f;
        return t >= 1 ? 0 : 1 - Math.max(0, t);
    }
    public volatile int bgColor = WHITE;
    public volatile int germColorInt = WHITE;
    public volatile Anim face2Mask = Anim.still(Anim.zero());
    public volatile int videoMode = 0;   // 0 none, 1 dance, 2 hour
    public volatile Anim videoMask = Anim.still(Anim.zero());
    public volatile boolean germ = false;
    public volatile boolean miniVisible = false;
    public volatile long fadeStart = 0, fadeDur = 0;
    public volatile float fadeFrom = 1, fadeTo = 1;
    public volatile boolean fadeBlackBox = false;   // locked hours: the picture cuts to black, which fades out

    // ---- film channels (CALENDAR / WAKE UP), driven by Films ----
    public volatile int kind = 0;                       // 0 UNIQLOCK, 1 film
    public volatile float[] filmRect = {0, 0, 1280, 720}; // where the film plays (left of the calendar panel)
    public Bitmap overlayBmp;                           // captions / panel / wake-up clock (guarded by gfx)
    public int overlayVer;
    public int[] overlayDirty;                          // x,y,w,h that changed since the last version; null = all
    public volatile long blackStart = 0, blackDur = 0;
    public volatile float blackFrom = 0, blackTo = 0;

    public float blackAlpha(long now) {
        if (blackDur <= 0 || now >= blackStart + blackDur) return blackTo;
        float t = (now - blackStart) / (float) blackDur;
        return blackFrom + (blackTo - blackFrom) * Math.max(0, t);
    }
    public void fadeBlack(float from, float to, long ms) {
        blackFrom = from; blackTo = to; blackStart = System.nanoTime(); blackDur = ms * 1_000_000L;
    }
    public int width() { return W; }
    public int height() { return H; }

    /** Stop UNIQLOCK now (call on the main thread). */
    public void halt() { stopInternal(); }

    public float videoAlpha(long now) {
        if (fadeDur <= 0 || now >= fadeStart + fadeDur) return fadeTo;
        float t = (now - fadeStart) / (float) fadeDur;
        if (t < 0) t = 0;
        return fadeFrom + (fadeTo - fadeFrom) * Anim.easeIn(t);   // CAMediaTimingFunction(.easeIn)
    }

    // ---- engine state ----
    private int W = 1280, H = 720;
    private int season = 1;
    private SeasonRules rules = UQData.rules(1);
    private Season clips;
    private boolean running = false;
    private int count = 0;
    private long lastStamp = -1;
    private int color1 = WHITE;
    private boolean primaryIsColor = true;
    private boolean showVideo = false, showHour = false;
    private boolean face2Shown = true, danceShown = false, hourShown = false;
    private final Map<TimeOfDay, List<String>> deck = new HashMap<TimeOfDay, List<String>>();
    private String lastClip = null;
    private Integer loadedHour = null;
    private Integer resumeMusicAt = null;
    private String lastTrack = null;
    private String text = "000000", prevText = "000000";
    private String ampm = "AM";
    private int hour24 = 0;
    private boolean germPending = false;

    public Engine(File media, VideoTexture video, Audio audio, Typeface font) {
        this.media = media;
        this.video = video;
        this.audio = audio;
        faceGen = new ClockBitmap(font);
        miniGen = new ClockBitmap(font);
    }

    public void setSize(int w, int h) { this.W = w; this.H = h; }

    // ---- lifecycle ----

    public void startUniqlock(final int s) {
        handler.post(new Runnable() { public void run() { doStart(s); } });
    }

    private void doStart(int s) {
        stopInternal();
        kind = 0;
        season = s;
        rules = UQData.rules(s);
        Map<Integer, Season> mani = UQData.manifest(media);
        clips = mani.get(s);
        running = true;
        count = 0; lastStamp = -1; deck.clear(); lastClip = null; loadedHour = null;
        resumeMusicAt = null; lastTrack = null;
        showVideo = false; showHour = false;
        primaryIsColor = true;
        videoMode = 0; germ = false; miniVisible = false;
        fadeDur = 0; fadeTo = 1; fadeFrom = 1;
        videoMask = Anim.still(Anim.zero());

        Calendar now = now();
        int h = now.get(Calendar.HOUR_OF_DAY), sec = now.get(Calendar.SECOND);
        int ms = now.get(Calendar.MILLISECOND);
        setColors(h);
        face2Shown = true; face2Mask = Anim.still(Anim.full(W, H));
        prevText = "       ".substring(0, 6);
        updateDigits(now, false);
        wasCovered = false; flushFaces();
        prepareDance(h); // first clip (uses current hour's time-of-day)
        playMinuteTrack(rules.timeOfDay(h), sec + ms / 1000.0);

        scheduleTick();
        UQRenderer.kick();
    }

    public void stop() { handler.post(new Runnable() { public void run() { stopInternal(); } }); }

    private void stopInternal() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        video.stop();
        audio.stopAll();
        videoMode = 0;
    }

    private void scheduleTick() {
        long delay = 1000 - (System.currentTimeMillis() % 1000) + 5;
        handler.postDelayed(tickR, delay);
    }
    private final Runnable tickR = new Runnable() {
        public void run() { if (running) { tick(); scheduleTick(); UQRenderer.kick(); } }
    };

    // ---- the clock tick (ported) ----

    private void tick() {
        Calendar now = now();
        int h = now.get(Calendar.HOUR_OF_DAY), m = now.get(Calendar.MINUTE), s = now.get(Calendar.SECOND);
        long stamp = h * 3600L + m * 60 + s;
        if (stamp == lastStamp) return;
        lastStamp = stamp;
        TimeOfDay tod = rules.timeOfDay(h);
        boolean locked = rules.locked.contains(h);

        updateDigits(now, rules.glow.contains(h));
        if (m == 0 && s == 0) { setColors(h); toggleColors(tod); }

        int dir = count;
        count = (count + 1) % 4;

        // ---- hour film ----
        int upcoming = rules.hourStart == 0 ? ((m == 0 && s == 0) ? h : (h + 1) % 24) : (h + 1) % 24;
        boolean startsNow = rules.hourStart == 0 ? (m == 0 && s == 0) : (m == 59 && s == rules.hourStart);
        String hourName = clips != null ? clips.hour.get(String.valueOf(upcoming)) : null;

        if (showHour && s == rules.hourEnd) {
            showHour = false;
            hideVideo(dir, locked);
            hourShown = false;
            miniVisible = false;
            prepareDanceAfterHide(h, locked);
        } else if (startsNow && hourName != null) {
            germ = false;
            germPending = false;
            video.load(clipPath(hourName), false, true, null);
            videoMode = 2;
            showHour = true;
            showVideo = false;
            showVideoLayer(dir, true);
            hourShown = true;
            if (season == 4) { miniVisible = true; regenMini(); }
            if (m == 0) {
                String track = rules.hourMusic.get(rules.timeOfDay(upcoming));
                if (track != null) { audio.playChime(soundPath(track)); resumeMusicAt = 30; }
            }
        }

        // ---- clock colour wipe (face2) ----
        if (locked) {
            if (!face2Shown) { face2Mask = Anim.still(Anim.full(W, H)); face2Shown = true; }
        } else {
            switch (dir) {
                case 0: face2Mask = Anim.wipe(Anim.full(W, H), Anim.bottom(W, H)); face2Shown = false; break;
                case 1: face2Mask = Anim.wipe(Anim.right(W, H), Anim.full(W, H)); face2Shown = true; break;
                case 2: face2Mask = Anim.wipe(Anim.full(W, H), Anim.top(W, H)); face2Shown = false; break;
                default: face2Mask = Anim.wipe(Anim.left(W, H), Anim.full(W, H)); face2Shown = true; break;
            }
        }

        // ---- music: a new 60s track each minute, in step ----
        if (resumeMusicAt != null) {
            if (s == resumeMusicAt.intValue()) { resumeMusicAt = null; audio.stopChime(); playMinuteTrack(tod, s); }
        } else if (s == 0 && audioChimeIdle()) {
            playMinuteTrack(tod, 0);
        }

        // ---- dance clips: x6 -> x1 ----
        if (showHour) { flushFaces(); return; }
        if (showVideo && s % 10 == 1) {
            showVideo = false;
            toggleColors(tod);
            hideVideo(dir, locked);
            danceShown = false;
            prepareDanceAfterHide(h, locked);
        } else if (!showVideo && s % 10 == 6) {
            showVideo = true;
            videoMode = 1;
            germ = germPending;
            video.start();
            showVideoLayer(dir, !locked);
            danceShown = true;
        }
        flushFaces();
    }

    private boolean audioChimeIdle() { return resumeMusicAt == null; }

    // reveal the video layer with an edge wipe (or instant when not animated/locked show)
    private void showVideoLayer(int dir, boolean animated) {
        fadeDur = 0; fadeTo = 1; fadeFrom = 1; fadeBlackBox = false;
        if (!animated) { videoMask = Anim.still(Anim.full(W, H)); return; }
        float[] from;
        switch (dir) {
            case 0: from = Anim.top(W, H); break;
            case 1: from = Anim.right(W, H); break;
            case 2: from = Anim.bottom(W, H); break;
            default: from = Anim.left(W, H); break;
        }
        videoMask = Anim.wipe(from, Anim.full(W, H));
    }

    // hide the video layer: day = wipe out; locked night = cut to black that fades into the clock (2.8s)
    private void hideVideo(int dir, boolean locked) {
        if (!locked) {
            float[] to;
            switch (dir) {
                case 0: to = Anim.bottom(W, H); break;
                case 1: to = Anim.left(W, H); break;
                case 2: to = Anim.top(W, H); break;
                default: to = Anim.right(W, H); break;
            }
            videoMask = Anim.wipe(Anim.full(W, H), to);
            // (no video.pause() here: prepareDance() has already swapped in the next clip, paused)
            handler.postDelayed(new Runnable() { public void run() {
                if (!showVideo && !showHour) videoMode = 0;
            } }, 320);
        } else {
            // fade the (black) video box into the clock over 2.8s
            videoMask = Anim.still(Anim.full(W, H));
            fadeBlackBox = true;
            fadeStart = System.nanoTime(); fadeDur = 2_800_000_000L; fadeFrom = 1; fadeTo = 0;
            handler.postDelayed(new Runnable() { public void run() {
                if (!showVideo && !showHour) { videoMode = 0; fadeDur = 0; fadeTo = 1; fadeFrom = 1; fadeBlackBox = false; }
            } }, 2850);
        }
    }

    // ---- digits & colours ----

    /** 12-hour display with AM/PM (the user's choice); all clock logic still runs on the 24-hour time. */
    private void updateDigits(Calendar now, boolean glow) {
        prevText = text;
        hour24 = now.get(Calendar.HOUR_OF_DAY);
        int h12 = hour24 % 12 == 0 ? 12 : hour24 % 12;
        ampm = hour24 < 12 ? "AM" : "PM";
        text = String.format(java.util.Locale.US, "%02d%02d%02d",
                h12, now.get(Calendar.MINUTE), now.get(Calendar.SECOND));
        boolean[] changed = new boolean[6];
        boolean any = false;
        for (int i = 0; i < 6; i++) { changed[i] = prevText.charAt(i) != text.charAt(i); any |= changed[i]; }
        lastChanged = changed;
        glowOn = glow && any;
        if (glowOn) glowStart = System.nanoTime();
        facesDirty = true;
        if (miniVisible) regenMini();
    }

    private int primaryColor() { return primaryIsColor ? color1 : WHITE; }
    private int secondaryColor() { return primaryIsColor ? WHITE : color1; }

    private void setColors(int h) {
        int[] c = rules.colors[h % rules.colors.length];
        color1 = 0xFF000000 | (c[0] << 16) | (c[1] << 8) | c[2];
        germColorInt = color1;
        applyColors();
    }

    private void toggleColors(TimeOfDay tod) {
        if (tod == TimeOfDay.day) primaryIsColor = !primaryIsColor; else primaryIsColor = true;
        applyColors();
    }

    private void applyColors() {
        bgColor = secondaryColor();
        primaryC = primaryColor();
        secondaryC = secondaryColor();     // colours live in the shader: no redraw needed
    }

    private boolean[] lastChanged = new boolean[6];
    private boolean facesDirty = true, wasCovered = false;

    /** Redraw the digit stencil unless the video has covered the clock since before this tick. */
    private void flushFaces() {
        boolean covered = showVideo || showHour;
        if (facesDirty && !(covered && wasCovered)) { regenAll(); facesDirty = false; }
        wasCovered = covered;
    }

    private void regenAll() {
        faceGen.render(W, H, text, ampm, lastChanged, glowOn, false, false);
        synchronized (gfx) {
            maskBmp = faceGen.mask; glowBmp = faceGen.glow;
            maskTop = faceGen.top; maskH = faceGen.bandH;
            maskVer++; if (glowBmp != null) glowVer++;
        }
    }

    private void regenMini() {
        boolean reflect = rules.locked.contains(hour24);
        miniGen.render(W, H, text, ampm, lastChanged, false, true, reflect);
        synchronized (gfx) {
            miniBmp = miniGen.mask; miniTop = miniGen.top; miniH = miniGen.bandH; miniVer++;
        }
    }

    // ---- clips ----

    private List<String> listFor(TimeOfDay tod) {
        if (clips == null) return new ArrayList<String>();
        switch (tod) {
            case midnight:
                if (clips.midnight != null && !clips.midnight.isEmpty()) return clips.midnight;
                return !clips.night.isEmpty() ? clips.night : clips.day;
            case night:
                return clips.night.isEmpty() ? clips.day : clips.night;
            default:
                return clips.day;
        }
    }

    /** Swap in the next clip only once the current one has wiped (or faded) away. */
    private void prepareDanceAfterHide(final int hourNow, boolean locked) {
        handler.postDelayed(new Runnable() { public void run() {
            if (running && !showVideo && !showHour) prepareDance(hourNow);
        } }, locked ? 2900 : 380);
    }

    private void prepareDance(int hourNow) {
        TimeOfDay tod = rules.timeOfDay(hourNow);
        List<String> all = listFor(tod);
        if (all.isEmpty()) return;
        List<String> d = deck.get(tod);
        if (d == null || d.isEmpty()) { d = new ArrayList<String>(all); Collections.shuffle(d); deck.put(tod, d); }
        String name = d.remove(0);
        if (name.equals(lastClip) && all.size() > 1) {
            if (d.isEmpty()) {
                d = new ArrayList<String>(all); d.remove(name); Collections.shuffle(d); deck.put(tod, d);
            }
            name = d.remove(0);
        }
        if (forceClip != null) { name = forceClip; forceClip = null; }
        lastClip = name;
        germPending = season == 3 && clips.germ.contains(name);
        video.load(clipPath(name), false, false, null);
    }

    private String clipPath(String name) {
        return new File(media, "uniqlock/season" + season + "/" + name + ".mp4").getAbsolutePath();
    }
    private String soundPath(String name) {
        return new File(media, "uniqlock/sound/" + name + ".mp3").getAbsolutePath();
    }

    // ---- music ----

    private void playMinuteTrack(TimeOfDay tod, double offset) {
        List<String> names = rules.music.get(tod);
        if (names == null || names.isEmpty()) names = rules.music.get(TimeOfDay.day);
        if (names == null || names.isEmpty()) return;
        List<String> pool = new ArrayList<String>(names);
        if (pool.size() > 1 && lastTrack != null) pool.remove(lastTrack);
        String name = pool.get((int) (Math.random() * pool.size()));
        lastTrack = name;
        audio.playMusic(soundPath(name), offset);
    }
}
