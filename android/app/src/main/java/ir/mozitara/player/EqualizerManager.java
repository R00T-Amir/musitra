package ir.mozitara.player;

import android.content.Context;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.media.audiofx.Visualizer;

import java.util.ArrayList;
import java.util.List;

/**
 * Audio effects chain: Equalizer + Bass Boost + Virtualizer + Audio Boost (LoudnessEnhancer).
 * Attached to the player's audio session so effects apply to headphones, Bluetooth and
 * external speaker systems alike. Settings persist locally.
 */
public final class EqualizerManager {

    private static Equalizer eq;
    private static BassBoost bass;
    private static Virtualizer virt;
    private static LoudnessEnhancer loud;
    private static int sessionId = -1;

    private EqualizerManager() {}

    /* ---- persisted settings ---- */
    private static boolean enabled;
    private static int presetIdx = 0;          // 0 = Custom, 1..n = device presets
    private static short[] bandLevels;
    private static int bassStrength = 0, virtStrength = 0, boostMillibels = 0;

    private static String pref(Context c, String k) {
        return c.getSharedPreferences("mz_eq", Context.MODE_PRIVATE).getString(k, null);
    }
    private static void put(Context c, String k, String v) {
        c.getSharedPreferences("mz_eq", Context.MODE_PRIVATE).edit().putString(k, v).apply();
    }

    public static void loadPrefs(Context c) {
        enabled = "1".equals(pref(c, "on"));
        String bl = pref(c, "bands");
        if (bl != null) {
            String[] p = bl.split(",");
            bandLevels = new short[p.length];
            for (int i = 0; i < p.length; i++) bandLevels[i] = Short.parseShort(p[i]);
        }
        presetIdx = Integer.parseInt(pref(c, "preset") == null ? "0" : pref(c, "preset"));
        bassStrength = Integer.parseInt(pref(c, "bass") == null ? "0" : pref(c, "bass"));
        virtStrength = Integer.parseInt(pref(c, "virt") == null ? "0" : pref(c, "virt"));
        boostMillibels = Integer.parseInt(pref(c, "boost") == null ? "0" : pref(c, "boost"));
    }

    public static void savePrefs(Context c) {
        put(c, "on", enabled ? "1" : "0");
        put(c, "preset", String.valueOf(presetIdx));
        if (bandLevels != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < bandLevels.length; i++) sb.append(i == 0 ? "" : ",").append(bandLevels[i]);
            put(c, "bands", sb.toString());
        }
        put(c, "bass", String.valueOf(bassStrength));
        put(c, "virt", String.valueOf(virtStrength));
        put(c, "boost", String.valueOf(boostMillibels));
    }

    /* ---- device effects ---- */

    /** (Re)create effects on the given audio session; id < 0 = new session. */
    public static void attach(Context c, int newSessionId) {
        if (newSessionId == sessionId && eq != null) return;
        release();
        sessionId = newSessionId;
        loadPrefs(c);
        try {
            eq = new Equalizer(0, sessionId);
            if (bandLevels == null || bandLevels.length != eq.getNumberOfBands()) {
                bandLevels = new short[eq.getNumberOfBands()];
                for (int i = 0; i < bandLevels.length; i++) bandLevels[i] = eq.getBandLevel((short) i);
            }
            bass = new BassBoost(0, sessionId);
            virt = new Virtualizer(0, sessionId);
            try { loud = new LoudnessEnhancer(sessionId); } catch (Exception e) { loud = null; }
            apply(c);
        } catch (Exception e) {
            release();
        }
    }

    public static void release() {
        try { if (eq != null) eq.release(); } catch (Exception ignored) {}
        try { if (bass != null) bass.release(); } catch (Exception ignored) {}
        try { if (virt != null) virt.release(); } catch (Exception ignored) {}
        try { if (loud != null) loud.release(); } catch (Exception ignored) {}
        try { if (vis != null) vis.release(); } catch (Exception ignored) {}
        eq = null; bass = null; virt = null; loud = null; vis = null;
    }

    private static void apply(Context c) {
        try {
            if (eq != null) {
                eq.setEnabled(enabled);
                for (short i = 0; i < bandLevels.length; i++) eq.setBandLevel(i, bandLevels[i]);
            }
            if (bass != null) { bass.setEnabled(enabled); bass.setStrength((short) bassStrength); }
            if (virt != null) { virt.setEnabled(enabled); virt.setStrength((short) virtStrength); }
            if (loud != null) { loud.setEnabled(enabled && boostMillibels > 0); loud.setTargetGain(boostMillibels); }
        } catch (Exception ignored) {
        }
    }

    public static boolean enabled() { return enabled; }

    /** Audio session id the effects chain is attached to (for the visualizer). */
    public static int currentSession() { return sessionId; }

    public static void setEnabled(Context c, boolean on) {
        enabled = on;
        apply(c);
        savePrefs(c);
    }

    /* ---- equalizer bands ---- */

    public static int bandCount() { return eq == null ? 0 : eq.getNumberOfBands(); }

    public static int bandMinMilli() { return eq == null ? -1500 : eq.getBandLevelRange()[0]; }

    public static int bandMaxMilli() { return eq == null ? 1500 : eq.getBandLevelRange()[1]; }

    public static int bandLevel(int i) { return eq == null ? 0 : (bandLevels != null ? bandLevels[i] : 0); }

    public static String bandLabel(int i) {
        if (eq == null) return "";
        int mHz = eq.getCenterFreq((short) i) / 1000; // milliHz → Hz
        return mHz >= 1000 ? (mHz / 1000) + " kHz" : mHz + " Hz";
    }

    public static void setBand(Context c, int i, int milliBel) {
        if (bandLevels != null) bandLevels[i] = (short) milliBel;
        try { if (eq != null) eq.setBandLevel((short) i, (short) milliBel); } catch (Exception ignored) {}
        presetIdx = 0;
        savePrefs(c);
    }

    public static List<String> presetNames() {
        List<String> out = new ArrayList<>();
        out.add("Custom");
        if (eq != null) {
            try {
                for (short p = 0; p < eq.getNumberOfPresets(); p++) out.add(eq.getPresetName(p));
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static int presetIndex() { return presetIdx; }

    public static void applyPreset(Context c, int idx) {
        presetIdx = idx;
        if (idx > 0 && eq != null) {
            try {
                eq.usePreset((short) (idx - 1));
                for (short i = 0; i < bandLevels.length; i++) bandLevels[i] = eq.getBandLevel(i);
            } catch (Exception ignored) {}
        }
        savePrefs(c);
    }

    /* ---- bass / virtualizer / boost ---- */

    public static int bass() { return bassStrength; }

    public static void setBass(Context c, int v) {
        bassStrength = v;
        try { if (bass != null) bass.setStrength((short) v); } catch (Exception ignored) {}
        savePrefs(c);
    }

    public static int virt() { return virtStrength; }

    public static void setVirt(Context c, int v) {
        virtStrength = v;
        try { if (virt != null) virt.setStrength((short) v); } catch (Exception ignored) {}
        savePrefs(c);
    }

    public static int boost() { return boostMillibels; }

    public static void setBoost(Context c, int milliBels) {
        boostMillibels = milliBels;
        try {
            if (loud != null) { loud.setTargetGain(milliBels); loud.setEnabled(enabled && milliBels > 0); }
        } catch (Exception ignored) {}
        savePrefs(c);
    }

    /* ---- visualizer ---- */

    private static Visualizer vis;

    public static boolean startVisualizer(Visualizer.OnDataCaptureListener l, int rate) {
        if (sessionId < 0 || vis != null) return false;
        try {
            vis = new Visualizer(sessionId);
            vis.setCaptureSize(Visualizer.getCaptureSizeRange()[1]);
            vis.setDataCaptureListener(l, rate, true, false);
            vis.setEnabled(true);
            return true;
        } catch (Exception e) {
            vis = null;
            return false;
        }
    }

    public static void stopVisualizer() {
        try { if (vis != null) vis.setEnabled(false); } catch (Exception ignored) {}
        try { if (vis != null) vis.release(); } catch (Exception ignored) {}
        vis = null;
    }
}
