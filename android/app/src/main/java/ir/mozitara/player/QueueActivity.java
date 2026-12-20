package ir.mozitara.player;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/** Current play queue: tap to jump, long-press to remove. */
public class QueueActivity extends Activity {

    private ListView list;
    private BroadcastReceiver rx;
    private final DecimalFormat df = new DecimalFormat("00");

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_queue);

        list = findViewById(android.R.id.list);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnClear).setOnClickListener(v -> {
            startService(new Intent(this, PlayerService.class).setAction(PlayerService.ACT_CLEAR));
            finish();
        });

        list.setOnItemClickListener((p, v, pos, id) ->
                startService(new Intent(this, PlayerService.class)
                        .setAction(PlayerService.ACT_PLAY_INDEX).putExtra("index", pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            startService(new Intent(this, PlayerService.class)
                    .setAction(PlayerService.ACT_REMOVE).putExtra("index", pos));
            return true;
        });

        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { fill(); }
        };
    }

    private void fill() {
        PlayerService.State st = PlayerService.state();
        List<MusicLibrary.Song> songs = new ArrayList<>();
        for (Long id : st.ids) {
            MusicLibrary.Song s = MusicLibrary.byId(id);
            if (s != null) songs.add(s);
        }
        list.setAdapter(new QAdapter(songs, st.index));
    }

    private class QAdapter extends BaseAdapter {
        private final List<MusicLibrary.Song> songs;
        private final int current;

        QAdapter(List<MusicLibrary.Song> songs, int current) {
            this.songs = songs;
            this.current = current;
        }

        public int getCount() { return songs.size(); }
        public Object getItem(int i) { return songs.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(QueueActivity.this).inflate(R.layout.item_song, p, false);
            MusicLibrary.Song s = songs.get(i);
            ImageView art = v.findViewById(R.id.rowArt);
            Bitmap bm = MusicLibrary.art(QueueActivity.this, s.albumId, 96);
            art.setImageBitmap(bm != null ? bm : Util.rounded(
                    android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.mz_default_art),
                    Util.dp(QueueActivity.this, 10)));
            TextView t = v.findViewById(R.id.rowTitle);
            t.setText(df.format(i + 1) + ".  " + s.title);
            t.setTextColor(i == current ? getColor2(R.attr.mzPrimary) : getColor2(R.attr.mzTextMain));
            TextView sub = v.findViewById(R.id.rowSub);
            sub.setText(s.artist + " • " + Util.fmtTime(s.duration));
            sub.setTextColor(i == current ? getColor2(R.attr.mzPrimary) : getColor2(R.attr.mzTextSub));
            v.findViewById(R.id.rowBadge).setVisibility(View.GONE);
            return v;
        }
    }

    private int getColor2(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.registerLocal(this, rx, new IntentFilter(PlayerService.BCAST_STATE));
        fill();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(rx);
    }
}
