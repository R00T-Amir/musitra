package ir.mozitara.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Live waveform strip (pure view; data arrives via EqualizerManager's Visualizer). */
public class VisualizerView extends View {

    private byte[] wave;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public VisualizerView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStrokeWidth(3f);
        paint.setStyle(Paint.Style.STROKE);
    }

    public void setWave(byte[] w) {
        wave = w;
        postInvalidate();
    }

    public void setColor(int color) {
        paint.setColor(color);
    }

    @Override
    protected void onDraw(Canvas cv) {
        cv.drawColor(0x00000000, android.graphics.PorterDuff.Mode.CLEAR);
        int w = getWidth(), h = getHeight();
        if (wave == null || w == 0) return;
        Path p = new Path();
        int step = Math.max(1, wave.length / Math.max(1, w));
        for (int x = 0, i = 0; x < w; x++, i += step) {
            if (i >= wave.length) break;
            float v = Math.abs(wave[i]) / 128f;
            float y = h / 2f - v * (h / 2f - 4) * (wave[i] < 0 ? -1 : 1);
            if (x == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        cv.drawPath(p, paint);
    }
}
