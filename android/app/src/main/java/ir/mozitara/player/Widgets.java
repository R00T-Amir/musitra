package ir.mozitara.player;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.widget.RemoteViews;

/**
 * Updates all three home-screen widgets from the current PlayerService state.
 * Always renders on a dark card so it looks good on any wallpaper.
 */
public final class Widgets {

    public static final String W_PLAY = "ir.mozitara.widget.PLAY";
    public static final String W_NEXT = "ir.mozitara.widget.NEXT";
    public static final String W_PREV = "ir.mozitara.widget.PREV";
    public static final String W_SHUFFLE = "ir.mozitara.widget.SHUFFLE";
    public static final String W_REPEAT = "ir.mozitara.widget.REPEAT";
    public static final String W_OPEN = "ir.mozitara.widget.OPEN";

    private Widgets() {}

    private static RemoteViews buildSmall(Context c, PlayerService.State st) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_1x1);
        Bitmap art = artOf(c, st);
        if (art != null) v.setImageViewBitmap(R.id.wArt, Util.rounded(art, Util.dp(c, 14)));
        else v.setImageViewResource(R.id.wArt, R.drawable.mz_default_art);
        v.setImageViewResource(R.id.wPlay, st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        v.setOnClickPendingIntent(R.id.wPlay, PlayerService.widgetPI(c, W_PLAY));
        v.setOnClickPendingIntent(R.id.wArt, PlayerService.widgetPI(c, W_OPEN));
        return v;
    }

    private static RemoteViews buildMedium(Context c, PlayerService.State st) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_4x1);
        Bitmap art = artOf(c, st);
        if (art != null) v.setImageViewBitmap(R.id.wArt, Util.rounded(art, Util.dp(c, 12)));
        else v.setImageViewResource(R.id.wArt, R.drawable.mz_default_art);
        v.setTextViewText(R.id.wTitle, st.title());
        v.setTextViewText(R.id.wArtist, st.artist());
        v.setImageViewResource(R.id.wPlay, st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        v.setOnClickPendingIntent(R.id.wPlay, PlayerService.widgetPI(c, W_PLAY));
        v.setOnClickPendingIntent(R.id.wNext, PlayerService.widgetPI(c, W_NEXT));
        v.setOnClickPendingIntent(R.id.wPrev, PlayerService.widgetPI(c, W_PREV));
        v.setOnClickPendingIntent(R.id.wArt, PlayerService.widgetPI(c, W_OPEN));
        return v;
    }

    private static RemoteViews buildLarge(Context c, PlayerService.State st) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_4x2);
        Bitmap art = artOf(c, st);
        if (art != null) v.setImageViewBitmap(R.id.wArt, Util.rounded(art, Util.dp(c, 14)));
        else v.setImageViewResource(R.id.wArt, R.drawable.mz_default_art);
        v.setTextViewText(R.id.wTitle, st.title());
        v.setTextViewText(R.id.wArtist, st.artist());
        v.setImageViewResource(R.id.wPlay, st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        int prog = st.duration > 0 ? (int) (st.position * 1000L / st.duration) : 0;
        v.setProgressBar(R.id.wProgress, 1000, prog, false);
        v.setTextViewText(R.id.wTime, Util.fmtTime(st.position) + " / " + Util.fmtTime(st.duration));
        v.setOnClickPendingIntent(R.id.wPlay, PlayerService.widgetPI(c, W_PLAY));
        v.setOnClickPendingIntent(R.id.wNext, PlayerService.widgetPI(c, W_NEXT));
        v.setOnClickPendingIntent(R.id.wPrev, PlayerService.widgetPI(c, W_PREV));
        v.setOnClickPendingIntent(R.id.wShuffle, PlayerService.widgetPI(c, W_SHUFFLE));
        v.setOnClickPendingIntent(R.id.wRepeat, PlayerService.widgetPI(c, W_REPEAT));
        v.setOnClickPendingIntent(R.id.wArt, PlayerService.widgetPI(c, W_OPEN));
        return v;
    }

    private static Bitmap artOf(Context c, PlayerService.State st) {
        return st.albumId() > 0 ? MusicLibrary.art(c, st.albumId(), 256) : null;
    }

    public static void updateAll(Context c) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(c);
        PlayerService.State st = PlayerService.state();
        push(c, mgr, WidgetProviderSmall.class, buildSmall(c, st));
        push(c, mgr, WidgetProviderMedium.class, buildMedium(c, st));
        push(c, mgr, WidgetProviderLarge.class, buildLarge(c, st));
    }

    private static void push(Context c, AppWidgetManager mgr, Class<?> cls, RemoteViews v) {
        int[] ids = mgr.getAppWidgetIds(new ComponentName(c, cls));
        if (ids != null && ids.length > 0) mgr.updateAppWidget(ids, v);
    }
}
