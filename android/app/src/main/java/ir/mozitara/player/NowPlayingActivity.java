package ir.mozitara.player;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;

import java.util.Locale;

/** Full-screen offline player with persistent presentation modes and service-driven state. */
public class NowPlayingActivity extends Activity {

    private static final String[] MODES = {
            "Classic Ultra", "Immersive", "Spectrum", "Lyrics", "Vinyl",
            "Artwork Cinema", "Minimal", "Dynamic Glow", "Waveform"
    };

    private ImageView npArt;
    private TextView npTitle, npArtist, npElapsed, npTotal, npMode;
    private SeekBar npSeek;
    private ImageButton btnPlay, btnShuffle, btnRepeat, btnFav;
    private Spinner modePicker;
    private VisualizerView visualizer;
    private View artFrame, secondaryActions;
    private volatile boolean seeking;
    private BroadcastReceiver rx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastAlbumId = -1;
    private ObjectAnimator vinylAnimator;
    private ValueAnimator glowAnimator;
    private int currentMode = -1;
    private boolean visualizerRunning;

    private final Runnable uiTick = new Runnable() {
        @Override public void run() {
            bindAll();
            ui.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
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
        modePicker = findViewById(R.id.modePicker);
        visualizer = findViewById(R.id.npVisualizer);
        artFrame = findViewById(R.id.artFrame);
        secondaryActions = findViewById(R.id.secondaryActions);

        ArrayAdapter<String> modes = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, MODES);
        modePicker.setAdapter(modes);
        modePicker.setSelection(Prefs.playerMode(this));
        modePicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (currentMode == position) return;
                currentMode = position;
                Prefs.setPlayerMode(NowPlayingActivity.this, position);
                applyMode(position);
                if (position == 3) startActivity(new Intent(NowPlayingActivity.this, LyricsActivity.class));
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnPlay.setOnClickListener(v -> svc(PlayerService.ACT_PLAY_PAUSE));
        findViewById(R.id.btnNext).setOnClickListener(v -> svc(PlayerService.ACT_NEXT));
        findViewById(R.id.btnPrev).setOnClickListener(v -> svc(PlayerService.ACT_PREV));
        findViewById(R.id.btnEq).setOnClickListener(v -> startActivity(new Intent(this, EqualizerActivity.class)));
        findViewById(R.id.btnQueue).setOnClickListener(v -> startActivity(new Intent(this, QueueActivity.class)));
        findViewById(R.id.btnShare).setOnClickListener(v -> shareCurrent());
        btnShuffle.setOnClickListener(v -> svc(PlayerService.ACT_SHUFFLE));
        btnRepeat.setOnClickListener(v -> svc(PlayerService.ACT_REPEAT));
        btnFav.setOnClickListener(v -> {
            PlayerService.State st = PlayerService.state();
            if (st.songId() > 0) Store.toggleFav(this, st.songId());
            bindFav();
        });
        findViewById(R.id.btnTimer).setOnClickListener(v -> timerDialog());
        findViewById(R.id.btnLyrics).setOnClickListener(v -> startActivity(new Intent(this, LyricsActivity.class)));
        findViewById(R.id.btnSpeed).setOnClickListener(v -> speedDialog());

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
        bindAll();
    }

    private void svc(String action) {
        startService(new Intent(this, PlayerService.class).setAction(action));
    }

    private void svcSeek(int position) {
        startService(new Intent(this, PlayerService.class)
                .setAction(PlayerService.ACT_SEEK_TO).putExtra("pos", position));
    }

    private void bindAll() {
        PlayerService.State st = PlayerService.state();
        if (!st.hasQueue()) {
            npTitle.setText("Choose a track");
            npArtist.setText("Your music library is waiting");
            npArt.setImageResource(R.drawable.mz_default_art);
            btnPlay.setEnabled(false);
            return;
        }
        btnPlay.setEnabled(true);
        MusicLibrary.Song song = st.song();
        if (song == null) song = MusicLibrary.byId(st.songId());
        npTitle.setText(song == null ? "Loading track…" : song.title);
        npArtist.setText(song == null ? "" : song.artist + " • " + song.album);
        npMode.setText(modeText(st));
        npSeek.setMax(Math.max(1, st.duration));
        bindTime();
        npTotal.setText(Util.fmtTime(st.duration));
        ((TextView) findViewById(R.id.btnSpeed)).setText(
                String.format(Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
        btnPlay.setImageResource(st.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlay.setContentDescription(getString(st.playing ? R.string.pause_desc : R.string.play_desc));
        btnShuffle.setColorFilter(st.shuffle ? color(R.attr.mzPrimary) : color(R.attr.mzTextSub));
        if (st.repeat == 0) {
            btnRepeat.setImageResource(R.drawable.ic_repeat);
            btnRepeat.setColorFilter(color(R.attr.mzTextSub));
        } else {
            btnRepeat.setImageResource(st.repeat == 1 ? R.drawable.ic_repeat : R.drawable.ic_repeat_one);
            btnRepeat.setColorFilter(color(R.attr.mzPrimary));
        }
        if (st.albumId() != lastAlbumId) {
            lastAlbumId = st.albumId();
            MusicLibrary.Song current = st.song();
            Bitmap bm = current != null ? MusicLibrary.artForSong(this, current, 900)
                    : (lastAlbumId > 0 ? MusicLibrary.art(this, lastAlbumId, 900) : null);
            npArt.setImageBitmap(bm != null ? bm : android.graphics.BitmapFactory.decodeResource(
                    getResources(), R.drawable.mz_default_art));
        }
        bindFav();
        updateVinyl(st.playing);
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

    private void applyMode(int mode) {
        visualizer.setVisibility(mode == 2 || mode == 8 ? View.VISIBLE : View.GONE);
        visualizer.setColor(color(R.attr.mzPrimary));
        secondaryActions.setVisibility(mode == 6 ? View.GONE : View.VISIBLE);
        npMode.setVisibility(mode == 6 ? View.GONE : View.VISIBLE);
        npArt.setScaleType((mode == 5 || mode == 1) ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        artFrame.setBackgroundResource(mode == 7 ? R.drawable.bg_round_play : R.drawable.bg_row);
        artFrame.setElevation(Util.dp(this, mode == 7 ? 22 : mode == 6 ? 2 : 10));
        if (mode == 1) artFrame.getLayoutParams().height = Util.dp(this, 300);
        else if (mode == 6) artFrame.getLayoutParams().height = Util.dp(this, 168);
        else artFrame.getLayoutParams().height = Util.dp(this, mode == 5 ? 280 : 236);
        artFrame.requestLayout();
        npArt.setRotation(0f);
        npArt.setClipToOutline(true);
        updateVinyl(PlayerService.state().playing);
        if (mode == 7) startGlow(); else stopGlow();
        if (mode == 2 || mode == 8) startVisualizer(); else stopVisualizer();
    }

    private void updateVinyl(boolean playing) {
        if (currentMode != 4) {
            if (vinylAnimator != null) vinylAnimator.cancel();
            npArt.setRotation(0f);
            return;
        }
        if (playing && (vinylAnimator == null || !vinylAnimator.isRunning())) {
            vinylAnimator = ObjectAnimator.ofFloat(npArt, View.ROTATION, npArt.getRotation(), npArt.getRotation() + 360f);
            vinylAnimator.setDuration(12000);
            vinylAnimator.setInterpolator(new LinearInterpolator());
            vinylAnimator.setRepeatCount(ValueAnimator.INFINITE);
            vinylAnimator.start();
        } else if (!playing && vinylAnimator != null) vinylAnimator.pause();
    }

    private void startVisualizer() {
        if (visualizerRunning) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            visualizer.setVisibility(View.GONE);
            Toast.makeText(this, "Enable microphone permission in Settings to use live visualizer.", Toast.LENGTH_SHORT).show();
            return;
        }
        visualizerRunning = EqualizerManager.startVisualizer(new Visualizer.OnDataCaptureListener() {
            @Override public void onWaveFormDataCapture(Visualizer v, byte[] wave, int rate) {
                if (currentMode == 8) visualizer.setWave(wave);
            }
            @Override public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
                if (currentMode == 2) visualizer.setSpectrum(fft);
            }
        }, Visualizer.getMaxCaptureRate() / 2);
        if (!visualizerRunning) visualizer.setVisibility(View.GONE);
    }

    private void startGlow() {
        if (glowAnimator != null && glowAnimator.isRunning()) return;
        glowAnimator = ValueAnimator.ofFloat(Util.dp(this, 8), Util.dp(this, 26));
        glowAnimator.setDuration(1100);
        glowAnimator.setRepeatMode(ValueAnimator.REVERSE);
        glowAnimator.setRepeatCount(ValueAnimator.INFINITE);
        glowAnimator.addUpdateListener(a -> artFrame.setElevation((Float) a.getAnimatedValue()));
        glowAnimator.start();
    }

    private void stopGlow() {
        if (glowAnimator != null) {
            glowAnimator.cancel();
            glowAnimator = null;
        }
        if (artFrame != null) artFrame.setElevation(Util.dp(this, 10));
    }

    private void stopVisualizer() {
        if (visualizerRunning) EqualizerManager.stopVisualizer();
        visualizerRunning = false;
        visualizer.setWave(null);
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
                    ((TextView) findViewById(R.id.btnSpeed)).setText(
                            String.format(Locale.US, "%.2f×", Prefs.speedPct(this) / 100f));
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
        ui.removeCallbacks(uiTick);
        ui.postDelayed(uiTick, 400);
        applyMode(Prefs.playerMode(this));
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(uiTick);
        if (rx != null) { unregisterReceiver(rx); rx = null; }
        stopVisualizer();
        if (vinylAnimator != null) vinylAnimator.pause();
    }

    @Override protected void onDestroy() {
        if (vinylAnimator != null) vinylAnimator.cancel();
        stopGlow();
        super.onDestroy();
    }
}