package ir.mozitara.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/** Full-screen player: live progress, shuffle & repeat modes, modern layout. */
public class NowPlayingActivity extends Activity {

    private ImageView npArt;
    private TextView npTitle, npArtist, npElapsed, npTotal, npMode;
    private SeekBar npSeek;
    private ImageButton btnPlay, btnShuffle, btnRepeat, btnFav;
    private volatile boolean seeking;
    private BroadcastReceiver rx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastAlbumId = -1;

    /** Local 400 ms clock — time stays correct even if a broadcast is missed. */
    private final Runnable uiTick = new Runnable() {
        @Override public void run() {
            bindTime();
            ui.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_now_playing);

        npArt = findViewById(R.id.npArt);
        npTitle = findViewById(R.id.npTitle);
        npArtist = findViewById(R.id.npArtist);
        npElapsed = findViewById(R.id.npElapsed);
        npTotal = findViewById(R.id.npTotal);
        npMode = findViewById(R.id.npMode);
        npSeek = findViewById(R.id.npSeek);
        btnPlay = findViewById(R.id.btnPlay);
        btnShuffle = findViewById(R.id.btnShuffle);
        btnRepeat = findViewById(R.id.btnRepeat);
        btnFav = findViewById(R.id.btnFav);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnPlay.setOnClickListener(v -> {
            PlayerService.State st = PlayerService.state();
            // optimistic icon flip so the button always feels responsive
            btnPlay.setImageResource(st.playing ? R.drawable.ic_play : R.drawable.ic_pause);
            svc(PlayerService.ACT_PLAY_PAUSE);
        });
        findViewById(R.id.btnNext).setOnClickListener(v -> svc(PlayerService.ACT_NEXT));
        findViewById(R.id.btnPrev).setOnClickListener(v -> svc(PlayerService.ACT_PREV));
        findViewById(R.id.btnEq).setOnClickListener(v -> startActivity(new Intent(this, EqualizerActivity.class)));
        findViewById(R.id.btnQueue).setOnClickListener(v -> startActivity(new Intent(this, QueueActivity.class)));
        findViewById(R.id.btnShare).setOnClickListener(v -> shareCurrent());
        btnShuffle.setOnClickListener(v -> {
            svc(PlayerService.ACT_SHUFFLE);
            PlayerService.State st = PlayerService.state();
            Toast.makeText(this, st.shuffle ? "Shuffle off" : "Shuffle on", Toast.LENGTH_SHORT).show();
        });
        btnRepeat.setOnClickListener(v -> {
            svc(PlayerService.ACT_REPEAT);
            PlayerService.State st = PlayerService.state();
            int nr = (st.repeat + 1) % 3;
            Toast.makeText(this, nr == 0 ? "Repeat off" : nr == 1 ? "Repeat all" : "Repeat one",
                    Toast.LENGTH_SHORT).show();
        });
        btnFav.setOnClickListener(v -> {
            PlayerService.State st = PlayerService.state();
            if (st.songId() > 0) Store.toggleFav(this, st.songId());
            bindFav();
        });
        findViewById(R.id.btnTimer).setOnClickListener(v -> timerDialog());
        findViewById(R.id.btnLyrics).setOnClickListener(v ->
                startActivity(new Intent(this, LyricsActivity.class)));
        findViewById(R.id.btnSpeed).setOnClickListener(v -> speedDialog());

        npSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) npElapsed.setText(Util.fmtTime(p));
            }
            public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                startService(new Intent(NowPlayingActivity.this, PlayerService.class)
                        .setAction(PlayerService.ACT_SEEK_TO).putExtra("pos", s.getProgress()));
            }
        });

        bindAll();
    }

    private void svc(String a) { startService(new Intent(this, PlayerService.class).setAction(a)); }

    private void bindAll() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) { finish(); return; }
        MusicLibrary.Song s = st.song();
        npTitle.setText(s == null ? "" : s.title);
        npArtist.setText(s == null ? "" : s.artist + " — " + (s == null ? "" : s.album));
        npMode.setText(modeText(st));
        npSeek.setMax(Math.max(1, st.duration));
        bindTime();
        npTotal.setText(Util.fmtTime(st.duration));
        ((TextView) findViewById(R.id.btnSpeed)).setText(
                String.format(java.util.Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
        btnPlay.setImageResource(st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        btnShuffle.setColorFilter(st.shuffle ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
        if (st.repeat == 0) { btnRepeat.setImageResource(R.drawable.ic_repeat); btnRepeat.setColorFilter(color(R.attr.mzTextSub)); }
        else { btnRepeat.setImageResource(st.repeat == 1 ? R.drawable.ic_repeat : R.drawable.ic_repeat_one); btnRepeat.setColorFilter(color(R.attr.mzPrimary)); }
        if (st.albumId() != lastAlbumId) {
            lastAlbumId = st.albumId();
            Bitmap bm = lastAlbumId > 0 ? MusicLibrary.art(this, lastAlbumId, 640) : null;
            Bitmap art = bm != null ? bm
                    : Util.rounded(android.graphics.BitmapFactory.decodeResource(getResources(),
                            R.drawable.mz_default_art), Util.dp(this, 26));
            npArt.setImageBitmap(art);
        }
        bindFav();
    }

    private void bindTime() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) return;
        int dur = Math.max(1, st.duration);
        if (npSeek.getMax() != dur) npSeek.setMax(dur);
        if (!seeking) {
            npSeek.setProgress(st.position);
            npElapsed.setText(Util.fmtTime(st.position));
        }
    }

    private String modeText(PlayerService.State st) {
        String r = st.repeat == 0 ? "Repeat off" : st.repeat == 1 ? "Repeat all" : "Repeat one";
        return st.shuffle ? "Shuffle · " + r : r;
    }

    private void bindFav() {
        PlayerService.State st = PlayerService.state();
        boolean fav = st.songId() > 0 && Store.isFav(this, st.songId());
        btnFav.setImageResource(fav ? R.drawable.ic_heart : R.drawable.ic_heart_o);
        btnFav.setColorFilter(fav ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
    }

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
        sb.setProgress(Prefs.speedPct(this) - 50);          // 50..200
        lbl.setText(String.format(java.util.Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                lbl.setText(String.format(java.util.Locale.US, "%.2f×", (p + 50) / 100f));
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        new AlertDialog.Builder(this).setTitle(R.string.playback_speed).setView(v)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Prefs.setSpeed(this, sb.getProgress() + 50);
                    svc(PlayerService.ACT_SPEED);
                    ((TextView) findViewById(R.id.btnSpeed)).setText(
                            String.format(java.util.Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { bindAll(); }
        };
        Util.registerLocal(this, rx, new IntentFilter(PlayerService.BCAST_STATE));
        bindAll();
        ui.removeCallbacks(uiTick);
        ui.postDelayed(uiTick, 400);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(uiTick);
        if (rx != null) { unregisterReceiver(rx); rx = null; }
    }
}
