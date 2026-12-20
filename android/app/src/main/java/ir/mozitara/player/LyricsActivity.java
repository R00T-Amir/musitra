package ir.mozitara.player;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline lyrics — reads the .lrc file sitting next to the audio file and
 * highlights the current line while the song plays. Falls back to plain
 * (unsynced) text when the file has no timestamps.
 */
public class LyricsActivity extends Activity {

    private static final Pattern TIME = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]");
    private static final Pattern META = Pattern.compile("^\\[[a-zA-Z]+:.*\\]");

    private ListView list;
    private TextView lyTitle;
    private ImageButton btnSync;
    private final List<String> lines = new ArrayList<>();
    private final List<Integer> times = new ArrayList<>();   // ms per line, -1 = unsynced
    private boolean synced;
    private boolean autoScroll = true;
    private int current = -1;
    private long loadedFor = -1;
    private BroadcastReceiver rx;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_lyrics);

        list = findViewById(android.R.id.list);
        lyTitle = findViewById(R.id.lyTitle);
        btnSync = findViewById(R.id.btnSync);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnSync.setOnClickListener(v -> {
            autoScroll = !autoScroll;
            btnSync.setColorFilter(autoScroll ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
        });

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (synced && pos >= 0 && pos < times.size() && times.get(pos) >= 0) {
                startService(new Intent(this, PlayerService.class)
                        .setAction(PlayerService.ACT_SEEK_TO).putExtra("pos", times.get(pos)));
            }
        });

        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { tick(); }
        };
    }

    private int color(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private void load() {
        PlayerService.State st = PlayerService.state();
        MusicLibrary.Song s = st.song();
        lines.clear();
        times.clear();
        synced = false;
        current = -1;
        loadedFor = st.songId();
        lyTitle.setText(s == null ? "" : s.title);
        if (s == null || s.path == null) { refreshUi(); return; }
        String lrc = s.path.replaceAll("\\.[^.]+$", "") + ".lrc";
        String text = readFile(lrc);
        if (text == null) text = readFile(s.path.replaceAll("\\.[^.]+$", "") + ".txt");
        if (text == null) {
            lines.add(getString(R.string.no_lyrics));
            refreshUi();
            return;
        }
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || META.matcher(line).find()) continue;
            Matcher m = TIME.matcher(line);
            List<Integer> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                int mm = Integer.parseInt(m.group(1));
                int ss = Integer.parseInt(m.group(2));
                int ms = 0;
                if (m.group(3) != null) {
                    String f = m.group(3);
                    ms = Integer.parseInt(f) * (f.length() == 2 ? 10 : 1);
                }
                stamps.add(mm * 60000 + ss * 1000 + ms);
                lastEnd = m.end();
            }
            String body = stamps.isEmpty() ? line : line.substring(lastEnd).trim();
            if (body.isEmpty()) body = "♪";
            if (stamps.isEmpty()) {
                lines.add(body);
                times.add(-1);
            } else {
                for (int t : stamps) {
                    lines.add(body);
                    times.add(t);
                    synced = true;
                }
            }
        }
        if (synced) {
            // sort lines by timestamp
            List<int[]> idx = new ArrayList<>();
            for (int i = 0; i < times.size(); i++) idx.add(new int[]{times.get(i), i});
            Collections.sort(idx, (x, y) -> Integer.compare(x[0], y[0]));
            List<String> sortedLines = new ArrayList<>();
            List<Integer> sortedTimes = new ArrayList<>();
            for (int[] p : idx) { sortedLines.add(lines.get(p[1])); sortedTimes.add(p[0]); }
            lines.clear(); lines.addAll(sortedLines);
            times.clear(); times.addAll(sortedTimes);
        }
        refreshUi();
    }

    private String readFile(String path) {
        try {
            File f = new File(path);
            if (!f.exists() || f.length() > 2_000_000) return null;
            byte[] buf = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            }
            return new String(buf, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private void tick() {
        PlayerService.State st = PlayerService.state();
        if (st.songId() != loadedFor) { load(); return; }
        if (!synced || !st.hasQueue()) return;
        int pos = st.position;
        int cur = -1;
        for (int i = 0; i < times.size(); i++) {
            if (times.get(i) <= pos) cur = i; else break;
        }
        if (cur != current) {
            current = cur;
            refreshUi();
            if (autoScroll && cur >= 3) list.smoothScrollToPositionFromTop(cur, list.getHeight() / 3, 300);
            else if (autoScroll && cur >= 0) list.smoothScrollToPosition(cur);
        }
    }

    private void refreshUi() {
        list.setAdapter(new LAdapter());
    }

    private class LAdapter extends BaseAdapter {
        public int getCount() { return lines.size(); }
        public Object getItem(int i) { return lines.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup p) {
            TextView t;
            if (cv == null) {
                t = (TextView) LayoutInflater.from(LyricsActivity.this)
                        .inflate(R.layout.item_lyric, p, false);
            } else {
                t = cv.findViewById(R.id.lyricLine);
            }
            t.setText(lines.get(i));
            boolean hot = i == current && synced;
            t.setTextColor(hot ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
            t.setTypeface(null, hot ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            return t;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.registerLocal(this, rx, new IntentFilter(PlayerService.BCAST_STATE));
        load();
        tick();
        btnSync.setColorFilter(autoScroll ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(rx);
    }
}
