package com.femi.uniqlo;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Composites the clock faces, the single video stream (plain or germ), wipe masks and the mini clock. */
public class UQRenderer implements GLSurfaceView.Renderer {

    // ---- shaders ----
    private static final String VS_TEX =
            "attribute vec2 aPos; attribute vec2 aUV; varying vec2 vUV;" +
            "void main(){ vUV = aUV; gl_Position = vec4(aPos,0.0,1.0); }";
    private static final String FS_TEX =
            "precision mediump float; varying vec2 vUV; uniform sampler2D uTex; uniform float uAlpha;" +
            "void main(){ vec4 c = texture2D(uTex, vUV); c.a *= uAlpha; gl_FragColor = c; }";

    private static final String VS_VID =
            "attribute vec2 aPos; attribute vec2 aUV; varying vec2 vUV; uniform mat4 uST;" +
            "void main(){ vUV = (uST * vec4(aUV,0.0,1.0)).xy; gl_Position = vec4(aPos,0.0,1.0); }";
    private static final String FS_VID =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float; varying vec2 vUV; uniform samplerExternalOES uTex; uniform float uAlpha;" +
            "void main(){ vec4 c = texture2D(uTex, vUV); c.a *= uAlpha; gl_FragColor = c; }";

    // germ: frame is 960x1080 = picture (top half) over matte (bottom half); paint the hour colour through the matte
    private static final String VS_GERM =
            "attribute vec2 aPos; attribute vec2 aUV; varying vec2 vCU;" +
            "void main(){ vCU = aUV; gl_Position = vec4(aPos,0.0,1.0); }";
    private static final String FS_GERM =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float; varying vec2 vCU; uniform samplerExternalOES uTex;" +
            "uniform mat4 uST; uniform vec3 uPaint; uniform float uAlpha; uniform float uPicTop;" +
            "void main(){" +
            "  float pv = mix(0.5*vCU.y, 0.5 + 0.5*vCU.y, uPicTop);" +
            "  float mv = mix(0.5 + 0.5*vCU.y, 0.5*vCU.y, uPicTop);" +
            "  vec2 pic = (uST * vec4(vCU.x, pv, 0.0, 1.0)).xy;" +
            "  vec2 mat = (uST * vec4(vCU.x, mv, 0.0, 1.0)).xy;" +
            "  vec3 col = texture2D(uTex, pic).rgb;" +
            "  float mask = texture2D(uTex, mat).r;" +
            "  gl_FragColor = vec4(mix(col, uPaint, mask), uAlpha);" +
            "}";

    private int pTex, pTex_aPos, pTex_aUV, pTex_uAlpha;
    private int pVid, pVid_aPos, pVid_aUV, pVid_uST, pVid_uAlpha;
    private int pGerm, pGerm_aPos, pGerm_aUV, pGerm_uST, pGerm_uPaint, pGerm_uAlpha, pGerm_uPicTop;
    private int pSolid, pSolid_aPos, pSolid_uColor;
    private int overlayTex, overlayUp = -1;
    private static final String VS_SOLID = "attribute vec2 aPos; void main(){ gl_Position = vec4(aPos,0.0,1.0); }";
    private static final String FS_SOLID = "precision mediump float; uniform vec4 uColor; void main(){ gl_FragColor = uColor; }";

    private FloatBuffer quadXY, quadUVtex;
    private int w, h;

    private VideoTexture video;
    // clock: digit stencil (ALPHA) coloured by the face shader
    private int maskTex, glowTex, miniTex;
    private int maskUp = -1, glowUp = -1, miniUp = -1;
    private int maskTop, maskH, miniTop, miniH;
    private int pFace, pFace_aPos, pFace_aUV, pFace_uFg, pFace_uBg, pFace_uGlow, pFace_uOpaque, pFace_uMask, pFace_uGlowMask;
    private static final String FS_FACE =
            "precision mediump float; varying vec2 vUV; uniform sampler2D uMask; uniform sampler2D uGlowMask;" +
            "uniform vec3 uFg; uniform vec3 uBg; uniform float uGlow; uniform float uOpaque;" +
            "void main(){ float m = texture2D(uMask, vUV).a; float g = clamp(uGlow * texture2D(uGlowMask, vUV).a, 0.0, 1.0);" +
            "  vec3 c = mix(mix(uBg, uFg, g), uFg, m);" +
            "  gl_FragColor = mix(vec4(uFg, m), vec4(c, 1.0), uOpaque); }";
    public boolean selfTest = false;
    // debug: capture frames during video wipes to /sdcard/uqsnap (am start ... --ez snap true)
    public static boolean snap = false;
    public static boolean hitchLog = false;   // test hook: --ez perflog true

    // Draw only when something changed: a new video frame, a clock tick, an overlay, or an animation in
    // progress (which keeps requesting frames until it ends). At 60 fps the PowerVR SGX544 is saturated.
    private static volatile android.opengl.GLSurfaceView view;
    public static void attach(android.opengl.GLSurfaceView v) { view = v; }
    // capped at 30 fps (the films are 24/25 fps; wipes and fades look the same at 30): requests closer than
    // 33 ms to the last frame are merged into one draw at the 33 ms mark
    private static final long FRAME_MS = 33;
    private static volatile long lastDrawMs = 0;
    private static volatile boolean kickPending = false;
    private static final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable deferred = new Runnable() { public void run() { kickPending = false; kick(); } };
    public static void kick() {
        android.opengl.GLSurfaceView v = view;
        if (v == null) return;
        long wait = lastDrawMs + FRAME_MS - android.os.SystemClock.uptimeMillis();
        if (wait <= 0) v.requestRender();
        else if (!kickPending) { kickPending = true; ui.postDelayed(deferred, wait); }
    }
    private long lastSnap = 0; private int snapCount = 0;
    private final java.util.concurrent.ExecutorService snapIo = java.util.concurrent.Executors.newSingleThreadExecutor();

    private Engine engine;
    private final float[] rect = new float[4], vrect = new float[4];

    // germ orientation: picture in top half of the frame (tune if it comes out swapped)
    private float germPicTop = 1f;

    private java.io.File media;
    private Audio audio;
    private android.graphics.Typeface font;
    private int season = 1;

    public VideoTexture getVideo() { return video; }
    public Engine getEngine() { return engine; }
    private Stage stage;
    public Stage getStage() { return stage; }
    private int startChannel = 0;
    public void config(java.io.File media, Audio audio, android.graphics.Typeface font, int startChannel) {
        this.media = media; this.audio = audio; this.font = font; this.startChannel = startChannel;
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        pTex = GL.program(VS_TEX, FS_TEX);
        pTex_aPos = GLES20.glGetAttribLocation(pTex, "aPos");
        pTex_aUV = GLES20.glGetAttribLocation(pTex, "aUV");
        pTex_uAlpha = GLES20.glGetUniformLocation(pTex, "uAlpha");

        pVid = GL.program(VS_VID, FS_VID);
        pVid_aPos = GLES20.glGetAttribLocation(pVid, "aPos");
        pVid_aUV = GLES20.glGetAttribLocation(pVid, "aUV");
        pVid_uST = GLES20.glGetUniformLocation(pVid, "uST");
        pVid_uAlpha = GLES20.glGetUniformLocation(pVid, "uAlpha");

        pGerm = GL.program(VS_GERM, FS_GERM);
        pGerm_aPos = GLES20.glGetAttribLocation(pGerm, "aPos");
        pGerm_aUV = GLES20.glGetAttribLocation(pGerm, "aUV");
        pGerm_uST = GLES20.glGetUniformLocation(pGerm, "uST");
        pGerm_uPaint = GLES20.glGetUniformLocation(pGerm, "uPaint");
        pGerm_uAlpha = GLES20.glGetUniformLocation(pGerm, "uAlpha");
        pGerm_uPicTop = GLES20.glGetUniformLocation(pGerm, "uPicTop");

        pSolid = GL.program(VS_SOLID, FS_SOLID);
        pSolid_aPos = GLES20.glGetAttribLocation(pSolid, "aPos");
        pSolid_uColor = GLES20.glGetUniformLocation(pSolid, "uColor");
        overlayTex = GL.texture(GLES20.GL_TEXTURE_2D);

        quadXY = GL.floats(GL.QUAD_XY);
        quadUVtex = GL.floats(GL.QUAD_UV);
        maskTex = GL.texture(GLES20.GL_TEXTURE_2D);
        glowTex = GL.texture(GLES20.GL_TEXTURE_2D);
        miniTex = GL.texture(GLES20.GL_TEXTURE_2D);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        pFace = GL.program(VS_TEX, FS_FACE);
        pFace_aPos = GLES20.glGetAttribLocation(pFace, "aPos");
        pFace_aUV = GLES20.glGetAttribLocation(pFace, "aUV");
        pFace_uFg = GLES20.glGetUniformLocation(pFace, "uFg");
        pFace_uBg = GLES20.glGetUniformLocation(pFace, "uBg");
        pFace_uGlow = GLES20.glGetUniformLocation(pFace, "uGlow");
        pFace_uOpaque = GLES20.glGetUniformLocation(pFace, "uOpaque");
        pFace_uMask = GLES20.glGetUniformLocation(pFace, "uMask");
        pFace_uGlowMask = GLES20.glGetUniformLocation(pFace, "uGlowMask");
        video = new VideoTexture();
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
    }

    @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
        w = width; h = height;
        GLES20.glViewport(0, 0, w, h);
        if (engine == null && media != null && selfTest) {
            engine = new Engine(media, video, audio, font);
            engine.setSize(w, h);
            final Engine en = engine;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                public void run() { new SelfTest(en, video, media).start(); }
            });
        } else if (engine == null && media != null) {
            engine = new Engine(media, video, audio, font);
            engine.setSize(w, h);
            stage = new Stage(engine, new Films(engine, video, audio, media));
            if (startChannel > 0) stage.play(startChannel); else stage.startShuffle();   // default: shuffle play
        } else if (engine != null) {
            engine.setSize(w, h);
        }
    }

    // perf log: frames drawn, longest gap, and how many gaps > 50 ms (visible hitches), every 5 s
    private long perfLast = 0, perfWindow = 0, perfMaxGap = 0; private int perfFrames = 0, perfHitches = 0;
    private void perf() {
        long t = System.nanoTime();
        if (perfLast != 0) {
            long gap = t - perfLast;
            if (gap > perfMaxGap) perfMaxGap = gap;
            if (gap > 70_000_000L && engine != null && (engine.videoMode != 0 || engine.kind == 1)) {
                perfHitches++;
                if (hitchLog) { long ms = System.currentTimeMillis();
                    android.util.Log.i(MainActivity.TAG, "hitch " + gap / 1_000_000L + "ms at s=" + ((ms / 1000) % 60) + "." + (ms % 1000) / 100
                        + " mode=" + (engine == null ? -1 : engine.videoMode) + " kind=" + (engine == null ? -1 : engine.kind)); }
            }
        } else perfWindow = t;
        perfLast = t; perfFrames++;
        if (t - perfWindow > 60_000_000_000L) {
            android.util.Log.i(MainActivity.TAG, String.format("perf fps=%.1f maxGap=%dms hitches=%d mode=%d",
                    perfFrames / ((t - perfWindow) / 1e9), perfMaxGap / 1_000_000L, perfHitches, engine == null ? -1 : engine.videoMode));
            perfWindow = t; perfFrames = 0; perfMaxGap = 0; perfHitches = 0;
        }
    }

    private long drawMax = 0, drawSum = 0; private int drawN = 0;
    @Override public void onDrawFrame(GL10 gl) {
        lastDrawMs = android.os.SystemClock.uptimeMillis();
        perf();
        long t0 = System.nanoTime();
        drawFrame();
        if (hitchLog) {
            GLES20.glFinish();
            long d = System.nanoTime() - t0; drawSum += d; drawN++; if (d > drawMax) drawMax = d;
            if (drawN == 300) {
                android.util.Log.i(MainActivity.TAG, "draw avg=" + drawSum / drawN / 1000 + "us max=" + drawMax / 1000 + "us mode=" + (engine == null ? -1 : engine.videoMode));
                drawN = 0; drawSum = 0; drawMax = 0;
            }
        }
    }

    private void drawFrame() {
        Engine e = engine;
        video.updateFrame();
        if (e == null) { GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); return; }

        int bg = e.bgColor;
        GLES20.glClearColor(((bg >> 16) & 255) / 255f, ((bg >> 8) & 255) / 255f, (bg & 255) / 255f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        // upload any new clock bitmaps
        synchronized (e.gfx) {
            if (e.maskVer != maskUp && e.maskBmp != null) { upload(maskTex, e.maskBmp); maskUp = e.maskVer; maskTop = e.maskTop; maskH = e.maskH; }
            if (e.glowBmp != null && e.glowVer != glowUp) { upload(glowTex, e.glowBmp); glowUp = e.glowVer; }
            if (e.miniVisible && e.miniVer != miniUp && e.miniBmp != null) { upload(miniTex, e.miniBmp); miniUp = e.miniVer; miniTop = e.miniTop; miniH = e.miniH; }
        }

        long now = System.nanoTime();

        if (e.kind == 1) { drawFilm(e, now); return; }

        float glow = e.glowLevel(now);
        int pc = e.primaryC, sc = e.secondaryC;
        boolean glowReady = glow > 0.01f && glowUp >= 0 && e.glowOn;

        // the video layer's state this frame
        int mode = e.videoMode;
        boolean videoOn = mode != 0 && video.hasFrame();
        Anim vm = e.videoMask;
        if (videoOn) vm.rectAt(now, vrect);
        float valpha = e.videoAlpha(now);
        boolean videoAnimating = videoOn && vm.dur > 0 && now < vm.start + vm.dur;
        boolean covered = videoOn && video.frames > 0 && !e.fadeBlackBox && valpha >= 0.999f && !videoAnimating
                && vrect[0] <= 0.5f && vrect[1] <= 0.5f && vrect[2] >= w - 0.5f && vrect[3] >= h - 0.5f;

        Anim fm = e.face2Mask;
        boolean faceAnimating = fm.dur > 0 && now < fm.start + fm.dur;
        if (!covered) {   // the clock is hidden under a full-screen clip: don't spend GPU time on it
            // face1: primary digits on the secondary background (the clear colour), with the fading glow
            if (maskUp >= 0) drawFace(maskTex, glowReady ? glowTex : maskTex, maskTop, maskH, pc, sc, glowReady ? glow : 0, true);
            // face2 (masked wipe): secondary digits on the primary background
            fm.rectAt(now, rect);
            if (rect[2] > 0.5f && rect[3] > 0.5f) {
                scissor(rect);
                drawSolid(((pc >> 16) & 255) / 255f, ((pc >> 8) & 255) / 255f, (pc & 255) / 255f, 1f);
                if (maskUp >= 0) drawFace(maskTex, glowReady ? glowTex : maskTex, maskTop, maskH, sc, pc, glowReady ? glow : 0, true);
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            }
        }

        // video layer (masked wipe)
        if (videoOn && vrect[2] > 0.5f && vrect[3] > 0.5f) {
            if (video.frames == 0) {       // clip still loading: the original's black video box
                scissor(vrect); drawSolid(0, 0, 0, valpha); GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            } else if (e.fadeBlackBox) {   // locked night hours: black box fading into the clock
                scissor(vrect); drawSolid(0, 0, 0, valpha); GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            } else {
                boolean useGerm = e.germ && mode == 1;
                drawVideo(useGerm, e.germColorInt, valpha, vrect);
            }
        }

        // mini clock (season 4, over the hour film)
        if (e.miniVisible && miniUp >= 0) drawFace(miniTex, miniTex, miniTop, miniH, Engine.WHITE, 0, 0, false);

        // keep drawing every vsync only while something moves
        boolean fading = e.fadeDur > 0 && now < e.fadeStart + e.fadeDur;
        // (the clock's own wipe and glow don't count while a full-screen clip hides them)
        if (((faceAnimating || glow > 0.01f) && !covered) || videoAnimating || fading || snap) kick();

        if (snap) maybeSnap(e, now);
    }

    /** CALENDAR / WAKE UP: film in its rect (cover), black fade between films, overlay on top. */
    private void drawFilm(Engine e, long now) {
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        synchronized (e.gfx) {
            if (e.overlayVer != overlayUp && e.overlayBmp != null) {
                int[] d = e.overlayDirty;
                if (d == null || overlayUp < 0 || e.overlayVer != overlayUp + 1) {
                    upload(overlayTex, e.overlayBmp);              // whole overlay
                } else {                                           // only the part that changed
                    Bitmap part = Bitmap.createBitmap(e.overlayBmp, d[0], d[1], d[2], d[3]);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex);
                    GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, d[0], d[1], part);
                    part.recycle();
                }
                overlayUp = e.overlayVer;
            }
        }
        float[] fr = e.filmRect;
        int rx = Math.round(fr[0]), rw = Math.round(fr[2]), rh = Math.round(fr[3]);
        int ry = h - (Math.round(fr[1]) + rh);
        if (video.hasFrame() && rw > 0 && rh > 0) {
            GLES20.glViewport(rx, ry, rw, rh);
            FloatBuffer uv = coverBuf(video.width(), video.height(), (float) rw / rh);
            GLES20.glUseProgram(pVid);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GL.EXTERNAL_OES, video.texId);
            GLES20.glUniformMatrix4fv(pVid_uST, 1, false, video.matrix(), 0);
            GLES20.glUniform1f(pVid_uAlpha, 1f);
            bindAttribs(pVid_aPos, pVid_aUV, uv);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            // fade layer (black) over the film
            float b = e.blackAlpha(now);
            if (b > 0.001f) drawSolid(0, 0, 0, b);
            GLES20.glViewport(0, 0, w, h);
        }
        if (overlayUp >= 0) drawTex(overlayTex, 1f, false, null);
        if (e.blackDur > 0 && now < e.blackStart + e.blackDur) kick();
    }

    private void drawSolid(float r, float g, float b, float a) {
        GLES20.glUseProgram(pSolid);
        GLES20.glUniform4f(pSolid_uColor, r, g, b, a);
        quadXY.position(0);
        GLES20.glVertexAttribPointer(pSolid_aPos, 2, GLES20.GL_FLOAT, false, 0, quadXY);
        GLES20.glEnableVertexAttribArray(pSolid_aPos);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
    }

    private void maybeSnap(Engine e, long now) {
        Anim a = e.videoMask;
        boolean wiping = a.dur > 0 && now < a.start + a.dur + 120_000_000L;
        if (!wiping || now - lastSnap < 70_000_000L || snapCount >= 300) return;
        lastSnap = now;
        final int n = snapCount++;
        final String label = (a.to[2] >= w - 1 && a.to[3] >= h - 1 ? "in" : "out") + "_m" + e.videoMode + "_f" + video.frames
                + "_t" + ((now - a.start) / 1_000_000L);
        final java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocateDirect(w * h * 4);
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
        final int W = w, H = h;
        snapIo.execute(new Runnable() { public void run() {
            try {
                Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                buf.rewind(); b.copyPixelsFromBuffer(buf);
                android.graphics.Matrix m = new android.graphics.Matrix(); m.postScale(0.25f, -0.25f);
                Bitmap s = Bitmap.createBitmap(b, 0, 0, W, H, m, true);
                java.io.File d = new java.io.File(MainActivity.MEDIA.getParentFile(), "uqsnap"); d.mkdirs();
                java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(d, String.format("s%03d_%s.png", n, label)));
                s.compress(Bitmap.CompressFormat.PNG, 90, o); o.close(); b.recycle(); s.recycle();
            } catch (Exception ex) { android.util.Log.w(MainActivity.TAG, "snap " + ex); }
        } });
    }

    /** Draw a digit stencil band (y from top, px) coloured fg over bg (opaque) or fg with coverage alpha. */
    private void drawFace(int mask, int glowMask, int top, int bandH, int fg, int bg, float glow, boolean opaque) {
        FloatBuffer xy = bandBuf(top, bandH);
        GLES20.glUseProgram(pFace);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mask);
        GLES20.glUniform1i(pFace_uMask, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glowMask);
        GLES20.glUniform1i(pFace_uGlowMask, 1);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform3f(pFace_uFg, ((fg >> 16) & 255) / 255f, ((fg >> 8) & 255) / 255f, (fg & 255) / 255f);
        GLES20.glUniform3f(pFace_uBg, ((bg >> 16) & 255) / 255f, ((bg >> 8) & 255) / 255f, (bg & 255) / 255f);
        GLES20.glUniform1f(pFace_uGlow, glow);
        GLES20.glUniform1f(pFace_uOpaque, opaque ? 1f : 0f);
        xy.position(0);
        GLES20.glVertexAttribPointer(pFace_aPos, 2, GLES20.GL_FLOAT, false, 0, xy);
        GLES20.glEnableVertexAttribArray(pFace_aPos);
        quadUVtex.position(0);
        GLES20.glVertexAttribPointer(pFace_aUV, 2, GLES20.GL_FLOAT, false, 0, quadUVtex);
        GLES20.glEnableVertexAttribArray(pFace_aUV);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
    }

    private void scissor(float[] r) {
        int x = Math.round(r[0]), y = Math.round(r[1]), rw = Math.round(r[2]), rh = Math.round(r[3]);
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
        GLES20.glScissor(x, h - (y + rh), rw, rh);
    }

    private void drawTex(int tex, float alpha, boolean masked, float[] r) {
        if (masked) scissor(r);
        GLES20.glUseProgram(pTex);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        GLES20.glUniform1f(pTex_uAlpha, alpha);
        bindAttribs(pTex_aPos, pTex_aUV, quadUVtex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
        if (masked) GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
    }

    private void drawVideo(boolean germ, int paint, float alpha, float[] r) {
        scissor(r);
        FloatBuffer uv = coverBuf(video.width(), germ ? video.height() / 2 : video.height(), (float) w / h);
        if (germ) {
            GLES20.glUseProgram(pGerm);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GL.EXTERNAL_OES, video.texId);
            GLES20.glUniformMatrix4fv(pGerm_uST, 1, false, video.matrix(), 0);
            GLES20.glUniform3f(pGerm_uPaint, ((paint >> 16) & 255) / 255f, ((paint >> 8) & 255) / 255f, (paint & 255) / 255f);
            GLES20.glUniform1f(pGerm_uAlpha, alpha);
            GLES20.glUniform1f(pGerm_uPicTop, germPicTop);
            bindAttribs(pGerm_aPos, pGerm_aUV, uv);
        } else {
            GLES20.glUseProgram(pVid);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GL.EXTERNAL_OES, video.texId);
            GLES20.glUniformMatrix4fv(pVid_uST, 1, false, video.matrix(), 0);
            GLES20.glUniform1f(pVid_uAlpha, alpha);
            bindAttribs(pVid_aPos, pVid_aUV, uv);
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
    }

    private void bindAttribs(int aPos, int aUV, FloatBuffer uvb) {
        quadXY.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadXY);
        GLES20.glEnableVertexAttribArray(aPos);
        uvb.position(0);
        GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, 0, uvb);
        GLES20.glEnableVertexAttribArray(aUV);
    }

    private void upload(int tex, Bitmap bmp) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
    }

    private float[] coverUV(int vw, int vh) { return coverUV(vw, vh, (float) w / h); }

    // cached vertex buffers (no per-frame allocation: Dalvik GC pauses stutter the video)
    private FloatBuffer uvCache; private int uvW = -1, uvH = -1; private float uvAR = -1;
    private FloatBuffer coverBuf(int vw, int vh, float ar) {
        if (uvCache == null || vw != uvW || vh != uvH || ar != uvAR) {
            uvCache = GL.floats(coverUV(vw, vh, ar)); uvW = vw; uvH = vh; uvAR = ar;
        }
        return uvCache;
    }
    private FloatBuffer bandBufA, bandBufB; private int bandAKey = -1, bandBKey = -1;
    private FloatBuffer bandBuf(int top, int bandH) {
        int key = top * 4096 + bandH;
        if (key == bandAKey) return bandBufA;
        if (key == bandBKey) return bandBufB;
        float y0 = 1 - 2f * top / h, y1 = 1 - 2f * (top + bandH) / h;
        FloatBuffer b = GL.floats(new float[]{ -1, y1, 1, y1, -1, y0,  -1, y0, 1, y1, 1, y0 });
        bandBufB = bandBufA; bandBKey = bandAKey; bandBufA = b; bandAKey = key;   // keep the last two (face + mini)
        return b;
    }

    /** center-crop cover UVs for content vw x vh into a target of aspect screenAR (matches GL.QUAD_XY ordering). */
    private float[] coverUV(int vw, int vh, float screenAR) {
        float videoAR = (float) vw / vh;
        float u0 = 0, u1 = 1, v0 = 0, v1 = 1;
        if (videoAR > screenAR) { float vis = screenAR / videoAR; u0 = (1 - vis) / 2; u1 = 1 - u0; }
        else { float vis = videoAR / screenAR; v0 = (1 - vis) / 2; v1 = 1 - v0; }
        // standard GL layout (v=0 at the bottom); the SurfaceTexture matrix handles the frame's own flip
        return new float[]{ u0, v0, u1, v0, u0, v1,  u0, v1, u1, v0, u1, v1 };
    }
}
