package com.femi.uniqlo;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;

/**
 * The kiosk: boots into the UNIQLO screensaver and nothing else.
 *  - the ONE setting: brightness (long-press anywhere -> slider; hides itself after a few seconds)
 *  - audio only through the headphone jack (Audio)
 *  - blocks the status bar / navigation bar edges, ignores BACK, returns to itself if it is ever left
 */
public class MainActivity extends Activity {
    static final String TAG = "UNIQLO";
    static final File MEDIA = new File(Environment.getExternalStorageDirectory(), "uqmedia");

    private GLSurfaceView glView;
    private UQRenderer renderer;
    private Audio audio;
    private KeyguardManager.KeyguardLock keyguardLock;
    private final Handler handler = new Handler();
    private SharedPreferences prefs;
    private LinearLayout brightnessPanel;
    private SeekBar brightnessBar;
    private final View[] blockers = new View[2];
    private boolean kiosk = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("uniqlo", MODE_PRIVATE);
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            keyguardLock = km.newKeyguardLock("uniqlo");
            keyguardLock.disableKeyguard();
        } catch (Exception ignored) {}

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        hideSystemUi();
        applyBrightness(prefs.getInt("brightness", 200), false);

        MediaThread.init(this);
        audio = new Audio(this);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);   // hardware volume buttons -> music
        Net.start(this);
        Typeface font = Typeface.DEFAULT_BOLD;
        try {
            File ttf = new File(MEDIA, "fonts/UniqloBold.ttf");
            if (ttf.exists()) font = Typeface.createFromFile(ttf);
        } catch (Exception ignored) {}

        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        renderer = new UQRenderer();
        // test hooks (adb: am start -n com.femi.uniqlo/.MainActivity --ei channel N --ei offset SECONDS
        //             --es clip NAME --ez selftest true --ez kiosk false)
        Intent in = getIntent();
        int channel = in.getIntExtra("channel", 0);          // 0 = shuffle (default)
        Engine.clockOffsetMs = in.getIntExtra("offset", 0) * 1000L;
        Engine.forceClip = in.getStringExtra("clip");
        kiosk = in.getBooleanExtra("kiosk", true);
        UQRenderer.snap = in.getBooleanExtra("snap", false);
        UQRenderer.hitchLog = in.getBooleanExtra("perflog", false);
        Audio.forceHeadphones = in.getBooleanExtra("audiotest", false);
        int seg = in.getIntExtra("segment", 0);
        Stage.SEGMENT_MS = seg > 0 ? seg * 1000L : Stage.SEGMENT_MS_DEFAULT;
        renderer.config(MEDIA, audio, font, channel);
        renderer.selfTest = in.getBooleanExtra("selftest", false);
        SelfTest.only = in.getStringExtra("only");
        SelfTest.gapMs = in.getIntExtra("gap", 0);
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);   // UQRenderer.kick() asks for frames
        UQRenderer.attach(glView);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(glView);
        root.addView(buildBrightnessPanel(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public void onLongPress(MotionEvent e) { showBrightness(); }
        });
        glView.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) { gd.onTouchEvent(e); return true; }
        });
        if (kiosk) addEdgeBlockers();
    }

    // ---------------- brightness: the one setting ----------------

    private View buildBrightnessPanel() {
        brightnessPanel = new LinearLayout(this);
        brightnessPanel.setOrientation(LinearLayout.VERTICAL);
        brightnessPanel.setBackgroundColor(0xE6FFFFFF);
        int pad = dp(18);
        brightnessPanel.setPadding(pad, pad, pad, pad);
        TextView label = new TextView(this);
        label.setText("BRIGHTNESS");
        label.setTextColor(0xFFE5211E);              // UNIQLO red
        label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        label.setTextSize(16);
        brightnessPanel.addView(label);
        brightnessBar = new SeekBar(this);
        brightnessBar.setMax(255 - 8);
        brightnessBar.setProgress(prefs.getInt("brightness", 200) - 8);
        brightnessBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) { applyBrightness(p + 8, true); scheduleHide(); } }
            public void onStartTrackingTouch(SeekBar s) { handler.removeCallbacks(hidePanel); }
            public void onStopTrackingTouch(SeekBar s) { scheduleHide(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(10);
        brightnessPanel.addView(brightnessBar, lp);
        brightnessPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        int m = dp(120);
        flp.leftMargin = m; flp.rightMargin = m;
        brightnessPanel.setLayoutParams(flp);
        return brightnessPanel;
    }

    private void showBrightness() {
        android.util.Log.i(TAG, "brightness panel open");
        brightnessBar.setProgress(prefs.getInt("brightness", 200) - 8);
        brightnessPanel.setVisibility(View.VISIBLE);
        scheduleHide();
    }
    private final Runnable hidePanel = new Runnable() { public void run() { brightnessPanel.setVisibility(View.GONE); hideSystemUi(); } };
    private void scheduleHide() { handler.removeCallbacks(hidePanel); handler.postDelayed(hidePanel, 4000); }

    private void applyBrightness(int v, boolean save) {
        v = Math.max(8, Math.min(255, v));
        if (save) android.util.Log.i(TAG, "brightness " + v);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = v / 255f;
        getWindow().setAttributes(lp);
        try {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, v);
        } catch (Exception ignored) {}
        if (save) prefs.edit().putInt("brightness", v).apply();
    }

    private int dp(int d) { return Math.round(d * getResources().getDisplayMetrics().density); }

    // ---------------- kiosk ----------------

    /** Invisible touch-eating strips over the status bar (top) and navigation bar (bottom) edges,
     *  so the notification shade / settings / recents can't be pulled out. */
    private void addEdgeBlockers() {
        WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        int[] gravity = {Gravity.TOP, Gravity.BOTTOM};
        for (int i = 0; i < 2; i++) {
            try {
                View v = new View(this);
                v.setOnTouchListener(new View.OnTouchListener() { public boolean onTouch(View x, MotionEvent e) { return true; } });
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT, dp(36),
                        WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSPARENT);
                lp.gravity = gravity[i];
                wm.addView(v, lp);
                blockers[i] = v;
            } catch (Exception e) { android.util.Log.w(TAG, "edge blocker: " + e); }
        }
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private boolean focused = true, resumed = false;

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        focused = has;
        if (has) { hideSystemUi(); handler.removeCallbacks(collapseLoop); }
        else if (kiosk) { collapseTicks = 0; handler.post(collapseLoop); }
    }

    // Fire OS opens its quick-settings shade from a system edge gesture that an overlay can't stop,
    // so whenever the shade takes focus we close it again at once (and keep closing it while it tries).
    private int collapseTicks = 0;
    private final Runnable collapseLoop = new Runnable() {
        public void run() {
            if (focused || !kiosk) return;
            collapseShade();
            if (++collapseTicks < 40) handler.postDelayed(this, 150);
        }
    };

    private void collapseShade() {
        try { sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (Exception ignored) {}
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("collapsePanels").invoke(sb);
        } catch (Exception e) {
            try { Object sb = getSystemService("statusbar");
                  Class.forName("android.app.StatusBarManager").getMethod("collapse").invoke(sb); } catch (Exception ignored) {}
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(comeBack);
        if (glView != null) glView.onResume();
        hideSystemUi();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        if (glView != null) glView.onPause();
        // if anything ever pulls the kiosk to the background, come straight back (and keep trying:
        // after a Home press Android holds background launches for ~5 s)
        if (kiosk && !isFinishing()) { comeBackTries = 0; handler.postDelayed(comeBack, 800); }
    }

    private int comeBackTries = 0;
    private final Runnable comeBack = new Runnable() {
        public void run() {
            if (resumed || isFinishing()) return;
            android.util.Log.i(TAG, "kiosk: returning to the front (" + comeBackTries + ")");
            collapseShade();
            try {
                ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).moveTaskToFront(getTaskId(), 0);
            } catch (Exception e) { android.util.Log.w(TAG, "moveTaskToFront: " + e); }
            Intent i = new Intent(MainActivity.this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            try { startActivity(i); } catch (Exception ignored) {}
            if (++comeBackTries < 120) handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (renderer != null && renderer.getStage() != null) renderer.getStage().stop();
        if (audio != null) audio.release();
        WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        for (View v : blockers) if (v != null) try { wm.removeView(v); } catch (Exception ignored) {}
    }

    @Override public void onBackPressed() { /* kiosk: ignore */ }
}
