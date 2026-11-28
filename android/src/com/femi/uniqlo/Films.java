package com.femi.uniqlo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * UNIQLO CALENDAR and UNIQLO WAKE UP — ported from UniqloStage.swift (film playlists, music,
 * captions, the calendar side panel and the wake-up clock). Clocks shown 12-hour with AM/PM.
 */
public final class Films {
    public interface Listener { void wakeupEnded(); }

    // from the original calendar/contents.xml
    private static final String[][] CALENDAR = {
        {"001_sep2009_hikari_pro_kobe_tetsujin_project_kobe_hyogo", "(C)HIKARI PRO / KOBE TETSUJIN PROJECT / KOBE, HYOGO"},
        {"002_mar2010_tsuetate_onsen_oguni_kumamoto", "TSUETATE ONSEN / OGUNI, KUMAMOTO"},
        {"005_july2009_hirakata_park_hirakata_osaka", "HIRAKATA PARK / HIRAKATA, OSAKA"},
        {"011_oct2010_hitotsubashi_university_kunitachi_tokyo", "HITOTSUBASHI UNIVERSITY / KUNITACHI, TOKYO"},
        {"012_oct2010_giant_beetle_robot_show_in_39th_kusushi_festival_shimotsuke_tochigi", "GIANT BEETLE ROBOT SHOW IN 39TH KUSUSHI FESTIVAL / SHIMOTSUKE, TOCHIGI"},
        {"015_april2009_shizuokamatsuri_shizuoka", "SHIZUOKA MATSURI / SHIZUOKA"},
        {"016_april2009_kyotostation_kyoto", "KYOTO STATION / KYOTO"},
        {"028_dec2010_tsuchiyu_onsen_sagamiyaryokan_fukushima", "TSUCHIYU ONSEN, SAGAMIYARYOKAN / FUKUSHIMA"},
        {"042_apr2010_rakutenchi_amusement_park_beppu_oita", "RAKUTENCHI / BEPPU, OITA"},
        {"063_sep2010_kawagoe_high_school_saitama", "KAWAGOE HIGH SCHOOL / KAWAGOE, SAITAMA"},
    };
    // from the original wakeup/contents.xml
    private static final String[][] WAKEUP = {
        {"yu-002", "sunny", "SUNNY"}, {"yu-004", "partlycloudy", "PARTLY CLOUDY"}, {"yu-007", "rainy", "RAINY"},
    };
    // music menu names from the original calendar/main.swf
    private static final String[][] MUSIC = {
        {"SPRING (VOL.01)", "bgm_21"}, {"SUMMER (VOL.02)", "bgm_vol2_all_64kbps"},
        {"FALL (VOL.03)", "bgm_vol3_all_64kbps"}, {"WINTER (VOL.04)", "bgm_vol4_all_64kbps"},
        {"SPRING (VOL.05)", "bgm_vol5_all_64kbps"}, {"SUMMER (VOL.06)", "bgm_vol6_all_64kbps"},
        {"FALL (VOL.07)", "bgm_vol7_all_64kbps"}, {"WINTER (VOL.08)", "bgm_vol8_all_64kbps"},
    };
    // calendar side-panel colour per month
    private static final float[][] MONTH = {
        {0.47f,0.62f,0.78f},{0.80f,0.55f,0.62f},{0.56f,0.72f,0.45f},{0.91f,0.64f,0.36f},
        {0.42f,0.70f,0.55f},{0.40f,0.62f,0.75f},{0.25f,0.60f,0.80f},{0.95f,0.60f,0.20f},
        {0.75f,0.55f,0.35f},{0.80f,0.42f,0.28f},{0.58f,0.45f,0.38f},{0.75f,0.25f,0.25f}};

    private final Engine engine;
    private final VideoTexture video;
    private final Audio audio;
    private final File media;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface black = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Listener listener;
    private int channel = 0;          // 0 none, 1 calendar, 2 wakeup
    private int gen = 0;
    private final List<String[]> calendarQueue = new ArrayList<String[]>();
    private final List<Integer> musicQueue = new ArrayList<Integer>();
    private int loopsLeft = 0;
    private String caption = "", nowPlaying = "";
    private Bitmap bmp;
    private Canvas cv;

    public Films(Engine engine, VideoTexture video, Audio audio, File media) {
        this.engine = engine; this.video = video; this.audio = audio; this.media = media;
    }
    public void setListener(Listener l) { listener = l; }

    public static boolean calendarAvailable(File media) {
        for (String[] m : CALENDAR) if (new File(media, "calendar/" + m[0] + ".mp4").exists()) return true;
        return false;
    }
    public static boolean wakeupAvailable(File media) {
        for (String[] w : WAKEUP) if (new File(media, "wakeup/" + w[0] + ".mp4").exists()) return true;
        return false;
    }

    // ---- lifecycle ----

    public void startCalendar() {
        begin(1);
        calendarQueue.clear();
        float pw = panelWidth();
        engine.filmRect = new float[]{0, 0, engine.width() - pw, engine.height()};
        nextCalendarMovie();
        startMusic();
    }

    public void startWakeup() {
        begin(2);
        engine.filmRect = new float[]{0, 0, engine.width(), engine.height()};
        List<String[]> have = new ArrayList<String[]>();
        for (String[] w : WAKEUP) if (new File(media, "wakeup/" + w[0] + ".mp4").exists()) have.add(w);
        if (have.isEmpty()) { if (listener != null) listener.wakeupEnded(); return; }
        // the real current weather (Net) picks the film + jingle; random like the original when offline
        String[] w = have.get(rnd.nextInt(have.size()));
        String jingle = w[1], label = w[2];
        Net.Weather live = Net.weather;
        if (live != Net.Weather.unknown) {
            String film = live == Net.Weather.sunny ? "sunny" : live == Net.Weather.rainy ? "rainy" : "partlycloudy";
            for (String[] x : have) if (x[1].equals(film)) w = x;
            jingle = live.name();   // sunny / partlycloudy / cloudy / rainy (weather/cloudy.mp3 has no film of its own)
            label = live == Net.Weather.partlycloudy ? "PARTLY CLOUDY" : live.name().toUpperCase(Locale.US);
        }
        loopsLeft = 1;
        caption = "TODAY'S WEATHER: " + label;
        nowPlaying = "UNIQLO WAKE UP";
        audio.stopMusic();
        audio.playChime(new File(media, "weather/" + jingle + ".mp3").getAbsolutePath());
        show(new File(media, "wakeup/" + w[0] + ".mp4").getAbsolutePath());
    }

    private void begin(int ch) {
        stop();
        engine.halt();
        channel = ch;
        gen++;
        engine.kind = 1;
        engine.blackFrom = 1; engine.blackTo = 1; engine.blackDur = 0;   // start black, fade in with the first film
        handler.post(overlayTick);
    }

    public void stop() {
        channel = 0;
        lastChannelDrawn = 0;
        gen++;
        handler.removeCallbacksAndMessages(null);
        video.stop();
        audio.stopAll();
    }

    // ---- playback ----

    private void show(final String path) {
        final int g = gen;
        engine.fadeBlack(engine.blackAlpha(System.nanoTime()), 1, 350);
        UQRenderer.kick();
        handler.postDelayed(new Runnable() { public void run() {
            if (g != gen) return;
            video.load(path, false, true, new Runnable() { public void run() { if (g == gen) movieEnded(); } });
            engine.fadeBlack(1, 0, 600);
            UQRenderer.kick();
            redrawOverlay();
        } }, 350);
    }

    private void movieEnded() {
        loopsLeft--;
        if (loopsLeft > 0) { video.seekToStart(); video.start(); return; }
        if (channel == 1) nextCalendarMovie();
        else if (channel == 2 && listener != null) listener.wakeupEnded();
    }

    private void nextCalendarMovie() {
        if (calendarQueue.isEmpty()) {
            for (String[] m : CALENDAR) if (new File(media, "calendar/" + m[0] + ".mp4").exists()) calendarQueue.add(m);
            Collections.shuffle(calendarQueue);
            if (calendarQueue.isEmpty()) return;
        }
        String[] m = calendarQueue.remove(0);
        String pre = m[0].substring(0, 3);
        loopsLeft = (pre.equals("002") || pre.equals("005") || pre.equals("012") || pre.equals("063")) ? 2 : 3;
        caption = m[1];
        show(new File(media, "calendar/" + m[0] + ".mp4").getAbsolutePath());
    }

    private void startMusic() { musicQueue.clear(); nextMusic(); }

    private void nextMusic() {
        if (channel != 1) return;
        if (musicQueue.isEmpty()) {
            for (int i = 0; i < MUSIC.length; i++) musicQueue.add(i);
            Collections.shuffle(musicQueue);
        }
        int i = musicQueue.remove(0);
        nowPlaying = MUSIC[i][0];
        final int g = gen;
        audio.playMusic(new File(media, "bgm/" + MUSIC[i][1] + ".mp3").getAbsolutePath(), 0,
                new Runnable() { public void run() { if (g == gen) nextMusic(); } });
        redrawOverlay();
    }

    // ---- overlay (redrawn every second for the clocks) ----

    private final Runnable overlayTick = new Runnable() {
        public void run() {
            if (channel == 0) return;
            redrawOverlay();
            handler.postDelayed(this, 1000 - (System.currentTimeMillis() % 1000) + 5);
        }
    };

    private float panelWidth() {
        float W = engine.width(), H = engine.height();
        return Math.max(150, Math.min(W * 0.24f, H * 0.32f));
    }

    // redraw only when what's shown changes (the clocks are minute-precision), and tell the renderer
    // which part changed so it uploads just that (a full-screen upload every second stutters the film)
    private String lastPanelKey = "", lastCaptionKey = "", lastWakeKey = "";
    private int lastChannelDrawn = 0;

    private void redrawOverlay() {
        int W = engine.width(), H = engine.height();
        boolean fresh = false;
        if (bmp == null || bmp.getWidth() != W || bmp.getHeight() != H) {
            bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            cv = new Canvas(bmp);
            fresh = true;
        }
        Date now = new Date();
        String minute = time12(now) + new SimpleDateFormat("yyyyMMdd", Locale.US).format(now);
        String panelKey = minute + "|" + place();
        String captionKey = caption + "|" + nowPlaying;
        String wakeKey = minute + "|" + caption;
        if (channel != lastChannelDrawn) fresh = true;
        int[] dirty = null;   // null = whole overlay
        if (!fresh) {
            if (channel == 1) {
                boolean p = !panelKey.equals(lastPanelKey), c = !captionKey.equals(lastCaptionKey);
                if (!p && !c) return;
                float pw = panelWidth();
                if (p && c) dirty = null;
                else if (p) dirty = new int[]{(int) (W - pw), 0, (int) Math.ceil(pw), H};
                else { int band = (int) Math.ceil(Math.max(7, H * 0.0125f) * 6); dirty = new int[]{0, H - band, (int) (W - pw), band}; }
            } else if (channel == 2) {
                if (wakeKey.equals(lastWakeKey)) return;
                int band = (int) Math.ceil(H * (0.045f + 0.03f + 0.16f * 1.35f)) + 8;
                dirty = new int[]{0, H - band, W, band};
            }
        }
        lastPanelKey = panelKey; lastCaptionKey = captionKey; lastWakeKey = wakeKey; lastChannelDrawn = channel;
        synchronized (engine.gfx) {
            engine.overlayDirty = dirty;
            cv.drawColor(0, PorterDuff.Mode.CLEAR);
            if (channel == 1) {
                float pw = panelWidth();
                drawCalendarOverlay(W - pw, H);
                cv.save(); cv.translate(W - pw, 0); drawPanel(pw, H); cv.restore();
            } else if (channel == 2) {
                drawWakeupOverlay(W, H);
            }
            engine.overlayBmp = bmp;
            engine.overlayVer++;
            UQRenderer.kick();
        }
    }

    // text helpers -----------------------------------------------------------------

    private float kernWidth(String s, float size, float kern) {
        if (s.isEmpty()) return 0;
        return p.measureText(s) + size * kern * (s.length() - 1);
    }

    /** Draw with letter-spacing (Paint.setLetterSpacing needs API 21). baseline-positioned. */
    private void drawKern(String s, float x, float baseline, float size, float kern) {
        float adv = size * kern;
        for (int i = 0; i < s.length(); i++) {
            String c = s.substring(i, i + 1);
            cv.drawText(c, x, baseline, p);
            x += p.measureText(c) + adv;
        }
    }

    private void setFont(float size, boolean blk, int color, boolean shadow) {
        p.setTypeface(blk ? black : bold);
        p.setTextSize(size);
        p.setColor(color);
        if (shadow) p.setShadowLayer(3, 0, 0, 0x80000000); else p.clearShadowLayer();
    }

    /** Cocoa (y-up, non-flipped) drawText: p.y is the bottom of the text line. */
    private void drawUp(String s, float size, int color, float x, float yUp, float viewH, float kern,
                        boolean blk, int align, float width, boolean shadow) {
        setFont(size, blk, color, shadow);
        float tw = kernWidth(s, size, kern);
        if (align == 1) x = x + (width - tw) / 2;
        if (align == 2) x = x + width - tw;
        float baseline = viewH - yUp - p.descent();
        drawKern(s, x, baseline, size, kern);
    }

    /** Flipped (y-down) drawText: y is the top of the text line. */
    private void drawDown(String s, float size, int color, float x, float yTop, float kern) {
        setFont(size, false, color, false);
        drawKern(s, x, yTop - p.ascent(), size, kern);
    }

    // CALENDAR ---------------------------------------------------------------------

    private void drawCalendarOverlay(float w, float h) {
        float s = Math.max(7, h * 0.0125f);
        drawUp(caption, s, Color.WHITE, s * 1.6f, s * 1.6f, h, 0.08f, false, 0, 0, true);
        drawUp("MUSIC INFO  " + nowPlaying, s, Color.WHITE, w * 0.4f, s * 1.6f, h, 0.08f, false, 2, w * 0.6f - s * 1.6f, true);
    }

    private static String place() {
        if (Net.city != null) return Net.city;      // real location over WiFi
        String id = TimeZone.getDefault().getID();
        String city = id.contains("/") ? id.substring(id.lastIndexOf('/') + 1) : id;
        return city.replace('_', ' ').toUpperCase(Locale.US);
    }

    private static String time12(Date d) {
        return new SimpleDateFormat("h:mm a", Locale.US).format(d).toUpperCase(Locale.US);
    }

    private void drawPanel(float w, float h) {
        Calendar cal = Calendar.getInstance();
        Date now = cal.getTime();
        float[] mc = MONTH[cal.get(Calendar.MONTH)];
        Paint fill = new Paint();
        fill.setColor(Color.rgb(Math.round(mc[0] * 255), Math.round(mc[1] * 255), Math.round(mc[2] * 255)));
        cv.drawRect(0, 0, w, h, fill);   // (drawColor would ignore the panel translate and fill the whole screen)
        Paint line = new Paint(); line.setColor(0xBFFFFFFF);
        float topH = h * 0.29f, weatherH = h * 0.205f, bottomH = Math.max(18, h * 0.047f);
        float rowH = (h - topH - weatherH - bottomH) / 3;
        Locale us = Locale.US;
        String month = new SimpleDateFormat("MMMM", us).format(now).toUpperCase(us);
        String weekday = new SimpleDateFormat("EEEE", us).format(now).toUpperCase(us);
        String day = new SimpleDateFormat("d", us).format(now);

        float k = Math.min(w / 246f, h / 808f);
        centered(month, 22 * k, topH * 0.08f, w, 0.04f);
        centered(day, 96 * k, topH * 0.17f, w, -0.02f);
        centered(weekday, 24 * k, topH * 0.64f, w, 0.04f);
        centered(place(), 9 * k, topH * 0.86f, w, 0.1f);

        cv.drawRect(0, 0, 1, h, line);
        cv.drawRect(0, topH, w, topH + 1, line);
        centered(time12(now), 40 * k, topH + weatherH * 0.3f, w, 0.02f);   // weather block -> live clock
        float y0 = topH + weatherH;
        cv.drawRect(0, y0, w, y0 + 1, line);

        String[] labels = {"LINEUP", "SHUFFLE PLAY", "LOCATIONS", "ALL SEASONS", "WAKE UP", "SOUND ON"};
        float fs = 11.5f * k;
        for (int i = 0; i < labels.length; i++) {
            int col = i % 2, row = i / 2;
            float rx = col * w / 2, ry = y0 + row * rowH;
            String label = labels[i];
            String[] lines = label.length() > 10 ? label.split(" ", 2) : new String[]{label};
            for (int j = 0; j < lines.length; j++)
                drawDown(lines[j], fs, Color.WHITE, rx + 12 * k, ry + 14 * k + j * fs * 1.25f, 0.04f);
            if (row > 0 && col == 0) cv.drawRect(0, ry, w, ry + 1, line);
        }
        cv.drawRect(w / 2, y0, w / 2 + 1, y0 + rowH * 3, line);
        cv.drawRect(0, h - bottomH, w, h - bottomH + 1, line);
        drawDown("UNIQLO.COM", 9 * k, Color.WHITE, 12 * k, h - bottomH + (bottomH - 11 * k) / 2, 0.08f);
    }

    private void centered(String s, float size, float yTop, float w, float kern) {
        setFont(size, false, Color.WHITE, false);
        float tw = kernWidth(s, size, kern);
        drawKern(s, (w - tw) / 2, yTop - p.ascent(), size, kern);
    }

    // WAKE UP ----------------------------------------------------------------------

    private void drawWakeupOverlay(float w, float h) {
        Date now = new Date();
        float m = h * 0.045f;
        drawUp("UNIQLO WAKE UP", h * 0.022f, Color.WHITE, w - m - 300, h - m - h * 0.03f, h, 0.15f, false, 2, 300, true);
        // big clock, 12-hour with a small AM/PM after it
        String hm = new SimpleDateFormat("h:mm", Locale.US).format(now);
        String ap = new SimpleDateFormat("a", Locale.US).format(now).toUpperCase(Locale.US);
        float big = h * 0.16f;
        drawUp(hm, big, Color.WHITE, m, m + h * 0.03f, h, 0.02f, true, 0, 0, true);
        setFont(big, true, Color.WHITE, true);
        float hmW = kernWidth(hm, big, 0.02f);
        drawUp(ap, big * 0.3f, Color.WHITE, m + hmW + big * 0.08f, m + h * 0.03f, h, 0.05f, true, 0, 0, true);
        String date = new SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).format(now).toUpperCase(Locale.US);
        drawUp(date, h * 0.026f, Color.WHITE, m, m, h, 0.1f, false, 0, 0, true);
        drawUp(caption, h * 0.018f, Color.WHITE, w * 0.4f, m, h, 0.08f, false, 2, w * 0.6f - m, true);
    }
}
