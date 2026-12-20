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
import android.graphics.Outline;
import android.graphics.Color;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;

import java.util.Locale;

/** Full-screen offline player with persistent presentation modes and service-driven state. */
public class NowPlayingActivity extends Activity {

    private static final String[] MODES = {
            "Neon Visualizer", "Ultra Glass", "Vinyl", "Moonlight", "Cyber Ultra", "Dark Minimal"
    };

    private ImageView npArt;
    private TextView npTitle, npArtist, npElapsed, npTotal, npMode;
    private SeekBar npSeek;
    private ImageButton btnPlay, btnShuffle, btnRepeat, btnFav;
    private View modeButton;
    private VisualizerView visualizer;
    private View artFrame, secondaryActions, artOverlay, playerRoot, trackInfoRow, transportRow, timeRow;
    private LinearLayout contentColumn;
    private volatile boolean seeking;
    private BroadcastReceiver rx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastAlbumId = -1;
    private long lastSongId = -1;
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
        currentMode = Prefs.playerMode(this);
        setContentView(R.layout.activity_now_playing);
        playerRoot = findViewById(android.R.id.content);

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
        modeButton = findViewById(R.id.btnMode);
        visualizer = findViewById(R.id.npVisualizer);
        artFrame = findViewById(R.id.artFrame);
        artOverlay = findViewById(R.id.artOverlay);
        secondaryActions = findViewById(R.id.secondaryActions);
        contentColumn = findViewById(R.id.playerContent);
        trackInfoRow = findViewById(R.id.trackInfoRow);
        transportRow = findViewById(R.id.transportRow);
        timeRow = (View) npElapsed.getParent();

        modeButton.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, modeButton);
            for (int i = 0; i < MODES.length; i++) menu.getMenu().add(0, i, i, MODES[i]);
            menu.setOnMenuItemClickListener(item -> {
                int position = item.getItemId();
                if (position != currentMode) {
                    currentMode = position;
                    Prefs.setPlayerMode(this, position);
                    applyMode(position);
                }
                return true;
            });
            menu.show();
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
        ((TextView) modeButton).setText("STYLE · " + MODES[Math.max(0, Math.min(MODES.length - 1, currentMode))]);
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
        if (st.songId() != lastSongId) {
            lastSongId = st.songId();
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
        currentMode = Math.max(0, Math.min(MODES.length - 1, mode));
        ((TextView) modeButton).setText("STYLE · " + MODES[currentMode].toUpperCase(Locale.ROOT));
        int height, bg, frame;
        boolean showVisualizer = false, showTools = true, roundArtwork = false, showArtOverlay = true;
        float titleSize = 24f;
        switch (currentMode) {
            case 0: height = 276; bg = Color.rgb(7,5,9); frame = R.drawable.bg_style_neon; showVisualizer = true; break;
            case 1: height = 320; bg = Color.rgb(8,8,10); frame = R.drawable.bg_style_glass; break;
            case 2: height = 300; bg = Color.rgb(5,5,7); frame = R.drawable.bg_style_vinyl; roundArtwork = true; showArtOverlay = false; break;
            case 3: height = 334; bg = Color.rgb(7,9,17); frame = R.drawable.bg_style_moonlight; titleSize = 22f; break;
            case 4: height = 286; bg = Color.rgb(8,4,12); frame = R.drawable.bg_style_cyber; showVisualizer = true; titleSize = 23f; break;
            default: height = 238; bg = Color.rgb(5,5,6); frame = R.drawable.bg_style_minimal; showTools = false; showArtOverlay = false; titleSize = 21f; break;
        }
        playerRoot.setBackgroundColor(bg);
        artFrame.setBackgroundResource(frame);
        int pad = Util.dp(this, roundArtwork ? 8 : 2);
        artFrame.setPadding(pad, pad, pad, pad);
        android.view.ViewGroup.LayoutParams fp = artFrame.getLayoutParams();
        fp.height = Util.dp(this, height);
        fp.width = roundArtwork ? Util.dp(this, 300) : android.view.ViewGroup.LayoutParams.MATCH_PARENT;
        artFrame.setLayoutParams(fp);
        android.view.ViewGroup.LayoutParams ap = npArt.getLayoutParams();
        ap.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
        ap.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
        npArt.setLayoutParams(ap);
        npArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        npArt.setClipToOutline(true);
        if (roundArtwork) {
            npArt.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
        } else {
            npArt.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    float radius = Util.dp(NowPlayingActivity.this, currentMode == 4 ? 8 : currentMode == 5 ? 14 : 24);
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
        }
        artOverlay.setVisibility(View.VISIBLE);
        if (artOverlay instanceof android.view.ViewGroup) {
            android.view.View caption = ((android.view.ViewGroup) artOverlay).getChildAt(0);
            if (caption != null) caption.setVisibility(showArtOverlay ? View.VISIBLE : View.GONE);
        }
        visualizer.setVisibility(showVisualizer ? View.VISIBLE : View.GONE);
        visualizer.setColor(color(R.attr.mzPrimary));
        secondaryActions.setVisibility(showTools ? View.VISIBLE : View.GONE);
        secondaryActions.setBackgroundResource(currentMode == 1 || currentMode == 0
                ? R.drawable.bg_style_control_glass : R.drawable.bg_style_minimal);
        npTitle.setTextSize(titleSize);
        npArtist.setTextSize(currentMode == 5 ? 12f : 13f);
        npMode.setVisibility(currentMode == 5 ? View.GONE : View.VISIBLE);
        arrangeComposition();
        if (currentMode == 0 || currentMode == 4) startGlow(); else stopGlow();
        if (showVisualizer) startVisualizer(); else stopVisualizer();
        updateVinyl(PlayerService.state().playing);
        bindAll();
    }

    private void arrangeComposition() {
        contentColumn.removeAllViews();
        View[] order;
        if (currentMode == 3) {
            order = new View[]{trackInfoRow, artFrame, visualizer, npSeek, timeRow, transportRow, secondaryActions};
        } else if (currentMode == 2 || currentMode == 5) {
            order = new View[]{artFrame, trackInfoRow, npSeek, timeRow, transportRow, secondaryActions, visualizer};
        } else {
            order = new View[]{artFrame, visualizer, trackInfoRow, npSeek, timeRow, transportRow, secondaryActions};
        }
        for (View child : order) contentColumn.addView(child);
        LinearLayout.LayoutParams info = (LinearLayout.LayoutParams) trackInfoRow.getLayoutParams();
        info.topMargin = Util.dp(this, currentMode == 3 ? 8 : currentMode == 2 ? 18 : 22);
        trackInfoRow.setLayoutParams(info);
        if (currentMode == 2 || currentMode == 3) {
            npTitle.setGravity(android.view.Gravity.CENTER);
            npArtist.setGravity(android.view.Gravity.CENTER);
        } else {
            npTitle.setGravity(android.view.Gravity.START);
            npArtist.setGravity(android.view.Gravity.START);
        }
    }

    private void updateVinyl(boolean playing) {
        if (currentMode != 2) {
            if (vinylAnimator != null) vinylAnimator.cancel();
            npArt.setRotation(0f);
            return;
        }
        if (playing && (vinylAnimator == null || !vinylAnimator.isRunning())) {
            vinylAnimator = ObjectAnimator.ofFloat(npArt, View.ROTATION, npArt.getRotation(), npArt.getRotation() + 360f);
            vinylAnimator.setDuration(18000);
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
        glowAnimator.addUpdateListener(a -> {
            float pulse = (Float) a.getAnimatedValue();
            artFrame.setElevation(pulse);
            float scale = 1f + ((pulse / Util.dp(this, 26f)) * 0.012f);
            npArt.setScaleX(scale);
            npArt.setScaleY(scale);
        });
        glowAnimator.start();
    }

    private void stopGlow() {
        if (glowAnimator != null) {
            glowAnimator.cancel();
            glowAnimator = null;
        }
        if (artFrame != null) artFrame.setElevation(Util.dp(this, 10));
        if (npArt != null) { npArt.setScaleX(1f); npArt.setScaleY(1f); }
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
        currentMode = Prefs.playerMode(this);
        applyMode(currentMode);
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