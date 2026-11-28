package com.femi.uniqlo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Location + weather over WiFi (plain HTTP — KitKat's TLS can't reach many modern HTTPS hosts).
 *  - location / timezone: ip-api.com (no key)
 *  - current weather:      api.open-meteo.com (no key)
 * Refreshed on start, whenever WiFi connects, and every 20 minutes. The system clock itself is kept
 * right by Android's network time (auto_time) once WiFi is up.
 */
public final class Net {
    public enum Weather { unknown, sunny, partlycloudy, cloudy, rainy }

    public static volatile String city = null;           // e.g. "OSAKA"
    public static volatile Weather weather = Weather.unknown;
    public static volatile long updatedAt = 0;

    private static final long REFRESH_MS = 20 * 60 * 1000;
    private static Thread worker;
    private static volatile boolean kick = false;

    public static void start(final Context ctx) {
        if (worker != null) return;
        ctx.getApplicationContext().registerReceiver(new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) { if (online(c)) wake(); }
        }, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        worker = new Thread(new Runnable() { public void run() { loop(ctx.getApplicationContext()); } }, "uq-net");
        worker.setDaemon(true);
        worker.start();
    }

    private static void wake() { kick = true; if (worker != null) worker.interrupt(); }

    static boolean online(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    private static void loop(Context c) {
        while (true) {
            kick = false;
            if (online(c)) {
                try { refresh(); } catch (Exception e) { Log.w(MainActivity.TAG, "net refresh: " + e); }
            }
            try { Thread.sleep(updatedAt > 0 ? REFRESH_MS : 60_000); } catch (InterruptedException ignored) {}
        }
    }

    private static void refresh() throws Exception {
        JSONObject loc = new JSONObject(get("http://ip-api.com/json/?fields=status,city,lat,lon,timezone"));
        if (!"success".equals(loc.optString("status"))) return;
        String c = loc.optString("city", "");
        if (!c.isEmpty()) city = c.toUpperCase(Locale.US);
        String tz = loc.optString("timezone", "");
        if (!tz.isEmpty() && !tz.equals(TimeZone.getDefault().getID())) {
            // the app's clocks follow the real local timezone even on a WiFi-only tablet (no NITZ)
            TimeZone.setDefault(TimeZone.getTimeZone(tz));
        }
        double lat = loc.optDouble("lat"), lon = loc.optDouble("lon");
        JSONObject w = new JSONObject(get(String.format(Locale.US,
                "http://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current_weather=true", lat, lon)));
        int code = w.getJSONObject("current_weather").optInt("weathercode", -1);
        weather = fromWmo(code);
        updatedAt = System.currentTimeMillis();
        Log.i(MainActivity.TAG, "net: " + city + " tz=" + tz + " wmo=" + code + " -> " + weather);
    }

    /** WMO weather code -> the original's weather films/jingles. */
    static Weather fromWmo(int code) {
        if (code < 0) return Weather.unknown;
        if (code <= 1) return Weather.sunny;            // clear, mainly clear
        if (code == 2) return Weather.partlycloudy;
        if (code == 3 || code == 45 || code == 48) return Weather.cloudy;   // overcast, fog
        return Weather.rainy;                            // drizzle, rain, snow, showers, thunder
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(10_000);
        h.setRequestProperty("User-Agent", "uniqlo-kiosk");
        try {
            InputStream in = h.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } finally { h.disconnect(); }
    }

    private Net() {}
}
