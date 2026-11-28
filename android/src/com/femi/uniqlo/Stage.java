package com.femi.uniqlo;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * SHUFFLE PLAY — always on, as in the .saver: rotates through every channel that has media
 * (UNIQLO CALENDAR, UNIQLO WAKE UP, UNIQLOCK SEASON 1-6), a new one every 180 s, never the
 * same twice in a row. WAKE UP moves on when its film ends. Ported from UniqloStage.startShuffle().
 */
public final class Stage implements Films.Listener {
    static final long SEGMENT_MS_DEFAULT = 180_000;
    /** Test hook (am start ... --ei segment SECONDS): shorter shuffle segments. 180 s in normal use. */
    public static long SEGMENT_MS = SEGMENT_MS_DEFAULT;
    static final int CALENDAR = 101, WAKEUP = 102;   // 1..6 = UNIQLOCK seasons

    private final Engine engine;
    private final Films films;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final List<Integer> pool = new ArrayList<Integer>();
    private int current = -1;

    public Stage(Engine engine, Films films) {
        this.engine = engine;
        this.films = films;
        films.setListener(this);
        if (Films.calendarAvailable(MainActivity.MEDIA)) pool.add(CALENDAR);
        if (Films.wakeupAvailable(MainActivity.MEDIA)) pool.add(WAKEUP);
        java.util.Map<Integer, UQData.Season> m = UQData.manifest(MainActivity.MEDIA);
        for (int s = 1; s <= 6; s++) {
            UQData.Season sea = m.get(s);
            if (sea != null && !sea.day.isEmpty()) pool.add(s);
        }
        Log.i(MainActivity.TAG, "shuffle pool " + pool);
    }

    public void startShuffle() { handler.removeCallbacks(next); handler.post(next); }

    /** Play one channel now (test hook: am start ... --ei channel N). Shuffle continues from it. */
    public void play(final int ch) {
        handler.post(new Runnable() { public void run() { switchTo(ch); } });
    }

    public void stop() { handler.removeCallbacksAndMessages(null); films.stop(); engine.halt(); }

    public int current() { return current; }

    private final Runnable next = new Runnable() {
        public void run() {
            if (pool.isEmpty()) return;
            List<Integer> choices = new ArrayList<Integer>(pool);
            if (choices.size() > 1) choices.remove(Integer.valueOf(current));
            switchTo(choices.get(rnd.nextInt(choices.size())));
        }
    };

    private void switchTo(int ch) {
        handler.removeCallbacks(next);
        current = ch;
        Log.i(MainActivity.TAG, "shuffle -> " + name(ch));
        if (ch == CALENDAR) films.startCalendar();
        else if (ch == WAKEUP) films.startWakeup();
        else { films.stop(); engine.startUniqlock(ch); }
        // wake up advances when its film ends (the timer is only a safety net there)
        handler.postDelayed(next, SEGMENT_MS);
    }

    @Override public void wakeupEnded() {
        if (current == WAKEUP) { handler.removeCallbacks(next); handler.post(next); }
    }

    static String name(int ch) {
        return ch == CALENDAR ? "UNIQLO CALENDAR" : ch == WAKEUP ? "UNIQLO WAKE UP" : "UNIQLOCK SEASON " + ch;
    }
}
