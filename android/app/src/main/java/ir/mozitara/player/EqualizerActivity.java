package ir.mozitara.player;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Professional equalizer: 5+ bands, bass, virtualizer, audio boost, live waveform. */
public class EqualizerActivity extends Activity {

    private static final int REQ_MIC = 21;

    private Switch eqSwitch;
    private Spinner eqPreset;
    private LinearLayout eqBands;
    private SeekBar eqBass, eqVirt, eqBoost;
    private VisualizerView eqVisual;
    private TextView boostLabel;
    private BroadcastReceiver rx;
    private int attachedSession = -1;
    private boolean building;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Prefs.styleRes(this));
        super.onCreate(b);
        setContentView(R.layout.activity_equalizer);

        eqSwitch = findViewById(R.id.eqSwitch);
        eqPreset = findViewById(R.id.eqPreset);
        eqBands = findViewById(R.id.eqBands);
        eqBass = findViewById(R.id.eqBass);
        eqVirt = findViewById(R.id.eqVirt);
        eqBoost = findViewById(R.id.eqBoost);
        eqVisual = findViewById(R.id.eqVisual);
        boostLabel = findViewById(R.id.eqBoostLabel);

        eqVisual.setColor(color(R.attr.mzPrimary));

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        eqSwitch.setOnCheckedChangeListener((s, on) -> {
            EqualizerManager.setEnabled(this, on);
            buildAll();
        });

        eqPreset.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (building) return;
                EqualizerManager.applyPreset(EqualizerActivity.this, pos);
                buildBands();
            }
            public void onNothingSelected(AdapterView<?> p) {}
        });

        eqBass.setMax(1000);
        eqBass.setOnSeekBarChangeListener(simple(p -> EqualizerManager.setBass(this, p), () -> {}));
        eqVirt.setMax(1000);
        eqVirt.setOnSeekBarChangeListener(simple(p -> EqualizerManager.setVirt(this, p), () -> {}));
        eqBoost.setMax(600);
        eqBoost.setOnSeekBarChangeListener(simple(p -> {
            EqualizerManager.setBoost(this, p * 10);
            boostLabel.setText(getString(R.string.audio_boost) + "  —  +" + (p / 10f) + " dB");
        }, () -> {}));

        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int session = i.getIntExtra("session", -1);
                if (session != attachedSession) buildAll();
            }
        };

        buildAll();
    }

    private interface OnChange { void run(int v); }

    private SeekBar.OnSeekBarChangeListener simple(final OnChange onChange, final Runnable onStop) {
        return new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) { if (fromUser) onChange.run(p); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { onStop.run(); }
        };
    }

    private int color(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private void buildAll() {
        building = true;
        eqSwitch.setChecked(EqualizerManager.enabled());
        List<String> presets = EqualizerManager.presetNames();
        ArrayAdapter<String> sp = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, presets);
        sp.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        eqPreset.setAdapter(sp);
        eqPreset.setSelection(Math.min(EqualizerManager.presetIndex(), presets.size() - 1));
        eqBass.setProgress(EqualizerManager.bass());
        eqVirt.setProgress(EqualizerManager.virt());
        eqBoost.setProgress(EqualizerManager.boost() / 10);
        boostLabel.setText(getString(R.string.audio_boost) + "  —  +" + (EqualizerManager.boost() / 1000f) + " dB");
        buildBands();
        building = false;
    }

    private void buildBands() {
        eqBands.removeAllViews();
        int n = EqualizerManager.bandCount();
        int min = EqualizerManager.bandMinMilli();
        int max = EqualizerManager.bandMaxMilli();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            TextView lbl = new TextView(this);
            lbl.setTextSize(12);
            lbl.setTextColor(color(R.attr.mzTextSub));
            lbl.setText(EqualizerManager.bandLabel(i) + "   " + EqualizerManager.bandLevel(i) + " mB");
            lbl.setPadding(0, Util.dp(this, 10), 0, 0);
            eqBands.addView(lbl);
            SeekBar sb = new SeekBar(this);
            sb.setMax(max - min);
            sb.setProgress(EqualizerManager.bandLevel(i) - min);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    if (!fromUser) return;
                    int level = p + min;
                    EqualizerManager.setBand(EqualizerActivity.this, idx, level);
                    lbl.setText(EqualizerManager.bandLabel(idx) + "   " + level + " mB");
                }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) {}
            });
            eqBands.addView(sb);
        }
        if (n == 0) {
            TextView t = new TextView(this);
            t.setText("Start playing a song to activate the equalizer");
            t.setTextColor(color(R.attr.mzTextSub));
            t.setPadding(0, Util.dp(this, 14), 0, 0);
            eqBands.addView(t);
        }
    }

    /* ---- visualizer ---- */

    private void startVisual() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        attachedSession = EqualizerManager.currentSession();
        eqVisual.setPlaying(true);
        EqualizerManager.startVisualizer(new Visualizer.OnDataCaptureListener() {
            public void onWaveFormDataCapture(Visualizer v, byte[] w, int r) {}
            public void onFftDataCapture(Visualizer v, byte[] f, int r) { eqVisual.setSpectrum(f); }
        }, Visualizer.getMaxCaptureRate() / 2);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_MIC && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startVisual();
        else Toast.makeText(this, "Visualizer disabled without microphone permission", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.registerLocal(this, rx, new IntentFilter(PlayerService.BCAST_STATE));
        startVisual();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(rx);
        EqualizerManager.stopVisualizer();
        attachedSession = -1;
    }
}
