package ir.mozitara.player;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/**
 * Library / Search / Settings. Songs play through PlayerService.
 */
public class MainActivity extends Activity {

    private static final int REQ_AUDIO = 11;
    private static final String[] CATS = {"Songs", "Albums", "Artists", "Genres", "Folders",
            "Favorites", "Recent", "Most Played", "Playlists"};

    private ListView list;
    private LinearLayout chips;
    private TextView txtTitle, txtEmpty;
    private EditText txtSearch;
    private ImageButton btnBack, btnTopAction;
    private View mini;
    private ImageView miniArt;
    private TextView miniTitle, miniArtist;
    private ImageButton miniPlay;
    private Button navLibrary, navSearch, navSettings;

    private int tab = 0;
    private String category = "Songs";
    private final ArrayDeque<Object[]> stack = new ArrayDeque<>(); // {type, arg}
    private List<MusicLibrary.Song> curSongs = new ArrayList<>();
    private List<MusicLibrary.Group> curGroups = new ArrayList<>();
    private List<Store.PList> curLists = new ArrayList<>();
    private boolean addMode = false;   // PlaylistActivity handled separately

    private BroadcastReceiver stateRx;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        list = findViewById(android.R.id.list);
        chips = findViewById(R.id.chips);
        HorizontalScrollView chipsScroll = findViewById(R.id.chipsScroll);
        txtTitle = findViewById(R.id.txtTitle);
        txtEmpty = findViewById(R.id.txtEmpty);
        txtSearch = findViewById(R.id.txtSearch);
        btnBack = findViewById(R.id.btnBack);
        btnTopAction = findViewById(R.id.btnTopAction);
        mini = findViewById(R.id.mini);
        miniArt = findViewById(R.id.miniArt);
        miniTitle = findViewById(R.id.miniTitle);
        miniArtist = findViewById(R.id.miniArtist);
        miniPlay = findViewById(R.id.miniPlay);
        navLibrary = findViewById(R.id.navLibrary);
        navSearch = findViewById(R.id.navSearch);
        navSettings = findViewById(R.id.navSettings);

        btnBack.setOnClickListener(v -> { if (!stack.isEmpty()) { stack.pop(); render(); } });
        mini.setOnClickListener(v -> startActivity(new Intent(this, NowPlayingActivity.class)));
        miniPlay.setOnClickListener(v -> svc(PlayerService.ACT_PLAY_PAUSE));
        findViewById(R.id.miniNext).setOnClickListener(v -> svc(PlayerService.ACT_NEXT));
        navLibrary.setOnClickListener(v -> switchTab(0));
        navSearch.setOnClickListener(v -> switchTab(1));
        navSettings.setOnClickListener(v -> switchTab(2));
        btnTopAction.setOnClickListener(v -> switchTab(1));

        txtSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c2) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c2) {}
            public void afterTextChanged(Editable s) { render(); }
        });

        list.setOnItemClickListener((p, v, pos, id) -> onItemClick(pos));
        list.setOnItemLongClickListener((p, v, pos, id) -> { onItemLong(pos); return true; });

        buildChips();
        switchTab(0);
    }

    private void svc(String action) {
        startService(new Intent(this, PlayerService.class).setAction(action));
    }

    private void switchTab(int t) {
        tab = t;
        navLibrary.setTextColor(t == 0 ? color(R.attr.mzChipOn) : color(R.attr.mzChipOff));
        navSearch.setTextColor(t == 1 ? color(R.attr.mzChipOn) : color(R.attr.mzChipOff));
        navSettings.setTextColor(t == 2 ? color(R.attr.mzChipOn) : color(R.attr.mzChipOff));
        txtSearch.setVisibility(t == 1 ? View.VISIBLE : View.GONE);
        chips.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
        btnTopAction.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
        if (t == 1) { txtTitle.setText(R.string.search); txtSearch.requestFocus(); }
        else if (t == 2) txtTitle.setText(R.string.settings);
        else txtTitle.setText(R.string.app_name);
        render();
    }

    private int color(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private void buildChips() {
        chips.removeAllViews();
        int pad = Util.dp(this, 10);
        for (final String c : CATS) {
            Button b = new Button(this, null, 0);
            b.setText(c);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setTypeface(null, android.graphics.Typeface.BOLD);
            b.setPadding(pad, pad / 2, pad, pad / 2);
            b.setBackgroundResource(R.drawable.bg_chip);
            b.setTextColor(c.equals(category) ? color(R.attr.mzChipOn) : color(R.attr.mzChipOff));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Util.dp(this, 8);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                category = c;
                stack.clear();
                buildChips();
                render();
            });
            chips.addView(b);
        }
    }

    /* ---------- rendering ---------- */

    private void render() {
        if (tab == 0) renderLibrary();
        else if (tab == 1) {
            curSongs = MusicLibrary.search(txtSearch.getText().toString());
            list.setAdapter(new SongAdapter(curSongs, false));
            empty(curSongs.isEmpty());
            txtTitle.setText(getString(R.string.search) + " — " + curSongs.size());
        } else renderSettings();
    }

    private void renderLibrary() {
        btnBack.setVisibility(stack.isEmpty() ? View.GONE : View.VISIBLE);
        String type = "cat";
        Object arg = category;
        if (!stack.isEmpty()) {
            Object[] top = stack.peek();
            type = (String) top[0];
            arg = top[1];
        }

        if ("cat".equals(type)) {
            String c = (String) arg;
            txtTitle.setText(R.string.app_name);
            switch (c) {
                case "Songs":
                    curSongs = MusicLibrary.songs();
                    list.setAdapter(new SongAdapter(curSongs, false));
                    break;
                case "Albums":
                    curGroups = new ArrayList<>(MusicLibrary.songs().isEmpty()
                            ? new ArrayList<>() : albumGroups());
                    list.setAdapter(new SectionAdapter(curGroups));
                    break;
                case "Artists":
                    curGroups = artistGroups();
                    list.setAdapter(new SectionAdapter(curGroups));
                    break;
                case "Genres":
                    curGroups = MusicLibrary.genres(this);
                    list.setAdapter(new SectionAdapter(curGroups));
                    break;
                case "Folders":
                    curGroups = folderGroups();
                    list.setAdapter(new SectionAdapter(curGroups));
                    break;
                case "Favorites":
                    curSongs = MusicLibrary.byIds(Store.favIds(this));
                    list.setAdapter(new SongAdapter(curSongs, false));
                    break;
                case "Recent":
                    curSongs = MusicLibrary.byIds(Store.recentIds(this, 40));
                    list.setAdapter(new SongAdapter(curSongs, false));
                    break;
                case "Most Played":
                    curSongs = MusicLibrary.byIds(Store.topIds(this, 40));
                    list.setAdapter(new SongAdapter(curSongs, false));
                    break;
                case "Playlists":
                    curLists = Store.playlists(this);
                    list.setAdapter(new PListAdapter(curLists));
                    break;
            }
        } else if ("album".equals(type)) {
            long id = (Long) arg;
            MusicLibrary.Song any = MusicLibrary.songsOfAlbum(id).isEmpty() ? null : MusicLibrary.songsOfAlbum(id).get(0);
            txtTitle.setText(any == null ? "Album" : any.album);
            curSongs = MusicLibrary.songsOfAlbum(id);
            list.setAdapter(new SongAdapter(curSongs, false));
        } else if ("artist".equals(type)) {
            long id = (Long) arg;
            MusicLibrary.Song any = MusicLibrary.songsOfArtist(id).isEmpty() ? null : MusicLibrary.songsOfArtist(id).get(0);
            txtTitle.setText(any == null ? "Artist" : any.artist);
            curSongs = MusicLibrary.songsOfArtist(id);
            list.setAdapter(new SongAdapter(curSongs, false));
        } else if ("genre".equals(type)) {
            long id = (Long) arg;
            curSongs = MusicLibrary.songsOfGenre(this, id);
            list.setAdapter(new SongAdapter(curSongs, false));
        } else if ("folder".equals(type)) {
            String key = (String) arg;
            txtTitle.setText(key.substring(Math.max(0, key.lastIndexOf('/') + 1)));
            curSongs = MusicLibrary.songsOfFolder(key);
            list.setAdapter(new SongAdapter(curSongs, false));
        } else if ("playlist".equals(type)) {
            long id = (Long) arg;
            Store.PList p = Store.playlist(this, id);
            txtTitle.setText(p == null ? "Playlist" : p.name);
            curSongs = MusicLibrary.byIds(p == null ? new ArrayList<>() : p.ids);
            list.setAdapter(new SongAdapter(curSongs, false));
        }
        empty(list.getCount() == 0);
    }

    private List<MusicLibrary.Group> albumGroups() {
        List<MusicLibrary.Group> out = new ArrayList<>();
        for (MusicLibrary.Song s : MusicLibrary.songs()) {
            boolean found = false;
            for (MusicLibrary.Group g : out) if (g.id == s.albumId) { g.count++; found = true; break; }
            if (!found) {
                MusicLibrary.Group g = new MusicLibrary.Group();
                g.id = s.albumId; g.title = s.album; g.sub = s.artist; g.icon = "ic_album"; g.count = 1;
                out.add(g);
            }
        }
        return out;
    }

    private List<MusicLibrary.Group> artistGroups() {
        List<MusicLibrary.Group> out = new ArrayList<>();
        for (MusicLibrary.Song s : MusicLibrary.songs()) {
            boolean found = false;
            for (MusicLibrary.Group g : out) if (g.id == s.artistId) { g.count++; found = true; break; }
            if (!found) {
                MusicLibrary.Group g = new MusicLibrary.Group();
                g.id = s.artistId; g.title = s.artist; g.icon = "ic_artist"; g.count = 1;
                out.add(g);
            }
        }
        return out;
    }

    private List<MusicLibrary.Group> folderGroups() {
        List<MusicLibrary.Group> out = new ArrayList<>();
        for (MusicLibrary.Song s : MusicLibrary.songs()) {
            boolean found = false;
            for (MusicLibrary.Group g : out) if (g.key.equals(s.folder)) { g.count++; found = true; break; }
            if (!found) {
                MusicLibrary.Group g = new MusicLibrary.Group();
                g.key = s.folder;
                g.title = s.folder.substring(Math.max(0, s.folder.lastIndexOf('/') + 1));
                g.icon = "ic_folder"; g.count = 1;
                out.add(g);
            }
        }
        return out;
    }

    private List<MusicLibrary.Group> settingsRows() {
        List<MusicLibrary.Group> out = new ArrayList<>();
        out.add(row("ic_album", getString(R.string.theme), Prefs.THEMES[Prefs.theme(this)]));
        out.add(row("ic_timer", getString(R.string.sleep_timer),
                Prefs.timer(this) == 0 ? "Off" : Prefs.timer(this) + " min"));
        out.add(row("ic_note", getString(R.string.about), "v" + version()));
        return out;
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "1.0.0"; }
    }

    private MusicLibrary.Group row(String icon, String t, String s) {
        MusicLibrary.Group g = new MusicLibrary.Group();
        g.icon = icon; g.title = t; g.sub = s; g.count = -1;
        return g;
    }

    private void renderSettings() {
        txtTitle.setText(R.string.settings);
        list.setAdapter(new SettingsAdapter(settingsRows()));
        empty(false);
    }

    private void empty(boolean e) {
        txtEmpty.setVisibility(e ? View.VISIBLE : View.GONE);
        if (e) txtEmpty.setText(MusicLibrary.ready() ? R.string.empty_library : R.string.grant_hint);
    }

    /* ---------- item interactions ---------- */

    private void onItemClick(int pos) {
        if (tab == 2) {
            switch (pos) {
                case 0:
                    int t = (Prefs.theme(this) + 1) & 3;
                    Prefs.setTheme(this, t);
                    recreate();
                    break;
                case 1:
                    timerDialog();
                    break;
                case 2:
                    aboutDialog();
                    break;
            }
            return;
        }
        Object[] top = stack.isEmpty() ? new Object[]{"cat", category} : stack.peek();
        String type = (String) top[0];
        if ("cat".equals(type) && "Playlists".equals(top[1])) {
            Store.PList p = curLists.get(pos);
            Intent i = new Intent(this, PlaylistActivity.class);
            i.putExtra("pid", p.id);
            startActivity(i);
            return;
        }
        if ("cat".equals(type)) {
            String c = (String) top[1];
            if ("Albums".equals(c)) { stack.push(new Object[]{"album", curGroups.get(pos).id}); render(); return; }
            if ("Artists".equals(c)) { stack.push(new Object[]{"artist", curGroups.get(pos).id}); render(); return; }
            if ("Genres".equals(c)) { stack.push(new Object[]{"genre", curGroups.get(pos).id}); render(); return; }
            if ("Folders".equals(c)) { stack.push(new Object[]{"folder", curGroups.get(pos).key}); render(); return; }
        }
        if (!"cat".equals(type) && !"playlist".equals(type) && !"album".equals(type)
                && !"artist".equals(type) && !"genre".equals(type) && !"folder".equals(type)) return;
        // song lists everywhere else
        playFrom(curSongs, pos);
    }

    private void playFrom(List<MusicLibrary.Song> songs, int pos) {
        long[] ids = new long[songs.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = songs.get(i).id;
        Intent i = new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_SET_QUEUE)
                .putExtra("ids", ids)
                .putExtra("index", pos);
        startService(i);
        Toast.makeText(this, "▶ " + songs.get(pos).title, Toast.LENGTH_SHORT).show();
    }

    private void onItemLong(int pos) {
        Object[] top = stack.isEmpty() ? new Object[]{"cat", category} : stack.peek();
        String type = (String) top[0];
        boolean songView;
        if ("cat".equals(type)) {
            String c = (String) top[1];
            songView = "Songs".equals(c) || "Favorites".equals(c) || "Recent".equals(c) || "Most Played".equals(c);
            if ("Playlists".equals(c)) {
                Store.PList p = curLists.get(pos);
                new AlertDialog.Builder(this)
                        .setTitle(p.name)
                        .setItems(new String[]{"Delete playlist"}, (d, w) -> {
                            Store.deletePlaylist(this, p.id);
                            render();
                        }).show();
                return;
            }
            if (!songView) return;
        } else if ("playlist".equals(type)) {
            Store.PList p = Store.playlist(this, (Long) top[1]);
            if (p != null) {
                Store.removeFromPlaylist(this, p.id, curSongs.get(pos).id);
                Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show();
                render();
            }
            return;
        }
        final MusicLibrary.Song s = curSongs.get(pos);
        final boolean fav = Store.isFav(this, s.id);
        List<String> opts = new ArrayList<>(java.util.Arrays.asList(
                "Play next", fav ? "Unfavorite" : "Add to favorites", "Add to playlist",
                "Go to album", "Go to artist", "Share"));
        new AlertDialog.Builder(this).setTitle(s.title)
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    switch (w) {
                        case 0: svcAddNext(s.id); break;
                        case 1: Store.toggleFav(this, s.id); render(); break;
                        case 2: pickPlaylist(s.id); break;
                        case 3: stack.push(new Object[]{"album", s.albumId}); render(); break;
                        case 4: stack.push(new Object[]{"artist", s.artistId}); render(); break;
                        case 5: share(s); break;
                    }
                }).show();
    }

    private void svcAddNext(long id) {
        startService(new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_ADD_NEXT).putExtra("id", id));
        Toast.makeText(this, "Queued next", Toast.LENGTH_SHORT).show();
    }

    private void pickPlaylist(final long songId) {
        final List<Store.PList> pls = Store.playlists(this);
        String[] names = new String[pls.size() + 1];
        for (int i = 0; i < pls.size(); i++) names[i] = pls.get(i).name;
        names[pls.size()] = "+ New playlist";
        new AlertDialog.Builder(this).setTitle(R.string.add_to_playlist)
                .setItems(names, (d, w) -> {
                    if (w == pls.size()) newPlaylistDialog(songId);
                    else { Store.addToPlaylist(this, pls.get(w).id, songId); Toast.makeText(this, "Added", Toast.LENGTH_SHORT).show(); }
                }).show();
    }

    private void newPlaylistDialog(final long songId) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
        TextView t = v.findViewById(R.id.dlgTitle);
        t.setText(R.string.new_playlist);
        final EditText in = v.findViewById(R.id.dlgInput);
        new AlertDialog.Builder(this).setView(v)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Store.PList p = Store.createPlaylist(this, in.getText().toString());
                    if (songId > 0) Store.addToPlaylist(this, p.id, songId);
                    render();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void share(MusicLibrary.Song s) {
        try {
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, s.id);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("audio/*");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share"));
        } catch (Exception e) {
            Toast.makeText(this, "Share failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void timerDialog() {
        String[] opts = {"Off", "15 min", "30 min", "45 min", "60 min"};
        new AlertDialog.Builder(this).setTitle(R.string.sleep_timer)
                .setItems(opts, (d, w) -> {
                    Prefs.setTimer(this, Prefs.MINUTES[w]);
                    if (PlayerService.state().hasQueue())
                        startService(new Intent(this, PlayerService.class)
                                .setAction(PlayerService.ACT_TIMER).putExtra("minutes", Prefs.MINUTES[w]));
                    render();
                }).show();
    }

    private void aboutDialog() {
        new AlertDialog.Builder(this).setTitle(R.string.app_name)
                .setMessage("Mozitara v" + version() + "\n" + getString(R.string.app_tagline)
                        + "\n\nFully offline music player with professional equalizer, "
                        + "audio boost and home-screen widgets.")
                .setPositiveButton(android.R.string.ok, null).show();
    }

    /* ---------- adapters ---------- */

    private class SongAdapter extends BaseAdapter {
        private final List<MusicLibrary.Song> songs;
        private final boolean numbered;
        private final java.text.DecimalFormat df = new java.text.DecimalFormat("00");

        SongAdapter(List<MusicLibrary.Song> songs, boolean numbered) {
            this.songs = songs;
            this.numbered = numbered;
        }

        public int getCount() { return songs.size(); }
        public Object getItem(int i) { return songs.get(i); }
        public long getItemId(int i) { return songs.get(i).id; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_song, p, false);
            MusicLibrary.Song s = songs.get(i);
            ImageView art = v.findViewById(R.id.rowArt);
            Bitmap bm = MusicLibrary.art(MainActivity.this, s.albumId, 96);
            art.setImageBitmap(bm != null ? bm : roundedDefault());
            TextView t = v.findViewById(R.id.rowTitle);
            t.setText(numbered ? df.format(i + 1) + ".  " + s.title : s.title);
            TextView sub = v.findViewById(R.id.rowSub);
            sub.setText(s.artist + " • " + Util.fmtTime(s.duration));
            ImageView badge = v.findViewById(R.id.rowBadge);
            badge.setVisibility(Store.isFav(MainActivity.this, s.id) ? View.VISIBLE : View.GONE);
            return v;
        }
    }

    private class SectionAdapter extends BaseAdapter {
        private final List<MusicLibrary.Group> rows;

        SectionAdapter(List<MusicLibrary.Group> rows) { this.rows = rows; }

        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_section, p, false);
            MusicLibrary.Group g = rows.get(i);
            int iconRes = g.icon == null ? R.drawable.ic_note
                    : getResources().getIdentifier(g.icon, "drawable", getPackageName());
            ((ImageView) v.findViewById(R.id.rowIcon)).setImageResource(iconRes);
            ((TextView) v.findViewById(R.id.rowTitle)).setText(g.title);
            String sub = g.sub != null ? g.sub : g.count + " songs";
            if (g.count > 0 && g.sub != null) sub += " • " + g.count + " songs";
            ((TextView) v.findViewById(R.id.rowSub)).setText(sub);
            return v;
        }
    }

    private class PListAdapter extends BaseAdapter {
        private final List<Store.PList> rows;

        PListAdapter(List<Store.PList> rows) { this.rows = rows; }

        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return rows.get(i).id; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_section, p, false);
            Store.PList g = rows.get(i);
            ((ImageView) v.findViewById(R.id.rowIcon)).setImageResource(R.drawable.ic_queue);
            ((TextView) v.findViewById(R.id.rowTitle)).setText(g.name);
            ((TextView) v.findViewById(R.id.rowSub)).setText(g.ids.size() + " songs");
            return v;
        }
    }

    private class SettingsAdapter extends BaseAdapter {
        private final List<MusicLibrary.Group> rows;

        SettingsAdapter(List<MusicLibrary.Group> rows) { this.rows = rows; }

        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup p) {
            View v = cv;
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_section, p, false);
            MusicLibrary.Group g = rows.get(i);
            int iconRes = getResources().getIdentifier(g.icon, "drawable", getPackageName());
            ((ImageView) v.findViewById(R.id.rowIcon)).setImageResource(iconRes);
            ((TextView) v.findViewById(R.id.rowTitle)).setText(g.title);
            ((TextView) v.findViewById(R.id.rowSub)).setText(g.sub);
            return v;
        }
    }

    private Bitmap defaultArt;
    private Bitmap roundedDefault() {
        if (defaultArt == null) {
            Bitmap src = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.mz_default_art);
            defaultArt = Util.rounded(src, Util.dp(this, 10));
        }
        return defaultArt;
    }

    /* ---------- permission + state ---------- */

    private boolean hasAudioAccess() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAudio() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS}, REQ_AUDIO);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_AUDIO);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_AUDIO) refresh();
    }

    private void refresh() {
        MusicLibrary.scan(this);
        buildChips();
        render();
        bindMini();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!hasAudioAccess()) {
            requestAudio();
        } else if (!MusicLibrary.ready()) {
            MusicLibrary.scan(this);
            buildChips();
            render();
        }
        stateRx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { bindMini(); }
        };
        registerReceiver(stateRx, new IntentFilter(PlayerService.BCAST_STATE));
        bindMini();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (stateRx != null) { unregisterReceiver(stateRx); stateRx = null; }
    }

    private void bindMini() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) { mini.setVisibility(View.GONE); return; }
        mini.setVisibility(View.VISIBLE);
        MusicLibrary.Song s = st.song();
        miniTitle.setText(s == null ? "" : s.title);
        miniArtist.setText(s == null ? "" : s.artist);
        miniPlay.setImageResource(st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        Bitmap bm = st.albumId() > 0 ? MusicLibrary.art(this, st.albumId(), 96) : null;
        miniArt.setImageBitmap(bm != null ? bm : roundedDefault());
    }
}
