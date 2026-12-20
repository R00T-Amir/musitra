package ir.mozitara.player;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Small shared helpers. */
public final class Util {

    private Util() {}

    public static String fmtTime(int ms) {
        if (ms < 0) ms = 0;
        int s = ms / 1000;
        int m = s / 60;
        s %= 60;
        if (m >= 60) return String.format(java.util.Locale.US, "%d:%02d:%02d", m / 60, m % 60, s);
        return String.format(java.util.Locale.US, "%d:%02d", m, s);
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Rounded-corner bitmap (androidx-free). */
    public static Bitmap rounded(Bitmap src, float radiusPx) {
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        path.addRoundRect(new RectF(0, 0, src.getWidth(), src.getHeight()), radiusPx, radiusPx, Path.Direction.CW);
        cv.clipPath(path);
        cv.drawBitmap(src, 0, 0, p);
        return out;
    }

    /**
     * registerReceiver for our own app broadcasts. Android 14 (targetSdk 34) hard-crashes
     * with SecurityException unless RECEIVER_NOT_EXPORTED is given for non-system broadcasts —
     * this was the "app dies right after granting permissions" bug on v1.1.0.
     */
    public static void registerLocal(Context c, BroadcastReceiver r, android.content.IntentFilter f) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            c.registerReceiver(r, f);
        }
    }
}
