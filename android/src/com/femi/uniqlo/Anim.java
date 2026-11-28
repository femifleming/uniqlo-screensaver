package com.femi.uniqlo;

/** An immutable animated rectangle (a wipe mask), interpolated in view pixels (y from top). */
public final class Anim {
    public final float[] from, to;
    public final long start, dur;    // nanoseconds

    private Anim(float[] from, float[] to, long start, long dur) {
        this.from = from; this.to = to; this.start = start; this.dur = dur;
    }

    /** A mask that sits still at rect. */
    public static Anim still(float[] rect) { return new Anim(rect, rect, 0, 0); }

    /** A 300ms wipe from -> to, starting now. */
    public static Anim wipe(float[] from, float[] to) {
        return new Anim(from, to, System.nanoTime(), 300_000_000L);
    }

    public void rectAt(long now, float[] out) {
        if (dur <= 0 || now >= start + dur) { System.arraycopy(to, 0, out, 0, 4); return; }
        float t = (now - start) / (float) dur;
        if (t < 0) t = 0;
        float e = ease(t);
        for (int i = 0; i < 4; i++) out[i] = from[i] + (to[i] - from[i]) * e;
    }

    /** CAMediaTimingFunction easeIn = cubic-bezier(.42, 0, 1, 1). */
    public static float easeIn(float x) { return bezier(x, 0.42f, 0f, 1f, 1f); }

    // cubic-bezier(.1, 1, .2, 1) — the original's quick-out wipe.
    private static float ease(float x) { return bezier(x, 0.1f, 1f, 0.2f, 1f); }

    /** Solve a CSS/CA cubic-bezier timing curve: y for x. */
    static float bezier(float x, float x1, float y1, float x2, float y2) {
        float t = x;
        for (int i = 0; i < 8; i++) {
            float cx = bez(t, x1, x2) - x;
            float d = dbez(t, x1, x2);
            if (Math.abs(d) < 1e-6f) break;
            t -= cx / d;
            if (t < 0) t = 0; else if (t > 1) t = 1;
        }
        return bez(t, y1, y2);
    }
    private static float bez(float t, float p1, float p2) {
        float u = 1 - t;
        return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
    }
    private static float dbez(float t, float p1, float p2) {
        float u = 1 - t;
        return 3 * u * u * p1 + 6 * u * t * (p2 - p1) + 3 * t * t * (1 - p2);
    }

    // edge rects for a W x H view
    public static float[] full(float W, float H) { return new float[]{0, 0, W, H}; }
    public static float[] top(float W, float H) { return new float[]{0, 0, W, 0}; }
    public static float[] bottom(float W, float H) { return new float[]{0, H, W, 0}; }
    public static float[] left(float W, float H) { return new float[]{0, 0, 0, H}; }
    public static float[] right(float W, float H) { return new float[]{W, 0, 0, H}; }
    public static float[] zero() { return new float[]{0, 0, 0, 0}; }
}
