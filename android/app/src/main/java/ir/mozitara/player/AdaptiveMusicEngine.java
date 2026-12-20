package ir.mozitara.player;

/**
 * Lightweight, frame-rate independent music analysis for adaptive visual effects.
 *
 * The engine consumes Android Visualizer FFT snapshots only. It never controls playback,
 * changes audio, or owns any UI objects.
 */
final class AdaptiveMusicEngine {
    static final class State {
        float bass;
        float mids;
        float treble;
        float energy;
        float beatPulse;
        float bassImpact;
        float bpm;
        float bpmConfidence;
        float glowIntensity;
        float particleIntensity;
        float motionIntensity;
        float visualizerGain;
        boolean hasSignal;
    }

    private static final int BANDS = NowPlayingStageView.BANDS;
    private static final int INTERVALS = 8;
    private final float[] bands = new float[BANDS];
    private final float[] previous = new float[BANDS];
    private final long[] beatIntervals = new long[INTERVALS];
    private final State state = new State();

    private boolean hasPrevious;
    private int intervalCount;
    private int intervalCursor;
    private long lastBeatMs;
    private long lastFrameMs;
    private float fluxAverage;
    private float rawBass;
    private float rawMids;
    private float rawTreble;
    private float rawEnergy;
    private float rawBeatPulse;
    private float bassFloor;
    private float rawBassImpact;
    private float estimatedBpm = 120f;
    private float bpmConfidence;

    synchronized void onFft(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        VisualizerView.fftToBands(fft, bands);

        float bass = average(bands, 0, 5);
        float mids = average(bands, 5, 18);
        float treble = average(bands, 18, BANDS);
        float square = 0f;
        float flux = 0f;
        for (int i = 0; i < BANDS; i++) {
            float value = bands[i];
            square += value * value;
            if (hasPrevious && value > previous[i]) flux += value - previous[i];
            previous[i] = value;
        }
        rawBass = bass;
        // Track the local bass floor slowly, then isolate sudden low-frequency rises.
        // This keeps sustained bass from pinning the glow while preserving kick attacks.
        if (bassFloor == 0f) bassFloor = bass;
        float bassRise = Math.max(0f, bass - bassFloor);
        bassFloor += (bass - bassFloor) * 0.035f;
        rawBassImpact = clamp((bassRise - 0.018f) * 5.2f);
        rawMids = mids;
        rawTreble = treble;
        rawEnergy = clamp((float) Math.sqrt(square / BANDS) * 1.65f);
        flux /= BANDS;
        lastFrameMs = android.os.SystemClock.elapsedRealtime();

        // Adaptive onset threshold: a slow local average rejects steady-state noise.
        fluxAverage += (flux - fluxAverage) * 0.075f;
        float threshold = Math.max(0.018f, fluxAverage * 1.75f + 0.006f);
        if (hasPrevious && flux > threshold && lastFrameMs - lastBeatMs > 240L) {
            detectBeat(lastFrameMs, clamp((flux - threshold) * 5.5f + 0.28f));
        }
        hasPrevious = true;
    }

    synchronized State update(float dt, boolean playing) {
        dt = Math.max(0.001f, Math.min(0.05f, dt));
        long now = android.os.SystemClock.elapsedRealtime();
        state.hasSignal = playing && lastFrameMs > 0L && now - lastFrameMs < 650L;

        float bassTarget = state.hasSignal ? rawBass : 0.12f;
        float midsTarget = state.hasSignal ? rawMids : 0.12f;
        float trebleTarget = state.hasSignal ? rawTreble : 0.12f;
        float energyTarget = state.hasSignal ? rawEnergy : (playing ? 0.20f : 0.10f);
        float smoothing = 1f - (float) Math.exp(-dt * 5.5f);

        state.bass += (bassTarget - state.bass) * smoothing;
        state.mids += (midsTarget - state.mids) * smoothing;
        state.treble += (trebleTarget - state.treble) * smoothing;
        state.energy += (energyTarget - state.energy) * smoothing;
        rawBeatPulse *= (float) Math.exp(-dt * 5.2f);
        state.beatPulse += (rawBeatPulse - state.beatPulse) * Math.min(1f, dt * 18f);
        rawBassImpact *= (float) Math.exp(-dt * 7.0f);
        float bassAttackRate = rawBassImpact > state.bassImpact ? 1f - (float) Math.exp(-dt * 30f)
                : 1f - (float) Math.exp(-dt * 8f);
        state.bassImpact += (rawBassImpact - state.bassImpact) * bassAttackRate;

        state.bpm = estimatedBpm;
        state.bpmConfidence = bpmConfidence;
        state.glowIntensity = clamp(0.18f + state.bass * 0.34f
                + state.energy * 0.16f + state.beatPulse * 0.12f
                + state.bassImpact * 0.48f);
        state.particleIntensity = clamp(0.10f + state.treble * 0.42f
                + state.energy * 0.34f + state.beatPulse * 0.14f);
        state.motionIntensity = clamp(0.14f + state.energy * 0.42f + state.mids * 0.06f
                + state.beatPulse * 0.30f + (state.bpmConfidence * 0.08f));
        state.visualizerGain = 0.92f + state.bass * 0.12f
                + state.treble * 0.08f + state.beatPulse * 0.08f
                + state.bassImpact * 0.10f;
        return state;
    }

    private void detectBeat(long now, float strength) {
        rawBeatPulse = Math.max(rawBeatPulse, clamp(strength));
        if (lastBeatMs > 0L) {
            long interval = now - lastBeatMs;
            if (interval >= 300L && interval <= 1500L) {
                beatIntervals[intervalCursor] = interval;
                intervalCursor = (intervalCursor + 1) % INTERVALS;
                intervalCount = Math.min(INTERVALS, intervalCount + 1);
                updateTempo();
            }
        }
        lastBeatMs = now;
    }

    private void updateTempo() {
        if (intervalCount < 2) {
            bpmConfidence = 0.12f;
            return;
        }
        long[] sorted = new long[intervalCount];
        for (int i = 0; i < intervalCount; i++) sorted[i] = beatIntervals[i];
        for (int i = 1; i < sorted.length; i++) {
            long value = sorted[i];
            int j = i - 1;
            while (j >= 0 && sorted[j] > value) {
                sorted[j + 1] = sorted[j];
                j--;
            }
            sorted[j + 1] = value;
        }
        long median = sorted[sorted.length / 2];
        float candidate = 60000f / median;
        if (candidate < 70f) candidate *= 2f;
        if (candidate > 170f) candidate *= 0.5f;
        estimatedBpm += (candidate - estimatedBpm) * 0.28f;

        float deviation = 0f;
        for (long value : sorted) deviation += Math.abs(value - median);
        deviation /= sorted.length;
        bpmConfidence = clamp((intervalCount / 5f) * (1f - deviation / Math.max(1f, median)));
    }

    private static float average(float[] values, int start, int end) {
        float sum = 0f;
        for (int i = start; i < end; i++) sum += values[i];
        return sum / Math.max(1, end - start);
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
