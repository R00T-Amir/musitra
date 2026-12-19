package ir.mozitara.player;

import android.content.Context;

/** Tiny preferences helper (theme selection etc.). */
public final class Prefs {

    public static final String[] THEMES = {"Ultras", "Amber", "Amoled", "Light"};
    public static final int[] MINUTES = {0, 15, 30, 45, 60};

    private Prefs() {}

    private static android.content.SharedPreferences p(Context c) {
        return c.getSharedPreferences("mz_prefs", Context.MODE_PRIVATE);
    }

    public static int theme(Context c) { return p(c).getInt("theme", 0); }

    public static void setTheme(Context c, int idx) { p(c).edit().putInt("theme", idx & 3).apply(); }

    public static int styleRes(Context c) {
        String name = "Theme.Mozitara." + THEMES[theme(c)];
        return c.getResources().getIdentifier(name, "style", c.getPackageName());
    }

    public static int timer(Context c) { return p(c).getInt("timer", 0); }

    public static void setTimer(Context c, int min) { p(c).edit().putInt("timer", min).apply(); }
}
