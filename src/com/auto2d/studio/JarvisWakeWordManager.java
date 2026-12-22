package com.auto2d.studio;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Smart Zero-Loop Speech Trigger & Local Voice Monitor:
 * - Never spam-restarts Android SpeechRecognizer every 400ms in silence (fixes continuous mic chimes).
 * - Uses silent single-stream AudioRecord RMS energy detection to wake SpeechRecognizer ONLY when
 *   actual speech begins, or via clean single-shot Push-to-Talk (`triggerActiveCommand()`).
 */
public class JarvisWakeWordManager {

    public interface Callback {
        void onWakeWordDetected();
        default void onWakeWordHeardPartial() {}
        default void onWakeCommandAborted() {}
        void onCommandRecognized(String command);
        void onVoiceStateChanged(String status);
        default void onPartialSpeech(String partial) {}
        default void onAudioLevel(float inputLevel) {}
    }

    private static final String START_PREFIX_RE = "(?:(?:hey|ok|okay|hi|hello|hlo|suno|oye|bhai|bro|arre|arey|please|pls|हे|ओके|हेलो|सुनो|ओए|भाई|अरे)[,\\s]+){0,2}";
    private static final String EXPLICIT_GREETING_RE = "(?:^|\\s)(?:hey|ok|okay|hi|hello|hlo|suno|oye|हे|ओके|हेलो|सुनो)[,\\s]+";
    private static final String JARVIS_CORE_RE = "(?:jarv[ie]s[h]?|जार्विस|जार्विश|जर्विस|जरविस|जेरविस)";
    private static final String GEMINI_CORE_RE = "(?:gem[ie]n[iy]|जेमिनी|जैमिनी|जेमनी|जेमिनाई)";
    private static final String BOTH_CORE_RE = "(?:" + JARVIS_CORE_RE + "|" + GEMINI_CORE_RE + ")";

    private static final Pattern WAKE_START_BOTH = Pattern.compile(
            "^\\s*" + START_PREFIX_RE + BOTH_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern WAKE_GREET_BOTH = Pattern.compile(
            EXPLICIT_GREETING_RE + BOTH_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern WAKE_START_GEMINI = Pattern.compile(
            "^\\s*" + START_PREFIX_RE + GEMINI_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern WAKE_GREET_GEMINI = Pattern.compile(
            EXPLICIT_GREETING_RE + GEMINI_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern WAKE_START_JARVIS = Pattern.compile(
            "^\\s*" + START_PREFIX_RE + JARVIS_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern WAKE_GREET_JARVIS = Pattern.compile(
            EXPLICIT_GREETING_RE + JARVIS_CORE_RE + "(?:[\\s,:!?.\\-]+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final Context context;
    private final Callback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private SpeechRecognizer recognizer;
    private String speechLanguage = "hi-IN";
    private String wakePhraseMode = "both"; // both | gemini | jarvis
    private volatile boolean wakeEnabled = false;
    private volatile boolean activeCommandMode = false;
    private volatile boolean continuousCallMode = false;
    private volatile boolean muted = false;
    private volatile boolean isListening = false;
    private volatile boolean ttsSpeaking = false;
    private boolean wakeHandledThisUtterance = false;
    private String lastPartialSpoken = "";
    private String lastDispatchedText = "";
    private int consecutiveErrors = 0;
    private int falseWakeStreak = 0;

    // Anti-spam, low-power speech-band gate + offline ONNX openWakeWord ("Hey Jarvis")
    private static final int VAD_SAMPLE_RATE = 8000;
    private Thread monitorThread;
    private volatile boolean monitorRunning = false;
    private AudioRecord monitorRecord;
    private AutomaticGainControl monitorAgc;
    private NoiseSuppressor monitorNs;
    private OpenWakeWordDetector openWakeWord;
    private final Object wakeModelLock = new Object();

    private final Runnable startSttRunnable = this::startRecognizerInternal;
    private final Runnable silentMonitorRunnable = () -> {
        if ((continuousCallMode || wakeEnabled) && !ttsSpeaking && !muted && !isListening && !activeCommandMode) {
            startSilentMonitor();
        }
    };

    public JarvisWakeWordManager(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    public boolean isWakeEnabled() { return wakeEnabled; }
    public boolean isContinuousCallMode() { return continuousCallMode; }
    public boolean isMuted() { return muted; }

    public void setLanguage(String lang) {
        if (lang != null && !lang.trim().isEmpty()) {
            this.speechLanguage = lang.trim();
        }
    }

    public void setWakePhraseMode(String mode) {
        if (mode != null && !mode.trim().isEmpty()) {
            this.wakePhraseMode = mode.trim().toLowerCase();
        }
    }

    private Matcher matchStrictWakePhrase(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String cleaned = text.trim();
        Pattern startPat = "gemini".equals(wakePhraseMode) ? WAKE_START_GEMINI
                : ("jarvis".equals(wakePhraseMode) ? WAKE_START_JARVIS : WAKE_START_BOTH);
        Matcher ms = startPat.matcher(cleaned);
        if (ms.find()) return ms;
        Pattern greetPat = "gemini".equals(wakePhraseMode) ? WAKE_GREET_GEMINI
                : ("jarvis".equals(wakePhraseMode) ? WAKE_GREET_JARVIS : WAKE_GREET_BOTH);
        Matcher mg = greetPat.matcher(cleaned);
        return mg.find() ? mg : null;
    }

    private void playGeminiWakeChime() {
        new Thread(() -> {
            ToneGenerator tg = null;
            try {
                tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55);
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 130);
                Thread.sleep(150);
            } catch (Exception ignored) {
            } finally {
                if (tg != null) {
                    try { tg.release(); } catch (Exception ignored) {}
                }
            }
        }, "WakeChime").start();
    }

    public void setMuted(boolean m) {
        handler.post(() -> {
            this.muted = m;
            if (m) {
                stopAllCapture();
                callback.onAudioLevel(0f);
                callback.onVoiceStateChanged(continuousCallMode ? "Call Muted" : "Mic Muted");
            } else {
                refreshCaptureMode();
            }
        });
    }

    public void setWakeWordEnabled(boolean enabled) {
        handler.post(() -> {
            this.wakeEnabled = enabled;
            if (!enabled && !activeCommandMode && !continuousCallMode) {
                stopAllCapture();
                callback.onAudioLevel(0f);
                callback.onVoiceStateChanged("Wake-word off");
            } else {
                refreshCaptureMode();
            }
        });
    }

    public void setContinuousCallMode(boolean enabled) {
        handler.post(() -> {
            this.continuousCallMode = enabled;
            this.activeCommandMode = false;
            this.ttsSpeaking = false;
            this.falseWakeStreak = 0;
            if (!enabled) {
                stopAllCapture();
                callback.onAudioLevel(0f);
                if (wakeEnabled && !muted) {
                    scheduleSilentMonitor(650);
                } else {
                    callback.onVoiceStateChanged("Call ended");
                }
            } else {
                muted = false;
                stopAllCapture();
                scheduleSilentMonitor(350);
            }
        });
    }

    public void triggerActiveCommand() {
        handler.post(() -> {
            falseWakeStreak = 0;
            activeCommandMode = true;
            ttsSpeaking = false;
            muted = false;
            stopSilentMonitor();
            stopRecognizerOnly();
            handler.postDelayed(startSttRunnable, 90);
        });
    }

    public void setTtsSpeaking(boolean speaking) {
        handler.post(() -> {
            ttsSpeaking = speaking;
            if (speaking) {
                stopSilentMonitor();
                stopRecognizerOnly();
            } else {
                refreshCaptureMode();
            }
        });
    }

    public void destroy() {
        Runnable task = () -> {
            handler.removeCallbacksAndMessages(null);
            wakeEnabled = false;
            activeCommandMode = false;
            continuousCallMode = false;
            stopAllCapture();
            destroyRecognizer();
            synchronized (wakeModelLock) {
                if (openWakeWord != null) {
                    openWakeWord.release();
                    openWakeWord = null;
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            handler.post(task);
        }
    }

    private void refreshCaptureMode() {
        handler.removeCallbacks(startSttRunnable);
        if (muted || ttsSpeaking) {
            stopAllCapture();
            return;
        }
        if (activeCommandMode) {
            stopSilentMonitor();
            if (!isListening) startRecognizerInternal();
            return;
        }
        if (continuousCallMode || wakeEnabled) {
            if (!isListening) {
                scheduleSilentMonitor(520);
            }
        } else {
            stopAllCapture();
        }
    }

    private boolean hasAudioPermission() {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isScreenInteractive() {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Exception ignored) {
            return true;
        }
    }

    private void scheduleSilentMonitor(long delayMs) {
        handler.removeCallbacks(silentMonitorRunnable);
        handler.postDelayed(silentMonitorRunnable, delayMs);
    }

    private OpenWakeWordDetector ensureOpenWakeWordLoaded() {
        synchronized (wakeModelLock) {
            if (openWakeWord == null) {
                openWakeWord = new OpenWakeWordDetector(context);
            }
            return openWakeWord;
        }
    }

    private synchronized void startSilentMonitor() {
        if (monitorRunning || isListening || muted || ttsSpeaking || !hasAudioPermission()) return;
        monitorRunning = true;
        final boolean wantNeuralWake = wakeEnabled && !continuousCallMode && !"gemini".equals(wakePhraseMode);
        callback.onVoiceStateChanged(continuousCallMode
                ? "शांत मॉनिटर चालू • बोलें या नीचे Mic दबाएँ"
                : ("gemini".equals(wakePhraseMode) ? "Hey Gemini (Silent Gate)" : "Hey Jarvis (OpenWakeWord Offline)"));

        monitorThread = new Thread(() -> {
            OpenWakeWordDetector ow = wantNeuralWake ? ensureOpenWakeWordLoaded() : null;
            boolean useNeural = wantNeuralWake && ow != null && ow.isAvailable();
            int sampleRate = useNeural ? OpenWakeWordDetector.SAMPLE_RATE : VAD_SAMPLE_RATE;
            int minBuf = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int frameBytes = useNeural ? (OpenWakeWordDetector.CHUNK_SAMPLES * 2) : 1024;
            int bufSize = Math.max(minBuf * 2, frameBytes * 4);
            AudioRecord rec = null;
            try {
                rec = new AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    rec.release();
                    rec = new AudioRecord(
                            MediaRecorder.AudioSource.MIC,
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            bufSize);
                }
            } catch (Exception ignored) {}

            if (rec == null || rec.getState() != AudioRecord.STATE_INITIALIZED) {
                if (rec != null) try { rec.release(); } catch (Exception ignored) {}
                monitorRunning = false;
                return;
            }
            monitorRecord = rec;
            try {
                int sid = rec.getAudioSessionId();
                if (AutomaticGainControl.isAvailable()) {
                    monitorAgc = AutomaticGainControl.create(sid);
                    if (monitorAgc != null) monitorAgc.setEnabled(true);
                }
                if (NoiseSuppressor.isAvailable()) {
                    monitorNs = NoiseSuppressor.create(sid);
                    if (monitorNs != null) monitorNs.setEnabled(true);
                }
            } catch (Exception ignored) {}
            byte[] buf = new byte[frameBytes];
            short[] pcmShorts = new short[frameBytes / 2];
            int hotFrames = 0;
            double noiseFloor = 0.015;
            long startedAt = System.currentTimeMillis();
            AudioManager vadAudioMgr = null;
            try { vadAudioMgr = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE); } catch (Exception ignored) {}

            try {
                rec.startRecording();
                while (monitorRunning && (continuousCallMode || wakeEnabled) && !muted && !ttsSpeaking) {
                    int n = 0;
                    while (n < buf.length && monitorRunning) {
                        int got = rec.read(buf, n, buf.length - n);
                        if (got <= 0) {
                            if (got < 0) n = -1;
                            break;
                        }
                        n += got;
                        if (!useNeural) break;
                    }
                    if (n <= 0) break;

                    double sumSq = 0;
                    double maxPeak = 0;
                    int zeroCrossings = 0;
                    short prevSample = 0;
                    int samples = n / 2;
                    double gainMult = continuousCallMode ? 2.2 : 1.75;
                    for (int i = 0; i + 1 < n; i += 2) {
                        short s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                        pcmShorts[i / 2] = s;
                        if (i > 0 && ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0))) {
                            zeroCrossings++;
                        }
                        prevSample = s;
                        double v = Math.min(1.0, Math.abs(s / 32768.0) * gainMult);
                        sumSq += v * v;
                        if (v > maxPeak) maxPeak = v;
                    }
                    double rms = Math.sqrt(sumSq / Math.max(1, samples));
                    double zcr = (double) zeroCrossings / Math.max(1, samples);
                    float level = (float) Math.min(1.0, rms * 5.2);
                    if (continuousCallMode) callback.onAudioLevel(level);

                    if (useNeural && samples == OpenWakeWordDetector.CHUNK_SAMPLES) {
                        float wakeScore = ow.processPcmChunk(pcmShorts, samples);
                        if (System.currentTimeMillis() - startedAt >= 350L && wakeScore >= 0.45f) {
                            ow.resetPostTrigger();
                            monitorRunning = false;
                            handler.post(() -> {
                                stopSilentMonitor();
                                if (wakeEnabled && !muted && !ttsSpeaking) {
                                    falseWakeStreak = 0;
                                    playGeminiWakeChime();
                                    activeCommandMode = true;
                                    callback.onWakeWordDetected();
                                    startRecognizerInternal();
                                }
                            });
                            break;
                        }
                        continue;
                    }

                    // Ignore first 450ms settle noise after playback/restart
                    if (System.currentTimeMillis() - startedAt < 450) {
                        noiseFloor = noiseFloor * 0.8 + rms * 0.2;
                        continue;
                    }

                    if (rms < noiseFloor * 2.0) {
                        noiseFloor = noiseFloor * 0.96 + rms * 0.04;
                    }
                    boolean screenOn = isScreenInteractive();
                    boolean mediaPlaying = false;
                    if (!continuousCallMode && vadAudioMgr != null) {
                        try { mediaPlaying = vadAudioMgr.isMusicActive(); } catch (Exception ignored) {}
                    }
                    int neededHotFrames = continuousCallMode ? 2 : (mediaPlaying ? 10 : (screenOn ? 7 : 8));
                    boolean inSpeechBand = continuousCallMode || (zcr >= 0.048 && zcr <= 0.34);
                    double baseGate = continuousCallMode
                            ? 0.024
                            : ((mediaPlaying ? 0.105 : (screenOn ? 0.064 : 0.085)) + Math.min(0.065, falseWakeStreak * 0.012));
                    double snrMult = continuousCallMode ? 2.3 : (mediaPlaying ? 4.8 : (screenOn ? 3.8 : 4.6));
                    double gate = Math.max(baseGate, noiseFloor * snrMult);
                    double minPeak = continuousCallMode ? 0.042 : (mediaPlaying ? 0.160 : (screenOn ? 0.105 : 0.135));
                    boolean looksLikeVoice = inSpeechBand && rms > gate && maxPeak >= minPeak;
                    if (looksLikeVoice) {
                        hotFrames++;
                    } else {
                        hotFrames = Math.max(0, hotFrames - 1);
                    }

                    if (hotFrames >= neededHotFrames) {
                        // Sustained speech detected! Hand off to 1 clean SpeechRecognizer capture
                        monitorRunning = false;
                        handler.post(() -> {
                            stopSilentMonitor();
                            if ((continuousCallMode || wakeEnabled) && !muted && !ttsSpeaking) {
                                startRecognizerInternal();
                            }
                        });
                        break;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                releaseMonitorRecord();
                monitorRunning = false;
            }
        }, "JarvisSilentVad");
        monitorThread.start();
    }

    private synchronized void stopSilentMonitor() {
        handler.removeCallbacks(silentMonitorRunnable);
        monitorRunning = false;
        releaseMonitorRecord();
        Thread t = monitorThread;
        monitorThread = null;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(180); } catch (InterruptedException ignored) {}
        }
    }

    private synchronized void releaseMonitorRecord() {
        if (monitorAgc != null) {
            try { monitorAgc.release(); } catch (Exception ignored) {}
            monitorAgc = null;
        }
        if (monitorNs != null) {
            try { monitorNs.release(); } catch (Exception ignored) {}
            monitorNs = null;
        }
        if (monitorRecord != null) {
            try { monitorRecord.stop(); } catch (Exception ignored) {}
            try { monitorRecord.release(); } catch (Exception ignored) {}
            monitorRecord = null;
        }
    }

    private void startRecognizerInternal() {
        handler.removeCallbacks(startSttRunnable);
        if ((!wakeEnabled && !activeCommandMode && !continuousCallMode) || ttsSpeaking || muted) return;
        if (!hasAudioPermission()) {
            callback.onVoiceStateChanged("Mic permission needed");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            callback.onVoiceStateChanged("Speech engine unavailable");
            return;
        }

        try {
            stopSilentMonitor();
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context);
                recognizer.setRecognitionListener(createListener());
            }

            wakeHandledThisUtterance = false;
            lastPartialSpoken = "";
            isListening = true;

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLanguage);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            boolean longListen = continuousCallMode || activeCommandMode;
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, longListen ? 2700L : 1150L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, longListen ? 2200L : 950L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, longListen ? 5000L : 1400L);

            callback.onVoiceStateChanged(continuousCallMode ? "✨ बोल भाई, सुन रहा हूँ..." : (activeCommandMode ? "✨ बोल भाई, सुन रहा हूँ..." : "✨ Hey Jarvis listening..."));
            recognizer.startListening(intent);
        } catch (Exception e) {
            isListening = false;
            destroyRecognizer();
            if ((continuousCallMode || wakeEnabled) && !muted && !ttsSpeaking) {
                scheduleSilentMonitor(1000);
            }
        }
    }

    private void stopRecognizerOnly() {
        handler.removeCallbacks(startSttRunnable);
        isListening = false;
        if (!wakeEnabled && !continuousCallMode && !activeCommandMode) {
            destroyRecognizer();
        } else if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
        }
    }

    private void stopAllCapture() {
        stopSilentMonitor();
        stopRecognizerOnly();
    }

    private void destroyRecognizer() {
        isListening = false;
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    private RecognitionListener createListener() {
        return new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { consecutiveErrors = 0; }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {
                float norm = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 10f));
                callback.onAudioLevel(norm);
            }
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {
                isListening = false;
                callback.onAudioLevel(0f);
            }

            @Override
            public void onError(int error) {
                isListening = false;
                callback.onAudioLevel(0f);
                consecutiveErrors++;

                boolean wasActive = activeCommandMode;
                activeCommandMode = false;

                // Preserve partial speech on transient STT timeout/no-match instead of dropping user's mid-sentence input
                if ((error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                        && (continuousCallMode || wasActive)
                        && lastPartialSpoken != null && lastPartialSpoken.length() >= 3
                        && !lastPartialSpoken.equals(lastDispatchedText)) {
                    String recovered = lastPartialSpoken;
                    lastPartialSpoken = "";
                    lastDispatchedText = recovered;
                    callback.onCommandRecognized(recovered);
                    if (!wakeEnabled && !continuousCallMode) {
                        destroyRecognizer();
                    }
                    return;
                }

                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || consecutiveErrors >= 3) {
                    destroyRecognizer();
                    consecutiveErrors = 0;
                }

                if (continuousCallMode && !muted && !ttsSpeaking) {
                    scheduleSilentMonitor(650);
                } else if (wakeEnabled && !muted && !ttsSpeaking) {
                    destroyRecognizer(); // Immediately release system STT mic so Android doesn't keep mic active in background
                    falseWakeStreak = Math.min(4, falseWakeStreak + 1);
                    long backoffMs = Math.min(28000L, 6500L * falseWakeStreak);
                    scheduleSilentMonitor(backoffMs);
                    if (wasActive) callback.onWakeCommandAborted();
                } else {
                    destroyRecognizer();
                    callback.onVoiceStateChanged(wasActive ? "बोलने के लिए Mic दबाएँ" : "Standby");
                    if (wasActive) callback.onWakeCommandAborted();
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list == null || list.isEmpty()) return;
                String text = list.get(0);
                if (text == null || text.trim().isEmpty()) return;
                lastPartialSpoken = text.trim();

                // ONLY stream partial text when user explicitly invoked active command / live call mode;
                // NEVER trigger UI popup from unstable standby wake partials!
                if (continuousCallMode || activeCommandMode) {
                    callback.onPartialSpeech(text);
                }
            }

            @Override
            public void onResults(Bundle results) {
                isListening = false;
                callback.onAudioLevel(0f);
                consecutiveErrors = 0;
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String spoken = (matches != null && !matches.isEmpty()) ? matches.get(0).trim() : "";
                if (spoken.isEmpty() && lastPartialSpoken.length() >= 3) {
                    spoken = lastPartialSpoken;
                }
                lastPartialSpoken = "";

                if (continuousCallMode) {
                    if (!spoken.isEmpty()) {
                        lastDispatchedText = spoken;
                        callback.onCommandRecognized(spoken);
                    } else if (!muted && !ttsSpeaking) {
                        scheduleSilentMonitor(500);
                    }
                    return;
                }

                if (activeCommandMode) {
                    activeCommandMode = false;
                    if (!spoken.isEmpty()) {
                        lastDispatchedText = spoken;
                        callback.onCommandRecognized(spoken);
                    } else {
                        callback.onWakeCommandAborted();
                    }
                    if (!wakeEnabled && !continuousCallMode) {
                        destroyRecognizer();
                    } else if (spoken.isEmpty() && wakeEnabled && !muted && !ttsSpeaking) {
                        scheduleSilentMonitor(1200);
                    }
                    return;
                }

                if (!spoken.isEmpty()) {
                    Matcher m = matchStrictWakePhrase(spoken);
                    if (m != null) {
                        falseWakeStreak = 0;
                        String rawTail = (m.groupCount() >= 1 && m.group(1) != null) ? m.group(1) : "";
                        String trailingCmd = rawTail.replaceAll("^[\\s,.:!?\\-]+|[\\s,.:!?\\-]+$", "").trim();
                        if (!trailingCmd.isEmpty()) {
                            lastDispatchedText = trailingCmd;
                            callback.onCommandRecognized(trailingCmd);
                            return;
                        } else {
                            playGeminiWakeChime();
                            activeCommandMode = true;
                            callback.onWakeWordDetected();
                            handler.postDelayed(startSttRunnable, 230);
                            return;
                        }
                    }
                }
                if (wakeEnabled && !muted && !ttsSpeaking) {
                    destroyRecognizer(); // Release system STT service immediately on non-wake chatter
                    falseWakeStreak = Math.min(4, falseWakeStreak + 1);
                    long backoffMs = Math.min(28000L, 6500L * falseWakeStreak);
                    scheduleSilentMonitor(backoffMs);
                }
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        };
    }
}
