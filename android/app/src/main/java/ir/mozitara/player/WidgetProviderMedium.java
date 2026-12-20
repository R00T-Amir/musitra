package ir.mozitara.player;

import android.appwidget.AppWidgetProvider;

/** 4×1 home-screen widget: art, title/artist, prev/play/next. */
public class WidgetProviderMedium extends AppWidgetProvider {
    @Override
    public void onUpdate(android.content.Context c, android.appwidget.AppWidgetManager m, int[] ids) {
        Widgets.updateAll(c);
    }
}
