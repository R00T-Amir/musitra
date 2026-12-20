package ir.mozitara.player;

import android.app.Activity;
import android.content.Intent;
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
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Playlist detail — tap add icon to switch into "add songs" mode. */
public class PlaylistActivity extends Activity {

    private long pid;
    private Store.PList pl;
    private boolean addMode;
    private ListView list;
    private ImageButton btnAdd;
    private TextView plTitle;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_playlist);

        pid = getIntent().getLongExtra("pid", -1);
        pl = Store.playlist(this, pid);
        if (pl == null) {
            Toast.makeText(this, "Playlist not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        list = findViewById(android.R.id.list);
        btnAdd = findViewById(R.id.btnAdd);
        plTitle = findViewById(R.id.plTitle);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnAdd.setOnClickListener(v -> {
            addMode = !addMode;
            btnAdd.setImageResource(addMode ? R.drawable.ic_check : R.drawable.ic_add);
            fill();
        });

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (addMode) {
                List<MusicLibrary.Song> all = MusicLibrary.songs();
                boolean added = Store.addToPlaylist(this, pid, all.get(pos).id);
                Toast.makeText(this, added ? "Added to " + plTitle.getText() : "Already in this playlist",
                        Toast.LENGTH_SHORT).show();
            } else {
                playAt(pos);
            }
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            if (addMode) return false;
            Store.removeFromPlaylist(this, pid, cur().get(pos).id);
            Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show();
            fill();
            return true;
        });

        fill();
    }

    private List<MusicLibrary.Song> cur() {
        return addMode || pl == null ? MusicLibrary.songs() : MusicLibrary.byIds(pl.ids);
    }

    private void playAt(int pos) {
        List<MusicLibrary.Song> songs = cur();
        long[] ids = new long[songs.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = songs.get(i).id;
        startService(new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_SET_QUEUE)
                .putExtra("ids", ids)
                .putExtra("index", pos));
    }

    private void fill() {
        plTitle.setText(pl == null ? "Playlist" : pl.name);
        List<MusicLibrary.Song> songs = cur();
        list.setAdapter(new PAdapter(songs));
    }

    private class PAdapter extends BaseAdapter {
        private final List<MusicLibrary.Song> songs;

        PAdapter(List<MusicLibrary.Song> songs) { this.songs = songs; }

        public int getCount() { return songs.size(); }
        public Object getItem(int i) { return songs.get(i); }
        public long getItemId(int i) { return songs.get(i).id; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(PlaylistActivity.this).inflate(R.layout.item_song, p, false);
            MusicLibrary.Song s = songs.get(i);
            ImageView art = v.findViewById(R.id.rowArt);
            Bitmap bm = MusicLibrary.art(PlaylistActivity.this, s.albumId, 96);
            art.setImageBitmap(bm != null ? bm : Util.rounded(
                    android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.mz_default_art),
                    Util.dp(PlaylistActivity.this, 10)));
            ((TextView) v.findViewById(R.id.rowTitle)).setText(s.title);
            ((TextView) v.findViewById(R.id.rowSub)).setText(s.artist + " • " + Util.fmtTime(s.duration));
            v.findViewById(R.id.rowBadge).setVisibility(View.GONE);
            return v;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        pl = Store.playlist(this, pid);
        fill();
    }
}
