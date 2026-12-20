package ir.mozitara.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Full-screen offline player. One layout, six "Ultra" presentations painted by
 * {@link NowPlayingStageView}; the controls on top re-arrange themselves per style.
 */
public class NowPlayingActivity extends Activity {

    static final String[] MODES = {
            "Pulse", "Hi-Res Card", "Vinyl", "Moonlight", "Neon Triangle", "Ultra"
    };

    private static final int A_FAV = 1, A_QUEUE = 2, A_LYRICS = 3, A_MORE = 4, A_EQ = 5, A_STAR = 6, A_TIMER = 7, A_PLAYLIST = 8;
    /** Which four buttons the bottom bar shows per style (empty = style uses the Next Song card). */
    private static final int[][] ACTIONS = {
            {A_FAV, A_QUEUE, A_LYRICS, A_PLAYLIST},
            {A_FAV, A_QUEUE, A_EQ, A_PLAYLIST},
            {A_EQ, A_STAR, A_TIMER, A_QUEUE},
            {},
            {A_FAV, A_QUEUE, A_EQ, A_MORE},
            {}
    };

    private NowPlayingStageView stage;
    private TextView npTitle, npArtist, npElapsed, npTotal, nextTitle;
    private SeekBar npSeek;
    private ImageButton btnPlay, btnShuffle, btnRepeat, btnFavInline, btnMenu;
    private ImageButton[] act = new ImageButton[4];
    private ImageView nextThumb;
    private View btnMode, actionBar, nextCard, stageSpace, npColumn;
    private TextView btnModeText;
    private VisualizerView strip;

    private volatile boolean seeking;
    private BroadcastReceiver rx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastSongId = -1, lastNextId = -2;
    private boolean lastArtResolved;
    private int currentMode = 0;
    private final TrackAudioAnalyzer trackAnalyzer = new TrackAudioAnalyzer();
    private long analyzedSongId = -1;
    private int lastAudioReportedPosition = -1;
    private long lastAudioPositionSyncMs;
    private boolean lastAudioPlaying;
    private int bgColor, primary, rippleRes;

    private final Runnable uiTick = new Runnable() {
        @Override public void run() {
            // Broadcasts are the fast path, but reconcile the complete Now Playing UI
            // against the authoritative player state as a fallback. This prevents a
            // missed state broadcast from leaving title, artist or artwork stale.
            bindAll();
            ui.postDelayed(this, 500);
        }
    };

    /** Pulls timestamped frequency bands from the playing file; no microphone capture is used. */
    private final Runnable audioBandTick = new Runnable() {
        @Override public void run() {
            PlayerService.State st = PlayerService.state();
            if (st.hasQueue()) {
                long now = SystemClock.elapsedRealtime();
                if (st.position != lastAudioReportedPosition || st.playing != lastAudioPlaying) {
                    lastAudioReportedPosition = st.position;
                    lastAudioPlaying = st.playing;
                    lastAudioPositionSyncMs = now;
                }
                int position = st.position;
                if (st.playing) position += (int) Math.max(0, now - lastAudioPositionSyncMs);
                position = Math.min(Math.max(0, position), Math.max(0, st.duration));
                float[] bands = trackAnalyzer.bandsAt(position);
                if (bands != null) {
                    stage.setBands(bands);
                    if (currentMode == 1) strip.setBands(bands);
                }
            }
            ui.postDelayed(this, 40);
        }
    };

    @Override protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        // The player is always a dark, immersive screen (even in the Light theme).
        primary = color(R.attr.mzPrimary);
        android.util.TypedValue rv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, rv, true);
        rippleRes = rv.resourceId;
        bgColor = Prefs.theme(this) == 3 ? 0xFF08080A : color(R.attr.mzBg);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(bgColor);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        setContentView(R.layout.activity_now_playing);
        View root = findViewById(R.id.npRoot);
        root.setBackgroundColor(bgColor);
        npColumn = findViewById(R.id.npColumn);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            npColumn.setPadding(0, insets.getSystemWindowInsetTop(), 0, 0);
            return insets;
        });
        root.requestApplyInsets();

        stage = findViewById(R.id.stage);
        stage.setColors(bgColor, primary);
        stageSpace = findViewById(R.id.stageSpace);
        stageSpace.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) ->
                stage.setRegion(v.getTop(), v.getBottom()));

        npTitle = findViewById(R.id.npTitle);
        npArtist = findViewById(R.id.npArtist);
        npElapsed = findViewById(R.id.npElapsed);
        npTotal = findViewById(R.id.npTotal);
        npSeek = findViewById(R.id.npSeek);
        btnPlay = findViewById(R.id.btnPlay);
        btnShuffle = findViewById(R.id.btnShuffle);
        btnRepeat = findViewById(R.id.btnRepeat);
        btnFavInline = findViewById(R.id.btnFavInline);
        btnMenu = findViewById(R.id.btnMenu);
        btnMode = findViewById(R.id.btnMode);
        btnModeText = findViewById(R.id.btnModeText);
        strip = findViewById(R.id.npVisualizer);
        strip.setColor(primary);
        actionBar = findViewById(R.id.actionBar);
        nextCard = findViewById(R.id.nextCard);
        nextThumb = findViewById(R.id.nextThumb);
        nextTitle = findViewById(R.id.nextTitle);
        act[0] = findViewById(R.id.act1);
        act[1] = findViewById(R.id.act2);
        act[2] = findViewById(R.id.act3);
        act[3] = findViewById(R.id.act4);
        nextThumb.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnMenu.setOnClickListener(v -> showMenu(btnMenu));
        btnMode.setOnClickListener(v -> showMenu(btnMode));
        btnPlay.setOnClickListener(v -> svc(PlayerService.ACT_PLAY_PAUSE));
        findViewById(R.id.btnNext).setOnClickListener(v -> svc(PlayerService.ACT_NEXT));
        findViewById(R.id.btnPrev).setOnClickListener(v -> svc(PlayerService.ACT_PREV));
        btnShuffle.setOnClickListener(v -> svc(PlayerService.ACT_SHUFFLE));
        btnRepeat.setOnClickListener(v -> svc(PlayerService.ACT_REPEAT));
        btnFavInline.setOnClickListener(v -> toggleFav());
        nextCard.setOnClickListener(v -> startActivity(new Intent(this, QueueActivity.class)));
        for (int i = 0; i < act.length; i++) {
            final int slot = i;
            act[i].setOnClickListener(v -> doAction(ACTIONS[currentMode][slot], v));
        }

        npSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) npElapsed.setText(Util.fmtTime(p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                svcSeek(s.getProgress());
            }
        });

        currentMode = Prefs.playerMode(this);
        applyMode(currentMode);
        bindAll();
    }

    // ------------------------------------------------------------------ service helpers

    private void svc(String action) {
        Intent command = new Intent(this, PlayerService.class).setAction(action);
        // Use the foreground-service entry point for active playback commands on Android 8+.
        // PlayerService promotes itself immediately when a queue is active.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && PlayerService.state().hasQueue()) {
            startForegroundService(command);
        } else {
            startService(command);
        }
    }

    private void svcSeek(int position) {
        startService(new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_SEEK_TO).putExtra("pos", position));
    }

    // ------------------------------------------------------------------ style switching

    private void applyMode(int mode) {
        currentMode = Math.max(0, Math.min(MODES.length - 1, mode));
        final boolean ultra = currentMode == 5;
        stage.setMode(currentMode);
        btnMenu.setVisibility(ultra ? View.GONE : View.VISIBLE);
        btnMode.setVisibility(ultra ? View.VISIBLE : View.GONE);
        btnModeText.setText(MODES[currentMode]);
        btnFavInline.setVisibility(ultra ? View.VISIBLE : View.GONE);
        int g = ultra ? Gravity.START : Gravity.CENTER_HORIZONTAL;
        npTitle.setGravity(g);
        npArtist.setGravity(g);
        strip.setVisibility(currentMode == 1 ? View.VISIBLE : View.GONE);

        int[] slots = ACTIONS[currentMode];
        actionBar.setVisibility(slots.length > 0 ? View.VISIBLE : View.GONE);
        nextCard.setVisibility(slots.length == 0 ? View.VISIBLE : View.GONE);

        boolean ring = currentMode == 3 || currentMode == 4;
        btnPlay.setBackgroundResource(ring ? R.drawable.bg_play_ring : R.drawable.bg_round_play);
        if (Build.VERSION.SDK_INT >= 28) {
            btnPlay.setOutlineSpotShadowColor(primary);
            btnPlay.setOutlineAmbientShadowColor(primary);
        }
        bindActions();
        lastNextId = -2;
        bindAll();
    }

    private void bindActions() {
        PlayerService.State st = PlayerService.state();
        boolean fav = st.songId() > 0 && Store.isFav(this, st.songId());
        int[] slots = ACTIONS[currentMode];
        for (int i = 0; i < act.length; i++) {
            if (i >= slots.length) { act[i].setVisibility(View.GONE); continue; }
            act[i].setVisibility(View.VISIBLE);
            int a = slots[i];
            int icon;
            int tint = Color.WHITE;
            boolean active = false;
            switch (a) {
                case A_FAV: icon = fav ? R.drawable.ic_heart : R.drawable.ic_heart_o; if (fav) tint = primary; break;
                case A_STAR: icon = fav ? R.drawable.ic_star : R.drawable.ic_star_o; if (fav) tint = primary; break;
                case A_QUEUE: icon = R.drawable.ic_queue; break;
                case A_PLAYLIST: icon = R.drawable.ic_playlist_add; break;
                case A_LYRICS: icon = R.drawable.ic_lyrics; break;
                case A_EQ:
                    icon = R.drawable.ic_eq;
                    if (currentMode == 2 || currentMode == 4) { tint = primary; active = currentMode == 4; }
                    break;
                case A_TIMER: icon = R.drawable.ic_timer; break;
                default: icon = R.drawable.ic_more_h; break;
            }
            act[i].setImageResource(icon);
            act[i].setImageTintList(ColorStateList.valueOf(tint));
            act[i].setBackgroundResource(active ? R.drawable.bg_action_active : rippleRes);
        }
        btnFavInline.setImageResource(fav ? R.drawable.ic_heart : R.drawable.ic_heart_o);
        btnFavInline.setImageTintList(ColorStateList.valueOf(fav ? primary : Color.WHITE));
    }

    // ------------------------------------------------------------------ actions / menu

    private void doAction(int a, View anchor) {
        switch (a) {
            case A_FAV:
            case A_STAR: toggleFav(); break;
            case A_QUEUE: startActivity(new Intent(this, QueueActivity.class)); break;
            case A_PLAYLIST: pickCurrentPlaylist(); break;
            case A_LYRICS: startActivity(new Intent(this, LyricsActivity.class)); break;
            case A_EQ: startActivity(new Intent(this, EqualizerActivity.class)); break;
            case A_TIMER: timerDialog(); break;
            case A_MORE: showMenu(anchor); break;
            default: break;
        }
    }

    private void pickCurrentPlaylist() {
        PlayerService.State st = PlayerService.state();
        final long songId = st.songId();
        if (songId <= 0) {
            Toast.makeText(this, "No track is playing", Toast.LENGTH_SHORT).show();
            return;
        }
        final java.util.List<Store.PList> pls = Store.playlists(this);
        String[] names = new String[pls.size() + 1];
        for (int i = 0; i < pls.size(); i++) names[i] = pls.get(i).name;
        names[pls.size()] = "+ New playlist";
        new AlertDialog.Builder(this).setTitle("Add to playlist")
                .setItems(names, (d, w) -> {
                    if (w == pls.size()) {
                        View v = android.view.LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
                        ((TextView) v.findViewById(R.id.dlgTitle)).setText(R.string.new_playlist);
                        EditText input = v.findViewById(R.id.dlgInput);
                        new AlertDialog.Builder(this).setView(v)
                                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                    Store.PList created = Store.createPlaylist(this, input.getText().toString());
                                    boolean added = Store.addToPlaylist(this, created.id, songId);
                                    Toast.makeText(this, added ? "Added to " + created.name : "Playlist created", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton(android.R.string.cancel, null).show();
                    } else {
                        boolean added = Store.addToPlaylist(this, pls.get(w).id, songId);
                        Toast.makeText(this, added ? "Added" : "Already in this playlist", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void toggleFav() {
        PlayerService.State st = PlayerService.state();
        if (st.songId() > 0) Store.toggleFav(this, st.songId());
        bindActions();
    }

    private void showMenu(View anchor) {
        PlayerService.State st = PlayerService.state();
        boolean fav = st.songId() > 0 && Store.isFav(this, st.songId());
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 0, 0, fav ? "Remove from favorites" : "Add to favorites");
        menu.getMenu().add(0, 1, 1, "Style · " + MODES[currentMode]);
        menu.getMenu().add(0, 2, 2, "Lyrics");
        menu.getMenu().add(0, 3, 3, "Equalizer");
        menu.getMenu().add(0, 4, 4, "Play queue");
        menu.getMenu().add(0, 5, 5, "Sleep timer");
        menu.getMenu().add(0, 6, 6, String.format(Locale.US, "Playback speed · %.2f×", Prefs.speedPct(this) / 100f));
        menu.getMenu().add(0, 7, 7, "Share");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: toggleFav(); break;
                case 1: styleDialog(); break;
                case 2: startActivity(new Intent(this, LyricsActivity.class)); break;
                case 3: startActivity(new Intent(this, EqualizerActivity.class)); break;
                case 4: startActivity(new Intent(this, QueueActivity.class)); break;
                case 5: timerDialog(); break;
                case 6: speedDialog(); break;
                default: shareCurrent(); break;
            }
            return true;
        });
        menu.show();
    }

    private void styleDialog() {
        new AlertDialog.Builder(this).setTitle("Now Playing style")
                .setSingleChoiceItems(MODES, currentMode, (d, which) -> {
                    d.dismiss();
                    if (which != currentMode) {
                        Prefs.setPlayerMode(this, which);
                        applyMode(which);
                    }
                }).show();
    }

    // ------------------------------------------------------------------ binding

    private void bindAll() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) {
            if (analyzedSongId != -1) {
                trackAnalyzer.stop();
                analyzedSongId = -1;
                lastAudioReportedPosition = -1;
            }
            npTitle.setText("Choose a track");
            npArtist.setText("Your music library is waiting");
            if (lastSongId != -9) {
                lastSongId = -9;
                stage.setArt(BitmapFactory.decodeResource(getResources(), R.drawable.mz_default_art));
            }
            btnPlay.setEnabled(false);
            return;
        }
        btnPlay.setEnabled(true);
        long songId = st.songId();
        if (songId != analyzedSongId) {
            analyzedSongId = songId;
            lastAudioReportedPosition = -1;
            trackAnalyzer.start(this, android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId));
        }
        MusicLibrary.Song song = st.song();
        if (song == null) song = MusicLibrary.byId(songId);

        // A queue/state update can arrive before the library has finished resolving its
        // Song object. Keep the artwork pending and retry once the matching song is ready.
        if (songId != lastSongId) {
            lastSongId = songId;
            lastArtResolved = false;
        }
        if (!lastArtResolved && song != null) {
            MusicLibrary.refreshTags(this, song);
            Bitmap bm = MusicLibrary.artForSong(this, song, 900);
            if (bm == null && song.albumId > 0) bm = MusicLibrary.art(this, song.albumId, 900);
            stage.setArt(bm != null ? bm
                    : BitmapFactory.decodeResource(getResources(), R.drawable.mz_default_art));
            lastArtResolved = true;
            bindActions();
        }

        // Bind text after refreshing embedded tags so title/artist/album stay in sync
        // with the exact track whose artwork is shown.
        npTitle.setText(song == null ? "Loading track…" : song.title);
        npArtist.setText(song == null ? "" : song.artist + " • " + song.album);
        npSeek.setMax(Math.max(1, st.duration));
        bindTime();
        npTotal.setText(Util.fmtTime(st.duration));
        btnPlay.setImageResource(st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlay.setContentDescription(getString(st.playing ? R.string.pause_desc : R.string.play_desc));
        btnShuffle.setImageTintList(ColorStateList.valueOf(st.shuffle ? primary : Color.WHITE));
        btnRepeat.setImageResource(st.repeat == 2 ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        btnRepeat.setImageTintList(ColorStateList.valueOf(st.repeat == 0 ? Color.WHITE : primary));
        btnRepeat.setAlpha(st.repeat == 0 ? 0.85f : 1f);
        btnShuffle.setAlpha(st.shuffle ? 1f : 0.85f);
        bindNext(st);
        stage.setPlaying(st.playing);
        strip.setPlaying(st.playing);
    }

    private void bindNext(PlayerService.State st) {
        if (nextCard.getVisibility() != View.VISIBLE) return;
        long id = st.nextIndex >= 0 && st.nextIndex < st.ids.size() ? st.ids.get(st.nextIndex) : -1;
        if (id == lastNextId) return;
        lastNextId = id;
        MusicLibrary.Song next = id > 0 ? MusicLibrary.byId(id) : null;
        if (next == null) {
            nextTitle.setText("End of queue");
            nextThumb.setImageResource(R.drawable.mz_default_art);
            return;
        }
        nextTitle.setText(next.title + " — " + next.artist);
        Bitmap bm = MusicLibrary.artForSong(this, next, 160);
        if (bm != null) nextThumb.setImageBitmap(bm); else nextThumb.setImageResource(R.drawable.mz_default_art);
    }

    private void bindTime() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) return;
        int dur = Math.max(1, st.duration);
        if (npSeek.getMax() != dur) npSeek.setMax(dur);
        if (!seeking) {
            npSeek.setProgress(Math.max(0, Math.min(st.position, dur)));
            npElapsed.setText(Util.fmtTime(st.position));
        }
    }

    // ------------------------------------------------------------------ misc

    private int color(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private void shareCurrent() {
        PlayerService.State st = PlayerService.state();
        if (st.songId() <= 0) return;
        try {
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, st.songId());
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
        String[] opts = {"Off", "15 min", "30 min", "45 min", "60 min", "90 min"};
        int[] mins = {0, 15, 30, 45, 60, 90};
        new AlertDialog.Builder(this).setTitle(R.string.sleep_timer)
                .setItems(opts, (d, w) -> {
                    startService(new Intent(this, PlayerService.class)
                            .setAction(PlayerService.ACT_TIMER).putExtra("minutes", mins[w]));
                    Toast.makeText(this, mins[w] == 0 ? "Sleep timer off" : "Sleeps in " + mins[w] + " min",
                            Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void speedDialog() {
        View v = android.view.LayoutInflater.from(this).inflate(R.layout.dialog_speed, null);
        final SeekBar sb = v.findViewById(R.id.spSeek);
        final TextView lbl = v.findViewById(R.id.spLabel);
        sb.setProgress(Prefs.speedPct(this) - 50);
        lbl.setText(String.format(Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                lbl.setText(String.format(Locale.US, "%.2f×", (p + 50) / 100f));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        new AlertDialog.Builder(this).setTitle(R.string.playback_speed).setView(v)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Prefs.setSpeed(this, sb.getProgress() + 50);
                    svc(PlayerService.ACT_SPEED);
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    @Override protected void onResume() {
        super.onResume();
        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { bindAll(); }
        };
        Util.registerLocal(this, rx, new IntentFilter(PlayerService.BCAST_STATE));
        bindAll();
        bindActions();
        ui.removeCallbacks(uiTick);
        ui.postDelayed(uiTick, 400);
        ui.removeCallbacks(audioBandTick);
        ui.post(audioBandTick);
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(uiTick);
        ui.removeCallbacks(audioBandTick);
        if (rx != null) { unregisterReceiver(rx); rx = null; }
        trackAnalyzer.stop();
        analyzedSongId = -1;
        lastAudioReportedPosition = -1;
    }
}
