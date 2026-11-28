package com.femi.uniqlo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * Every MediaPlayer call runs here, never on the main thread: Fire OS's mediaserver can hang inside a
 * player call, and on the main thread that would freeze the kiosk behind an "app not responding" dialog.
 * A watchdog restarts the app if a media call is stuck for 10 s — the process dying is what frees the
 * stuck player in mediaserver.
 */
public final class MediaThread {
    private static HandlerThread thread;
    private static Handler handler;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile long busySince = 0;   // uptime when the running task started, 0 = idle
    private static Context app;
    private static final long STUCK_MS = 10_000;

    public static synchronized void init(Context c) {
        if (thread != null) return;
        app = c.getApplicationContext();
        thread = new HandlerThread("uq-media");
        thread.start();
        handler = new Handler(thread.getLooper());
        main.postDelayed(watchdog, 2000);
    }

    /** Run r on the media thread (callbacks of players created there are delivered there too). */
    public static void post(final Runnable r) {
        if (handler == null) { r.run(); return; }
        handler.post(new Runnable() { public void run() {
            busySince = SystemClock.uptimeMillis();
            try { r.run(); } catch (Throwable t) { Log.w(MainActivity.TAG, "media task: " + t); }
            finally { busySince = 0; }
        } });
    }

    public static void onMain(Runnable r) { main.post(r); }

    private static final Runnable watchdog = new Runnable() {
        public void run() {
            long b = busySince;
            if (b != 0 && SystemClock.uptimeMillis() - b > STUCK_MS) {
                Log.e(MainActivity.TAG, "media thread stuck " + (SystemClock.uptimeMillis() - b) + " ms - restarting");
                restartApp();
                return;
            }
            main.postDelayed(this, 2000);
        }
    };

    /** Relaunch the kiosk in 1.5 s and end this process (frees any player mediaserver is stuck on). */
    public static void restartApp() {
        try {
            Intent i = new Intent(app, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            PendingIntent pi = PendingIntent.getActivity(app, 7, i, PendingIntent.FLAG_CANCEL_CURRENT);
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            am.set(AlarmManager.RTC, System.currentTimeMillis() + 1500, pi);
        } catch (Exception e) { Log.e(MainActivity.TAG, "restart", e); }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private MediaThread() {}
}
