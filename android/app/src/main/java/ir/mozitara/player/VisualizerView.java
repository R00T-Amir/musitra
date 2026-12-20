package ir.mozitara.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** On-device audio visualizer for waveform and FFT spectrum modes. */
public class VisualizerView extends View {

    private byte[] wave;
    private boolean spectrum;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public VisualizerView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStrokeWidth(3f);
        paint.setStyle(Paint.Style.STROKE);
    }

    public void setWave(byte[] w) {
        wave = w;
        spectrum = false;
        postInvalidate();
    }

    public void setSpectrum(byte[] fft) {
        wave = fft;
        spectrum = true;
        postInvalidate();
    }

    public void setColor(int color) {
        paint.setColor(color);
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (wave == null || w <= 0 || h <= 0) return;
        if (spectrum) {
            paint.setStyle(Paint.Style.FILL);
            int bins = Math.max(1, Math.min(48, wave.length / 2));
            float slot = w / (float) bins;
            float gap = Math.max(2f, slot * 0.18f);
            for (int i = 1; i <= bins; i++) {
                int at = i * 2;
                if (at + 1 >= wave.length) break;
                float re = wave[at], im = wave[at + 1];
                float magnitude = (float) Math.sqrt(re * re + im * im);
                float normalized = Math.min(1f, magnitude / 90f);
                float bar = Math.max(3f, normalized * (h - 4));
                float left = (i - 1) * slot + gap / 2f;
                cv.drawRoundRect(new RectF(left, h - bar, left + slot - gap, h),
                        Math.min(5f, (slot - gap) / 2f), Math.min(5f, (slot - gap) / 2f), paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            return;
        }
        Path p = new Path();
        int step = Math.max(1, wave.length / Math.max(1, w));
        for (int x = 0, i = 0; x < w; x++, i += step) {
            if (i >= wave.length) break;
            float v = wave[i] / 128f;
            float y = h / 2f - v * (h / 2f - 4);
            if (x == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        cv.drawPath(p, paint);
    }
}