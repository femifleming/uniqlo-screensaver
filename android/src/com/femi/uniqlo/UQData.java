package com.femi.uniqlo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Season rules, colours and the UNIQLOCK manifest — ported from Uniqlock.swift / UniqloStage.swift. */
public final class UQData {

    public enum TimeOfDay { day, night, midnight }

    /** Hours [start,end) wrapping past midnight. */
    static Set<Integer> hours(int start, int end) {
        Set<Integer> s = new HashSet<Integer>();
        if (start < end) { for (int h = start; h < end; h++) s.add(h); }
        else { for (int h = 0; h < 24; h++) s.add(h); for (int h = end; h < start; h++) s.remove(h); }
        return s;
    }

    public static final class SeasonRules {
        public Set<Integer> night = new HashSet<Integer>(), midnight = new HashSet<Integer>(),
                locked = new HashSet<Integer>(), glow = new HashSet<Integer>();
        public int hourStart = 0, hourEnd = 30;
        public Map<TimeOfDay, List<String>> music = new HashMap<TimeOfDay, List<String>>();
        public Map<TimeOfDay, String> hourMusic = new HashMap<TimeOfDay, String>();
        public int[][] colors;

        public TimeOfDay timeOfDay(int h) {
            return midnight.contains(h) ? TimeOfDay.midnight : night.contains(h) ? TimeOfDay.night : TimeOfDay.day;
        }
    }

    private static String[] minuteTracks() {
        String[] t = new String[14];
        for (int i = 0; i <= 13; i++) t[i] = "sound" + i;
        return t;
    }
    private static final String[] MINUTE = minuteTracks();
    private static final String NIGHT_S2 = "soundMidNight";
    private static final String[] NIGHT_S4 = { "soundNight2", "soundNight3", "soundNight4" };
    private static final String NIGHT_S5 = "soundNight5";

    private static List<String> list(String... a) { return new ArrayList<String>(Arrays.asList(a)); }
    private static List<String> slice(String[] a, int from, int to) {
        List<String> r = new ArrayList<String>();
        for (int i = from; i < to; i++) r.add(a[i]);
        return r;
    }

    static final int[][] COLORS12 = {
        {125,0,34},{23,23,156},{190,27,190},{19,206,164},{129,81,28},{42,126,0},{82,207,226},{255,153,0},
        {107,0,189},{255,90,0},{146,6,131},{153,216,19},{228,0,127},{255,187,0},{0,115,109},{0,160,233},{241,145,73},{138,128,0},
        {238,120,212},{127,229,107},{96,35,61},{29,69,162},{106,57,5},{231,63,178} };
    static final int[][] COLORS3 = {
        {0,56,127},{66,33,6},{62,0,127},{127,87,0},{0,223,34},{191,54,0},{148,213,241},{135,191,0},
        {240,127,255},{67,127,0},{229,97,7},{251,176,59},{168,0,104},{0,157,136},{255,220,0},{223,0,136},{38,63,0},{255,182,220},
        {105,0,65},{0,149,255},{214,196,22},{0,211,223},{207,235,0},{119,32,199} };
    static final int[][] COLORS456 = {
        {0,56,104},{26,42,51},{168,0,104},{237,50,88},{93,8,117},{35,98,146},{148,213,241},{111,235,197},
        {135,191,0},{67,127,0},{241,90,36},{234,60,239},{0,223,34},{0,157,136},{255,220,0},{223,0,136},{0,211,223},{255,182,220},
        {207,235,0},{0,149,255},{214,196,22},{105,0,65},{38,63,0},{83,38,68} };

    private static final Map<Integer, SeasonRules> RULES = buildRules();

    public static SeasonRules rules(int season) {
        SeasonRules r = RULES.get(season);
        return r != null ? r : RULES.get(1);
    }

    private static Map<Integer, SeasonRules> buildRules() {
        Map<Integer, SeasonRules> m = new HashMap<Integer, SeasonRules>();

        SeasonRules s1 = new SeasonRules();
        s1.colors = COLORS12;
        s1.music.put(TimeOfDay.day, slice(MINUTE, 0, 3));
        m.put(1, s1);

        int[][] c2 = new int[24][];
        for (int i = 0; i < 24; i++) c2[i] = COLORS12[i];
        int[] tmp = c2[2]; c2[2] = c2[20]; c2[20] = tmp;   // swap 2:00 and 20:00
        SeasonRules s2 = new SeasonRules();
        s2.colors = c2;
        s2.night = hours(0, 3); s2.locked = hours(0, 3); s2.glow = hours(0, 3);
        s2.music.put(TimeOfDay.day, slice(MINUTE, 0, 5));
        s2.music.put(TimeOfDay.night, list(NIGHT_S2));
        s2.hourMusic.put(TimeOfDay.day, "soundHourDay3");
        m.put(2, s2);

        SeasonRules s3 = new SeasonRules();
        s3.colors = COLORS3;
        s3.night = hours(0, 1); s3.locked = hours(0, 1); s3.glow = hours(0, 3);
        s3.hourStart = 55; s3.hourEnd = 10;
        s3.music.put(TimeOfDay.day, slice(MINUTE, 0, 8));
        s3.music.put(TimeOfDay.night, list(NIGHT_S2));
        m.put(3, s3);

        SeasonRules s4 = new SeasonRules();
        s4.colors = COLORS456;
        s4.night = hours(0, 6); s4.locked = hours(0, 6); s4.glow = hours(0, 6);
        s4.music.put(TimeOfDay.day, slice(MINUTE, 0, 8));
        List<String> n4 = list(NIGHT_S2); n4.addAll(Arrays.asList(NIGHT_S4));
        s4.music.put(TimeOfDay.night, n4);
        s4.hourMusic.put(TimeOfDay.day, "soundHourDay3");
        s4.hourMusic.put(TimeOfDay.night, "soundHourNight");
        m.put(4, s4);

        SeasonRules s5 = new SeasonRules();
        s5.colors = COLORS456;
        s5.night = hours(21, 6); s5.midnight = hours(0, 3); s5.locked = hours(21, 6); s5.glow = hours(21, 6);
        s5.music.put(TimeOfDay.day, slice(MINUTE, 0, 11));
        List<String> n5 = new ArrayList<String>(Arrays.asList(NIGHT_S4)); n5.add(NIGHT_S5);
        s5.music.put(TimeOfDay.night, n5);
        s5.music.put(TimeOfDay.midnight, list(NIGHT_S2));
        s5.hourMusic.put(TimeOfDay.day, "soundHourDay");
        s5.hourMusic.put(TimeOfDay.night, "soundHourDay");
        s5.hourMusic.put(TimeOfDay.midnight, "soundHourMidNight");
        m.put(5, s5);

        SeasonRules s6 = new SeasonRules();
        s6.colors = COLORS456;
        s6.music.put(TimeOfDay.day, new ArrayList<String>(Arrays.asList(MINUTE)));
        s6.hourMusic.put(TimeOfDay.day, "soundHourDay2");
        m.put(6, s6);

        return m;
    }

    // ---- Manifest (uniqlock.json) ----

    public static final class Season {
        public List<String> day = new ArrayList<String>();
        public List<String> night = new ArrayList<String>();
        public List<String> midnight = null;
        public Map<String, String> hour = new HashMap<String, String>();
        public Set<String> germ = new HashSet<String>();
    }

    private static Map<Integer, Season> manifestCache;

    public static Map<Integer, Season> manifest(File media) {
        if (manifestCache != null) return manifestCache;
        Map<Integer, Season> out = new HashMap<Integer, Season>();
        try {
            File f = new File(media, "uniqlock/uniqlock.json");
            byte[] buf = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int off = 0, n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            in.close();
            JSONObject root = new JSONObject(new String(buf, "UTF-8"));
            JSONObject seasons = root.getJSONObject("seasons");
            for (int s = 1; s <= 6; s++) {
                JSONObject so = seasons.optJSONObject(String.valueOf(s));
                if (so == null) continue;
                Season sea = new Season();
                sea.day = strs(so.optJSONArray("day"));
                sea.night = strs(so.optJSONArray("night"));
                JSONArray mid = so.optJSONArray("midnight");
                if (mid != null && mid.length() > 0) sea.midnight = strs(mid);
                JSONObject hr = so.optJSONObject("hour");
                if (hr != null) {
                    java.util.Iterator<String> it = hr.keys();
                    while (it.hasNext()) { String k = it.next(); sea.hour.put(k, hr.getString(k)); }
                }
                JSONArray g = so.optJSONArray("germ");
                if (g != null) for (int i = 0; i < g.length(); i++) sea.germ.add(g.getString(i));
                out.put(s, sea);
            }
        } catch (Exception e) {
            android.util.Log.e(MainActivity.TAG, "manifest parse", e);
        }
        manifestCache = out;
        return out;
    }

    private static List<String> strs(JSONArray a) {
        List<String> r = new ArrayList<String>();
        if (a != null) for (int i = 0; i < a.length(); i++) r.add(a.optString(i));
        return r;
    }

    private UQData() {}
}
