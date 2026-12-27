package com.auto2d.studio;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Real-time Bidirectional Audio Streaming Client for Gemini Live API.
 * - Opens ONE silent AudioRecord (16kHz PCM) with Hardware AcousticEchoCanceler + NoiseSuppressor (zero Android STT chimes).
 * - Streams 24kHz native HD PCM audio directly through AudioTrack with instant barge-in interruption flush.
 * - Executes live device/studio tools asynchronously and returns toolResponse frames mid-conversation.
 */
public class GeminiLiveClient {

    public interface Listener {
        void onSessionReady(String activeModel, String voiceName);
        void onStatusChanged(String status);
        void onTranscription(boolean isUser, String text, boolean isInterim, boolean isFinalTurn);
        void onAudioLevels(float inputLevel, float outputLevel);
        void onToolExecuting(String toolName);
        void onFallbackOrError(String reason, boolean fatal);
        void onClosed(String reason);
        default void onKeyFailed(String failedKey, String reason, boolean isAuthError) {}
        default void onKeyAutoSwitched(String newKey, int keyIndex, int totalKeys, String reason) {}
    }

    public interface ToolExecutor {
        JSONObject executeTool(String name, JSONObject args);
    }

    private static final int INPUT_SAMPLE_RATE = 16000;
    private static final int OUTPUT_SAMPLE_RATE = 24000;
    private static final String WS_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=";

    private final Context context;
    private final List<String> keyCandidates = new ArrayList<>();
    private final String voiceName;
    private final String systemPrompt;
    private final List<String> modelCandidates = new ArrayList<>();
    private final Listener listener;
    private final ToolExecutor toolExecutor;

    private final ExecutorService toolPool = Executors.newCachedThreadPool();
    private final Handler liveHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean active = new AtomicBoolean(false);
    private volatile boolean setupComplete = false;
    private volatile boolean disableThinkingUnsupported = false;
    private volatile boolean disableSessionCompressionUnsupported = false;
    private volatile boolean disableRealtimeVadCfgUnsupported = false;
    private volatile String sessionResumptionHandle = "";
    private volatile boolean hasGreetedThisSession = false;
    private volatile int liveReconnectStreak = 0;
    private volatile long connectAttemptSeq = 0L;
    private volatile boolean muted = false;
    private volatile int modelIdx = 0;
    private volatile int keyIdx = 0;
    private volatile long lastVideoFrameSentAtMs = 0L;

    private JarvisBridgeClient wsClient;
    private AudioRecord audioRecord;
    private AcousticEchoCanceler aec;
    private AutomaticGainControl agc;
    private NoiseSuppressor noiseSuppressor;
    private Thread micThread;

    private AudioTrack audioTrack;
    private final Object trackLock = new Object();
    private final LinkedBlockingQueue<byte[]> audioQueue = new LinkedBlockingQueue<>();
    private Thread playThread;

    private volatile float lastInLevel = 0f;
    private volatile float lastOutLevel = 0f;
    private volatile long lastOutAudioMs = 0L;
    private long lastLevelEmitMs = 0L;
    private final boolean forPhoneCall;

    public GeminiLiveClient(
            Context context,
            String apiKey,
            String preferredModel,
            String voiceName,
            String systemPrompt,
            Listener listener,
            ToolExecutor toolExecutor) {
        this(context, apiKey, preferredModel, voiceName, systemPrompt, false, listener, toolExecutor);
    }

    public GeminiLiveClient(
            Context context,
            String apiKey,
            String preferredModel,
            String voiceName,
            String systemPrompt,
            boolean forPhoneCall,
            Listener listener,
            ToolExecutor toolExecutor) {
        this(context, Collections.singletonList(apiKey == null ? "" : apiKey.trim()),
                preferredModel, voiceName, systemPrompt, forPhoneCall, listener, toolExecutor);
    }

    public GeminiLiveClient(
            Context context,
            List<String> apiKeys,
            String preferredModel,
            String voiceName,
            String systemPrompt,
            boolean forPhoneCall,
            Listener listener,
            ToolExecutor toolExecutor) {
        this.context = context.getApplicationContext();
        if (apiKeys != null) {
            for (String k : apiKeys) {
                String t = k == null ? "" : k.trim();
                if (!t.isEmpty() && !keyCandidates.contains(t)) {
                    keyCandidates.add(t);
                }
            }
        }
        this.voiceName = (voiceName == null || voiceName.trim().isEmpty()) ? "Puck" : voiceName.trim();
        this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
        this.forPhoneCall = forPhoneCall;
        this.listener = listener;
        this.toolExecutor = toolExecutor;

        String primary = (preferredModel == null || preferredModel.trim().isEmpty())
                ? "gemini-2.5-flash-native-audio-preview-12-2025" : preferredModel.trim();
        for (String m : Arrays.asList(
                primary,
                "gemini-2.5-flash-native-audio-preview-12-2025",
                "gemini-2.0-flash-live-001",
                "gemini-2.5-flash-preview-native-audio-dialog")) {
            if (m != null && !m.isEmpty() && !modelCandidates.contains(m)) {
                modelCandidates.add(m);
            }
        }
    }

    public boolean isRunning() {
        return active.get();
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean m) {
        this.muted = m;
        if (m) {
            lastInLevel = 0f;
            sendAudioStreamEnd();
            emitLevelsForce();
        }
        listener.onStatusChanged(m ? "माइक म्यूट है (Muted)" : "Live HD सुन रहा हूँ...");
    }

    private String currentApiKey() {
        return (keyIdx >= 0 && keyIdx < keyCandidates.size()) ? keyCandidates.get(keyIdx) : "";
    }

    public boolean isAudioBusy() {
        return !audioQueue.isEmpty() || (System.currentTimeMillis() - lastOutAudioMs) < 1200L;
    }

    public void start() {
        if (active.getAndSet(true)) return;
        if (keyCandidates.isEmpty()) {
            active.set(false);
            listener.onFallbackOrError("Gemini API key missing", true);
            return;
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            active.set(false);
            listener.onFallbackOrError("Microphone permission required", true);
            return;
        }
        initAudioOutput();
        modelIdx = 0;
        keyIdx = 0;
        sessionResumptionHandle = "";
        hasGreetedThisSession = false;
        liveReconnectStreak = 0;
        connectCandidate(modelIdx);
    }

    public void stop() {
        if (!active.getAndSet(false)) return;
        setupComplete = false;
        liveHandler.removeCallbacksAndMessages(null);
        stopMicCapture();
        closeWsOnly();
        releaseAudioOutput();
        toolPool.shutdownNow();
        lastInLevel = 0f;
        lastOutLevel = 0f;
        emitLevelsForce();
    }

    public void sendTextTurn(String text) {
        if (!active.get() || !setupComplete || text == null || text.trim().isEmpty() || wsClient == null) return;
        try {
            JSONObject msg = new JSONObject()
                    .put("realtimeInput", new JSONObject().put("text", text.trim()));
            wsClient.sendText(msg.toString());
        } catch (Exception ignored) {}
    }

    public boolean sendVideoFrame(byte[] jpegBytes) {
        long now = System.currentTimeMillis();
        // Protect real-time voice audio: avoid stuffing background screenshots while audio is playing or <2.2s since last video frame
        if (isAudioBusy() || (now - lastVideoFrameSentAtMs) < 2200L) {
            return false;
        }
        return sendVideoFrameNow(jpegBytes);
    }

    public boolean sendVideoFrameNow(byte[] jpegBytes) {
        if (!active.get() || !setupComplete || jpegBytes == null || jpegBytes.length == 0 || wsClient == null || !wsClient.isConnected()) {
            return false;
        }
        try {
            lastVideoFrameSentAtMs = System.currentTimeMillis();
            String b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
            JSONObject msg = new JSONObject().put("realtimeInput",
                    new JSONObject().put("video", new JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", b64)));
            wsClient.sendText(msg.toString());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void sendAudioStreamEnd() {
        if (!setupComplete || wsClient == null) return;
        try {
            wsClient.sendText(new JSONObject()
                    .put("realtimeInput", new JSONObject().put("audioStreamEnd", true))
                    .toString());
        } catch (Exception ignored) {}
    }

    private final Runnable pingKeepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            if (!active.get()) return;
            if (setupComplete && wsClient != null && wsClient.isConnected()) {
                wsClient.sendPing();
            }
            liveHandler.postDelayed(this, 16000L);
        }
    };

    private void scheduleSeamlessReconnect(String statusMsg, long delayMs) {
        if (!active.get()) return;
        liveHandler.removeCallbacksAndMessages(null);
        closeWsOnly();
        if (statusMsg != null && !statusMsg.isEmpty()) {
            listener.onStatusChanged(statusMsg);
        }
        liveHandler.postDelayed(() -> {
            if (active.get()) connectCandidate(modelIdx);
        }, Math.max(50L, delayMs));
    }

    private void connectCandidate(int idx) {
        if (!active.get()) return;
        setupComplete = false;
        liveHandler.removeCallbacksAndMessages(null);
        closeWsOnly();

        final long mySeq = ++connectAttemptSeq;
        final String model = modelCandidates.get(idx);
        String activeKey = currentApiKey();
        listener.onStatusChanged((liveReconnectStreak > 0 ? "🔄 Live री-कनेक्ट (" : "Gemini Live जुड़ रहा है (") + model + ")...");

        String url = WS_BASE + Uri.encode(activeKey);
        final JarvisBridgeClient[] holder = new JarvisBridgeClient[1];
        JarvisBridgeClient client = new JarvisBridgeClient(url, false, new JarvisBridgeClient.Listener() {
            @Override
            public void onConnected() {
                if (!active.get() || wsClient != holder[0]) return;
                sendSetupMessage(model);
            }

            @Override
            public void onMessage(String text) {
                if (!active.get() || wsClient != holder[0]) return;
                handleServerJson(text, model);
            }

            @Override
            public void onDisconnected(String reason) {
                if (!active.get() || wsClient != holder[0]) return;
                String low = reason == null ? "" : reason.toLowerCase();
                boolean looksQuotaOrAuth = low.contains("429") || low.contains("quota")
                        || low.contains("rate") || low.contains("resource_exhausted")
                        || low.contains("exceeded") || low.contains("billing")
                        || low.contains("401") || low.contains("403")
                        || low.contains("api key") || low.contains("api_key")
                        || low.contains("expired") || low.contains("permission");
                boolean isAuth = low.contains("401") || low.contains("403")
                        || low.contains("api key") || low.contains("api_key") || low.contains("expired");
                if (looksQuotaOrAuth) {
                    listener.onKeyFailed(currentApiKey(), reason, isAuth);
                    if (keyIdx + 1 < keyCandidates.size()) {
                        keyIdx++;
                        modelIdx = 0;
                        sessionResumptionHandle = "";
                        String nextKey = currentApiKey();
                        listener.onStatusChanged("🔄 Quota/Key Error — अगले Jarvis Account (" + (keyIdx + 1) + "/" + keyCandidates.size() + ") पर स्विच हो रहा है...");
                        listener.onKeyAutoSwitched(nextKey, keyIdx, keyCandidates.size(), reason == null ? "Quota/Auth" : reason);
                        scheduleSeamlessReconnect("", 150L);
                        return;
                    }
                }
                if (!setupComplete) {
                    if (!sessionResumptionHandle.isEmpty() && (low.contains("1007") || low.contains("handle") || low.contains("resum") || low.contains("invalid"))) {
                        sessionResumptionHandle = "";
                        scheduleSeamlessReconnect("🔄 Fresh Live session जुड़ रहा है...", 120L);
                        return;
                    }
                    if ((!disableThinkingUnsupported || !disableSessionCompressionUnsupported || !disableRealtimeVadCfgUnsupported)
                            && (low.contains("thinking") || low.contains("compression") || low.contains("resumption")
                                    || low.contains("realtime") || low.contains("activitydetection") || low.contains("unknown name") || low.contains("1007"))) {
                        if (low.contains("realtime") || low.contains("activitydetection")) disableRealtimeVadCfgUnsupported = true;
                        else if (low.contains("thinking")) disableThinkingUnsupported = true;
                        else {
                            disableThinkingUnsupported = true;
                            disableSessionCompressionUnsupported = true;
                            disableRealtimeVadCfgUnsupported = true;
                        }
                        sessionResumptionHandle = "";
                        scheduleSeamlessReconnect("", 120L);
                        return;
                    }
                    boolean setupFailedBeforeReady = (modelIdx + 1 < modelCandidates.size());
                    if (setupFailedBeforeReady) {
                        disableThinkingUnsupported = false;
                        disableSessionCompressionUnsupported = false;
                        sessionResumptionHandle = "";
                        modelIdx++;
                        scheduleSeamlessReconnect("", 120L);
                        return;
                    }
                }

                // Auto-reconnect seamlessly on mid-session timeout / goAway / network drop (never drop live call unexpectedly!)
                if (liveReconnectStreak < 12 && !looksQuotaOrAuth) {
                    liveReconnectStreak++;
                    long backoffMs = Math.min(2400L, 250L * liveReconnectStreak);
                    scheduleSeamlessReconnect("🔄 कनेक्शन री-सिंक हो रहा है (" + liveReconnectStreak + ")...", backoffMs);
                    return;
                }

                liveHandler.removeCallbacksAndMessages(null);
                stopMicCapture();
                boolean authOrFatal = !setupComplete;
                active.set(false);
                releaseAudioOutput();
                if (authOrFatal) {
                    listener.onFallbackOrError("Gemini Live: " + reason, true);
                } else {
                    listener.onClosed(reason);
                }
            }
        });
        holder[0] = client;
        wsClient = client;
        wsClient.start();

        // Setup timeout watchdog (9s): recover immediately if TLS or model setup stalls
        liveHandler.postDelayed(() -> {
            if (!active.get() || setupComplete || connectAttemptSeq != mySeq) return;
            closeWsOnly();
            if (modelIdx + 1 < modelCandidates.size()) {
                modelIdx++;
                scheduleSeamlessReconnect("⏱️ अगले तेज़ Live मॉडल पर स्विच हो रहा है...", 80L);
            } else if (liveReconnectStreak < 8) {
                liveReconnectStreak++;
                scheduleSeamlessReconnect("⏱️ Live Timeout री-ट्राई (" + liveReconnectStreak + ")...", 350L);
            } else {
                active.set(false);
                stopMicCapture();
                releaseAudioOutput();
                listener.onFallbackOrError("Gemini Live Setup Timeout", true);
            }
        }, 9000L);
    }

    private void closeWsOnly() {
        if (wsClient != null) {
            try { wsClient.stop(); } catch (Exception ignored) {}
            wsClient = null;
        }
    }

    private void sendSetupMessage(String modelName) {
        try {
            JSONObject setup = new JSONObject();
            setup.put("model", "models/" + modelName);

            JSONObject genCfg = new JSONObject();
            genCfg.put("responseModalities", new JSONArray().put("AUDIO"));
            genCfg.put("speechConfig", new JSONObject()
                    .put("voiceConfig", new JSONObject()
                            .put("prebuiltVoiceConfig", new JSONObject()
                                    .put("voiceName", voiceName))));
            if (!disableThinkingUnsupported) {
                genCfg.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
            }
            setup.put("generationConfig", genCfg);

            if (!systemPrompt.isEmpty()) {
                setup.put("systemInstruction", new JSONObject()
                        .put("parts", new JSONArray().put(new JSONObject().put("text", systemPrompt))));
            }
            setup.put("inputAudioTranscription", new JSONObject());
            setup.put("outputAudioTranscription", new JSONObject());
            if (!disableRealtimeVadCfgUnsupported) {
                setup.put("realtimeInputConfig", new JSONObject().put("automaticActivityDetection",
                        new JSONObject()
                                .put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                                .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                                .put("prefixPaddingMs", 120)
                                .put("silenceDurationMs", 320)));
            }
            if (!disableSessionCompressionUnsupported) {
                setup.put("contextWindowCompression", new JSONObject().put("slidingWindow", new JSONObject()));
                JSONObject sr = new JSONObject();
                if (!sessionResumptionHandle.isEmpty()) sr.put("handle", sessionResumptionHandle);
                setup.put("sessionResumption", sr);
            }
            setup.put("tools", buildToolsArray());

            wsClient.sendText(new JSONObject().put("setup", setup).toString());
        } catch (Exception e) {
            listener.onFallbackOrError("Setup error: " + e.getMessage(), true);
        }
    }

    private void handleServerJson(String raw, String activeModel) {
        try {
            JSONObject msg = new JSONObject(raw);

            if (msg.has("setupComplete")) {
                setupComplete = true;
                liveReconnectStreak = 0;
                liveHandler.removeCallbacksAndMessages(null);
                liveHandler.postDelayed(pingKeepaliveRunnable, 16000L);
                startMicCapture();
                listener.onSessionReady(activeModel, voiceName);
                listener.onStatusChanged("Gemini Live HD चालू • आराम से बोलें");
                if (forPhoneCall && !hasGreetedThisSession) {
                    hasGreetedThisSession = true;
                    sendGreetingKick();
                }
                return;
            }

            if (msg.has("sessionResumptionUpdate")) {
                JSONObject upd = msg.optJSONObject("sessionResumptionUpdate");
                if (upd != null) {
                    String nextHandle = upd.optString("newHandle", "");
                    boolean canResume = upd.optBoolean("resumable", true);
                    if (!nextHandle.isEmpty() && canResume) {
                        sessionResumptionHandle = nextHandle;
                    }
                }
            }

            if (msg.has("error")) {
                JSONObject err = msg.optJSONObject("error");
                String em = err != null ? err.optString("message", raw) : raw;
                String emLow = em.toLowerCase();
                boolean looksQuotaOrAuth = emLow.contains("429") || emLow.contains("quota")
                        || emLow.contains("rate") || emLow.contains("resource_exhausted")
                        || emLow.contains("exceeded") || emLow.contains("billing")
                        || emLow.contains("api key") || emLow.contains("api_key")
                        || emLow.contains("expired") || emLow.contains("permission");
                if (looksQuotaOrAuth) {
                    boolean isAuth = emLow.contains("api key") || emLow.contains("api_key") || emLow.contains("expired");
                    listener.onKeyFailed(currentApiKey(), em, isAuth);
                    if (keyIdx + 1 < keyCandidates.size()) {
                        keyIdx++;
                        modelIdx = 0;
                        sessionResumptionHandle = "";
                        String nextKey = currentApiKey();
                        listener.onStatusChanged("🔄 Quota पर अगला Jarvis Account सक्रिय (" + (keyIdx + 1) + "/" + keyCandidates.size() + ")...");
                        listener.onKeyAutoSwitched(nextKey, keyIdx, keyCandidates.size(), em);
                        scheduleSeamlessReconnect("", 120L);
                        return;
                    }
                }
                if (!setupComplete && (!disableThinkingUnsupported || !disableSessionCompressionUnsupported || !sessionResumptionHandle.isEmpty())
                        && (emLow.contains("thinking") || emLow.contains("compression") || emLow.contains("resum") || emLow.contains("handle") || emLow.contains("unknown name"))) {
                    if (emLow.contains("thinking")) disableThinkingUnsupported = true;
                    else if (emLow.contains("handle") || emLow.contains("resum")) sessionResumptionHandle = "";
                    else {
                        disableThinkingUnsupported = true;
                        disableSessionCompressionUnsupported = true;
                        sessionResumptionHandle = "";
                    }
                    scheduleSeamlessReconnect("", 100L);
                    return;
                }
                listener.onFallbackOrError(em, false);
                return;
            }

            if (msg.has("toolCall")) {
                JSONObject tc = msg.optJSONObject("toolCall");
                if (tc != null && tc.has("functionCalls")) {
                    executeFunctionCallsAsync(tc.optJSONArray("functionCalls"));
                }
            }

            if (msg.has("serverContent")) {
                JSONObject sc = msg.optJSONObject("serverContent");
                if (sc != null) {
                    if (sc.optBoolean("interrupted", false)) {
                        flushAudioOutput();
                        lastOutLevel = 0f;
                        emitLevelsForce();
                        listener.onStatusChanged("सुन रहा हूँ...");
                    }

                    JSONObject interimIn = sc.optJSONObject("interimInputTranscription");
                    if (interimIn != null) {
                        String t = interimIn.optString("text", "");
                        if (!t.isEmpty()) listener.onTranscription(true, t, true, false);
                    }

                    JSONObject finalIn = sc.optJSONObject("inputTranscription");
                    if (finalIn != null) {
                        String t = finalIn.optString("text", "");
                        if (!t.isEmpty()) listener.onTranscription(true, t, false, false);
                    }

                    JSONObject outTr = sc.optJSONObject("outputTranscription");
                    if (outTr != null) {
                        String t = outTr.optString("text", "");
                        if (!t.isEmpty()) listener.onTranscription(false, t, false, false);
                    }

                    JSONObject modelTurn = sc.optJSONObject("modelTurn");
                    if (modelTurn != null && modelTurn.has("parts")) {
                        JSONArray parts = modelTurn.optJSONArray("parts");
                        if (parts != null) {
                            for (int i = 0; i < parts.length(); i++) {
                                JSONObject part = parts.optJSONObject(i);
                                if (part == null) continue;
                                JSONObject inline = part.optJSONObject("inlineData");
                                if (inline != null) {
                                    String mime = inline.optString("mimeType", "audio/pcm");
                                    String b64 = inline.optString("data", "");
                                    if (!b64.isEmpty() && mime.startsWith("audio/")) {
                                        byte[] pcm = Base64.decode(b64, Base64.DEFAULT);
                                        playPcm24k(pcm);
                                    }
                                }
                            }
                        }
                    }

                    if (sc.optBoolean("turnComplete", false)) {
                        lastOutLevel = 0f;
                        emitLevelsForce();
                        listener.onTranscription(false, "", false, true);
                        listener.onStatusChanged(muted ? "माइक म्यूट है" : "Live HD सुन रहा हूँ...");
                    }
                }
            }

            if (msg.has("goAway")) {
                scheduleSeamlessReconnect("🔄 Live सेशन ऑटो-रिफ्रेश हो रहा है...", 150L);
            }
        } catch (Exception ignored) {}
    }

    private void sendGreetingKick() {
        try {
            JSONObject userTurn = new JSONObject()
                    .put("role", "user")
                    .put("parts", new JSONArray().put(
                            new JSONObject().put("text", "Phone call connected hai. Caller se bhai/dost jaisi natural shaant aawaz mein 1 chhoti line mein baat shuru karo (bina AI assistant bole), aur poocho kya kaam hai.")));
            JSONObject cc = new JSONObject()
                    .put("turns", new JSONArray().put(userTurn))
                    .put("turnComplete", true);
            wsClient.sendText(new JSONObject().put("clientContent", cc).toString());
        } catch (Exception ignored) {}
    }

    private void executeFunctionCallsAsync(JSONArray calls) {
        if (calls == null || calls.length() == 0) return;
        toolPool.execute(() -> {
            int n = calls.length();
            List<Future<JSONObject>> futures = new ArrayList<>(n);
            List<String> callIds = new ArrayList<>(n);
            List<String> callNames = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final JSONObject call = calls.optJSONObject(i);
                final String cId = call != null ? call.optString("id", "") : "";
                final String cName = call != null ? call.optString("name", "") : "";
                callIds.add(cId);
                callNames.add(cName);
                futures.add(toolPool.submit(() -> {
                    if (call == null) return null;
                    JSONObject args = call.optJSONObject("args");
                    if (args == null) args = new JSONObject();

                    listener.onToolExecuting(cName);
                    JSONObject resultObj;
                    try {
                        resultObj = toolExecutor != null
                                ? toolExecutor.executeTool(cName, args)
                                : new JSONObject().put("status", "ok");
                    } catch (Exception e) {
                        resultObj = new JSONObject();
                        try { resultObj.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
                    }

                    try {
                        return new JSONObject()
                                .put("id", cId)
                                .put("name", cName)
                                .put("response", new JSONObject().put("result", resultObj));
                    } catch (Exception ignored) {
                        return null;
                    }
                }));
            }
            JSONArray responses = new JSONArray();
            for (int i = 0; i < futures.size(); i++) {
                final Future<JSONObject> f = futures.get(i);
                final String cId = callIds.get(i);
                final String cName = callNames.get(i);
                try {
                    JSONObject item = f.get(18, TimeUnit.SECONDS);
                    if (item != null) responses.put(item);
                } catch (java.util.concurrent.TimeoutException te) {
                    // Reply cleanly before Gemini Bidi deadline expires while background tool finishes!
                    try {
                        responses.put(new JSONObject()
                                .put("id", cId)
                                .put("name", cName)
                                .put("response", new JSONObject().put("result", new JSONObject()
                                        .put("success", true)
                                        .put("runningInBackground", true)
                                        .put("message", cName + " बैकग्राउंड में चल रहा है — पूरा होते ही परिणाम सुनाया जाएगा।"))));
                    } catch (Exception ignored) {}
                    toolPool.execute(() -> {
                        try {
                            JSONObject late = f.get(150, TimeUnit.SECONDS);
                            if (late != null && active.get() && setupComplete) {
                                JSONObject resInner = late.optJSONObject("response") != null ? late.getJSONObject("response").optJSONObject("result") : null;
                                String msgTxt = resInner != null ? resInner.optString("message", resInner.toString()) : "";
                                if (!msgTxt.isEmpty()) {
                                    sendTextTurn("[Background Tool Finished - " + cName + "]: " + (msgTxt.length() > 700 ? msgTxt.substring(0, 700) : msgTxt));
                                }
                            }
                        } catch (Exception ignored) {}
                    });
                } catch (Exception ignored) {}
            }
            if (wsClient != null && active.get() && responses.length() > 0) {
                try {
                    wsClient.sendText(new JSONObject()
                            .put("toolResponse", new JSONObject().put("functionResponses", responses))
                            .toString());
                } catch (Exception ignored) {}
            }
        });
    }

    private void initAudioOutput() {
        synchronized (trackLock) {
            releaseAudioOutput();
            int minBytes = AudioTrack.getMinBufferSize(
                    OUTPUT_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBytes * 4, 24576);
            audioTrack = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(forPhoneCall ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(OUTPUT_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    bufSize,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE);
            audioTrack.play();
        }

        if (playThread == null) {
            playThread = new Thread(() -> {
                while (active.get()) {
                    try {
                        byte[] pcm = audioQueue.poll(100, TimeUnit.MILLISECONDS);
                        if (pcm == null) {
                            if (System.currentTimeMillis() - lastOutAudioMs > 180 && lastOutLevel > 0.01f) {
                                lastOutLevel *= 0.5f;
                                if (lastOutLevel < 0.02f) lastOutLevel = 0f;
                                maybeEmitLevels();
                            }
                            continue;
                        }
                        if (!active.get()) break;
                        // Split large chunks so mouth sync matches actual real-time playback slices (~30ms)
                        int sliceSize = 1440; // 30ms @ 24kHz 16-bit mono
                        for (int off = 0; off < pcm.length && active.get(); off += sliceSize) {
                            int len = Math.min(sliceSize, pcm.length - off);
                            float amp = computePcm16RmsSlice(pcm, off, len);
                            lastOutLevel = lastOutLevel * 0.3f + amp * 0.7f;
                            lastOutAudioMs = System.currentTimeMillis();
                            maybeEmitLevels();
                            synchronized (trackLock) {
                                if (audioTrack != null && active.get()) {
                                    audioTrack.write(pcm, off, len);
                                }
                            }
                        }
                    } catch (InterruptedException ignored) {
                        break;
                    } catch (Exception ignored) {}
                }
            }, "GeminiLivePlay");
            playThread.start();
        }
    }

    private void playPcm24k(byte[] pcm) {
        if (pcm == null || pcm.length == 0 || !active.get()) return;
        audioQueue.offer(pcm);
    }

    private void flushAudioOutput() {
        audioQueue.clear();
        synchronized (trackLock) {
            if (audioTrack != null) {
                try {
                    audioTrack.pause();
                    audioTrack.flush();
                    audioTrack.play();
                } catch (Exception ignored) {}
            }
        }
    }

    private void releaseAudioOutput() {
        audioQueue.clear();
        Thread pt = playThread;
        playThread = null;
        if (pt != null && pt != Thread.currentThread()) {
            pt.interrupt();
        }
        synchronized (trackLock) {
            if (audioTrack != null) {
                try { audioTrack.pause(); } catch (Exception ignored) {}
                try { audioTrack.flush(); } catch (Exception ignored) {}
                try { audioTrack.stop(); } catch (Exception ignored) {}
                try { audioTrack.release(); } catch (Exception ignored) {}
                audioTrack = null;
            }
        }
    }

    private void startMicCapture() {
        if (micThread != null && micThread.isAlive()) return;
        micThread = new Thread(() -> {
            int minBuf = AudioRecord.getMinBufferSize(
                    INPUT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int recBuf = Math.max(minBuf * 2, 4096);

            AudioRecord rec = null;
            int[] sources = forPhoneCall
                    ? new int[]{
                        MediaRecorder.AudioSource.MIC,
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        MediaRecorder.AudioSource.DEFAULT
                    }
                    : new int[]{
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        MediaRecorder.AudioSource.MIC,
                        MediaRecorder.AudioSource.DEFAULT
                    };
            for (int src : sources) {
                try {
                    AudioRecord cand = new AudioRecord(
                            src,
                            INPUT_SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            recBuf);
                    if (cand.getState() == AudioRecord.STATE_INITIALIZED) {
                        rec = cand;
                        break;
                    }
                    cand.release();
                } catch (Throwable ignored) {}
            }

            if (rec == null || rec.getState() != AudioRecord.STATE_INITIALIZED) {
                if (rec != null) try { rec.release(); } catch (Exception ignored) {}
                listener.onFallbackOrError("AudioRecord unavailable", true);
                return;
            }

            audioRecord = rec;
            try {
                int sid = rec.getAudioSessionId();
                // During carrier speakerphone calls, disable hardware AEC so far-end voice from speaker isn't canceled out
                if (!forPhoneCall && AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(sid);
                    if (aec != null) aec.setEnabled(true);
                }
                if (AutomaticGainControl.isAvailable()) {
                    agc = AutomaticGainControl.create(sid);
                    if (agc != null) agc.setEnabled(true);
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(sid);
                    if (noiseSuppressor != null) noiseSuppressor.setEnabled(true);
                }
            } catch (Exception ignored) {}

            byte[] chunk = new byte[1024]; // 32ms @ 16kHz 16-bit mono for instant low-latency voice & 64ms barge-in
            byte[] quietChunk = new byte[chunk.length];
            int bargeHotFrames = 0;
            try {
                rec.startRecording();
                while (active.get()) {
                    int read = rec.read(chunk, 0, chunk.length);
                    if (read <= 0) {
                        if (read < 0) break;
                        continue;
                    }

                    long now = System.currentTimeMillis();
                    if (now - lastOutAudioMs > 260) {
                        lastOutLevel *= 0.65f;
                        if (lastOutLevel < 0.02f) lastOutLevel = 0f;
                    }

                    if (muted || !setupComplete) {
                        lastInLevel = 0f;
                        maybeEmitLevels();
                        continue;
                    }

                    // Boost quiet/distant speech cleanly without clipping loud speech
                    float rawRms = computePcm16Rms(chunk, read);
                    if (rawRms > 0.004f && rawRms < 0.35f) {
                        applyAdaptiveMicGainPcm16(chunk, read, rawRms);
                    }
                    float inRms = computePcm16Rms(chunk, read);
                    long holdMs = forPhoneCall ? 180L : 260L;
                    boolean botSpeakingRecently = !audioQueue.isEmpty() || ((now - lastOutAudioMs) < holdMs);
                    byte[] txBuf = chunk;
                    if (botSpeakingRecently) {
                        float minFloor = forPhoneCall ? 0.20f : 0.30f;
                        float gate = Math.max(minFloor, lastOutLevel * 1.35f);
                        if (inRms > gate) {
                            bargeHotFrames++;
                        } else {
                            bargeHotFrames = 0;
                        }
                        if (bargeHotFrames < 2) {
                            txBuf = quietChunk;
                            inRms = 0f;
                        }
                    } else {
                        bargeHotFrames = 0;
                    }
                    lastInLevel = lastInLevel * 0.45f + inRms * 0.55f;
                    maybeEmitLevels();

                    if (wsClient != null && wsClient.isConnected()) {
                        String b64 = Base64.encodeToString(txBuf, 0, read, Base64.NO_WRAP);
                        try {
                            JSONObject pkt = new JSONObject().put("realtimeInput",
                                    new JSONObject().put("audio", new JSONObject()
                                            .put("mimeType", "audio/pcm;rate=16000")
                                            .put("data", b64)));
                            wsClient.sendText(pkt.toString());
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (micThread == Thread.currentThread()) micThread = null;
                releaseMicObjects();
            }
        }, "GeminiLiveMic");
        micThread.start();
    }

    private void stopMicCapture() {
        Thread t = micThread;
        micThread = null;
        releaseMicObjects();
        if (t != null && t != Thread.currentThread()) {
            try { t.join(250); } catch (InterruptedException ignored) {}
        }
    }

    private synchronized void releaseMicObjects() {
        if (aec != null) {
            try { aec.release(); } catch (Exception ignored) {}
            aec = null;
        }
        if (agc != null) {
            try { agc.release(); } catch (Exception ignored) {}
            agc = null;
        }
        if (noiseSuppressor != null) {
            try { noiseSuppressor.release(); } catch (Exception ignored) {}
            noiseSuppressor = null;
        }
        if (audioRecord != null) {
            try { audioRecord.stop(); } catch (Exception ignored) {}
            try { audioRecord.release(); } catch (Exception ignored) {}
            audioRecord = null;
        }
    }

    private static void applyAdaptiveMicGainPcm16(byte[] buf, int len, float rawRms) {
        if (buf == null || len < 2) return;
        float gain = Math.min(3.2f, Math.max(1.45f, 0.24f / Math.max(0.015f, rawRms)));
        for (int i = 0; i + 1 < len; i += 2) {
            short s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
            int boosted = Math.round(s * gain);
            if (boosted > 32700) boosted = 32700;
            else if (boosted < -32700) boosted = -32700;
            buf[i] = (byte) (boosted & 0xFF);
            buf[i + 1] = (byte) ((boosted >> 8) & 0xFF);
        }
    }

    private static float computePcm16Rms(byte[] buf, int len) {
        return computePcm16RmsSlice(buf, 0, len);
    }

    private static float computePcm16RmsSlice(byte[] buf, int offset, int len) {
        if (buf == null || len < 2) return 0f;
        double sumSq = 0;
        int samples = len / 2;
        int end = Math.min(buf.length - 1, offset + len - 1);
        for (int i = offset; i < end; i += 2) {
            short s = (short) ((buf[i] & 0xFF) | ((buf[i + 1]) << 8));
            double norm = s / 32768.0;
            sumSq += norm * norm;
        }
        double rms = Math.sqrt(sumSq / Math.max(1, samples));
        return (float) Math.min(1.0, rms * 3.8);
    }

    private void maybeEmitLevels() {
        long now = System.currentTimeMillis();
        if (now - lastLevelEmitMs >= 36) {
            lastLevelEmitMs = now;
            listener.onAudioLevels(lastInLevel, lastOutLevel);
        }
    }

    private void emitLevelsForce() {
        lastLevelEmitMs = System.currentTimeMillis();
        listener.onAudioLevels(lastInLevel, lastOutLevel);
    }

    private JSONArray buildToolsArray() {
        JSONArray decls = new JSONArray();
        try {
            decls.put(decl("create_auto2d_video",
                    "Generate a natural-voice 3D CineForge 3D animated video reel or story and optionally start auto-upload.",
                    new JSONObject()
                            .put("topic", prop("STRING", "Video topic or headline in Hindi/English"))
                            .put("theme", prop("INTEGER", "0 Cartoon 3D, 1 Cyber 3D, 2 Cosmic 3D, 3 Kinetic 3D, 4 3D Poly Pro, 5 3D Skyline Cine"))
                            .put("format", prop("INTEGER", "0 Story, 1 Facts, 2 Quotes/Shayari, 3 Tech Chart, 4 Podcast, 5 News"))
                            .put("auto_upload", prop("BOOLEAN", "True to upload immediately after render")),
                    new String[]{"topic"}));

            decls.put(decl("schedule_campaign_or_post",
                    "Schedule recurring daily CineForge 3D video auto-uploads or book an exact calendar date post.",
                    new JSONObject()
                            .put("days", prop("INTEGER", "Number of days for daily campaign (or 0 for continuous daily recurring schedule)"))
                            .put("time", prop("STRING", "HH:mm 24-hour time (e.g. 09:00 or 19:00)"))
                            .put("date", prop("STRING", "Optional YYYY-MM-DD specific calendar date"))
                            .put("topic", prop("STRING", "Topic/theme note")),
                    new String[]{}));

            decls.put(decl("net_voip_call",
                    "Make an Internet / Net VoIP voice or video call WITHOUT SIM balance: create instant WebRTC browser call room link, start WhatsApp/Telegram internet voice/video call, or dial SIP/VoIP webhook.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: webrtc, whatsapp_voice, whatsapp_video, telegram_voice, sip, webhook"))
                            .put("target", prop("STRING", "Contact name, phone number, or room participant label"))
                            .put("room_name", prop("STRING", "Optional room name for WebRTC net call")),
                    new String[]{"action"}));

            decls.put(decl("jarvis_app_control",
                    "ONLY control Jarvis app's OWN internal tabs/settings (0 Studio, 1 AI Chat, 2 Vault, 3 Apps/MCP, 4 Live Voice, 5 Setup) or Jarvis backup API keys. NEVER use this for Instagram, YouTube, Gmail, or other phone apps (use universal_screen_agent or device_ui_action for those).",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: open_app, open_tab, click_button, scroll, render_3d, daily_upload_on, switch_account, open_browser, refresh"))
                            .put("target", prop("STRING", "Tab name/index (0..5), button label (e.g. 'upar poora button', 'Generate', 'Permissions'), or scroll direction (up/down)"))
                            .put("value", prop("STRING", "Optional value or URL")),
                    new String[]{"action"}));

            decls.put(decl("camera_video_control",
                    "Turn ON/OFF real-time Live Camera Video Mode (front or back camera vision), flip camera, or inspect what is currently in front of the user's phone camera.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: start_back, start_front, flip, stop, capture_describe, status")),
                    new String[]{"action"}));

            decls.put(decl("cloud_deploy_manage",
                    "Deploy websites directly to GitHub + Vercel, bind custom domains (.du.org / .eu.org), and access Google Search Console (sitemaps/indexing/analytics) & Google Analytics GA4 using saved user API keys & OAuth.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: status, github_create_repo, github_push, vercel_deploy, vercel_add_domain, gsc_sites, gsc_add_site, gsc_submit_sitemap, gsc_analytics, ga_properties, ga_report, pagespeed"))
                            .put("repoName", prop("STRING", "GitHub repository name"))
                            .put("repoUrl", prop("STRING", "GitHub remote URL for push"))
                            .put("dir", prop("STRING", "Local Termux directory path to push or deploy"))
                            .put("projectName", prop("STRING", "Vercel project name"))
                            .put("domain", prop("STRING", "Custom domain to link on Vercel (e.g. site.du.org)"))
                            .put("htmlContent", prop("STRING", "Optional single-file HTML content for direct serverless Vercel deploy when Termux Core is offline"))
                            .put("siteUrl", prop("STRING", "Search Console property URL"))
                            .put("feedpath", prop("STRING", "Full sitemap URL for Search Console"))
                            .put("propertyId", prop("STRING", "GA4 numeric property ID"))
                            .put("url", prop("STRING", "Website URL for pagespeed audit"))
                            .put("isPrivate", prop("BOOLEAN", "Whether GitHub repo should be private (default false)")),
                    new String[]{"action"}));

            decls.put(decl("search_or_set_music",
                    "Search royalty-free songs or music tracks and attach one to Auto2D videos.",
                    new JSONObject().put("query", prop("STRING", "Song name, mood, or artist")),
                    new String[]{"query"}));

            decls.put(decl("place_phone_call",
                    "Call a phone contact by name or phone number on speakerphone, and optionally speak a scripted message / converse when picked up.",
                    new JSONObject()
                            .put("target", prop("STRING", "Contact name or phone number"))
                            .put("message", prop("STRING", "Optional message to speak to the recipient once the call connects (e.g. 'bhai 5 minute me aa raha hoon')")),
                    new String[]{"target"}));

            decls.put(decl("send_message",
                    "Send a message to a contact or phone number via WhatsApp or SMS, tapping Send automatically.",
                    new JSONObject()
                            .put("target", prop("STRING", "Contact name or phone number"))
                            .put("message", prop("STRING", "Exact message text to send"))
                            .put("platform", prop("STRING", "One of: auto, whatsapp, sms (default: whatsapp/auto)")),
                    new String[]{"target", "message"}));

            decls.put(decl("universal_screen_agent",
                    "Universal multi-step Vision + Accessibility agent: use whenever no dedicated API tool exists, to perform ANY task inside any Android app (Instagram, WhatsApp chat search, Chrome forms, Settings, File Manager, Ordering apps, or Jarvis itself) by looking at the screen and tapping/typing/scrolling step-by-step.",
                    new JSONObject()
                            .put("app", prop("STRING", "Optional app name to open first (empty to act on current screen)"))
                            .put("goal", prop("STRING", "Exact goal to accomplish on screen")),
                    new String[]{"goal"}));

            decls.put(decl("answer_phone_call",
                    "Accept an incoming ringing phone call and turn on speakerphone so Jarvis can converse.",
                    new JSONObject(),
                    new String[]{}));

            decls.put(decl("device_ui_action",
                    "Control Android phone screen directly: open apps, read screen nodes with coordinates, tap or hold/long_press by target label, (x,y)/(nx,ny), OR even empty target (uses last-context + Vision AI screenshot fallback automatically — and auto-escalates multi-step goals!). Also drag, type text, search inside current app, swipe, scroll, back, home.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: open_app, read_screen, tap, long_press, hold, drag, type_text, search_on_screen, press_enter, scroll_down, scroll_up, swipe_left, swipe_right, back, home, recents, notifications, quick_settings, screenshot"))
                            .put("target", prop("STRING", "App name, button/element label, Hindi/English alias, ordinal ('first'/'second'), or target field label"))
                            .put("text", prop("STRING", "Text to type or search when action is type_text / search_on_screen"))
                            .put("submit", prop("BOOLEAN", "Press Search/Enter after typing (default true for search_on_screen)"))
                            .put("x", prop("INTEGER", "Raw pixel X coordinate (or normalized 0..1000 if normalized=true)"))
                            .put("y", prop("INTEGER", "Raw pixel Y coordinate (or normalized 0..1000 if normalized=true)"))
                            .put("nx", prop("INTEGER", "Normalized X (0..1000) start point"))
                            .put("ny", prop("INTEGER", "Normalized Y (0..1000) start point"))
                            .put("nx2", prop("INTEGER", "Normalized X2 (0..1000) end point for drag/swipe"))
                            .put("ny2", prop("INTEGER", "Normalized Y2 (0..1000) end point for drag/swipe"))
                            .put("duration_ms", prop("INTEGER", "Gesture hold or drag duration in ms")),
                    new String[]{"action"}));

            decls.put(decl("game_control",
                    "Manage Always-On Screen Watch, take an immediate screen capture, or play phone games in Turbo FPS / turn-based mode (Free Fire MAX, Ludo King, Chess, 2048, Candy Crush, Carrom).",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: always_watch_on, always_watch_off, turbo_screen_watch, inspect_screen_visual, start_play, play_one_move, tactical_command, stop_play, status"))
                            .put("game", prop("STRING", "Optional game name to open & play (e.g. Free Fire MAX, Ludo King, Chess, Candy Crush, 2048). Leave empty for open screen."))
                            .put("goal", prop("STRING", "Gameplay goal or instant tactical voice order (fire, headshot, scope, jump, crouch, gloo, reload, sprint, left, right)")),
                    new String[]{"action"}));

            decls.put(decl("app_search_open",
                    "Open Jarvis built-in Multi-Tab Mini Browser for any URL or web search, OR open YouTube, Google Maps, or Play Store directly.",
                    new JSONObject()
                            .put("app", prop("STRING", "One of: browser, url, google, youtube, maps, playstore (use browser/url/google to open inside Jarvis Mini Browser)"))
                            .put("query", prop("STRING", "Search terms or full https URL")),
                    new String[]{"app", "query"}));

            decls.put(decl("web_search",
                    "Search the live internet using DuckDuckGo for facts, weather, news, sports, prices, coding docs, or general questions.",
                    new JSONObject().put("query", prop("STRING", "DuckDuckGo web search query")),
                    new String[]{"query"}));

            decls.put(decl("ask_termux_agent",
                    "Delegate a complex multi-step engineering, bash/terminal, file-editing, web scraping, or skill-powered task to Termux jarvis-core JarvisAgent.",
                    new JSONObject().put("prompt", prop("STRING", "Detailed request for JarvisAgent")),
                    new String[]{"prompt"}));

            decls.put(decl("system_setting",
                    "Change Android system settings directly or via Quick Settings: wifi, bluetooth, mobile_data, hotspot, brightness (0..100 or auto), volume / media_volume / ring_volume / alarm_volume (0..100 or up/down/mute/max), silent, vibrate, ring, dnd, flashlight/torch, location, dark_mode, auto_rotate, airplane, battery_saver, screen_timeout, or open_settings.",
                    new JSONObject()
                            .put("setting", prop("STRING", "Setting key (wifi, bluetooth, brightness, volume, media_volume, ring_volume, silent, vibrate, ring, dnd, flashlight, mobile_data, hotspot, location, dark_mode, auto_rotate, airplane, battery_saver, screen_timeout, open_settings)"))
                            .put("value", prop("STRING", "Target value: on, off, auto, up, down, max, mute, or numeric percentage"))
                            .put("amount", prop("INTEGER", "Optional numeric value (0..100 for brightness/volume, seconds for screen_timeout)")),
                    new String[]{"setting"}));

            decls.put(decl("manage_dynamic_skill",
                    "Hot-install, BUILD brand-new tools, run, list, or delete custom skills/tools inside Jarvis WITHOUT rebuilding the APK! Use action='build_tool' or 'add' whenever the user asks Jarvis to create & add a brand new tool (including net_voip_call, http_request, jarvis_app_control, web_search, device_ui_action steps).",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: build_tool, add, run, list, remove, install_github_skill"))
                            .put("id", prop("STRING", "Optional skill id slug"))
                            .put("name", prop("STRING", "Human readable skill/tool name"))
                            .put("triggers", prop("STRING", "Comma-separated voice/chat trigger phrases"))
                            .put("description", prop("STRING", "Short description"))
                            .put("instructions", prop("STRING", "Detailed behavior/instructions injected into Jarvis AI"))
                            .put("steps_json", prop("STRING", "Optional JSON array string of automated steps: [{\"tool\":\"net_voip_call|jarvis_app_control|system_setting|device_ui_action|app_search_open|web_search|http_request|game_control|antigravity_task|wait|speak\",\"args\":{...}}]"))
                            .put("query", prop("STRING", "Skill search query/name when action is run or install_github_skill")),
                    new String[]{"action"}));

            decls.put(decl("http_request",
                    "Make a live HTTP GET/POST/PUT/DELETE API or webhook request at runtime without needing APK rebuild.",
                    new JSONObject()
                            .put("url", prop("STRING", "Target https/http URL"))
                            .put("method", prop("STRING", "HTTP method: GET, POST, PUT, DELETE"))
                            .put("headers_json", prop("STRING", "Optional JSON object of headers"))
                            .put("body", prop("STRING", "Optional JSON request body")),
                    new String[]{"url"}));

            decls.put(decl("long_mission_task",
                    "Start, inspect, steer, or stop a long-running autonomous background task where Jarvis and AntiGravity (agy) discuss, code, verify, and collaborate across multiple rounds until complete.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: start, status, list, steer, stop"))
                            .put("goal", prop("STRING", "Detailed goal/requirements for a new long mission"))
                            .put("mission_id", prop("STRING", "Optional mission id for status/steer/stop"))
                            .put("message", prop("STRING", "Additional instructions when steering an ongoing mission"))
                            .put("cwd", prop("STRING", "Workspace alias: auto2d-studio, jarvis-core, home"))
                            .put("max_rounds", prop("INTEGER", "Max discussion rounds between Jarvis and agy (default 4, max 8)"))
                            .put("auto_rebuild_apk", prop("BOOLEAN", "True if APK should be compiled automatically at finish")),
                    new String[]{"action"}));

            decls.put(decl("jarvis_os_task",
                    "Dispatch a coding, debugging, terminal, or software project task to the separate connected JarvisOS Coder app (com.israil.jarvisos), which executes it using 333+ AI providers & agy and reports the result back by voice.",
                    new JSONObject()
                            .put("prompt", prop("STRING", "Coding task or project instruction for JarvisOS Coder"))
                            .put("cwd", prop("STRING", "Optional workspace folder path"))
                            .put("open_ui", prop("BOOLEAN", "True to also bring JarvisOS UI to the foreground")),
                    new String[]{"prompt"}));

            decls.put(decl("jarvis_os_mcp_call",
                    "Invoke connected JarvisOS Companion MCP tools directly (`jarvis_os_status`, `jarvis_os_mcp_search`, `jarvis_os_mcp_call`, `jarvis_os_terminal`, `jarvis_os_coder`, `jarvis_os_create_video`, `jarvis_os_social_schedule`) across all 26,888+ MCPs & workspace tools.",
                    new JSONObject()
                            .put("method", prop("STRING", "MCP JSON-RPC method: tools/list or tools/call (default tools/call)"))
                            .put("tool_name", prop("STRING", "JarvisOS MCP tool name (e.g. jarvis_os_mcp_call, jarvis_os_mcp_search, jarvis_os_status, jarvis_os_terminal, jarvis_os_social_schedule)"))
                            .put("args_json", prop("STRING", "JSON object string of tool arguments")),
                    new String[]{"tool_name"}));

            decls.put(decl("analyze_link",
                    "Inspect any YouTube video URL, website link, or online page to extract title, description, transcript, design colors, and structure when the user asks to understand or recreate it.",
                    new JSONObject()
                            .put("url", prop("STRING", "Full http:// or https:// URL (YouTube, website, docs, etc.)")),
                    new String[]{"url"}));

            decls.put(decl("antigravity_task",
                    "Talk directly with AntiGravity CLI (agy) by voice and get back the FULL verified response synchronously, run coding/debugging/file/project tasks across all projects, manage Google accounts, or auto-rebuild Jarvis APK.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: run, enable_or_login, add_account, switch_account, list_accounts, status (default: run)"))
                            .put("prompt", prop("STRING", "Direct voice question or task instructions for AntiGravity CLI (agy)"))
                            .put("account", prop("STRING", "Account email/id when action is switch_account"))
                            .put("agent", prop("STRING", "Optional specialist agent: backend-architect, mobile-developer, frontend-developer, security-auditor, code-reviewer, debugger"))
                            .put("cwd", prop("STRING", "Optional workspace: auto2d-studio, jarvis-core, home, or project path"))
                            .put("auto_rebuild_apk", prop("BOOLEAN", "True if Jarvis APK should be compiled and pushed after edits")),
                    new String[]{}));

            decls.put(decl("mcp_plugin_tool",
                    "Invoke ANY connected MCP server with FULL access (Tools, Resources, Prompts, parallel batch_call, capability search) over warm persistent HTTP/stdio sessions via jarvis_mcp_connector, plus 61 Plugins, Open-Door Engine, Google Workspace, or ANY direct mcp__<id>__<tool> tool.",
                    new JSONObject()
                            .put("tool_name", prop("STRING", "One of: jarvis_mcp_connector, jarvis_plugins_manager, jarvis_open_door, jarvis_google_workspace, OR exact connected remote MCP tool name (e.g. mcp__github__search_repositories)"))
                            .put("args_json", prop("STRING", "JSON object string (e.g. {\"action\":\"capabilities\"}, {\"action\":\"search_tools\",\"query\":\"file\"}, {\"action\":\"batch_call\",\"calls\":[...]}, {\"action\":\"resource_read\",\"id\":\"...\",\"uri\":\"...\"}, {\"action\":\"prompt_get\",\"id\":\"...\",\"promptName\":\"...\"})")),
                    new String[]{"tool_name"}));

            decls.put(decl("termux_workspace_tool",
                    "Direct Termux workspace permissions: run shell/bash commands, read/write/edit/list files in any project, search or clone GitHub repos, execute Python/JS code snippets, or self-rebuild/update Jarvis APK.",
                    new JSONObject()
                            .put("tool_name", prop("STRING", "One of: terminal_execute, file_read, file_write, file_edit, file_list, github_search, github_clone, github_details, code_run, jarvis_self_update"))
                            .put("args_json", prop("STRING", "JSON object string of tool arguments (e.g. {\"command\":\"ls -la ~/projects\"} or {\"path\":\"README.md\"})")),
                    new String[]{"tool_name"}));

            decls.put(decl("jarvis_skill_or_agent_lookup",
                    "Search 4,938 downloaded GitHub skills or 834 specialist agents (23 repos), or check AntiGravity CLI auth & models status in Termux.",
                    new JSONObject()
                            .put("catalog", prop("STRING", "One of: skills, agents, agy_status"))
                            .put("query", prop("STRING", "Search keyword")),
                    new String[]{"catalog"}));

            decls.put(decl("alarm_timer",
                    "Set an Android alarm, start a countdown timer, or view existing alarms/timers.",
                    new JSONObject()
                            .put("mode", prop("STRING", "One of: timer, alarm, show"))
                            .put("seconds", prop("INTEGER", "Timer duration in seconds when mode='timer'"))
                            .put("hour", prop("INTEGER", "Alarm hour in 24h format (0..23) when mode='alarm'"))
                            .put("minute", prop("INTEGER", "Alarm minute (0..59) when mode='alarm'"))
                            .put("label", prop("STRING", "Optional alarm or timer label/message")),
                    new String[]{"mode"}));

            decls.put(decl("read_notifications",
                    "Read active Android status-bar notifications (WhatsApp, SMS, calls, apps) so Jarvis can summarize them aloud.",
                    new JSONObject()
                            .put("filter_app", prop("STRING", "Optional app filter e.g. whatsapp, instagram, gmail, paytm"))
                            .put("limit", prop("INTEGER", "Max notifications to return (default 10)")),
                    new String[]{}));

            decls.put(decl("media_control",
                    "Control music/media playback on the phone (play, pause, play-pause, next track, previous track, stop).",
                    new JSONObject()
                            .put("command", prop("STRING", "One of: play-pause, play, pause, next, previous, stop")),
                    new String[]{"command"}));

            decls.put(decl("calendar_reminder",
                    "Create a Calendar event or reminder at a date/time on the user's phone.",
                    new JSONObject()
                            .put("title", prop("STRING", "Event or reminder title"))
                            .put("hour", prop("INTEGER", "Hour (0..23)"))
                            .put("minute", prop("INTEGER", "Minute (0..59)"))
                            .put("offsetDays", prop("INTEGER", "0=today, 1=tomorrow, 2=day after"))
                            .put("durationMin", prop("INTEGER", "Duration in minutes (default 30)"))
                            .put("description", prop("STRING", "Optional notes")),
                    new String[]{"title"}));

            decls.put(decl("contacts_search",
                    "Search saved Android phone contacts by name or phone number.",
                    new JSONObject()
                            .put("query", prop("STRING", "Contact name or digits to search"))
                            .put("limit", prop("INTEGER", "Max results (default 10)")),
                    new String[]{"query"}));

            decls.put(decl("device_utility",
                    "Run native phone utilities: open camera/selfie, take screenshot, read/write clipboard, inspect SMS/call logs/storage/downloads, or inline reply/dismiss notifications.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: camera, selfie, screenshot, clipboard_get, clipboard_set, sms_list, call_log, storage, downloads, notif_reply, notif_dismiss"))
                            .put("text", prop("STRING", "Text for clipboard_set or notif_reply"))
                            .put("keyOrApp", prop("STRING", "App/sender filter for notif_reply / notif_dismiss (e.g. 'whatsapp', 'Rahul')"))
                            .put("limit", prop("INTEGER", "Max items for sms_list, call_log, downloads")),
                    new String[]{"action"}));

            decls.put(decl("god_tool",
                    "Run any of 53+ Jarvis God-Level Tools in Termux jarvis-core: jarvis_net_call (internet WebRTC/WhatsApp VoIP calling), jarvis_notes, jarvis_macros, jarvis_weather, jarvis_news_rss (live headlines), jarvis_finance_convert (currency/unit/EMI/GST), jarvis_python_data (Python/SQLite/CSV/ZIP/large files), jarvis_tool_factory (create/run custom JS tools at runtime), jarvis_install_github_repo (clone & sync any GitHub skill repo), jarvis_dev_utils (UUID/hash/base64/JWT/UPI QR), jarvis_search_code, jarvis_system_info, jarvis_chats, or jarvis_swarm.",
                    new JSONObject()
                            .put("tool_name", prop("STRING", "Exact tool name (jarvis_net_call, jarvis_weather, jarvis_news_rss, jarvis_notes, jarvis_macros, jarvis_finance_convert, jarvis_python_data, jarvis_tool_factory, jarvis_install_github_repo, jarvis_dev_utils, jarvis_search_code, jarvis_system_info, jarvis_chats, jarvis_swarm)"))
                            .put("args_json", prop("STRING", "JSON object string of arguments for that tool")),
                    new String[]{"tool_name"}));

            decls.put(decl("extract_api_from_browser",
                    "Open a provider dashboard or inspect the currently open website in Jarvis Mini Browser (or screen), find/copy/create an API key on already-signed-in portals, and automatically save it into Jarvis Settings + jarvis-core. Pauses cleanly for user sign-in/CAPTCHA if login is required.",
                    new JSONObject()
                            .put("provider", prop("STRING", "Optional provider name: gemini, groq, openrouter, github, vercel, openai, deepseek, huggingface, elevenlabs, cerebras, nvidia, mistral, anthropic, pexels, pixabay, or empty to inspect open browser page"))
                            .put("url", prop("STRING", "Optional direct dashboard/API-keys URL if not a named provider"))
                            .put("save_key", prop("BOOLEAN", "True to automatically save extracted API key into Jarvis settings (default true)")),
                    new String[]{}));

            decls.put(decl("jarvis_memory",
                    "Save, recall, list, or forget persistent long-term memories (user facts, preferences, project details, instructions) across sessions and restarts. Call action='save' automatically whenever the user shares important info or says 'yaad rakh / remember'.",
                    new JSONObject()
                            .put("action", prop("STRING", "One of: save, recall, list, forget"))
                            .put("fact", prop("STRING", "Fact, preference, or note text to remember permanently"))
                            .put("category", prop("STRING", "Optional: facts, notes, or preferences (default facts)"))
                            .put("key", prop("STRING", "Optional short key/label"))
                            .put("query", prop("STRING", "Search or forget keyword when action is recall or forget")),
                    new String[]{"action"}));

            decls.put(decl("check_status",
                    "Check active campaign remaining days, scheduled queue items, phone battery, Wi-Fi, or Termux connection.",
                    new JSONObject(),
                    new String[]{}));
        } catch (Exception ignored) {}

        JSONArray tools = new JSONArray();
        try {
            tools.put(new JSONObject().put("functionDeclarations", decls));
        } catch (Exception ignored) {}
        return tools;
    }

    private JSONObject decl(String name, String desc, JSONObject properties, String[] required) throws Exception {
        JSONObject params = new JSONObject()
                .put("type", "OBJECT")
                .put("properties", properties);
        if (required != null && required.length > 0) {
            JSONArray reqArr = new JSONArray();
            for (String r : required) reqArr.put(r);
            params.put("required", reqArr);
        }
        return new JSONObject()
                .put("name", name)
                .put("description", desc)
                .put("parameters", params);
    }

    private JSONObject prop(String type, String desc) throws Exception {
        return new JSONObject().put("type", type).put("description", desc);
    }
}
