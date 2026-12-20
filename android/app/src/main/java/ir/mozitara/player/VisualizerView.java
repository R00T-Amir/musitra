package ir.mozitara.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** Bottom-aligned red spectrum bars with a dotted baseline (the Hi-Res style strip). */
public class VisualizerView extends View {
    private static final int BARS = 44;

    private final float[] bands = new float[NowPlayingStageView.BANDS];
    private final float[] target = new float[NowPlayingStageView.BANDS];
    private final AdaptiveMusicEngine adaptive = new AdaptiveMusicEngine();
    private AdaptiveMusicEngine.State adaptiveState = new AdaptiveMusicEngine.State();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int accent = 0xFFF3123F;
    private boolean playing;
    private long lastFftMs, lastNs;
    private float time, energy = 0.14f;
    private Shader gradient;

    public VisualizerView(Context c, AttributeSet a) { super(c, a); }

    public void setColor(int color) { accent = color; gradient = null; invalidate(); }

    public void setPlaying(boolean value) {
        if (playing == value) return;
        playing = value;
        invalidate();
    }

    public void setSpectrum(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        fftToBands(fft, target);
        adaptive.onFft(fft);
        lastFftMs = System.currentTimeMillis();
        postInvalidateOnAnimation();
    }

    /** Updates the spectrum from PCM decoded from the current track file. */
    public void setBands(float[] values) {
        if (values == null || values.length < bands.length) return;
        System.arraycopy(values, 0, target, 0, bands.length);
        adaptive.onBands(values);
        lastFftMs = System.currentTimeMillis();
        postInvalidateOnAnimation();
    }

    /** Maps raw Visualizer FFT bytes onto {@code out.length} log-spaced 0..1 bands. */
    public static void fftToBands(byte[] fft, float[] out) {
        int n = out.length;
        int bins = fft.length / 2;
        for (int i = 0; i < n; i++) {
            float lo = (float) Math.pow(i / (float) n, 2.0) * bins * 0.55f + 1f;
            float hi = (float) Math.pow((i + 1) / (float) n, 2.0) * bins * 0.55f + 1f;
            int a = Math.min(bins - 1, (int) lo);
            int b = Math.min(bins - 1, Math.max(a + 1, (int) hi));
            float mx = 0;
            for (int k = a; k <= b; k++) {
                float mag = (float) Math.hypot(fft[2 * k], fft[2 * k + 1]);
                if (mag > mx) mx = mag;
            }
            out[i] = Math.min(1f, (float) Math.pow(mx / 100f, 0.7));
        }
    }

    private float synthetic(int i) {
        float a = 0.5f + 0.5f * (float) Math.sin(time * (2.4f + (i % 6) * 0.31f) + i * 0.7f);
        float b = 0.55f + 0.45f * (float) Math.sin(time * 1.1f + i * 0.29f);
        return 0.08f + 0.9f * a * b;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.05f, (now - lastNs) / 1e9f);
        lastNs = now;
        time += dt;
        adaptiveState = adaptive.update(dt, playing);
        float energyTarget = adaptiveState.hasSignal
                ? 0.16f + adaptiveState.energy * 0.84f : 0.12f;
        energy += (energyTarget - energy) * Math.min(1f, dt * 4f);
        boolean real = playing && (System.currentTimeMillis() - lastFftMs) < 500;
        float rise = 1f - (float) Math.exp(-dt * 20f), fall = 1f - (float) Math.exp(-dt * 7f);
        for (int i = 0; i < bands.length; i++) {
            float t = real ? target[i] : 0.025f;
            if (real) t = Math.min(1f, t * adaptiveState.visualizerGain);
            bands[i] += (t - bands[i]) * (t > bands[i] ? rise : fall);
        }

        if (gradient == null) {
            gradient = new LinearGradient(0, 0, 0, h,
                    new int[]{0xFFFF8A9C, accent, (accent & 0x00FFFFFF) | 0x66000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        float base = h - getResources().getDisplayMetrics().density * 4f;
        float slot = w / (float) BARS;
        float bw = slot * 0.46f;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(gradient);
        for (int i = 0; i < BARS; i++) {
            // spread bars across the band range, mirrored so the loudest sits in the middle
            float pos = Math.abs((i - (BARS - 1) / 2f) / ((BARS - 1) / 2f));
            int band = Math.min(bands.length - 1, (int) (pos * (bands.length - 1)));
            float v = bands[band] * (0.55f + 0.45f * (1f - pos * 0.6f));
            v *= 1f + adaptiveState.beatPulse * 0.045f;
            float bh = Math.max(slot * 0.5f, v * (base - 2f));
            float x = i * slot + (slot - bw) / 2f;
            r.set(x, base - bh, x + bw, base);
            c.drawRoundRect(r, bw / 2f, bw / 2f, paint);
        }
        paint.setShader(null);
        paint.setColor((accent & 0x00FFFFFF) | 0x80000000);
        float dot = getResources().getDisplayMetrics().density * 1.1f;
        for (int i = 0; i < BARS * 2; i++) {
            c.drawCircle(i * (slot / 2f) + slot / 4f, base + dot * 2f, dot * 0.6f, paint);
        }

        if (playing || energy > 0.135f) postInvalidateOnAnimation();
    }
}
