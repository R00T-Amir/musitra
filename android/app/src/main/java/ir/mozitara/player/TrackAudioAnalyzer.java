package ir.mozitara.player;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Decodes the playing file to PCM for visual analysis. It never opens a microphone,
 * creates an AudioRecord, or routes audio to an output device.
 */
final class TrackAudioAnalyzer {
    private static final int FFT_SIZE = 1024;
    private static final int BAND_COUNT = NowPlayingStageView.BANDS;
    private static final long FRAME_STEP_US = (long) (FFT_SIZE * 1_000_000L / 44_100L);

    private volatile long[] timesMs = new long[0];
    private volatile float[][] frames = new float[0][];
    private volatile boolean ready;
    private volatile boolean running;
    private Thread worker;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    synchronized void start(Context context, Uri uri) {
        stop();
        cancelled.set(false);
        ready = false;
        running = true;
        timesMs = new long[0];
        frames = new float[0][];
        Context app = context.getApplicationContext();
        worker = new Thread(() -> decode(app, uri), "Musitra-Track-Analyzer");
        worker.start();
    }

    synchronized void stop() {
        cancelled.set(true);
        running = false;
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        ready = false;
        timesMs = new long[0];
        frames = new float[0][];
    }

    boolean isReady() { return ready; }

    float[] bandsAt(int positionMs) {
        long[] ts = timesMs;
        float[][] data = frames;
        if (!ready || ts.length == 0) return null;
        long target = Math.max(0, positionMs);
        int lo = 0, hi = ts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (ts[mid] <= target) lo = mid; else hi = mid - 1;
        }
        return data[lo];
    }

    private void decode(Context context, Uri uri) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        List<Long> timeList = new ArrayList<>();
        List<float[]> frameList = new ArrayList<>();
        try {
            extractor.setDataSource(context, uri, null);
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = candidate;
                    break;
                }
            }
            if (track < 0 || format == null || cancelled.get()) return;
            extractor.selectTrack(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false, outputDone = false;
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            int pcmEncoding = 2; // AudioFormat.ENCODING_PCM_16BIT
            float[] window = new float[FFT_SIZE];
            int windowFill = 0;
            long windowStartUs = 0;

            while (!outputDone && !cancelled.get()) {
                if (!inputDone) {
                    int inputIndex = codec.dequeueInputBuffer(10_000);
                    if (inputIndex >= 0) {
                        ByteBuffer input = codec.getInputBuffer(inputIndex);
                        if (input == null) continue;
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size,
                                    extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }

                int outputIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat out = codec.getOutputFormat();
                    if (out.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                        sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (out.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (out.containsKey("pcm-encoding")) pcmEncoding = out.getInteger("pcm-encoding");
                } else if (outputIndex >= 0) {
                    ByteBuffer output = codec.getOutputBuffer(outputIndex);
                    if (output != null && info.size > 0) {
                        output.position(info.offset);
                        output.limit(info.offset + info.size);
                        output.order(ByteOrder.LITTLE_ENDIAN);
                        int bytesPerSample = pcmEncoding == 4 ? 4 : 2;
                        int frameBytes = Math.max(1, channels) * bytesPerSample;
                        int sampleFrames = info.size / frameBytes;
                        for (int f = 0; f < sampleFrames && !cancelled.get(); f++) {
                            float mono = 0f;
                            for (int ch = 0; ch < channels; ch++) {
                                float sample;
                                if (pcmEncoding == 4) sample = output.getFloat();
                                else sample = output.getShort() / 32768f;
                                mono += sample;
                            }
                            mono /= Math.max(1, channels);
                            if (windowFill == 0) {
                                windowStartUs = info.presentationTimeUs
                                        + (long) (f * 1_000_000L / Math.max(1, sampleRate));
                            }
                            window[windowFill++] = mono;
                            if (windowFill == FFT_SIZE) {
                                timeList.add(windowStartUs / 1000L);
                                frameList.add(analyze(window, sampleRate));
                                windowFill = 0;

                                // Publish the first frame immediately, then refresh small
                                // snapshots while decoding. The UI can follow playback
                                // without waiting for the entire track to be analyzed.
                                if (frameList.size() == 1 || frameList.size() % 8 == 0) {
                                    publishSnapshot(timeList, frameList);
                                }
                            }
                        }
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(outputIndex, false);
                }
            }
            if (!cancelled.get() && !frameList.isEmpty()) {
                publishSnapshot(timeList, frameList);
            }
        } catch (Exception ignored) {
            // Unsupported or unreadable tracks simply leave the light response inactive.
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Exception ignored) {}
            try { extractor.release(); } catch (Exception ignored) {}
            running = false;
        }
    }

    private void publishSnapshot(List<Long> timeList, List<float[]> frameList) {
        if (cancelled.get() || frameList.isEmpty()) return;
        int count = frameList.size();
        long[] publishedTimes = new long[count];
        float[][] publishedFrames = new float[count][];
        for (int i = 0; i < count; i++) {
            publishedTimes[i] = timeList.get(i);
            publishedFrames[i] = frameList.get(i);
        }
        // Publish data arrays before the flag so readers never observe partial state.
        timesMs = publishedTimes;
        frames = publishedFrames;
        ready = true;
    }

    private static float[] analyze(float[] samples, int sampleRate) {
        double[] re = new double[FFT_SIZE];
        double[] im = new double[FFT_SIZE];
        for (int i = 0; i < FFT_SIZE; i++) {
            double hann = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1));
            re[i] = samples[i] * hann;
        }
        fft(re, im);
        float[] out = new float[BAND_COUNT];
        double nyquist = sampleRate * 0.5;
        double minHz = 35.0;
        double maxHz = Math.min(16000.0, nyquist);
        for (int band = 0; band < BAND_COUNT; band++) {
            double low = minHz * Math.pow(maxHz / minHz, band / (double) BAND_COUNT);
            double high = minHz * Math.pow(maxHz / minHz, (band + 1) / (double) BAND_COUNT);
            int first = Math.max(1, (int) Math.floor(low * FFT_SIZE / sampleRate));
            int last = Math.min(FFT_SIZE / 2, Math.max(first, (int) Math.ceil(high * FFT_SIZE / sampleRate)));
            double power = 0;
            int count = 0;
            for (int k = first; k <= last; k++) {
                double magnitude = Math.hypot(re[k], im[k]) / FFT_SIZE;
                power += magnitude * magnitude;
                count++;
            }
            double rms = Math.sqrt(power / Math.max(1, count));
            out[band] = (float) Math.max(0, Math.min(1, Math.pow(rms * 34.0, 0.68)));
        }
        return out;
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >>> 1;
            for (; (j & bit) != 0; bit >>>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = re[i]; re[i] = re[j]; re[j] = tr;
                double ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2.0 * Math.PI / len;
            double wr0 = Math.cos(angle), wi0 = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double wr = 1, wi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j, v = u + len / 2;
                    double vr = re[v] * wr - im[v] * wi;
                    double vi = re[v] * wi + im[v] * wr;
                    re[v] = re[u] - vr; im[v] = im[u] - vi;
                    re[u] += vr; im[u] += vi;
                    double nextWr = wr * wr0 - wi * wi0;
                    wi = wr * wi0 + wi * wr0;
                    wr = nextWr;
                }
            }
        }
    }
}
