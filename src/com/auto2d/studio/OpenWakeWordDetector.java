package com.auto2d.studio;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;

/**
 * Native ONNX openWakeWord detector ("Hey Jarvis") ported directly from
 * dscripka/openWakeWord (v0.5.1 ONNX models: melspectrogram -> embedding_model -> hey_jarvis_v0.1).
 */
public class OpenWakeWordDetector {

    public static final int SAMPLE_RATE = 16000;
    public static final int CHUNK_SAMPLES = 1280; // 80ms @ 16kHz
    private static final int MEL_CONTEXT_OVERLAP = 480; // 160 * 3
    private static final int MEL_BINS = 32;
    private static final int MEL_WINDOW = 76;
    private static final int MEL_BUFFER_MAX = 970; // 10 * 97 frames
    private static final int EMBED_DIM = 96;
    private static final int FEATURE_WINDOW = 16;
    private static final int FEATURE_BUFFER_MAX = 120;
    private static final float WAKE_THRESHOLD = 0.45f;
    private static final long COOLDOWN_MS = 2200L;

    private OrtEnvironment env;
    private OrtSession melSession;
    private OrtSession embSession;
    private OrtSession jarvisSession;
    private String melInputName;
    private String embInputName;
    private String jarvisInputName;

    private volatile boolean available = false;
    private volatile boolean closed = false;
    private long lastTriggerAtMs = 0L;

    private final float[] rawRing = new float[SAMPLE_RATE * 2 + 4096];
    private int rawLen = 0;

    private final float[][] melBuffer = new float[MEL_BUFFER_MAX][MEL_BINS];
    private int melLen = 0;

    private final float[][] featureBuffer = new float[FEATURE_BUFFER_MAX][EMBED_DIM];
    private int featLen = 0;

    public OpenWakeWordDetector(Context context) {
        if (context == null) return;
        try {
            if (!supportsArm64()) {
                available = false;
                return;
            }
            AssetManager am = context.getApplicationContext().getAssets();
            byte[] melBytes = readAsset(am, "wakeword/melspectrogram.onnx");
            byte[] embBytes = readAsset(am, "wakeword/embedding_model.onnx");
            byte[] jarvisBytes = readAsset(am, "wakeword/hey_jarvis_v0.1.onnx");

            env = OrtEnvironment.getEnvironment();
            OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
            opts.setIntraOpNumThreads(1);
            opts.setInterOpNumThreads(1);

            melSession = env.createSession(melBytes, opts);
            embSession = env.createSession(embBytes, opts);
            jarvisSession = env.createSession(jarvisBytes, opts);
            opts.close();

            melInputName = melSession.getInputNames().iterator().next();
            embInputName = embSession.getInputNames().iterator().next();
            jarvisInputName = jarvisSession.getInputNames().iterator().next();

            resetAndWarmup();
            available = true;
        } catch (Throwable ignored) {
            available = false;
            release();
        }
    }

    private static boolean supportsArm64() {
        for (String abi : Build.SUPPORTED_ABIS) {
            if ("arm64-v8a".equalsIgnoreCase(abi)) return true;
        }
        return false;
    }

    public boolean isAvailable() {
        return available && !closed;
    }

    /**
     * Feeds 1280-sample PCM16 chunk (or arbitrary short count) and returns max trigger confidence [0..1].
     * Returns >= WAKE_THRESHOLD only when triggered cleanly after cooldown.
     */
    public synchronized float processPcmChunk(short[] pcm16, int count) {
        if (!available || closed || pcm16 == null || count <= 0) return 0f;
        try {
            if (rawLen + count > rawRing.length) {
                int keep = Math.min(rawLen, SAMPLE_RATE);
                if (keep > 0) {
                    System.arraycopy(rawRing, rawLen - keep, rawRing, 0, keep);
                }
                rawLen = keep;
            }
            for (int i = 0; i < count; i++) {
                // dscripka/openWakeWord expects raw int16 values cast to float32 ([-32768..32767])
                rawRing[rawLen++] = (float) pcm16[i];
            }
            if (rawLen < CHUNK_SAMPLES + MEL_CONTEXT_OVERLAP) {
                return 0f;
            }

            float[][] newMel = computeMelSpectrogram(rawRing, rawLen - (CHUNK_SAMPLES + MEL_CONTEXT_OVERLAP), CHUNK_SAMPLES + MEL_CONTEXT_OVERLAP);
            if (newMel != null) {
                for (float[] frame : newMel) {
                    appendMelFrame(frame);
                }
            }

            // Compute latest speech embedding window [1, 76, 32, 1]
            if (melLen >= MEL_WINDOW) {
                float[] emb = computeEmbeddingAt(melLen - MEL_WINDOW);
                if (emb != null) {
                    appendFeatureFrame(emb);
                }
            }

            if (featLen < FEATURE_WINDOW) return 0f;

            float score = predictHeyJarvis();
            long now = System.currentTimeMillis();
            if (score >= WAKE_THRESHOLD && (now - lastTriggerAtMs) >= COOLDOWN_MS) {
                lastTriggerAtMs = now;
                return score;
            }
            return score >= WAKE_THRESHOLD ? 0f : score;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    public synchronized void resetPostTrigger() {
        long now = System.currentTimeMillis();
        lastTriggerAtMs = now;
        Arrays.fill(featureBuffer[Math.max(0, featLen - 1)], 0f);
    }

    private void resetAndWarmup() throws Exception {
        rawLen = 0;
        melLen = MEL_WINDOW;
        for (int i = 0; i < MEL_WINDOW; i++) {
            Arrays.fill(melBuffer[i], 1.0f);
        }
        featLen = 0;

        // Warm up embedding history with quiet random PCM matching openwakeword utils.py
        Random rnd = new Random(42L);
        float[] warm = new float[SAMPLE_RATE * 2];
        for (int i = 0; i < warm.length; i++) {
            warm[i] = (rnd.nextInt(2000) - 1000);
        }
        float[][] mels = computeMelSpectrogram(warm, 0, warm.length);
        if (mels != null) {
            for (float[] f : mels) appendMelFrame(f);
            for (int start = Math.max(0, melLen - MEL_WINDOW - 8 * 16); start + MEL_WINDOW <= melLen; start += 8) {
                float[] emb = computeEmbeddingAt(start);
                if (emb != null) appendFeatureFrame(emb);
            }
        }
    }

    private void appendMelFrame(float[] frame) {
        if (frame == null || frame.length < MEL_BINS) return;
        if (melLen >= MEL_BUFFER_MAX) {
            int keep = MEL_BUFFER_MAX - 100;
            for (int i = 0; i < keep; i++) {
                System.arraycopy(melBuffer[melLen - keep + i], 0, melBuffer[i], 0, MEL_BINS);
            }
            melLen = keep;
        }
        System.arraycopy(frame, 0, melBuffer[melLen], 0, MEL_BINS);
        melLen++;
    }

    private void appendFeatureFrame(float[] emb) {
        if (emb == null || emb.length < EMBED_DIM) return;
        if (featLen >= FEATURE_BUFFER_MAX) {
            int keep = FEATURE_BUFFER_MAX - 24;
            for (int i = 0; i < keep; i++) {
                System.arraycopy(featureBuffer[featLen - keep + i], 0, featureBuffer[i], 0, EMBED_DIM);
            }
            featLen = keep;
        }
        System.arraycopy(emb, 0, featureBuffer[featLen], 0, EMBED_DIM);
        featLen++;
    }

    private float[][] computeMelSpectrogram(float[] src, int offset, int length) throws Exception {
        FloatBuffer fb = FloatBuffer.wrap(src, offset, length).slice();
        OnnxTensor inTensor = null;
        OrtSession.Result res = null;
        try {
            inTensor = OnnxTensor.createTensor(env, fb, new long[]{1L, length});
            res = melSession.run(Collections.singletonMap(melInputName, inTensor));
            OnnxTensor outTensor = (OnnxTensor) res.get(0);
            FloatBuffer outBuf = outTensor.getFloatBuffer();
            int total = outBuf.remaining();
            int frames = total / MEL_BINS;
            if (frames <= 0) return null;
            float[][] out = new float[frames][MEL_BINS];
            for (int f = 0; f < frames; f++) {
                for (int b = 0; b < MEL_BINS; b++) {
                    out[f][b] = outBuf.get() / 10.0f + 2.0f;
                }
            }
            return out;
        } finally {
            if (res != null) try { res.close(); } catch (Exception ignored) {}
            if (inTensor != null) try { inTensor.close(); } catch (Exception ignored) {}
        }
    }

    private float[] computeEmbeddingAt(int melStart) throws Exception {
        float[] flat = new float[MEL_WINDOW * MEL_BINS];
        int p = 0;
        for (int i = 0; i < MEL_WINDOW; i++) {
            System.arraycopy(melBuffer[melStart + i], 0, flat, p, MEL_BINS);
            p += MEL_BINS;
        }
        OnnxTensor inTensor = null;
        OrtSession.Result res = null;
        try {
            inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), new long[]{1L, MEL_WINDOW, MEL_BINS, 1L});
            res = embSession.run(Collections.singletonMap(embInputName, inTensor));
            OnnxTensor outTensor = (OnnxTensor) res.get(0);
            FloatBuffer outBuf = outTensor.getFloatBuffer();
            if (outBuf.remaining() < EMBED_DIM) return null;
            float[] emb = new float[EMBED_DIM];
            outBuf.get(emb, 0, EMBED_DIM);
            return emb;
        } finally {
            if (res != null) try { res.close(); } catch (Exception ignored) {}
            if (inTensor != null) try { inTensor.close(); } catch (Exception ignored) {}
        }
    }

    private float predictHeyJarvis() throws Exception {
        float[] flat = new float[FEATURE_WINDOW * EMBED_DIM];
        int start = featLen - FEATURE_WINDOW;
        int p = 0;
        for (int i = 0; i < FEATURE_WINDOW; i++) {
            System.arraycopy(featureBuffer[start + i], 0, flat, p, EMBED_DIM);
            p += EMBED_DIM;
        }
        OnnxTensor inTensor = null;
        OrtSession.Result res = null;
        try {
            inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), new long[]{1L, FEATURE_WINDOW, EMBED_DIM});
            res = jarvisSession.run(Collections.singletonMap(jarvisInputName, inTensor));
            OnnxTensor outTensor = (OnnxTensor) res.get(0);
            FloatBuffer outBuf = outTensor.getFloatBuffer();
            return outBuf.remaining() > 0 ? outBuf.get(0) : 0f;
        } finally {
            if (res != null) try { res.close(); } catch (Exception ignored) {}
            if (inTensor != null) try { inTensor.close(); } catch (Exception ignored) {}
        }
    }

    private static byte[] readAsset(AssetManager am, String assetPath) throws Exception {
        try (InputStream is = am.open(assetPath);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    public synchronized void release() {
        closed = true;
        available = false;
        if (melSession != null) try { melSession.close(); } catch (Exception ignored) {}
        if (embSession != null) try { embSession.close(); } catch (Exception ignored) {}
        if (jarvisSession != null) try { jarvisSession.close(); } catch (Exception ignored) {}
        melSession = null;
        embSession = null;
        jarvisSession = null;
    }
}
