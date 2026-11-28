package com.femi.uniqlo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;

/**
 * Music + hour chimes + weather jingles, on the music stream: the tablet's volume buttons set the level.
 * Android routes it — the speaker when nothing is plugged in, and ONLY the headphones (speaker off) while
 * a wired headset is in; pulling the headphones out goes back to the speaker. All player calls run on
 * MediaThread (never the main thread).
 */
public final class Audio {
    private final Context ctx;
    private final AudioManager am;
    private volatile boolean headphones;
    private final float volume = 0.8f;   // the original's default level; the hardware volume buttons set the rest

    // media thread only
    private MediaPlayer music, chime;
    private int musicGen = 0, chimeGen = 0;

    private final BroadcastReceiver headsetRx = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) {
                headphones = false;   // headphones pulled out: keep playing, now on the speaker
            } else {
                int state = i.getIntExtra("state", -1);
                headphones = state >= 0 ? state == 1 : am.isWiredHeadsetOn();
            }
            Log.i(MainActivity.TAG, "headphones " + (headphones ? "in" : "out"));
            MediaThread.post(new Runnable() { public void run() { apply(); } });
        }
    };

    public Audio(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        headphones = am.isWiredHeadsetOn();
        IntentFilter f = new IntentFilter(Intent.ACTION_HEADSET_PLUG);
        f.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        ctx.registerReceiver(headsetRx, f);
    }

    public boolean headphonesIn() { return headphones; }
    /** Test hook only (am start ... --ez audiotest true): behave as if headphones were plugged in. */
    public static volatile boolean forceHeadphones = false;
    private float gain() { return volume; }   // speaker or headphones: Android picks the route

    private void apply() {
        float g = gain();
        if (music != null) try { music.setVolume(g, g); } catch (Exception ignored) {}
        if (chime != null) try { chime.setVolume(g, g); } catch (Exception ignored) {}
    }

    /** Play a 60-second minute track from `offset` seconds in. */
    public void playMusic(String path, double offset) { playMusic(path, offset, null); }

    /** Play a track from `offset`; onDone runs on the main thread when it ends (or fails). */
    public void playMusic(final String path, final double offset, final Runnable onDone) {
        MediaThread.post(new Runnable() { public void run() {
            closeMusic();
            final int g = ++musicGen;
            final MediaPlayer m = make(path);
            if (m == null) { if (onDone != null) MediaThread.onMain(onDone); return; }
            music = m;
            final int seekMs = (int) Math.max(0, offset * 1000);
            m.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer p) { if (g == musicGen && onDone != null) MediaThread.onMain(onDone); }
            });
            m.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer p, int what, int extra) {
                    Log.w(MainActivity.TAG, "music error " + what + "/" + extra);
                    if (g == musicGen && onDone != null) MediaThread.onMain(onDone);   // move on, never go silent
                    return true;
                }
            });
            m.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer p) {
                    if (g != musicGen) return;
                    try { if (seekMs > 0) p.seekTo(seekMs); float v = gain(); p.setVolume(v, v); p.start(); } catch (Exception ignored) {}
                }
            });
            try { m.prepareAsync(); } catch (Exception e) { Log.e(MainActivity.TAG, "music", e); }
        } });
    }

    /** An hour chime / weather jingle; the minute music pauses under it. */
    public void playChime(final String path) {
        MediaThread.post(new Runnable() { public void run() {
            if (music != null) try { music.setVolume(0, 0); if (music.isPlaying()) music.pause(); } catch (Exception ignored) {}
            closeChime();
            final int g = ++chimeGen;
            final MediaPlayer m = make(path);
            if (m == null) return;
            chime = m;
            m.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer p, int what, int extra) { Log.w(MainActivity.TAG, "chime error " + what); return true; }
            });
            m.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer p) {
                    if (g != chimeGen) return;
                    try { float v = gain(); p.setVolume(v, v); p.start(); } catch (Exception ignored) {}
                }
            });
            try { m.prepareAsync(); } catch (Exception e) { Log.e(MainActivity.TAG, "chime", e); }
        } });
    }

    private MediaPlayer make(String path) {
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioStreamType(AudioManager.STREAM_MUSIC);
            m.setDataSource(path);
            return m;
        } catch (Exception e) { Log.e(MainActivity.TAG, "audio open " + path, e); return null; }
    }

    private void closeMusic() {
        musicGen++;
        MediaPlayer p = music; music = null;
        if (p != null) try { p.setOnCompletionListener(null); p.setOnErrorListener(null); p.reset(); p.release(); } catch (Exception ignored) {}
    }
    private void closeChime() {
        chimeGen++;
        MediaPlayer p = chime; chime = null;
        if (p != null) try { p.setOnErrorListener(null); p.reset(); p.release(); } catch (Exception ignored) {}
    }

    public void stopMusic() { MediaThread.post(new Runnable() { public void run() { closeMusic(); } }); }
    public void stopChime() { MediaThread.post(new Runnable() { public void run() { closeChime(); } }); }
    public void stopAll() { MediaThread.post(new Runnable() { public void run() { closeMusic(); closeChime(); } }); }

    public void release() {
        stopAll();
        try { ctx.unregisterReceiver(headsetRx); } catch (Exception ignored) {}
    }
}
