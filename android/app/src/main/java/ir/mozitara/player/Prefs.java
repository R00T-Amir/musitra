package ir.mozitara.player;

import android.content.Context;

/** Tiny preferences helper (theme selection etc.). */
public final class Prefs {

    public static final String[] THEMES = {"Ultras", "Amber"};
    public static final int[] MINUTES = {0, 15, 30, 45, 60};

    private Prefs() {}

    private static android.content.SharedPreferences p(Context c) {
        return c.getSharedPreferences("mz_prefs", Context.MODE_PRIVATE);
    }

    public static int theme(Context c) { return Math.max(0, Math.min(THEMES.length - 1, p(c).getInt("theme", 0))); }

    public static void setTheme(Context c, int idx) { p(c).edit().putInt("theme", Math.max(0, Math.min(THEMES.length - 1, idx))).apply(); }

    public static int styleRes(Context c) {
        String name = "Theme.Mozitara." + THEMES[theme(c)];
        return c.getResources().getIdentifier(name, "style", c.getPackageName());
    }

    public static int timer(Context c) { return p(c).getInt("timer", 0); }

    public static void setTimer(Context c, int min) { p(c).edit().putInt("timer", min).apply(); }

    public static boolean crossfade(Context c) { return p(c).getBoolean("crossfade", false); }
    public static void setCrossfade(Context c, boolean b) { p(c).edit().putBoolean("crossfade", b).apply(); }
    public static boolean gapless(Context c) { return p(c).getBoolean("gapless", false); }
    public static void setGapless(Context c, boolean b) { p(c).edit().putBoolean("gapless", b).apply(); }

    /** Playback speed in percent (50..200, 100 = normal). */
    public static int speedPct(Context c) { return p(c).getInt("speed", 100); }
    public static void setSpeed(Context c, int pct) { p(c).edit().putInt("speed", Math.max(50, Math.min(200, pct))).apply(); }

    /** Folders hidden from the library. */
    public static java.util.Set<String> excluded(Context c) {
        return p(c).getStringSet("excluded", new java.util.HashSet<>());
    }
    public static void setExcluded(Context c, java.util.Set<String> s) {
        p(c).edit().putStringSet("excluded", new java.util.HashSet<>(s)).apply();
    }

    /** Repeat mode: 0 = off, 1 = repeat all, 2 = repeat one. */
    public static int repeat(Context c) { return p(c).getInt("repeat", 1); }
    public static void setRepeat(Context c, int r) { p(c).edit().putInt("repeat", r).apply(); }
    public static boolean shuffle(Context c) { return p(c).getBoolean("shuffle", false); }
    public static void setShuffle(Context c, boolean b) { p(c).edit().putBoolean("shuffle", b).apply(); }

    /** Whether the home hero banner has been dismissed by the user. */
    public static boolean homeHeroDismissed(Context c) {
        return p(c).getBoolean("home_hero_dismissed", false);
    }
    public static void setHomeHeroDismissed(Context c, boolean dismissed) {
        p(c).edit().putBoolean("home_hero_dismissed", dismissed).apply();
    }

    /** Six independent Now Playing presentations. Pulse is the first-run default. */
    public static int playerMode(Context c) {
        return Math.max(0, Math.min(5, p(c).getInt("player_mode_v3", 0)));
    }
    public static void setPlayerMode(Context c, int mode) {
        p(c).edit().putInt("player_mode_v3", Math.max(0, Math.min(5, mode))).apply();
    }
}