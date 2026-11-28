package com.femi.uniqlo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;

/**
 * The six UNIQLO clock digits as a coverage STENCIL (alpha only) for just the horizontal band they occupy —
 * the GPU colours it (fg over bg), so both clock faces share one small texture and colour swaps cost nothing.
 * Layout ported from ClockFace.draw: HH MM SS gaps, the night glow and the season 4 mini clock + reflection.
 *
 * Draws straight into reused ALPHA_8 bitmaps (two of each, alternating, so the one being uploaded is never
 * the one being drawn): no allocation per second, because Dalvik's GC pauses would stutter the video.
 */
public final class ClockBitmap {
    /** The main clock's size relative to the original (owner's request: bigger time on the 7" tablet). */
    public static final float MAIN_SCALE = 2.1f;

    private final Typeface font;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint suffixPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect capRect = new Rect();
    private final Bitmap[] masks = new Bitmap[2], glows = new Bitmap[2];
    private final Canvas[] maskCv = new Canvas[2], glowCv = new Canvas[2];
    private int flip = 0;
    private Canvas canvas;

    // reused per render
    private final float[] wds = new float[6], xs = new float[6];
    private final char[] cs = new char[6];
    private static final float[] BLURS = {50f, 20f};

    /** Results of the last render: band position (screen px, y from top) and stencils (ALPHA_8). */
    public int top, bandH;
    public Bitmap mask, glow;

    public ClockBitmap(Typeface font) {
        this.font = font;
        paint.setTypeface(font);
        suffixPaint.setTypeface(font);
    }

    public void render(int w, int h, String text, String suffix, boolean[] changed,
                       boolean wantGlow, boolean mini, boolean reflect) {
        float fs, baseline, vh = 0;
        if (mini) {
            vh = 720f * Math.max(w / 1280f, h / 720f);
            fs = vh * 0.08f;
        } else {
            fs = Math.min(h, w * 9f / 16f) * 0.14f * MAIN_SCALE;
        }
        paint.setTextSize(fs);
        if (!mini) {
            paint.getTextBounds("8", 0, 1, capRect);
            baseline = (h + capRect.height()) / 2f;
        } else {
            baseline = h - ((h - vh) / 2f + vh * 0.052f);   // original is y-up
        }
        float k = fs / 100.8f;
        // fixed band per mode (glow padding always reserved) so the bitmaps never need reallocating
        float pad = mini ? fs * 0.15f : 60 * k + 4;
        int t = (int) Math.max(0, Math.floor(baseline - fs * 1.05f - pad));
        int b = (int) Math.min(h, Math.ceil(baseline + fs * 0.3f + pad + (mini ? fs * 1.1f : 0)));
        top = t; bandH = Math.max(1, b - t);

        for (int i = 0; i < 6; i++) { cs[i] = text.charAt(i); wds[i] = paint.measureText(cs, i, 1); }
        float gap = mini ? 0 : Math.max(fs * 0.05f, paint.measureText(" ") - fs * 0.2f);
        suffixPaint.setTextSize(fs * 0.3f);
        String sfx = suffix == null ? "" : suffix;
        float sGap = sfx.isEmpty() ? 0 : fs * 0.12f, sW = sfx.isEmpty() ? 0 : suffixPaint.measureText(sfx);
        float total = 2 * gap + sGap + sW; for (int i = 0; i < 6; i++) total += wds[i];
        float x = (w - total) / 2f;
        for (int i = 0; i < 6; i++) { xs[i] = x; x += wds[i] + ((i == 1 || i == 3) ? gap : 0); }
        float sX = x + sGap;
        float bl = baseline - top;

        flip ^= 1;
        ensure(w, bandH, wantGlow);

        canvas = maskCv[flip];
        canvas.drawColor(0, PorterDuff.Mode.CLEAR);
        drawRow(bl, sfx, sX, 255, null, 0);
        if (reflect) {
            canvas.save();
            float axis = bl + fs * 0.05f;
            canvas.translate(0, 2 * axis); canvas.scale(1, -1);
            drawRow(bl, sfx, sX, Math.round(0.32f * 255), null, 0);
            canvas.restore();
        }
        mask = masks[flip];

        glow = null;
        if (wantGlow) {
            canvas = glowCv[flip];
            canvas.drawColor(0, PorterDuff.Mode.CLEAR);
            drawRow(bl, "", 0, 255, changed, k);
            glow = glows[flip];
        }
    }

    private void ensure(int w, int bh, boolean wantGlow) {
        if (masks[flip] == null || masks[flip].getWidth() != w || masks[flip].getHeight() != bh) {
            masks[flip] = Bitmap.createBitmap(w, bh, Bitmap.Config.ALPHA_8);
            maskCv[flip] = new Canvas(masks[flip]);
        }
        if (wantGlow && (glows[flip] == null || glows[flip].getWidth() != w || glows[flip].getHeight() != bh)) {
            glows[flip] = Bitmap.createBitmap(w, bh, Bitmap.Config.ALPHA_8);
            glowCv[flip] = new Canvas(glows[flip]);
        }
    }

    private void drawRow(float bl, String sfx, float sX, int alpha, boolean[] glowOnly, float k) {
        int c = (alpha << 24) | 0xFFFFFF;
        paint.setColor(c);
        for (int i = 0; i < 6; i++) {
            if (glowOnly != null) {
                if (!glowOnly[i]) continue;
                for (float blur : BLURS) {
                    paint.setShadowLayer(Math.max(0.5f, blur * k), 0, 0, c);
                    canvas.drawText(cs, i, 1, xs[i], bl, paint);
                    paint.clearShadowLayer();
                }
            } else {
                canvas.drawText(cs, i, 1, xs[i], bl, paint);
            }
        }
        if (!sfx.isEmpty()) { suffixPaint.setColor(c); canvas.drawText(sfx, sX, bl, suffixPaint); }
    }
}
