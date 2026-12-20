package ir.mozitara.player;

import android.appwidget.AppWidgetProvider;

/** 4×2 home-screen widget: art, info, progress, full transport controls. */
public class WidgetProviderLarge extends AppWidgetProvider {
    @Override
    public void onUpdate(android.content.Context c, android.appwidget.AppWidgetManager m, int[] ids) {
        Widgets.updateAll(c);
    }
}
