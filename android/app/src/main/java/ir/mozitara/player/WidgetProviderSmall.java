package ir.mozitara.player;

import android.appwidget.AppWidgetProvider;

/** 1×1 home-screen widget: album art + play/pause. */
public class WidgetProviderSmall extends AppWidgetProvider {
    @Override
    public void onUpdate(android.content.Context c, android.appwidget.AppWidgetManager m, int[] ids) {
        Widgets.updateAll(c);
    }
}
