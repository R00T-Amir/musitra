package ir.mozitara.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Foreground playback engine: queue, shuffle, repeat, audio focus, headset handling,
 * lockscreen media session, notification controls, sleep timer, widget updates,
 * crossfade, gapless pre-roll, playback speed.
 */
public class PlayerService extends Service {

    public static final String ACT_SET_QUEUE = "ir.mozitara.SET_QUEUE";
    public static final String ACT_PLAY_INDEX = "ir.mozitara.PLAY_INDEX";
    public static final String ACT_PLAY_PAUSE = "ir.mozitara.PLAY_PAUSE";
    public static final String ACT_NEXT = "ir.mozitara.NEXT";
    public static final String ACT_PREV = "ir.mozitara.PREV";
    public static final String ACT_SEEK_TO = "ir.mozitara.SEEK_TO";
    public static final String ACT_REPEAT = "ir.mozitara.REPEAT";
    public static final String ACT_SHUFFLE = "ir.mozitara.SHUFFLE";
    public static final String ACT_ADD_NEXT = "ir.mozitara.ADD_NEXT";
    public static final String ACT_REMOVE = "ir.mozitara.REMOVE";
    public static final String ACT_CLEAR = "ir.mozitara.CLEAR";
    public static final String ACT_STOP = "ir.mozitara.STOP";
    public static final String ACT_TIMER = "ir.mozitara.TIMER";
    public static final String ACT_SPEED = "ir.mozitara.SPEED";
    public static final String ACT_MEDIA_BUTTON = "ir.mozitara.MEDIA_BUTTON";
    public static final String BCAST_STATE = "ir.mozitara.STATE";

    private static final String CH = "playback";
    private static final int NOTIF_ID = 7;
    private static final int XF_MS = 4000;              // crossfade overlap
    private static final int XF_STEPS = 20;

    private static final AudioAttributes AUD = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    public static final class State {
        public final List<Long> ids = new ArrayList<>();
        public volatile int index = -1;
        public volatile boolean playing;
        public volatile int position, duration;
        public volatile int repeat;          // 0 off, 1 all, 2 one
        public volatile boolean shuffle;
        public volatile long timerEnd;
        public volatile int nextIndex = -1;   // index (into ids) of the track that plays after this one

        public long songId() { return index >= 0 && index < ids.size() ? ids.get(index) : -1; }
        public MusicLibrary.Song song() { long id = songId(); return id < 0 ? null : MusicLibrary.byId(id); }
        public String title() { MusicLibrary.Song s = song(); return s == null ? "Musitra" : s.title; }
        public String artist() { MusicLibrary.Song s = song(); return s == null ? "" : s.artist; }
        public long albumId() { MusicLibrary.Song s = song(); return s == null ? -1 : s.albumId; }
        public boolean hasQueue() { return !ids.isEmpty() && index >= 0; }
    }

    private static final State ST = new State();

    public static State state() { return ST; }

    private MediaPlayer mp;                       // current (or outgoing during fade)
    private MediaPlayer fadingPlayer;             // incoming during crossfade
    private volatile boolean fading;
    private MediaPlayer pendingNext;              // gapless pre-rolled next track
    private int pendingNextIndex = -1;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Integer> order = new ArrayList<>();   // play order (indices into ST.ids)
    private MediaSession session;
    private boolean focusHeld;
    private volatile boolean resumeOnFocus;
    private int broken = 0;                    // consecutive unplayable tracks (auto-skip guard)
    private final AudioManager.OnAudioFocusChangeListener focus = f -> {
        if (f == AudioManager.AUDIOFOCUS_LOSS) {
            resumeOnFocus = false;
            pause(true);
        } else if (f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            resumeOnFocus = true;
            pause(false);                      // keep audio focus so we can auto-resume
        } else if (f == AudioManager.AUDIOFOCUS_GAIN && resumeOnFocus) {
            resumeOnFocus = false;
            resume();
        }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(true); }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (ST.playing) {
                MediaPlayer src = fading ? fadingPlayer : mp;
                if (src != null) {
                    try { ST.position = src.getCurrentPosition(); } catch (Exception ignored) {}
                    pushState();
                    pushPlaybackState();
                }
                if (!fading && mp != null && Prefs.crossfade(PlayerService.this)
                        && ST.duration > XF_MS * 2 && ST.duration - ST.position <= XF_MS
                        && (ST.repeat == 1 || hasFollowingTrack())) {
                    beginCrossfade();
                }
            }
            if (ST.timerEnd > 0 && System.currentTimeMillis() >= ST.timerEnd) {
                pause(true);
                ST.timerEnd = 0;
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Playback", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
        Util.registerLocal(this, noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        session = new MediaSession(this, "Musitra");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setSessionActivity(PendingIntent.getActivity(this, 4,
                new Intent(this, NowPlayingActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { playPause(); }
            @Override public void onPause() { playPause(); }
            @Override public void onSkipToNext() { next(true); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onStop() { pause(true); }
            @Override public void onSeekTo(long pos) { seek((int) pos); }
        });
        ST.repeat = Prefs.repeat(this);
        ST.shuffle = Prefs.shuffle(this);
        ui.post(ticker);
        if (!MusicLibrary.ready()) MusicLibrary.scan(this);
    }

    @Override
    public int onStartCommand(Intent it, int flags, int id) {
        String act = it == null || it.getAction() == null ? "" : it.getAction();
        // Background starts (lockscreen / headset / widget) must fulfil the FGS contract immediately.
        if (ST.hasQueue()) startForeground(NOTIF_ID, notification());
        try {
            switch (act) {
                case ACT_SET_QUEUE: {
                    long[] arr = it == null ? null : it.getLongArrayExtra("ids");
                    if (arr == null || arr.length == 0) {
                        stopAll();
                        break;
                    }
                    int idx = Math.max(0, Math.min(it.getIntExtra("index", 0), arr.length - 1));
                    ST.ids.clear();
                    for (long v : arr) if (v > 0) ST.ids.add(v);
                    if (ST.ids.isEmpty()) {
                        stopAll();
                        break;
                    }
                    idx = Math.min(idx, ST.ids.size() - 1);
                    broken = 0;
                    rebuildOrder();
                    if (ST.shuffle) shuffleFrom(idx); else ST.index = idx;
                    startForeground(NOTIF_ID, notification());
                    playCurrent();
                    break;
                }
                case ACT_PLAY_INDEX:
                    if (it.hasExtra("index")) {
                        ST.index = it.getIntExtra("index", ST.index);
                        startForeground(NOTIF_ID, notification());
                        playCurrent();
                    }
                    break;
                case ACT_PLAY_PAUSE:
                    if (!ST.hasQueue()) { openApp(); break; }
                    playPause();
                    break;
                case ACT_NEXT:
                    next(true);
                    break;
                case ACT_PREV:
                    prev();
                    break;
                case ACT_SEEK_TO:
                    seek(it.getIntExtra("pos", 0));
                    break;
                case ACT_REPEAT:
                    ST.repeat = (ST.repeat + 1) % 3;
                    Prefs.setRepeat(this, ST.repeat);
                    clearPendingNext();
                    if (ST.playing && gaplessOn()) prepareGapless();
                    break;
                case ACT_SHUFFLE:
                    toggleShuffle();
                    break;
                case ACT_ADD_NEXT: {
                    long sid = it.getLongExtra("id", -1);
                    if (sid > 0) {
                        int at = ST.index < 0 ? 0 : ST.index + 1;
                        if (ST.ids.contains(sid)) ST.ids.remove(sid);
                        ST.ids.add(Math.min(at, ST.ids.size()), sid);
                        rebuildOrder();
                        clearPendingNext();
                        if (ST.playing && gaplessOn()) prepareGapless();
                    }
                    break;
                }
                case ACT_REMOVE: {
                    int at = it.getIntExtra("index", -1);
                    if (at >= 0 && at < ST.ids.size()) {
                        ST.ids.remove(at);
                        rebuildOrder();
                        clearPendingNext();
                        if (at < ST.index) ST.index--;
                        else if (at == ST.index) {
                            if (!ST.ids.isEmpty()) { ST.index = Math.min(ST.index, ST.ids.size() - 1); playCurrent(); }
                            else stopAll();
                        } else if (ST.playing && gaplessOn()) prepareGapless();
                    }
                    break;
                }
                case ACT_CLEAR:
                    ST.ids.clear();
                    ST.index = -1;
                    stopAll();
                    break;
                case ACT_STOP:
                    stopAll();
                    stopSelf();
                    return START_NOT_STICKY;
                case ACT_TIMER: {
                    int min = it.getIntExtra("minutes", 0);
                    ST.timerEnd = min > 0 ? System.currentTimeMillis() + min * 60000L : 0;
                    break;
                }
                case ACT_SPEED:
                    applySpeedTo(mp);
                    break;
                case ACT_MEDIA_BUTTON:
                    handleKey(it);
                    break;
                default:
                    if (Widgets.W_PLAY.equals(act)) { if (!ST.hasQueue()) openApp(); else playPause(); }
                    else if (Widgets.W_NEXT.equals(act)) next(true);
                    else if (Widgets.W_PREV.equals(act)) prev();
                    else if (Widgets.W_SHUFFLE.equals(act)) toggleShuffle();
                    else if (Widgets.W_REPEAT.equals(act)) { ST.repeat = (ST.repeat + 1) % 3; Prefs.setRepeat(this, ST.repeat); clearPendingNext(); if (ST.playing && gaplessOn()) prepareGapless(); }
                    else if (Widgets.W_OPEN.equals(act)) {
                        Intent open = new Intent(this, MainActivity.class);
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(open);
                    }
                    break;
            }
        } catch (Exception ignored) {
        }
        pushState();
        pushPlaybackState();
        if (ST.ids.isEmpty() && !ST.playing) stopForeground(true);
        return START_STICKY;
    }

    private void handleKey(Intent it) {
        android.view.KeyEvent k = it.getParcelableExtra("event");
        if (k == null || k.getAction() != android.view.KeyEvent.ACTION_DOWN) return;
        switch (k.getKeyCode()) {
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: playPause(); break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY:
                if (!ST.playing) playPause();
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (ST.playing) playPause();
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_NEXT: next(true); break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS: prev(); break;
            case android.view.KeyEvent.KEYCODE_MEDIA_STOP: pause(true); break;
        }
    }

    /* ---------- playback core ---------- */

    private MediaPlayer newPlayer() {
        MediaPlayer p = new MediaPlayer();
        p.setOnCompletionListener(x -> onTrackEnd());
        p.setOnErrorListener((x, what, extra) -> {
            if (fading) finishCrossfade(); else next(true);
            return true;
        });
        return p;
    }

    private static android.net.Uri uriFor(long id) {
        return android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
    }

    private boolean gaplessOn() { return Prefs.gapless(this) && !Prefs.crossfade(this); }

    private void clearPendingNext() {
        try { if (mp != null) mp.setNextMediaPlayer(null); } catch (Exception ignored) {}
        try { if (pendingNext != null) pendingNext.release(); } catch (Exception ignored) {}
        pendingNext = null;
        pendingNextIndex = -1;
    }

    /** Pre-roll the next track for seamless gapless handover. */
    private void prepareGapless() {
        if (!gaplessOn() || mp == null || ST.ids.isEmpty() || ST.repeat == 2) return;
        if (ST.repeat == 0 && !hasFollowingTrack()) return;   // queue ends here
        try {
            int n = order.indexOf(ST.index);
            n = n < 0 || n + 1 >= order.size() ? 0 : n + 1;
            int idx = order.get(n);
            MediaPlayer p = newPlayer();
            p.setAudioSessionId(mp.getAudioSessionId());
            p.setAudioAttributes(AUD);
            p.setDataSource(this, uriFor(ST.ids.get(idx)));
            p.prepare();
            mp.setNextMediaPlayer(p);
            pendingNext = p;
            pendingNextIndex = idx;
        } catch (Exception e) {
            clearPendingNext();
        }
    }

    private void playCurrent() {
        MusicLibrary.Song s = ST.song();
        if (s == null) { stopAll(); return; }
        cancelCrossfade();
        clearPendingNext();
        try {
            if (mp == null) mp = newPlayer();
            mp.reset();
            mp.setAudioAttributes(AUD);
            mp.setDataSource(this, uriFor(s.id));
            mp.prepare();
            ST.duration = mp.getDuration();
            ST.position = 0;
            EqualizerManager.attach(this, mp.getAudioSessionId());
            requestFocus();
            mp.start();
            applySpeedTo(mp);
            ST.playing = true;
            Store.bump(this, s.id);
            session.setActive(true);
            setMetadata(s);
            startForeground(NOTIF_ID, notification());
            prepareGapless();
        } catch (Exception e) {
            ST.playing = false;
            broken++;
            // a broken/unreadable file must not make the transport feel dead — skip ahead
            if (broken < Math.max(2, ST.ids.size())) next(false);
        }
        if (ST.playing) broken = 0;
        pushState();
        pushPlaybackState();
        Widgets.updateAll(this);
    }

    private void onTrackEnd() {
        if (fading) { finishCrossfade(); return; }
        // gapless handover: the framework already started the pre-rolled player
        if (pendingNext != null && gaplessOn()) {
            boolean autoStarted = false;
            try { autoStarted = pendingNext.isPlaying(); } catch (Exception ignored) {}
            if (autoStarted) {
                MediaPlayer old = mp;
                mp = pendingNext;
                pendingNext = null;
                ST.index = pendingNextIndex;
                pendingNextIndex = -1;
                try { if (old != null) old.release(); } catch (Exception ignored) {}
                ST.duration = mp.getDuration();
                ST.position = 0;
                ST.playing = true;
                EqualizerManager.attach(this, mp.getAudioSessionId());
                applySpeedTo(mp);
                MusicLibrary.Song s = ST.song();
                if (s != null) {
                    Store.bump(this, s.id);
                    session.setActive(true);
                    setMetadata(s);
                }
                startForeground(NOTIF_ID, notification());
                prepareGapless();
                pushState();
                pushPlaybackState();
                Widgets.updateAll(this);
                return;
            }
            clearPendingNext();
        }
        if (ST.repeat == 2) { seek(0); resume(); return; }
        boolean last = !hasFollowingTrack();
        if (ST.repeat == 1 || !last) next(false);
        else {
            ST.playing = false;
            stopForeground(false);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIF_ID, notification());
            pushState();
            pushPlaybackState();
        }
        Widgets.updateAll(this);
    }

    /* ---------- crossfade ---------- */

    private void beginCrossfade() {
        try {
            int n = order.indexOf(ST.index);
            n = n < 0 || n + 1 >= order.size() ? 0 : n + 1;
            int nxt = order.get(n);
            MediaPlayer nx = newPlayer();
            nx.setAudioSessionId(mp.getAudioSessionId());
            nx.setAudioAttributes(AUD);
            nx.setDataSource(this, uriFor(ST.ids.get(nxt)));
            nx.prepare();
            nx.setVolume(0f, 0f);
            nx.start();
            applySpeedTo(nx);
            fadingPlayer = nx;
            fading = true;
            ST.index = nxt;
            ST.duration = nx.getDuration();
            ST.position = 0;
            MusicLibrary.Song s = ST.song();
            if (s != null) {
                Store.bump(this, s.id);
                setMetadata(s);
            }
            startForeground(NOTIF_ID, notification());
            rampVolume(0);
        } catch (Exception e) {
            fading = false;
            try { if (fadingPlayer != null) fadingPlayer.release(); } catch (Exception ignored) {}
            fadingPlayer = null;
        }
    }

    private void rampVolume(int step) {
        if (!fading) return;
        float f = step / (float) XF_STEPS;
        try { if (mp != null) mp.setVolume(1f - f, 1f - f); } catch (Exception ignored) {}
        try { if (fadingPlayer != null) fadingPlayer.setVolume(f, f); } catch (Exception ignored) {}
        if (step >= XF_STEPS) { finishCrossfade(); return; }
        ui.postDelayed(() -> rampVolume(step + 1), XF_MS / XF_STEPS);
    }

    private void finishCrossfade() {
        fading = false;
        try { if (mp != null) mp.release(); } catch (Exception ignored) {}
        mp = fadingPlayer;
        fadingPlayer = null;
        if (mp != null) {
            try { mp.setVolume(1f, 1f); } catch (Exception ignored) {}
            ST.duration = mp.getDuration();
            try { ST.position = mp.getCurrentPosition(); } catch (Exception ignored) {}
            ST.playing = true;
        }
        startForeground(NOTIF_ID, notification());
        pushState();
        pushPlaybackState();
        Widgets.updateAll(this);
        prepareGapless();
    }

    /** User intervened (next/prev/seek/pause) — drop the fade, keep the current track. */
    private void cancelCrossfade() {
        if (!fading) return;
        fading = false;
        try { if (fadingPlayer != null) fadingPlayer.release(); } catch (Exception ignored) {}
        fadingPlayer = null;
        try { if (mp != null) mp.setVolume(1f, 1f); } catch (Exception ignored) {}
    }

    /* ---------- speed ---------- */

    private void applySpeedTo(MediaPlayer p) {
        if (p == null) return;
        try {
            float sp = Prefs.speedPct(this) / 100f;
            if (Math.abs(sp - 1f) < 0.01f) return;
            if (Build.VERSION.SDK_INT >= 23) {
                PlaybackParams pp = new PlaybackParams();
                pp.setSpeed(sp);
                p.setPlaybackParams(pp);
            }
        } catch (Exception ignored) {}
    }

    /* ---------- transport ---------- */

    private void playPause() {
        if (!ST.hasQueue()) return;
        if (ST.playing) pause(true); else resume();
    }

    private void resume() {
        requestFocus();
        // The service may be recreated while the static queue state is still present.
        // In that case there is no prepared MediaPlayer to resume; rebuild it from
        // the current queue item instead of silently ignoring the play command.
        if (mp == null) {
            playCurrent();
            return;
        }
        try {
            if (!mp.isPlaying()) mp.start();
            ST.playing = true;
        } catch (Exception e) {
            playCurrent();
            return;
        }
        pushState();
        pushPlaybackState();
        Widgets.updateAll(this);
        startForeground(NOTIF_ID, notification());
    }

    private void pause(boolean persist) {
        cancelCrossfade();
        try { if (mp != null && mp.isPlaying()) mp.pause(); } catch (Exception ignored) {}
        ST.playing = false;
        if (persist && focusHeld) {
            ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocus(focus);
            focusHeld = false;
        }
        pushState();
        pushPlaybackState();
        Widgets.updateAll(this);
        startForeground(NOTIF_ID, notification());
    }

    private void ensureOrder() {
        if (order.size() != ST.ids.size() || order.isEmpty()) {
            rebuildOrder();
            if (ST.index < 0 || ST.index >= ST.ids.size()) ST.index = 0;
        }
    }

    private void next(boolean user) {
        if (ST.ids.isEmpty()) return;
        cancelCrossfade();
        ensureOrder();
        int n = order.indexOf(ST.index);
        n = n < 0 || n + 1 >= order.size() ? 0 : n + 1;
        ST.index = order.get(n);
        playCurrent();
    }

    private void prev() {
        if (ST.ids.isEmpty()) return;
        cancelCrossfade();
        if (ST.position > 3000) { seek(0); return; }
        ensureOrder();
        int n = order.indexOf(ST.index);
        n = n <= 0 ? order.size() - 1 : n - 1;
        ST.index = order.get(n);
        playCurrent();
    }

    private void seek(int pos) {
        cancelCrossfade();
        try { if (mp != null) { mp.seekTo(pos); ST.position = pos; } } catch (Exception ignored) {}
        pushState();
        pushPlaybackState();
    }

    private void toggleShuffle() {
        ST.shuffle = !ST.shuffle;
        Prefs.setShuffle(this, ST.shuffle);
        rebuildOrder();
        if (ST.shuffle) {
            long cur = ST.songId();
            shuffleFrom(ST.ids.indexOf(cur) < 0 ? 0 : ST.ids.indexOf(cur));
        } else if (ST.songId() >= 0) ST.index = ST.ids.indexOf(ST.songId());
        clearPendingNext();
        if (ST.playing && gaplessOn()) prepareGapless();
        pushState();
    }

    private void shuffleFrom(int startIdx) {
        if (startIdx < 0 || startIdx >= ST.ids.size()) startIdx = 0;
        List<Integer> rest = new ArrayList<>();
        for (int i = 0; i < ST.ids.size(); i++) if (i != startIdx) rest.add(i);
        Collections.shuffle(rest);
        order.clear();
        order.add(startIdx);
        order.addAll(rest);
        ST.index = startIdx;
    }

    private void rebuildOrder() {
        order.clear();
        for (int i = 0; i < ST.ids.size(); i++) order.add(i);
    }

    /** Whether the current item has a successor in the active (possibly shuffled) order. */
    private boolean hasFollowingTrack() {
        int at = order.indexOf(ST.index);
        return at >= 0 && at + 1 < order.size();
    }

    private void requestFocus() {
        if (focusHeld) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        focusHeld = am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void stopAll() {
        cancelCrossfade();
        clearPendingNext();
        pause(true);
        stopForeground(true);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NOTIF_ID);
    }

    /* ---------- notification / session / broadcast ---------- */

    private PendingIntent pi(String action) {
        return PendingIntent.getService(this, action.hashCode(),
                new Intent(this, PlayerService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static PendingIntent widgetPI(Context c, String wAct) {
        return PendingIntent.getService(c, wAct.hashCode(),
                new Intent(c, PlayerService.class).setAction(wAct),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Exception ignored) {}
    }

    private Notification notification() {
        MusicLibrary.Song s = ST.song();
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        b.setSmallIcon(R.drawable.ic_headphones)
                .setContentTitle(s == null ? "Musitra" : s.title)
                .setContentText(s == null ? "" : s.artist)
                .setOngoing(ST.playing)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColor(0xFFF3123F)
                .setContentIntent(PendingIntent.getActivity(this, 3,
                        new Intent(this, NowPlayingActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setDeleteIntent(pi(ACT_STOP))
                .addAction(new Notification.Action.Builder(R.drawable.ic_prev, "Previous", pi(ACT_PREV)).build())
                .addAction(new Notification.Action.Builder(
                        ST.playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        ST.playing ? "Pause" : "Play", pi(ACT_PLAY_PAUSE)).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_next, "Next", pi(ACT_NEXT)).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_close, "Close", pi(ACT_STOP)).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        Bitmap art = s == null ? null : MusicLibrary.artForSong(this, s, 512);
        if (art != null) b.setLargeIcon(art);
        return b.build();
    }

    private void setMetadata(MusicLibrary.Song s) {
        try {
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, ST.duration);
            Bitmap art = MusicLibrary.artForSong(this, s, 768);
            if (art != null) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                  .putBitmap(MediaMetadata.METADATA_KEY_ART, art)
                  .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, art);
            }
            mb.putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, s.title)
              .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, s.artist)
              .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, s.album);
            session.setMetadata(mb.build());
        } catch (Exception ignored) {}
    }

    private void pushPlaybackState() {
        try {
            float rate = Prefs.speedPct(this) / 100f;
            PlaybackState.Builder pb = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SEEK_TO)
                    .setState(ST.playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            ST.position, ST.playing ? rate : 0f);
            session.setPlaybackState(pb.build());
        } catch (Exception ignored) {}
    }

    private void pushState() {
        int at = order.indexOf(ST.index);
        ST.nextIndex = at >= 0 && at + 1 < order.size() ? order.get(at + 1)
                : (ST.repeat == 1 && !order.isEmpty() ? order.get(0) : -1);
        Intent out = new Intent(BCAST_STATE);
        long[] arr = new long[ST.ids.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = ST.ids.get(i);
        out.putExtra("ids", arr);
        out.putExtra("index", ST.index);
        out.putExtra("playing", ST.playing);
        out.putExtra("position", ST.position);
        out.putExtra("duration", ST.duration);
        out.putExtra("repeat", ST.repeat);
        out.putExtra("shuffle", ST.shuffle);
        out.putExtra("timerEnd", ST.timerEnd);
        out.putExtra("session", EqualizerManager.currentSession());
        sendBroadcast(out);
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(noisy);
        try { if (session != null) { session.release(); session = null; } } catch (Exception ignored) {}
        try { if (mp != null) { mp.release(); mp = null; } } catch (Exception ignored) {}
        try { if (fadingPlayer != null) { fadingPlayer.release(); fadingPlayer = null; } } catch (Exception ignored) {}
        try { if (pendingNext != null) { pendingNext.release(); pendingNext = null; } } catch (Exception ignored) {}
        EqualizerManager.release();
        ui.removeCallbacks(ticker);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
