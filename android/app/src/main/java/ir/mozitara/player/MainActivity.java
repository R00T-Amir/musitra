package ir.mozitara.player;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/**
 * Library / Search / Settings. Songs play through PlayerService.
 */
public class MainActivity extends Activity {

    private static final int REQ_AUDIO = 11;
    private static final int REQ_WRITE_SETTINGS = 31;
    private static final int REQ_TAG_WRITE = 32;
    private static final int REQ_RESTORE = 33;
    private static final int REQ_WRITE_LEGACY = 34;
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
    private android.widget.ProgressBar miniProgress;
    private Button navLibrary, navSearch, navSettings, heroScan;
    private View homeHero, homeFeed;
    private TextView homeSection;
    private LinearLayout recentCards, playlistCards;

    private int tab = 0;
    private String category = "Songs";
    private final ArrayDeque<Object[]> stack = new ArrayDeque<>(); // {type, arg}
    private List<MusicLibrary.Song> curSongs = new ArrayList<>();
    private List<MusicLibrary.Group> curGroups = new ArrayList<>();
    private List<Store.PList> curLists = new ArrayList<>();
    private boolean addMode = false;   // PlaylistActivity handled separately

    private BroadcastReceiver stateRx;
    private final android.os.Handler stateHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable statePoll = new Runnable() {
        @Override public void run() { bindMini(); stateHandler.postDelayed(this, 700); }
    };

    // pending tag/ringtone operations (across permission flows)
    private long pendingTagSongId = -1;
    private String pendingTagTitle, pendingTagArtist, pendingTagAlbum;
    private long pendingRingtoneId = -1;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        list = findViewById(android.R.id.list);
        View header = LayoutInflater.from(this).inflate(R.layout.view_main_header, list, false);
        list.addHeaderView(header, null, false);
        chips = header.findViewById(R.id.chips);
        txtTitle = header.findViewById(R.id.txtTitle);
        txtEmpty = findViewById(R.id.txtEmpty);
        txtSearch = header.findViewById(R.id.txtSearch);
        btnBack = header.findViewById(R.id.btnBack);
        btnTopAction = header.findViewById(R.id.btnTopAction);
        mini = findViewById(R.id.mini);
        miniProgress = findViewById(R.id.miniProgress);
        miniArt = findViewById(R.id.miniArt);
        miniTitle = findViewById(R.id.miniTitle);
        miniArtist = findViewById(R.id.miniArtist);
        miniPlay = findViewById(R.id.miniPlay);
        navLibrary = findViewById(R.id.navLibrary);
        navSearch = findViewById(R.id.navSearch);
        navSettings = findViewById(R.id.navSettings);
        homeHero = header.findViewById(R.id.homeHero);
        homeSection = header.findViewById(R.id.homeSection);
        homeFeed = header.findViewById(R.id.homeFeed);
        recentCards = header.findViewById(R.id.recentCards);
        playlistCards = header.findViewById(R.id.playlistCards);
        heroScan = header.findViewById(R.id.heroScan);
        heroScan.setOnClickListener(v -> refresh());
        ImageButton heroDismiss = header.findViewById(R.id.heroDismiss);
        heroDismiss.setOnClickListener(v -> {
            Prefs.setHomeHeroDismissed(this, true);
            homeHero.setVisibility(View.GONE);
        });

        btnBack.setOnClickListener(v -> { if (!stack.isEmpty()) { stack.pop(); render(); } });
        mini.setOnClickListener(v -> startActivity(new Intent(this, NowPlayingActivity.class)));
        miniPlay.setOnClickListener(v -> svc(PlayerService.ACT_PLAY_PAUSE));
        findViewById(R.id.miniNext).setOnClickListener(v -> svc(PlayerService.ACT_NEXT));
        navLibrary.setOnClickListener(v -> switchTab(0));
        navSearch.setOnClickListener(v -> switchTab(1));
        navSettings.setOnClickListener(v -> switchTab(2));
        btnTopAction.setOnClickListener(v -> {
            if (tab == 0 && "Playlists".equals(category)) newPlaylistDialog(0);
            else switchTab(1);
        });

        txtSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c2) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c2) {}
            public void afterTextChanged(Editable s) { render(); }
        });

        list.setOnItemClickListener((p, v, pos, id) -> {
            int row = pos - list.getHeaderViewsCount();
            if (row >= 0) onItemClick(row);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            int row = pos - list.getHeaderViewsCount();
            if (row >= 0) { onItemLong(row); return true; }
            return false;
        });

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
        boolean showHomeHero = t == 0 && stack.isEmpty() && "Songs".equals(category);
        homeHero.setVisibility(showHomeHero && !Prefs.homeHeroDismissed(this) ? View.VISIBLE : View.GONE);
        homeFeed.setVisibility(showHomeHero ? View.VISIBLE : View.GONE);
        homeSection.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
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

    private void populateHomeFeed() {
        recentCards.removeAllViews();
        playlistCards.removeAllViews();
        List<MusicLibrary.Song> recent = MusicLibrary.byIds(Store.recentIds(this, 8));
        if (recent.isEmpty()) recent = MusicLibrary.songs().subList(0, Math.min(8, MusicLibrary.songs().size()));
        final List<MusicLibrary.Song> recentTracks = recent;
        for (int i = 0; i < recentTracks.size(); i++) {
            final int at = i;
            MusicLibrary.Song song = recentTracks.get(i);
            LinearLayout card = feedCard(song.title, song.artist);
            ImageView art = feedArt(song);
            card.addView(art, new LinearLayout.LayoutParams(Util.dp(this, 88), Util.dp(this, 88)));
            card.addView(feedLabel(song.title));
            card.setOnClickListener(v -> playFrom(recentTracks, at));
            recentCards.addView(card);
        }
        if (recent.isEmpty()) recentCards.addView(feedEmpty("No tracks yet"));
        List<Store.PList> lists = Store.playlists(this);
        for (Store.PList playlist : lists) {
            LinearLayout card = feedCard(playlist.name, playlist.ids.size() + " tracks");
            List<MusicLibrary.Song> tracks = MusicLibrary.byIds(playlist.ids);
            ImageView art = feedArt(tracks.isEmpty() ? null : tracks.get(0));
            card.addView(art, new LinearLayout.LayoutParams(Util.dp(this, 88), Util.dp(this, 88)));
            card.addView(feedLabel(playlist.name));
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, PlaylistActivity.class);
                i.putExtra("pid", playlist.id);
                startActivity(i);
            });
            playlistCards.addView(card);
        }
        if (lists.isEmpty()) playlistCards.addView(feedEmpty("No playlists yet"));
    }

    private LinearLayout feedCard(String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        card.setPadding(Util.dp(this, 4), Util.dp(this, 3), Util.dp(this, 8), Util.dp(this, 2));
        card.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                Util.dp(this, 100), ViewGroup.LayoutParams.MATCH_PARENT));
        card.setContentDescription(title + " — " + subtitle);
        return card;
    }

    private ImageView feedArt(MusicLibrary.Song song) {
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundResource(R.drawable.bg_ultra_surface);
        Bitmap bm = song == null ? null : MusicLibrary.artForSong(this, song, 176);
        art.setImageBitmap(bm != null ? bm : roundedDefault());
        art.setClipToOutline(true);
        return art;
    }

    private TextView feedLabel(String value) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color(R.attr.mzTextMain));
        t.setTextSize(10);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, Util.dp(this, 5), 0, 0);
        return t;
    }

    private TextView feedEmpty(String value) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color(R.attr.mzTextSub));
        t.setTextSize(12);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(Util.dp(this, 14), 0, Util.dp(this, 14), 0);
        return t;
    }

    private void renderLibrary() {
        boolean playlistCategory = stack.isEmpty() && "Playlists".equals(category);
        btnTopAction.setImageResource(playlistCategory ? R.drawable.ic_add : R.drawable.ic_search);
        btnTopAction.setContentDescription(playlistCategory ? getString(R.string.new_playlist) : getString(R.string.search));
        boolean showHomeHero = stack.isEmpty() && "Songs".equals(category);
        homeHero.setVisibility(showHomeHero && !Prefs.homeHeroDismissed(this) ? View.VISIBLE : View.GONE);
        homeFeed.setVisibility(showHomeHero ? View.VISIBLE : View.GONE);
        homeSection.setVisibility(View.VISIBLE);
        if (showHomeHero) populateHomeFeed();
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
            homeSection.setText("YOUR LIBRARY  /  " + c.toUpperCase(Locale.US));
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
                    empty(curLists.isEmpty());
                    if (curLists.isEmpty()) txtEmpty.setText("No playlists yet. Tap + to create one.");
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
        empty(list.getAdapter() == null || list.getAdapter().getCount() <= list.getHeaderViewsCount());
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
        out.add(row("ic_shuffle", getString(R.string.crossfade), Prefs.crossfade(this) ? "On" : "Off"));
        out.add(row("ic_repeat", getString(R.string.gapless), Prefs.gapless(this) ? "On" : "Off"));
        out.add(row("ic_timer", getString(R.string.sleep_timer),
                Prefs.timer(this) == 0 ? "Off" : Prefs.timer(this) + " min"));
        out.add(row("ic_speed", getString(R.string.playback_speed),
                String.format(Locale.US, "%.2f×", Prefs.speedPct(this) / 100f)));
        out.add(row("ic_folder", getString(R.string.excluded_folders),
                Prefs.excluded(this).size() + " folders"));
        out.add(row("ic_share", getString(R.string.backup_data), "Export favorites, playlists, stats"));
        out.add(row("ic_queue", getString(R.string.restore_data), "Import a Musitra backup file"));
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
        if (pos < 0 || list.getAdapter() == null || pos >= list.getAdapter().getCount() - list.getHeaderViewsCount()) return;
        if (tab == 2) {
            switch (pos) {
                case 0: {
                    int t = (Prefs.theme(this) + 1) & 3;
                    Prefs.setTheme(this, t);
                    recreate();
                    break;
                }
                case 1:
                    Prefs.setCrossfade(this, !Prefs.crossfade(this));
                    Toast.makeText(this, getString(R.string.crossfade)
                            + (Prefs.crossfade(this) ? " · On" : " · Off"), Toast.LENGTH_SHORT).show();
                    renderSettings();
                    break;
                case 2:
                    Prefs.setGapless(this, !Prefs.gapless(this));
                    Toast.makeText(this, getString(R.string.gapless)
                            + (Prefs.gapless(this) ? " · On" : " · Off"), Toast.LENGTH_SHORT).show();
                    renderSettings();
                    break;
                case 3:
                    timerDialog();
                    break;
                case 4:
                    speedDialog();
                    break;
                case 5:
                    excludedFoldersDialog();
                    break;
                case 6:
                    exportBackup();
                    break;
                case 7:
                    restoreFlow();
                    break;
                case 8:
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
        if (pos < 0 || pos >= songs.size()) return;
        MusicLibrary.refreshTags(this, songs.get(pos));
        long[] ids = new long[songs.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = songs.get(i).id;
        Intent i = new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_SET_QUEUE)
                .putExtra("ids", ids)
                .putExtra("index", pos);
        startService(i);
        // Open the player immediately; it waits for the service's first state instead of
        // closing while the queue is being prepared.
        startActivity(new Intent(this, NowPlayingActivity.class));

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
        } else if ("folder".equals(type)) {
            final String key = (String) top[1];
            new AlertDialog.Builder(this).setTitle(R.string.excluded_folders)
                    .setMessage(getString(R.string.exclude_confirm) + "\n" + key)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        java.util.Set<String> ex = new java.util.HashSet<>(Prefs.excluded(this));
                        ex.add(key);
                        Prefs.setExcluded(this, ex);
                        if (!stack.isEmpty()) stack.pop();
                        refresh();
                    }).setNegativeButton(android.R.string.cancel, null).show();
            return;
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
                "Go to album", "Go to artist", "Edit tags", "Set as ringtone", "Share"));
        new AlertDialog.Builder(this).setTitle(s.title)
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    switch (w) {
                        case 0: svcAddNext(s.id); break;
                        case 1: Store.toggleFav(this, s.id); render(); break;
                        case 2: pickPlaylist(s.id); break;
                        case 3: stack.push(new Object[]{"album", s.albumId}); render(); break;
                        case 4: stack.push(new Object[]{"artist", s.artistId}); render(); break;
                        case 5: editTagsDialog(s); break;
                        case 6: setRingtone(s); break;
                        case 7: share(s); break;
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
                    else {
                        boolean added = Store.addToPlaylist(this, pls.get(w).id, songId);
                        Toast.makeText(this, added ? "Added" : "Already in this playlist",
                                Toast.LENGTH_SHORT).show();
                        if (added) render();
                    }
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

    /* ---------- v1.1: speed / exclusions / backup / tags / ringtone ---------- */

    private void speedDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_speed, null);
        final android.widget.SeekBar sb = v.findViewById(R.id.spSeek);
        final TextView lbl = v.findViewById(R.id.spLabel);
        sb.setProgress(Prefs.speedPct(this) - 50);          // 50..200
        lbl.setText(String.format(Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar s, int p, boolean fromUser) {
                lbl.setText(String.format(Locale.US, "%.2f×", (p + 50) / 100f));
            }
            public void onStartTrackingTouch(android.widget.SeekBar s) {}
            public void onStopTrackingTouch(android.widget.SeekBar s) {}
        });
        new AlertDialog.Builder(this).setTitle(R.string.playback_speed).setView(v)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Prefs.setSpeed(this, sb.getProgress() + 50);
                    svc(PlayerService.ACT_SPEED);
                    renderSettings();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void excludedFoldersDialog() {
        List<MusicLibrary.Group> folders = folderGroups();
        if (folders.isEmpty()) {
            Toast.makeText(this, "No folders", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> keys = new ArrayList<>();
        String[] names = new String[folders.size()];
        final boolean[] checked = new boolean[folders.size()];
        java.util.Set<String> ex = Prefs.excluded(this);
        for (int i = 0; i < folders.size(); i++) {
            keys.add(folders.get(i).key);
            names[i] = folders.get(i).title + "  (" + folders.get(i).count + ")";
            checked[i] = ex.contains(folders.get(i).key);
        }
        new AlertDialog.Builder(this).setTitle(R.string.excluded_folders)
                .setMultiChoiceItems(names, checked, (d, w, c) -> checked[w] = c)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    java.util.Set<String> sel = new java.util.HashSet<>();
                    for (int i = 0; i < keys.size(); i++) if (checked[i]) sel.add(keys.get(i));
                    Prefs.setExcluded(this, sel);
                    refresh();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void exportBackup() {
        try {
            JSONObject root = Store.exportJson(this);
            JSONArray ex = new JSONArray();
            for (String f : Prefs.excluded(this)) ex.put(f);
            root.put("excluded", ex);
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
                    .format(new java.util.Date());
            java.io.File out = new java.io.File(getExternalFilesDir(null),
                    "Musitra-backup-" + stamp + ".json");
            try (java.io.FileWriter w = new java.io.FileWriter(out)) {
                w.write(root.toString());
            }
            Toast.makeText(this, getString(R.string.backup_ok) + "\n" + out.getAbsolutePath(),
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Backup failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void restoreFlow() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_RESTORE);
    }

    private void editTagsDialog(final MusicLibrary.Song s) {
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingTagSongId = s.id;
            pendingTagTitle = s.title;
            pendingTagArtist = s.artist;
            pendingTagAlbum = s.album;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE_LEGACY);
            return;
        }
        showTagEditor(s);
    }

    private void showTagEditor(final MusicLibrary.Song s) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_tags, null);
        final EditText et = v.findViewById(R.id.tagTitle);
        final EditText ea = v.findViewById(R.id.tagArtist);
        final EditText eb = v.findViewById(R.id.tagAlbum);
        et.setText(s.title);
        ea.setText(s.artist);
        eb.setText(s.album);
        new AlertDialog.Builder(this).setView(v)
                .setPositiveButton(R.string.saved_ok, (d, w) -> {
                    ContentValues cv = new ContentValues();
                    cv.put(android.provider.MediaStore.Audio.Media.TITLE, et.getText().toString());
                    cv.put(android.provider.MediaStore.Audio.Media.ARTIST, ea.getText().toString());
                    cv.put(android.provider.MediaStore.Audio.Media.ALBUM, eb.getText().toString());
                    saveTags(s.id, cv);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void saveTags(long songId, ContentValues cv) {
        if (Build.VERSION.SDK_INT >= 29) {
            saveTagsModern(songId, cv);
            return;
        }
        try {
            applyTags(songId, cv);
        } catch (SecurityException e) {
            Toast.makeText(this, "Write blocked by system", Toast.LENGTH_SHORT).show();
        }
    }

    /** API 29+: MediaProvider may ask for user confirmation (RecoverableSecurityException). */
    private void saveTagsModern(long songId, ContentValues cv) {
        try {
            applyTags(songId, cv);
        } catch (android.app.RecoverableSecurityException e) {
            pendingTagSongId = songId;
            pendingTagCV = cv;
            try {
                startIntentSenderForResult(e.getUserAction().getActionIntent().getIntentSender(),
                        REQ_TAG_WRITE, null, 0, 0, 0);
            } catch (Exception ex) {
                Toast.makeText(this, "Write blocked by system", Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "Write blocked by system", Toast.LENGTH_SHORT).show();
        }
    }

    private void applyTags(long songId, ContentValues cv) throws SecurityException {
        getContentResolver().update(android.content.ContentUris.withAppendedId(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId), cv, null, null);
        MusicLibrary.scan(this);
        buildChips();
        render();
        Toast.makeText(this, R.string.tags_saved, Toast.LENGTH_SHORT).show();
    }

    private void setRingtone(MusicLibrary.Song s) {
        if (!Settings.System.canWrite(this)) {
            pendingRingtoneId = s.id;
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())), REQ_WRITE_SETTINGS);
            } catch (Exception e) {
                Toast.makeText(this, "Allow 'Modify system settings' for Musitra", Toast.LENGTH_LONG).show();
            }
            return;
        }
        applyRingtone(s.id);
    }

    private void applyRingtone(long songId) {
        try {
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId);
            android.media.RingtoneManager.setActualDefaultRingtoneUri(this,
                    android.media.RingtoneManager.TYPE_RINGTONE, uri);
            Toast.makeText(this, R.string.ringtone_ok, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not set ringtone", Toast.LENGTH_SHORT).show();
        }
        pendingRingtoneId = -1;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_RESTORE && data != null && data.getData() != null) {
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while (in != null && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
                JSONObject root = new JSONObject(bos.toString("UTF-8"));
                JSONArray ex = root.optJSONArray("excluded");
                if (ex != null) {
                    java.util.Set<String> sel = new java.util.HashSet<>(Prefs.excluded(this));
                    for (int i = 0; i < ex.length(); i++) sel.add(ex.optString(i));
                    Prefs.setExcluded(this, sel);
                }
                String summary = Store.importJson(this, root);
                refresh();
                Toast.makeText(this, getString(R.string.restore_ok) + " " + summary, Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, R.string.restore_fail, Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_TAG_WRITE && pendingTagCV != null) {
            long id = pendingTagSongId;
            ContentValues cv = pendingTagCV;
            pendingTagSongId = -1;
            pendingTagCV = null;
            if (id > 0) saveTags(id, cv);
        } else if (requestCode == REQ_WRITE_SETTINGS) {
            if (pendingRingtoneId > 0 && Settings.System.canWrite(this)) applyRingtone(pendingRingtoneId);
        }
    }

    private void aboutDialog() {
        new AlertDialog.Builder(this).setTitle(R.string.app_name)
                .setMessage("Musitra v" + version() + "\n" + getString(R.string.app_tagline)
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
            Bitmap bm = MusicLibrary.artForSong(MainActivity.this, s, 112);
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

    private ContentValues pendingTagCV;

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_AUDIO) {
            refresh();
        } else if (code == REQ_WRITE_LEGACY && res.length > 0
                && res[0] == PackageManager.PERMISSION_GRANTED && pendingTagSongId > 0) {
            MusicLibrary.Song s = new MusicLibrary.Song();
            s.id = pendingTagSongId;
            s.title = pendingTagTitle;
            s.artist = pendingTagArtist;
            s.album = pendingTagAlbum;
            pendingTagSongId = -1;
            showTagEditor(s);
        }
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
        Util.registerLocal(this, stateRx, new IntentFilter(PlayerService.BCAST_STATE));
        bindMini();
        stateHandler.removeCallbacks(statePoll);
        stateHandler.postDelayed(statePoll, 700);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (stateRx != null) { unregisterReceiver(stateRx); stateRx = null; }
        stateHandler.removeCallbacks(statePoll);
    }

    private void bindMini() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) { mini.setVisibility(View.GONE); return; }
        mini.setVisibility(View.VISIBLE);
        MusicLibrary.Song s = st.song();
        if (s == null) s = MusicLibrary.byId(st.songId());
        miniTitle.setText(s == null ? "Loading track…" : s.title);
        miniArtist.setText(s == null ? "" : s.artist);
        miniPlay.setImageResource(st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        miniProgress.setMax(Math.max(1, st.duration));
        miniProgress.setProgress(st.position);
        Bitmap bm = s != null ? MusicLibrary.artForSong(this, s, 112) : null;
        miniArt.setImageBitmap(bm != null ? bm : roundedDefault());
    }
}
