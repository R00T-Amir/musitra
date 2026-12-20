package ir.mozitara.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * Full-screen canvas "stage" behind the Now Playing controls. It paints all six Ultra designs
 * (pulse circle, Hi-Res card, vinyl turntable, moonlight, neon triangle, ultra mist). Everything is
 * hardware-friendly (gradients and layered strokes, no blur filters) and animates only while needed.
 */
public final class NowPlayingStageView extends View {

    public static final int M_PULSE = 0, M_CARD = 1, M_VINYL = 2, M_MOON = 3, M_TRIANGLE = 4, M_ULTRA = 5;
    public static final int BANDS = 32;

    private int mode = M_PULSE;
    private Bitmap art;
    private BitmapShader shader;
    private boolean playing;
    private int primary = 0xFFF3123F;
    private int bg = 0xFF08080A;
    private float regionTop, regionBottom;

    private final float[] bands = new float[BANDS];
    private final float[] target = new float[BANDS];
    private final AdaptiveMusicEngine adaptive = new AdaptiveMusicEngine();
    private AdaptiveMusicEngine.State adaptiveState = new AdaptiveMusicEngine.State();
    private long lastFftMs;
    private long lastNs;
    private float time, energy = 0.14f, angle, armT, bass;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final RectF rect2 = new RectF();
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private final ColorMatrixColorFilter desaturate;

    private Shader bloom, edgeGlow, scrimTop, scrimBottom, scrimBottomHeavy, mistLeft, mistRight;
    private boolean shadersDirty = true;

    public NowPlayingStageView(Context c, AttributeSet a) {
        super(c, a);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0.22f);
        desaturate = new ColorMatrixColorFilter(cm);
    }

    // ------------------------------------------------------------------ public API

    public void setMode(int m) {
        if (m == mode) return;
        mode = m;
        shadersDirty = true;
        invalidate();
    }

    public void setArt(Bitmap b) {
        art = b;
        shader = b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        invalidate();
    }

    public void setColors(int background, int accent) {
        bg = background;
        primary = accent;
        shadersDirty = true;
        invalidate();
    }

    /** The vertical band (in this view's coordinates) that the artwork may occupy. */
    public void setRegion(float top, float bottom) {
        if (top == regionTop && bottom == regionBottom) return;
        regionTop = top;
        regionBottom = bottom;
        shadersDirty = true;
        invalidate();
    }

    public void setPlaying(boolean value) {
        if (playing == value) return;
        playing = value;
        invalidate();
    }

    public void setSpectrum(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        VisualizerView.fftToBands(fft, target);
        adaptive.onFft(fft);
        lastFftMs = System.currentTimeMillis();
        postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ helpers

    private RectF rc(float l, float t, float r, float b) { rect.set(l, t, r, b); return rect; }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    private static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static int lighten(int color, float amount) {
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        r += (255 - r) * amount; g += (255 - g) * amount; b += (255 - b) * amount;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void rebuildShaders(int w, int h) {
        float cy = (regionTop + regionBottom) / 2f;
        if (regionBottom <= regionTop) cy = h * 0.32f;
        bloom = new RadialGradient(w / 2f, cy, w * 0.95f,
                new int[]{alpha(primary, 150), alpha(primary, 46), alpha(primary, 0)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        edgeGlow = new LinearGradient(0, h, 0, h * 0.80f,
                alpha(primary, 110), alpha(primary, 0), Shader.TileMode.CLAMP);
        scrimTop = new LinearGradient(0, 0, 0, h * 0.26f, 0xCC000000, 0x00000000, Shader.TileMode.CLAMP);
        scrimBottom = new LinearGradient(0, h * 0.40f, 0, h * 0.80f, 0x00000000, 0xEE000000, Shader.TileMode.CLAMP);
        scrimBottomHeavy = new LinearGradient(0, h * 0.34f, 0, h * 0.76f, 0x00000000, 0xF5000000, Shader.TileMode.CLAMP);
        mistLeft = new RadialGradient(w * 0.05f, h * 0.38f, w * 0.85f,
                alpha(primary, 120), alpha(primary, 0), Shader.TileMode.CLAMP);
        mistRight = new RadialGradient(w * 1.02f, h * 0.62f, w * 0.75f,
                alpha(primary, 90), alpha(primary, 0), Shader.TileMode.CLAMP);
        shadersDirty = false;
    }

    /** Point the art paint at the artwork, scaled to cover {@code r}. */
    private void useArt(RectF r) {
        if (shader == null || art == null) {
            artPaint.setShader(null);
            artPaint.setColor(0xFF1A1A1E);
            return;
        }
        float s = Math.max(r.width() / art.getWidth(), r.height() / art.getHeight());
        matrix.setScale(s, s);
        matrix.postTranslate(r.left + (r.width() - art.getWidth() * s) / 2f,
                r.top + (r.height() - art.getHeight() * s) / 2f);
        shader.setLocalMatrix(matrix);
        artPaint.setShader(shader);
    }

    private float synthetic(int i) {
        float a = 0.5f + 0.5f * (float) Math.sin(time * (2.1f + (i % 5) * 0.37f) + i * 0.8f);
        float b = 0.55f + 0.45f * (float) Math.sin(time * 1.3f + i * 0.35f);
        return 0.1f + 0.85f * a * b;
    }

    private void step() {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.05f, (now - lastNs) / 1e9f);
        lastNs = now;
        time += dt;
        adaptiveState = adaptive.update(dt, playing);
        float energyTarget = adaptiveState.hasSignal
                ? 0.16f + adaptiveState.energy * 0.84f : (playing ? 1f : 0.12f);
        energy += (energyTarget - energy) * Math.min(1f, dt * 4f);
        boolean real = playing && (System.currentTimeMillis() - lastFftMs) < 500;
        float rise = 1f - (float) Math.exp(-dt * 20f), fall = 1f - (float) Math.exp(-dt * 7f);
        float sum = 0;
        for (int i = 0; i < BANDS; i++) {
            float t = real ? target[i] : synthetic(i) * energy;
            if (real) {
                float bandGain = i < 5 ? 0.94f + adaptiveState.bass * 0.10f
                        : (i >= 18 ? 0.96f + adaptiveState.treble * 0.08f : 1f);
                t = Math.min(1f, t * bandGain * (1f + adaptiveState.beatPulse * 0.06f));
            }
            bands[i] += (t - bands[i]) * (t > bands[i] ? rise : fall);
            if (i < 4) sum += bands[i];
        }
        bass = adaptiveState.hasSignal ? adaptiveState.bass : Math.min(1f, sum / 4f);
        if (playing) {
            float tempoMotion = adaptiveState.bpmConfidence > 0.25f
                    ? (adaptiveState.bpm - 120f) * 0.10f : 0f;
            angle = (angle + dt * (90f + tempoMotion)) % 360f;
        }
        armT += ((playing ? 1f : 0f) - armT) * Math.min(1f, dt * 3.2f);
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        shadersDirty = true;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (shadersDirty) rebuildShaders(w, h);
        step();

        c.drawColor(bg);
        switch (mode) {
            case M_CARD: drawBackdrop(c, w, h); drawCard(c, w); break;
            case M_VINYL: drawBackdrop(c, w, h); drawVinyl(c, w); break;
            case M_MOON: drawMoon(c, w, h); break;
            case M_TRIANGLE: drawBackdrop(c, w, h); drawTriangle(c, w); break;
            case M_ULTRA: drawUltra(c, w, h); break;
            default: drawBackdrop(c, w, h); drawPulse(c, w); break;
        }
        drawAdaptiveParticles(c, w, h);

        if (playing || energy > 0.135f || Math.abs((playing ? 1f : 0f) - armT) > 0.004f) {
            postInvalidateOnAnimation();
        }
    }

    private void drawAdaptiveParticles(Canvas c, int w, int h) {
        float intensity = adaptiveState.particleIntensity;
        if (!playing || !adaptiveState.hasSignal || intensity < 0.12f) return;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 12; i++) {
            float phase = time * (0.10f + (i % 4) * 0.025f) + i * 1.71f;
            float x = w * (0.08f + 0.84f * (0.5f + 0.5f * (float) Math.sin(phase)));
            float y = h * (0.12f + 0.72f * (0.5f + 0.5f * (float) Math.sin(phase * 0.73f + i)));
            float pulse = 0.5f + 0.5f * (float) Math.sin(phase * 1.8f);
            int a = (int) (4f + 22f * intensity * pulse);
            p.setColor(alpha(primary, a));
            float radius = dp(0.7f + 1.2f * intensity * pulse);
            c.drawCircle(x, y, radius, p);
        }
    }

    private float redShadowWave() {
        // A slow organic breathing layer keeps the red atmosphere alive between detected beats.
        return 0.5f + 0.5f * (float) Math.sin(time * 1.65f
                + bass * 2.4f + adaptiveState.energy * 1.3f);
    }

    private void drawBackdrop(Canvas c, int w, int h) {
        float wave = redShadowWave();
        float redDrive = 0.38f * adaptiveState.glowIntensity
                + 0.22f * adaptiveState.beatPulse
                + 0.28f * adaptiveState.bassImpact
                + 0.12f * wave;
        p.setStyle(Paint.Style.FILL);
        p.setShader(bloom);
        p.setAlpha((int) Math.max(0f, Math.min(255f, 72f + 183f * redDrive)));
        c.drawRect(0, 0, w, h, p);
        p.setShader(edgeGlow);
        float edgeDrive = 0.34f * bass + 0.28f * adaptiveState.beatPulse
                + 0.28f * adaptiveState.bassImpact + 0.10f * wave;
        p.setAlpha((int) (95f + 150f * edgeDrive));
        c.drawRect(0, h * 0.78f, w, h, p);
        p.setShader(null);
    }

    private void glowRing(Canvas c, float cx, float cy, float r, float baseDp, int color, int layers, int a0) {
        p.setStyle(Paint.Style.STROKE);
        for (int k = layers; k >= 1; k--) {
            p.setStrokeWidth(dp(baseDp) + k * dp(3.4f));
            p.setColor(alpha(color, a0 / k));
            c.drawCircle(cx, cy, r, p);
        }
        p.setStrokeWidth(dp(baseDp));
        p.setColor(lighten(color, 0.18f));
        c.drawCircle(cx, cy, r, p);
    }

    // --- 0: circular art, neon ring, mirrored spectrum bars
    private void drawPulse(Canvas c, int w) {
        float cy = regionTop + (regionBottom - regionTop) * 0.52f;
        float r = Math.min(w * 0.30f, (regionBottom - regionTop) * 0.46f);
        float cx = w / 2f;
        float breathe = 1f + 0.012f * bass * energy + 0.006f * adaptiveState.beatPulse;
        float rr = r * breathe;

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF050507);
        c.drawCircle(cx, cy, rr + dp(8), p);
        useArt(rc(cx - rr, cy - rr, cx + rr, cy + rr));
        c.drawCircle(cx, cy, rr, artPaint);
        glowRing(c, cx, cy, rr + dp(8), 2.6f, primary, 5,
                (int) (70 + 60 * bass + 24 * adaptiveState.beatPulse));

        // mirrored bars either side of the circle
        float left = dp(12), inner = cx - rr - dp(26);
        float bw = dp(2.8f), gap = dp(4.4f);
        int n = Math.min(9, Math.max(2, (int) ((inner - left) / (bw + gap))));
        float maxH = rr * 0.80f;
        for (int side = 0; side < 2; side++) {
            for (int i = 0; i < n; i++) {
                float profile = 0.38f + 0.62f * (float) Math.sin((i + 0.6f) / (n + 0.2f) * Math.PI);
                float v = 0.10f + 0.90f * bands[Math.min(BANDS - 1, i * 2 + side)];
                float hh = Math.max(dp(5), v * maxH * profile);
                float x = side == 0 ? inner - (i + 1) * (bw + gap) + gap : w - (inner - (i + 1) * (bw + gap) + gap) - bw;
                rect.set(x, cy - hh, x + bw, cy + hh);
                p.setStyle(Paint.Style.FILL);
                p.setColor(alpha(primary, 70));
                rect2.set(rect);
                rect2.inset(-dp(2f), -dp(2f));
                c.drawRoundRect(rect2, bw, bw, p);
                p.setColor(lighten(primary, 0.06f));
                c.drawRoundRect(rect, bw / 2f, bw / 2f, p);
            }
        }
    }

    // --- 1: Hi-Res rounded card
    private void drawCard(Canvas c, int w) {
        float cardW = w - dp(44);
        float cardH = Math.min(regionBottom - regionTop, cardW * 0.80f);
        float cy = (regionTop + regionBottom) / 2f;
        rect.set((w - cardW) / 2f, cy - cardH / 2f, (w + cardW) / 2f, cy + cardH / 2f);
        float rad = dp(18);

        p.setStyle(Paint.Style.STROKE);
        for (int k = 4; k >= 1; k--) {
            p.setStrokeWidth(k * dp(4f));
            p.setColor(alpha(primary, (int) ((30 + 40 * bass + 18 * adaptiveState.beatPulse) / k)));
            c.drawRoundRect(rect, rad, rad, p);
        }
        useArt(rect);
        c.drawRoundRect(rect, rad, rad, artPaint);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1f));
        p.setColor(alpha(primary, 120));
        c.drawRoundRect(rect, rad, rad, p);

        // "Hi-Res" badge
        String label = "Hi-Res";
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(dp(11f));
        float tw = p.measureText(label);
        float bx1 = rect.right - dp(12), bx0 = bx1 - tw - dp(18);
        float by0 = rect.top + dp(12), by1 = by0 + dp(24);
        p.setColor(0xB3000000);
        rect2.set(bx0, by0, bx1, by1);
        c.drawRoundRect(rect2, dp(7), dp(7), p);
        p.setColor(0xFFFFC83D);
        c.drawText(label, bx0 + dp(9), by0 + dp(16.5f), p);
        p.setTypeface(Typeface.DEFAULT);
    }

    // --- 2: vinyl on a turntable with a swinging tonearm
    private void drawVinyl(Canvas c, int w) {
        float cy = (regionTop + regionBottom) / 2f + dp(6);
        float r = Math.min(w * 0.405f, (regionBottom - regionTop) * 0.47f);
        float cx = w * 0.46f;

        glowRing(c, cx, cy, r + dp(12), 1.6f, primary, 4, 60);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0B0B0E);
        c.drawCircle(cx, cy, r + dp(6), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.4f));
        p.setColor(0xFF2A2A30);
        c.drawCircle(cx, cy, r + dp(6), p);

        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, r, new int[]{0xFF202025, 0xFF0A0A0C, 0xFF030304},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(0.7f));
        int i = 0;
        for (float g = r * 0.42f; g < r * 0.96f; g += dp(3.1f), i++) {
            p.setColor(i % 3 == 0 ? 0x1CFFFFFF : 0x0DFFFFFF);
            c.drawCircle(cx, cy, g, p);
        }
        // static light sheen across the grooves
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(cx, cy);
        path.arcTo(rc(cx - r, cy - r, cx + r, cy + r), -62, 34);
        path.close();
        p.setColor(0x16FFFFFF);
        c.drawPath(path, p);
        path.reset();
        path.moveTo(cx, cy);
        path.arcTo(rect, 118, 34);
        path.close();
        c.drawPath(path, p);

        // rotating label with the artwork
        float lr = r * 0.36f;
        c.save();
        c.rotate(angle, cx, cy);
        useArt(rc(cx - lr, cy - lr, cx + lr, cy + lr));
        c.drawCircle(cx, cy, lr, artPaint);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2f));
        p.setColor(0xFF050506);
        c.drawCircle(cx, cy, lr, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF101013);
        c.drawCircle(cx, cy, r * 0.045f, p);

        // tonearm
        float px = cx + r * 0.92f, py = cy - r * 0.84f;
        float len = r * 1.06f;
        float deg = 12f + (-40f) * armT;                  // rest (off record) -> playing
        double rad = Math.toRadians(deg);
        float tx = px + (float) Math.sin(rad) * len, ty = py + (float) Math.cos(rad) * len;
        float bxw = px - (float) Math.sin(rad) * r * 0.20f, byw = py - (float) Math.cos(rad) * r * 0.20f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(dp(7f));
        p.setColor(0xFF15151A);
        c.drawLine(bxw, byw, tx, ty, p);
        p.setStrokeWidth(dp(4f));
        p.setColor(0xFF5B5B63);
        c.drawLine(px, py, tx, ty, p);
        p.setStrokeWidth(dp(1.2f));
        p.setColor(0x55FFFFFF);
        c.drawLine(px, py, tx, ty, p);
        p.setStrokeWidth(dp(12f));
        p.setColor(0xFF101014);
        c.drawLine(tx - (float) Math.sin(rad) * dp(9), ty - (float) Math.cos(rad) * dp(9), tx, ty, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0E0E11);
        c.drawCircle(px, py, dp(15), p);
        p.setColor(alpha(primary, 230));
        c.drawCircle(px, py, dp(6.5f), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.4f));
        p.setColor(0xFF34343B);
        c.drawCircle(px, py, dp(15), p);
    }

    // --- 3: full-bleed art with a slow push-in, moody scrims
    private void drawMoon(Canvas c, int w, int h) {
        rect.set(0, 0, w, h);
        float s = 1f + (0.025f + 0.018f * adaptiveState.motionIntensity) * energy
                * (0.5f + 0.5f * (float) Math.sin(time * 0.35f + adaptiveState.beatPulse));
        c.save();
        c.scale(s, s, w / 2f, h * 0.35f);
        useArt(rect);
        p.setShader(null);
        c.drawRect(rect, artPaint);
        c.restore();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x33000000);
        c.drawRect(rect, p);
        p.setShader(scrimTop);
        c.drawRect(0, 0, w, h, p);
        p.setShader(scrimBottom);
        c.drawRect(0, 0, w, h, p);
        p.setShader(edgeGlow);
        p.setAlpha((int) (140 + 115 * bass * energy));
        c.drawRect(0, h * 0.78f, w, h, p);
        p.setShader(null);
        p.setAlpha(255);
    }

    // --- 4: neon inverted triangle over the artwork
    private void drawTriangle(Canvas c, int w) {
        float margin = dp(18);
        float availH = regionBottom - regionTop;
        float rh = Math.min(availH, (w - 2 * margin) * 1.02f);
        float cy = (regionTop + regionBottom) / 2f;
        rect.set(margin, cy - rh / 2f, w - margin, cy + rh / 2f);
        float rad = dp(22);

        useArt(rect);
        c.drawRoundRect(rect, rad, rad, artPaint);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawRoundRect(rect, rad, rad, p);

        float cx = rect.centerX();
        float x0 = rect.left + rect.width() * 0.10f, x1 = rect.right - rect.width() * 0.10f;
        float y0 = rect.top + rect.height() * 0.07f, apex = rect.bottom - rect.height() * 0.05f;
        path.reset();
        path.moveTo(x0, y0);
        path.lineTo(x1, y0);
        path.lineTo(cx, apex);
        path.close();

        float pulse = 0.50f + 0.36f * bass * energy + 0.14f * adaptiveState.beatPulse;
        p.setStyle(Paint.Style.FILL);
        p.setColor(alpha(primary, (int) (22 + 26 * pulse)));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        for (int k = 5; k >= 1; k--) {
            p.setStrokeWidth(dp(2.6f) + k * dp(3.6f));
            p.setColor(alpha(primary, (int) ((34 + 44 * pulse) / k)));
            c.drawPath(path, p);
        }
        p.setStrokeWidth(dp(2.6f));
        p.setColor(lighten(primary, 0.22f));
        c.drawPath(path, p);

        // a few crystalline shards
        float rw = rect.width(), rhh = rect.height();
        float[][] shards = {
                {0.03f, 0.58f, 0.13f, 0.42f, 0.15f, 0.66f},
                {0.97f, 0.34f, 0.87f, 0.50f, 0.95f, 0.70f},
                {0.10f, 0.24f, 0.20f, 0.16f, 0.21f, 0.30f}};
        p.setStrokeWidth(dp(1.2f));
        p.setColor(alpha(primary, 150));
        for (float[] s : shards) {
            path.reset();
            path.moveTo(rect.left + rw * s[0], rect.top + rhh * s[1]);
            path.lineTo(rect.left + rw * s[2], rect.top + rhh * s[3]);
            path.lineTo(rect.left + rw * s[4], rect.top + rhh * s[5]);
            path.close();
            c.drawPath(path, p);
        }
        p.setStrokeJoin(Paint.Join.MITER);
    }

    // --- 5: full-bleed desaturated art drenched in red mist
    private void drawUltra(Canvas c, int w, int h) {
        rect.set(0, 0, w, h);
        useArt(rect);
        artPaint.setColorFilter(desaturate);
        c.drawRect(rect, artPaint);
        artPaint.setColorFilter(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x44000000);
        c.drawRect(rect, p);
        float shadowWave = redShadowWave();
        p.setShader(mistLeft);
        float leftDrive = 0.38f * bass * energy
                + 0.34f * adaptiveState.bassImpact
                + 0.18f * adaptiveState.beatPulse + 0.10f * shadowWave;
        p.setAlpha((int) (105f + 145f * leftDrive));
        c.drawRect(rect, p);
        p.setShader(mistRight);
        float rightDrive = 0.38f * adaptiveState.mids
                + 0.34f * adaptiveState.energy + 0.28f * shadowWave;
        p.setAlpha((int) (105f + 145f * rightDrive));
        c.drawRect(rect, p);
        p.setShader(scrimTop);
        c.drawRect(rect, p);
        p.setShader(scrimBottomHeavy);
        c.drawRect(rect, p);
        p.setShader(edgeGlow);
        p.setAlpha((int) (130 + 120 * bass * energy));
        c.drawRect(0, h * 0.78f, w, h, p);
        p.setShader(null);
        p.setAlpha(255);
    }
}
