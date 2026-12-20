package ir.mozitara.player;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Favorites, playlists, play counts, last-played — persisted locally as JSON. */
public final class Store {

    public static final class PList {
        public long id;
        public String name;
        public List<Long> ids = new ArrayList<>();
    }

    private static final Set<Long> FAVS = new HashSet<>();
    private static final List<PList> PLAYLISTS = new ArrayList<>();
    private static final Map<Long, Integer> COUNTS = new HashMap<>();
    private static final Map<Long, Long> LAST = new LinkedHashMap<>();
    private static boolean loaded = false;

    private Store() {}

    private static File file(Context c) { return new File(c.getFilesDir(), "mozitara_store.json"); }

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        try (FileInputStream in = new FileInputStream(file(c))) {
            byte[] buf = new byte[65536];
            StringBuilder sb = new StringBuilder();
            int n;
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
            JSONObject root = new JSONObject(sb.toString());
            JSONArray fa = root.optJSONArray("favs");
            if (fa != null) for (int i = 0; i < fa.length(); i++) FAVS.add(fa.getLong(i));
            JSONArray pl = root.optJSONArray("playlists");
            if (pl != null) for (int i = 0; i < pl.length(); i++) {
                JSONObject o = pl.getJSONObject(i);
                PList p = new PList();
                p.id = o.getLong("id");
                p.name = o.getString("name");
                JSONArray ids = o.getJSONArray("ids");
                for (int j = 0; j < ids.length(); j++) p.ids.add(ids.getLong(j));
                PLAYLISTS.add(p);
            }
            JSONObject co = root.optJSONObject("counts");
            if (co != null) {
                java.util.Iterator<String> it = co.keys();
                while (it.hasNext()) { String k = it.next(); COUNTS.put(Long.parseLong(k), co.getInt(k)); }
            }
            JSONObject lo = root.optJSONObject("last");
            if (lo != null) {
                java.util.Iterator<String> it = lo.keys();
                while (it.hasNext()) { String k = it.next(); LAST.put(Long.parseLong(k), lo.getLong(k)); }
            }
        } catch (Exception ignored) {
        }
    }

    private static synchronized void save(Context c) {
        try (FileWriter w = new FileWriter(file(c))) {
            w.write(buildJson().toString());
        } catch (Exception ignored) {
        }
    }

    /** All library data as JSON (also used for backups). */
    private static JSONObject buildJson() {
        try {
            JSONObject root = new JSONObject();
            JSONArray fa = new JSONArray();
            for (Long id : FAVS) fa.put(id);
            root.put("favs", fa);
            JSONArray pl = new JSONArray();
            for (PList p : PLAYLISTS) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                JSONArray ids = new JSONArray();
                for (Long id : p.ids) ids.put(id);
                o.put("ids", ids);
                pl.put(o);
            }
            root.put("playlists", pl);
            JSONObject co = new JSONObject();
            for (Map.Entry<Long, Integer> e : COUNTS.entrySet()) co.put(String.valueOf(e.getKey()), e.getValue());
            root.put("counts", co);
            JSONObject lo = new JSONObject();
            for (Map.Entry<Long, Long> e : LAST.entrySet()) lo.put(String.valueOf(e.getKey()), e.getValue());
            root.put("last", lo);
            return root;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static synchronized JSONObject exportJson(Context c) {
        load(c);
        return buildJson();
    }

    /** Merge a backup into the current data; returns a short summary. */
    public static synchronized String importJson(Context c, JSONObject root) {
        load(c);
        int favs = 0, pls = 0;
        try {
            JSONArray fa = root.optJSONArray("favs");
            if (fa != null) for (int i = 0; i < fa.length(); i++) {
                long id = fa.getLong(i);
                if (!FAVS.contains(id)) { FAVS.add(id); favs++; }
            }
            JSONArray pl = root.optJSONArray("playlists");
            if (pl != null) for (int i = 0; i < pl.length(); i++) {
                JSONObject o = pl.getJSONObject(i);
                String name = o.optString("name", "Playlist");
                PList target = null;
                for (PList p : PLAYLISTS) if (p.name.equalsIgnoreCase(name)) { target = p; break; }
                if (target == null) {
                    target = new PList();
                    target.id = o.optLong("id", System.currentTimeMillis());
                    target.name = name;
                    PLAYLISTS.add(target);
                    pls++;
                }
                JSONArray ids = o.optJSONArray("ids");
                if (ids != null) for (int j = 0; j < ids.length(); j++) {
                    long id = ids.getLong(j);
                    if (!target.ids.contains(id)) target.ids.add(id);
                }
            }
            JSONObject co = root.optJSONObject("counts");
            if (co != null) {
                java.util.Iterator<String> it = co.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long id = Long.parseLong(k);
                    int v = co.getInt(k);
                    if (v > (COUNTS.containsKey(id) ? COUNTS.get(id) : 0)) COUNTS.put(id, v);
                }
            }
            JSONObject lo = root.optJSONObject("last");
            if (lo != null) {
                java.util.Iterator<String> it = lo.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long id = Long.parseLong(k);
                    long v = lo.getLong(k);
                    Long cur = LAST.get(id);
                    if (cur == null || v > cur) LAST.put(id, v);
                }
            }
            save(c);
        } catch (Exception ignored) {
        }
        return favs + " favorites, " + pls + " new playlists";
    }

    public static synchronized void toggleFav(Context c, long id) {
        load(c);
        if (FAVS.contains(id)) FAVS.remove(id); else FAVS.add(id);
        save(c);
    }

    public static synchronized boolean isFav(Context c, long id) {
        load(c);
        return FAVS.contains(id);
    }

    public static synchronized List<Long> favIds(Context c) {
        load(c);
        return new ArrayList<>(FAVS);
    }

    public static synchronized PList createPlaylist(Context c, String name) {
        load(c);
        PList p = new PList();
        long nextId = System.currentTimeMillis();
        while (playlist(c, nextId) != null) nextId++;
        p.id = nextId;
        p.name = name == null || name.trim().isEmpty() ? "Playlist " + (PLAYLISTS.size() + 1) : name.trim();
        PLAYLISTS.add(p);
        save(c);
        return p;
    }

    public static synchronized List<PList> playlists(Context c) {
        load(c);
        return new ArrayList<>(PLAYLISTS);
    }

    public static synchronized PList playlist(Context c, long id) {
        load(c);
        for (PList p : PLAYLISTS) if (p.id == id) return p;
        return null;
    }

    public static synchronized boolean addToPlaylist(Context c, long pid, long songId) {
        load(c);
        PList p = playlist(c, pid);
        if (p == null || p.ids.contains(songId)) return false;
        p.ids.add(songId);
        save(c);
        return true;
    }

    public static synchronized void removeFromPlaylist(Context c, long pid, long songId) {
        load(c);
        PList p = playlist(c, pid);
        if (p != null) { p.ids.remove(songId); save(c); }
    }

    public static synchronized void deletePlaylist(Context c, long pid) {
        load(c);
        for (int i = 0; i < PLAYLISTS.size(); i++) {
            if (PLAYLISTS.get(i).id == pid) { PLAYLISTS.remove(i); save(c); return; }
        }
    }

    public static synchronized void bump(Context c, long id) {
        load(c);
        COUNTS.put(id, (COUNTS.containsKey(id) ? COUNTS.get(id) : 0) + 1);
        LAST.remove(id);
        LAST.put(id, System.currentTimeMillis());
        save(c);
    }

    public static synchronized List<Long> recentIds(Context c, int n) {
        load(c);
        List<Map.Entry<Long, Long>> es = new ArrayList<>(LAST.entrySet());
        es.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
        List<Long> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, es.size()); i++) out.add(es.get(i).getKey());
        return out;
    }

    public static synchronized List<Long> topIds(Context c, int n) {
        load(c);
        List<Map.Entry<Long, Integer>> es = new ArrayList<>(COUNTS.entrySet());
        es.sort((x, y) -> Integer.compare(y.getValue(), x.getValue()));
        List<Long> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, es.size()); i++) out.add(es.get(i).getKey());
        return out;
    }
}
